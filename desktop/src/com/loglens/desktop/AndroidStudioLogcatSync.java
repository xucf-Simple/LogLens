package com.loglens.desktop;

import org.w3c.dom.*;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Discovers and parses local Android Studio Logcat filter histories, favorites,
 * and saved Logcat tool-window tabs (both workspace/<id>.xml and <project>/.idea/workspace.xml).
 */
final class AndroidStudioLogcatSync {
    static final class LogcatTab {
        final String projectName;
        final String tabName;
        final String filter;
        final boolean softWrap;

        LogcatTab(String projectName, String tabName, String filter, boolean softWrap) {
            this.projectName = projectName == null ? "" : projectName;
            this.tabName = tabName == null ? "" : tabName;
            this.filter = filter == null ? "" : filter.trim();
            this.softWrap = softWrap;
        }

        String displayTitle() {
            if (!tabName.isEmpty() && !tabName.startsWith("Logcat")) return tabName;
            if (!filter.isEmpty()) return filter.length() > 36 ? filter.substring(0, 36) + "…" : filter;
            return projectName.isEmpty() ? "Logcat 会话" : projectName;
        }
    }

    static final class ScanResult {
        final List<Path> studioConfigDirs = new ArrayList<>();
        final List<String> favorites = new ArrayList<>();
        final List<String> history = new ArrayList<>();
        final List<LogcatTab> tabs = new ArrayList<>();
        final List<String> recentProjects = new ArrayList<>();
        String error = "";

        boolean detectedStudio() { return !studioConfigDirs.isEmpty(); }
        int totalFilters() { return favorites.size() + history.size(); }
    }

    private AndroidStudioLogcatSync() {}

    static List<Path> discoverStudioConfigDirs() {
        List<Path> found = new ArrayList<>();
        String userHome = System.getProperty("user.home", "");
        List<Path> parents = new ArrayList<>();
        if (Platform.windows()) {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.isEmpty()) parents.add(Paths.get(appData, "Google"));
            if (!userHome.isEmpty()) parents.add(Paths.get(userHome, "AppData", "Roaming", "Google"));
        } else if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) {
            if (!userHome.isEmpty()) parents.add(Paths.get(userHome, "Library", "Application Support", "Google"));
        } else {
            if (!userHome.isEmpty()) parents.add(Paths.get(userHome, ".config", "Google"));
        }
        Set<Path> seen = new LinkedHashSet<>();
        for (Path parent : parents) {
            if (!Files.isDirectory(parent)) continue;
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(parent, "AndroidStudio*")) {
                for (Path dir : stream) {
                    if (Files.isDirectory(dir)) {
                        Path norm = dir.toAbsolutePath().normalize();
                        if (seen.add(norm)) found.add(norm);
                    }
                }
            } catch (IOException ignored) {
            }
        }
        // Newest Android Studio version first
        found.sort((a, b) -> b.getFileName().toString().compareToIgnoreCase(a.getFileName().toString()));
        return found;
    }

    static ScanResult scanLocal() {
        return scanConfigDirs(discoverStudioConfigDirs());
    }

    static ScanResult scanConfigDirs(List<Path> configDirs) {
        ScanResult result = new ScanResult();
        if (configDirs == null || configDirs.isEmpty()) return result;

        Set<String> favSet = new LinkedHashSet<>();
        Set<String> histSet = new LinkedHashSet<>();
        Set<String> tabDedup = new LinkedHashSet<>();
        Set<String> projSet = new LinkedHashSet<>();
        Map<String, String> workspaceIdToProject = new LinkedHashMap<>();

        for (Path dir : configDirs) {
            if (dir == null || !Files.isDirectory(dir)) continue;
            result.studioConfigDirs.add(dir);
            Path options = dir.resolve("options");

            // 1. Parse global Logcat filter history & favorites
            for (String fileName : new String[]{"androidLogcatFilterHistory.xml", "logcatFilterHistory.xml"}) {
                Path histFile = options.resolve(fileName);
                if (Files.isRegularFile(histFile)) {
                    parseFilterHistoryXml(histFile, favSet, histSet);
                }
            }

            // 2. Parse recentProjects.xml to map workspaceId -> project name and discover .idea/workspace.xml
            Path recentFile = options.resolve("recentProjects.xml");
            if (Files.isRegularFile(recentFile)) {
                parseRecentProjectsXml(recentFile, workspaceIdToProject, projSet);
            }

            // 3. Parse saved Logcat tabs inside <AS_config>/workspace/*.xml (modern Android Studio)
            Path wsDir = dir.resolve("workspace");
            if (Files.isDirectory(wsDir)) {
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(wsDir, "*.xml")) {
                    List<Path> wsFiles = new ArrayList<>();
                    for (Path f : stream) if (Files.isRegularFile(f)) wsFiles.add(f);
                    wsFiles.sort((a, b) -> {
                        try { return Files.getLastModifiedTime(b).compareTo(Files.getLastModifiedTime(a)); }
                        catch (IOException e) { return 0; }
                    });
                    for (Path wsFile : wsFiles) {
                        String fn = wsFile.getFileName().toString();
                        String wsId = fn.endsWith(".xml") ? fn.substring(0, fn.length() - 4) : fn;
                        String projName = workspaceIdToProject.getOrDefault(wsId, "");
                        parseWorkspaceLogcatXml(wsFile, projName, result.tabs, tabDedup);
                    }
                } catch (IOException ignored) {
                }
            }
        }

        // 4. Also check <project>/.idea/workspace.xml for legacy Android Studio projects
        for (String projPath : projSet) {
            result.recentProjects.add(projPath);
            try {
                Path p = Paths.get(projPath);
                Path ideaWs = p.resolve(".idea").resolve("workspace.xml");
                if (Files.isRegularFile(ideaWs)) {
                    String name = p.getFileName() == null ? projPath : p.getFileName().toString();
                    parseWorkspaceLogcatXml(ideaWs, name, result.tabs, tabDedup);
                }
            } catch (InvalidPathException ignored) {
            }
        }

        result.favorites.addAll(favSet);
        for (String h : histSet) {
            if (!favSet.contains(h)) result.history.add(h);
        }
        return result;
    }

    static List<LogcatTab> scanProjectFolder(Path projectDir) {
        List<LogcatTab> tabs = new ArrayList<>();
        if (projectDir == null) return tabs;
        Set<String> dedup = new LinkedHashSet<>();
        String name = projectDir.getFileName() == null ? projectDir.toString() : projectDir.getFileName().toString();
        Path ideaWs = Files.isRegularFile(projectDir) ? projectDir : projectDir.resolve(".idea").resolve("workspace.xml");
        if (Files.isRegularFile(ideaWs)) {
            parseWorkspaceLogcatXml(ideaWs, name, tabs, dedup);
        }
        return tabs;
    }

    private static Document parseXmlSafe(Path path) throws Exception {
        if (Files.size(path) > 8 * 1024 * 1024) return null;
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        dbf.setXIncludeAware(false);
        dbf.setExpandEntityReferences(false);
        DocumentBuilder db = dbf.newDocumentBuilder();
        try (InputStream in = Files.newInputStream(path)) {
            return db.parse(in);
        }
    }

    static void parseFilterHistoryXml(Path file, Set<String> favorites, Set<String> history) {
        try {
            Document doc = parseXmlSafe(file);
            if (doc == null) return;
            NodeList components = doc.getElementsByTagName("component");
            for (int i = 0; i < components.getLength(); i++) {
                Element comp = (Element) components.item(i);
                String name = comp.getAttribute("name");
                if (!"AndroidLogcatFilterHistory".equals(name) && !name.contains("LogcatFilterHistory")) continue;
                NodeList children = comp.getChildNodes();
                for (int j = 0; j < children.getLength(); j++) {
                    Node child = children.item(j);
                    if (!(child instanceof Element) || !"option".equals(child.getNodeName())) continue;
                    Element opt = (Element) child;
                    String optName = opt.getAttribute("name");
                    if ("mostRecentlyUsed".equals(optName)) {
                        String val = opt.getAttribute("value").trim();
                        if (!val.isEmpty()) history.add(val);
                    } else if ("favorites".equals(optName) || "named".equals(optName)) {
                        collectListOptions(opt, favorites);
                    } else if ("nonFavorites".equals(optName)) {
                        collectListOptions(opt, history);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void collectListOptions(Element container, Set<String> out) {
        NodeList opts = container.getElementsByTagName("option");
        for (int i = 0; i < opts.getLength(); i++) {
            Element e = (Element) opts.item(i);
            String v = e.getAttribute("value").trim();
            if (!v.isEmpty()) out.add(v);
        }
    }

    private static void parseRecentProjectsXml(Path file, Map<String, String> wsIdToProject, Set<String> projects) {
        try {
            Document doc = parseXmlSafe(file);
            if (doc == null) return;
            String userHome = System.getProperty("user.home", "").replace('\\', '/');
            NodeList entries = doc.getElementsByTagName("entry");
            for (int i = 0; i < entries.getLength(); i++) {
                Element entry = (Element) entries.item(i);
                String key = entry.getAttribute("key");
                if (key == null || key.isEmpty()) continue;
                String expanded = key.replace("$USER_HOME$", userHome);
                projects.add(expanded);
                String projName = expanded;
                int slash = Math.max(expanded.lastIndexOf('/'), expanded.lastIndexOf('\\'));
                if (slash >= 0 && slash + 1 < expanded.length()) projName = expanded.substring(slash + 1);
                NodeList metas = entry.getElementsByTagName("RecentProjectMetaInfo");
                for (int j = 0; j < metas.getLength(); j++) {
                    Element meta = (Element) metas.item(j);
                    String wsId = meta.getAttribute("projectWorkspaceId");
                    if (wsId != null && !wsId.isEmpty()) {
                        wsIdToProject.put(wsId, projName);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    static void parseWorkspaceLogcatXml(Path file, String projectName, List<LogcatTab> out, Set<String> dedup) {
        try {
            Document doc = parseXmlSafe(file);
            if (doc == null) return;
            NodeList windows = doc.getElementsByTagName("tool-window");
            for (int i = 0; i < windows.getLength(); i++) {
                Element win = (Element) windows.item(i);
                if (!"Logcat".equals(win.getAttribute("id"))) continue;
                NodeList tabs = win.getElementsByTagName("tab");
                for (int j = 0; j < tabs.getLength(); j++) {
                    Element tab = (Element) tabs.item(j);
                    String tabName = tab.getAttribute("name");
                    NodeList panels = tab.getElementsByTagName("panel");
                    for (int k = 0; k < panels.getLength(); k++) {
                        String raw = panels.item(k).getTextContent();
                        if (raw == null || raw.trim().isEmpty()) continue;
                        String filter = extractSingleQuotedField(raw, "filter");
                        if (filter == null || filter.trim().isEmpty()) continue;
                        boolean softWrap = "true".equalsIgnoreCase(extractRawField(raw, "isSoftWrap"));
                        String key = filter.trim().toLowerCase(Locale.ROOT);
                        if (dedup.add(key)) {
                            out.add(new LogcatTab(projectName, tabName, filter.trim(), softWrap));
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** Extracts a single- or double-quoted string value from Android Studio's Gson panel JSON. */
    static String extractSingleQuotedField(String json, String fieldName) {
        String[] markers = {"'" + fieldName + "':'", "\"" + fieldName + "\":\""};
        for (String marker : markers) {
            int idx = json.indexOf(marker);
            if (idx < 0) continue;
            char quote = marker.charAt(0);
            int p = idx + marker.length();
            StringBuilder sb = new StringBuilder();
            while (p < json.length()) {
                char c = json.charAt(p++);
                if (c == '\\' && p < json.length()) {
                    char next = json.charAt(p++);
                    if (next == 'u' && p + 4 <= json.length()) {
                        try {
                            sb.append((char) Integer.parseInt(json.substring(p, p + 4), 16));
                            p += 4;
                        } catch (NumberFormatException e) {
                            sb.append(next);
                        }
                    } else if (next == 'n') sb.append('\n');
                    else if (next == 't') sb.append('\t');
                    else sb.append(next);
                } else if (c == quote) {
                    return sb.toString();
                } else {
                    sb.append(c);
                }
            }
        }
        return null;
    }

    private static String extractRawField(String json, String fieldName) {
        String[] markers = {"'" + fieldName + "':", "\"" + fieldName + "\":"};
        for (String marker : markers) {
            int idx = json.indexOf(marker);
            if (idx < 0) continue;
            int p = idx + marker.length();
            while (p < json.length() && Character.isWhitespace(json.charAt(p))) p++;
            int end = p;
            while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '}') end++;
            return json.substring(p, end).trim();
        }
        return "";
    }

    static int importFiltersInto(Desktop owner, Collection<String> favorites, Collection<String> history) {
        if (owner == null) return 0;
        int added = 0;
        if (favorites != null) {
            for (String f : favorites) {
                String clean = f == null ? "" : f.trim();
                if (!clean.isEmpty() && owner.favorites.add(clean)) added++;
                if (!clean.isEmpty() && !owner.history.contains(clean)) owner.history.add(clean);
            }
        }
        if (history != null) {
            for (String h : history) {
                String clean = h == null ? "" : h.trim();
                if (!clean.isEmpty() && !owner.history.contains(clean)) {
                    owner.history.add(clean);
                    added++;
                }
            }
        }
        owner.syncFavorites();
        owner.saveWorkspace();
        if (owner.workspace != null) owner.workspace.refresh();
        return added;
    }

    static int importTabsInto(Desktop owner, List<LogcatTab> tabs) {
        if (owner == null || tabs == null || tabs.isEmpty()) return 0;
        Set<String> existingQueries = new HashSet<>();
        for (Desktop.Session s : owner.sessions) {
            if (!s.closed) existingQueries.add(s.queryText.getText().trim().toLowerCase(Locale.ROOT));
        }
        int created = 0;
        for (LogcatTab tab : tabs) {
            if (tab.filter.isEmpty()) continue;
            String key = tab.filter.toLowerCase(Locale.ROOT);
            if (existingQueries.contains(key)) continue;
            owner.newTab();
            Desktop.Session session = owner.active;
            if (session != null) {
                session.queryText.setText(tab.filter);
                session.queryText.discardUndo();
                session.filter();
                session.editor.setWrap(tab.softWrap);
                int idx = owner.tabs.getSelectedIndex();
                if (idx >= 0) {
                    owner.tabs.setTitleAt(idx, tab.displayTitle());
                    owner.installTabHeader(idx);
                }
                owner.remember(tab.filter);
                existingQueries.add(key);
                created++;
            }
        }
        owner.saveWorkspace();
        if (owner.workspace != null) owner.workspace.refresh();
        return created;
    }
}
