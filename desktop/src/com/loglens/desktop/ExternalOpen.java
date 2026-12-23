package com.loglens.desktop;

import com.loglens.core.Json;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.List;

/**
 * External launch, file-association, drag-and-drop, {@code loglens://} URL protocol,
 * and cross-platform single-instance loopback IPC router for LogLens.
 */
final class ExternalOpen {
    static final String ACTIVATE_TOKEN = "__ACTIVATE__";
    private static final long MAX_EXTERNAL_BYTES = 16L * 1024 * 1024;
    private static final Object LOCK = new Object();
    private static final List<String> PENDING = new ArrayList<>();
    private static volatile Desktop attachedDesktop;
    private static volatile ServerSocket ipcServer;
    private static volatile String ipcToken;
    private static volatile boolean macHandlersInstalled;

    private ExternalOpen() {}

    static Path ipcFile() {
        String custom = System.getProperty("loglens.ipcPath");
        if (custom != null && !custom.trim().isEmpty()) return Paths.get(custom);
        return Platform.defaultDataRoot().resolve(".loglens-ipc");
    }

    static List<String> filterExternalArgs(String[] args) {
        List<String> out = new ArrayList<>();
        if (args == null) return out;
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a == null) continue;
            String trimmed = a.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.equals("--qa") || trimmed.equals("--reference-preview") || trimmed.equals("--associate-source")) {
                i++; // skip option value
                continue;
            }
            if (trimmed.startsWith("--")) continue;
            out.add(trimmed);
        }
        return out;
    }

    static void queueStartupArgs(String[] args) {
        List<String> items = filterExternalArgs(args);
        if (items.isEmpty()) return;
        synchronized (LOCK) {
            PENDING.addAll(items);
        }
    }

    static boolean hasPendingExternalTargets() {
        synchronized (LOCK) {
            return !PENDING.isEmpty();
        }
    }

    static void enqueue(String target) {
        if (target == null || target.trim().isEmpty()) return;
        Desktop d = attachedDesktop;
        if (d != null) {
            SwingUtilities.invokeLater(() -> {
                bringToFront(d);
                handle(d, target.trim());
            });
            return;
        }
        synchronized (LOCK) {
            PENDING.add(target.trim());
        }
    }

    /** Registers macOS OpenFilesHandler and OpenURIHandler via reflection (Java 8 compile safe). */
    static void installPlatformHandlers() {
        if (macHandlersInstalled) return;
        macHandlersInstalled = true;
        try {
            java.awt.Desktop awtDesktop = java.awt.Desktop.getDesktop();
            Class<?> openFilesType = Class.forName("java.awt.desktop.OpenFilesHandler");
            Object filesProxy = java.lang.reflect.Proxy.newProxyInstance(
                openFilesType.getClassLoader(), new Class<?>[]{openFilesType}, (proxy, method, args) -> {
                    if ("openFiles".equals(method.getName()) && args != null && args.length == 1 && args[0] != null) {
                        Object filesObj = args[0].getClass().getMethod("getFiles").invoke(args[0]);
                        if (filesObj instanceof List) {
                            for (Object f : (List<?>) filesObj) {
                                if (f instanceof File) enqueue(((File) f).getAbsolutePath());
                            }
                        }
                    }
                    return null;
                });
            java.awt.Desktop.class.getMethod("setOpenFileHandler", openFilesType).invoke(awtDesktop, filesProxy);
        } catch (Throwable ignored) {
        }
        try {
            java.awt.Desktop awtDesktop = java.awt.Desktop.getDesktop();
            Class<?> openUriType = Class.forName("java.awt.desktop.OpenURIHandler");
            Object uriProxy = java.lang.reflect.Proxy.newProxyInstance(
                openUriType.getClassLoader(), new Class<?>[]{openUriType}, (proxy, method, args) -> {
                    if ("openURI".equals(method.getName()) && args != null && args.length == 1 && args[0] != null) {
                        Object uriObj = args[0].getClass().getMethod("getURI").invoke(args[0]);
                        if (uriObj instanceof URI) enqueue(uriObj.toString());
                    }
                    return null;
                });
            java.awt.Desktop.class.getMethod("setOpenURIHandler", openUriType).invoke(awtDesktop, uriProxy);
        } catch (Throwable ignored) {
        }
    }

    static void attach(Desktop desktop) {
        if (desktop == null) return;
        attachedDesktop = desktop;
        installDropTarget(desktop);
        if (!desktop.qa) {
            startIpcServer(desktop);
        }
        List<String> toRun;
        synchronized (LOCK) {
            toRun = new ArrayList<>(PENDING);
            PENDING.clear();
        }
        if (!toRun.isEmpty()) {
            SwingUtilities.invokeLater(() -> {
                for (String target : toRun) handle(desktop, target);
            });
        }
    }

    static void shutdown() {
        attachedDesktop = null;
        ServerSocket srv = ipcServer;
        ipcServer = null;
        if (srv != null) {
            try { srv.close(); } catch (IOException ignored) {}
        }
        try {
            Files.deleteIfExists(ipcFile());
        } catch (IOException ignored) {
        }
    }

    static void startIpcServer(Desktop desktop) {
        if (ipcServer != null) return;
        try {
            ServerSocket server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
            byte[] rand = new byte[18];
            new SecureRandom().nextBytes(rand);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(rand);
            ipcServer = server;
            ipcToken = token;

            Path infoFile = ipcFile();
            if (infoFile.getParent() != null) Files.createDirectories(infoFile.getParent());
            String payload = server.getLocalPort() + "\n" + token + "\n";
            Files.write(infoFile, payload.getBytes(StandardCharsets.UTF_8));

            Thread t = new Thread(() -> acceptLoop(server, token, desktop), "loglens-external-ipc");
            t.setDaemon(true);
            t.start();
        } catch (IOException ignored) {
        }
    }

    private static void acceptLoop(ServerSocket server, String expectedToken, Desktop desktop) {
        while (!server.isClosed()) {
            try (Socket client = server.accept()) {
                client.setSoTimeout(2000);
                BufferedReader reader = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                Writer writer = new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8);
                List<String> targets = new ArrayList<>();
                boolean authorized = false;
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isEmpty()) break;
                    int tab = line.indexOf('\t');
                    if (tab <= 0) continue;
                    String tok = line.substring(0, tab);
                    if (!expectedToken.equals(tok)) continue;
                    authorized = true;
                    String arg = line.substring(tab + 1).trim();
                    if (!arg.isEmpty() && !ACTIVATE_TOKEN.equals(arg)) {
                        targets.add(arg);
                    }
                }
                if (authorized) {
                    writer.write("OK\n");
                    writer.flush();
                    SwingUtilities.invokeLater(() -> {
                        bringToFront(desktop);
                        for (String arg : targets) handle(desktop, arg);
                    });
                }
            } catch (IOException ignored) {
                if (server.isClosed()) break;
            }
        }
    }

    /** Forwards CLI arguments (or an activation ping) to an already-running LogLens instance. */
    static boolean forwardToRunningInstance(String[] args) {
        Path infoFile = ipcFile();
        if (!Files.isRegularFile(infoFile)) return false;
        try {
            List<String> lines = Files.readAllLines(infoFile, StandardCharsets.UTF_8);
            if (lines.size() < 2) return false;
            int port = Integer.parseInt(lines.get(0).trim());
            String token = lines.get(1).trim();
            if (port <= 0 || port > 65535 || token.isEmpty()) return false;
            List<String> items = filterExternalArgs(args);
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1500);
                socket.setSoTimeout(1500);
                Writer writer = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
                if (items.isEmpty()) {
                    writer.write(token + "\t" + ACTIVATE_TOKEN + "\n\n");
                } else {
                    for (String item : items) {
                        writer.write(token + "\t" + item.replace('\r', ' ').replace('\n', ' ') + "\n");
                    }
                    writer.write("\n");
                }
                writer.flush();
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                String reply = reader.readLine();
                return "OK".equals(reply);
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    static void bringToFront(Desktop desktop) {
        if (desktop == null || desktop.frame == null) return;
        JFrame frame = desktop.frame;
        if ((frame.getExtendedState() & Frame.ICONIFIED) != 0) {
            frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
        }
        WindowDisplayGuard.ensureVisible(frame);
        if (!frame.isVisible()) frame.setVisible(true);
        frame.toFront();
        frame.requestFocus();
    }

    static void installDropTarget(Desktop desktop) {
        if (desktop == null || desktop.root == null || GraphicsEnvironment.isHeadless()) return;
        new DropTarget(desktop.root, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
            @Override public void dragOver(DropTargetDragEvent dtde) {
                if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    dtde.acceptDrag(DnDConstants.ACTION_COPY);
                } else {
                    dtde.rejectDrag();
                }
            }
            @Override public void drop(DropTargetDropEvent dtde) {
                if (!dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    dtde.rejectDrop();
                    return;
                }
                dtde.acceptDrop(DnDConstants.ACTION_COPY);
                try {
                    Transferable tr = dtde.getTransferable();
                    Object data = tr.getTransferData(DataFlavor.javaFileListFlavor);
                    if (data instanceof List) {
                        List<?> files = (List<?>) data;
                        for (Object o : files) {
                            if (o instanceof File) {
                                handle(desktop, ((File) o).getAbsolutePath());
                            }
                        }
                    }
                    dtde.dropComplete(true);
                } catch (Exception ex) {
                    dtde.dropComplete(false);
                    desktop.globalMessage("拖入文件失败：" + ex.getMessage());
                }
            }
        }, true);
    }

    /** Routes any external file path, file:// URI, or loglens:// protocol URI into the matching LogLens workspace. */
    static String handle(Desktop desktop, String rawTarget) {
        if (desktop == null || rawTarget == null) return "";
        String target = rawTarget.trim();
        if (target.length() >= 2 && target.startsWith("\"") && target.endsWith("\"")) {
            target = target.substring(1, target.length() - 1).trim();
        }
        if (target.isEmpty() || ACTIVATE_TOKEN.equals(target)) {
            bringToFront(desktop);
            return "activate";
        }
        String lower = target.toLowerCase(Locale.ROOT);
        if (lower.startsWith("loglens://")) {
            return handleProtocolUri(desktop, target);
        }
        if (lower.startsWith("file://")) {
            try {
                Path p = Paths.get(new URI(target));
                return openLocalFile(desktop, p, "");
            } catch (Exception ex) {
                desktop.globalMessage("无法解析文件地址：" + target);
                return "error";
            }
        }
        Path path = Paths.get(target);
        return openLocalFile(desktop, path, "");
    }

    static String handleProtocolUri(Desktop desktop, String rawUri) {
        try {
            URI uri = new URI(rawUri);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (host.isEmpty() && uri.getPath() != null) {
                host = uri.getPath().replaceAll("^/+", "").toLowerCase(Locale.ROOT);
            }
            Map<String, String> q = parseQuery(uri.getRawQuery());
            switch (host) {
                case "activate":
                    bringToFront(desktop);
                    return "activate";
                case "open": {
                    String file = q.getOrDefault("file", q.getOrDefault("path", ""));
                    String mode = q.getOrDefault("mode", "");
                    if (file.isEmpty()) return "error";
                    return openLocalFile(desktop, Paths.get(file), mode);
                }
                case "json": {
                    String file = q.getOrDefault("file", q.getOrDefault("path", ""));
                    if (!file.isEmpty()) return openLocalFile(desktop, Paths.get(file), "json");
                    String text = q.getOrDefault("text", q.getOrDefault("content", ""));
                    desktop.workspace.showNetwork("jsoneditor");
                    JsonWorkspace jw = desktop.workspace.network.jsonEditor;
                    JsonWorkspace.Document blank = jw.current();
                    jw.newDocument(text, null);
                    if (blank != null && blank.file == null && !blank.dirty() && blank.source.getText().isEmpty() && jw.documents.size() == 2) {
                        jw.close(blank, false);
                    }
                    desktop.globalMessage("已从外部链接在 JSON 编辑器打开内容");
                    return "json";
                }
                case "notes": {
                    String file = q.getOrDefault("file", q.getOrDefault("path", ""));
                    if (!file.isEmpty()) return openLocalFile(desktop, Paths.get(file), "notes");
                    String webUrl = q.getOrDefault("url", "");
                    if (!webUrl.isEmpty()) {
                        desktop.workspace.showNetwork("notes");
                        RichNotesWorkspace nw = desktop.workspace.network.ensureNotesPage();
                        String title = q.getOrDefault("title", "");
                        RichNotesWorkspace.Note created = nw.openWebDoc(webUrl, title);
                        return created != null ? "notes-web" : "error";
                    }
                    String title = q.getOrDefault("title", "外部随手记");
                    String content = q.getOrDefault("content", q.getOrDefault("text", ""));
                    desktop.workspace.showNetwork("notes");
                    RichNotesWorkspace nw = desktop.workspace.network.ensureNotesPage();
                    nw.createNewNote(title, content);
                    desktop.globalMessage("已从外部链接新建随手笔记：" + title);
                    return "notes";
                }
                case "api": {
                    String file = q.getOrDefault("file", q.getOrDefault("path", ""));
                    if (!file.isEmpty()) return openLocalFile(desktop, Paths.get(file), "api");
                    String curl = q.getOrDefault("curl", "");
                    Map<String, Object> draft;
                    if (!curl.isEmpty()) {
                        draft = parseCurlCommand(curl, q.getOrDefault("name", "外部导入 cURL"));
                    } else {
                        String method = q.getOrDefault("method", "GET").toUpperCase(Locale.ROOT);
                        String url = q.getOrDefault("url", "");
                        String body = q.getOrDefault("body", "");
                        String name = q.getOrDefault("name", url.isEmpty() ? "外部接口草稿" : shortUrlName(method, url));
                        draft = buildDraftMap(name, method, url, Collections.emptyList(), body);
                    }
                    desktop.workspace.showNetwork("api");
                    desktop.workspace.network.api.openDraft(draft);
                    desktop.globalMessage("已从外部链接载入接口请求草稿（未自动发送）");
                    return "api";
                }
                case "xmind": {
                    String file = q.getOrDefault("file", q.getOrDefault("path", ""));
                    if (!file.isEmpty()) return openLocalFile(desktop, Paths.get(file), "xmind");
                    desktop.workspace.showNetwork("xmind");
                    return "xmind";
                }
                case "logs": {
                    String file = q.getOrDefault("file", q.getOrDefault("path", ""));
                    if (!file.isEmpty()) return openLocalFile(desktop, Paths.get(file), "logs");
                    desktop.workspace.showLogs();
                    String query = q.getOrDefault("query", "");
                    if (!query.isEmpty() && desktop.active != null) {
                        desktop.active.queryText.setText(query);
                        desktop.active.filterImmediate();
                    }
                    return "logs";
                }
                default:
                    desktop.globalMessage("未识别的外部链接指令：" + host);
                    return "error";
            }
        } catch (Exception ex) {
            desktop.globalMessage("外部链接格式无效：" + ex.getMessage());
            return "error";
        }
    }

    static String openLocalFile(Desktop desktop, Path input, String forcedMode) {
        if (input == null) return "error";
        Path file = input.toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            desktop.globalMessage("无法打开：文件不存在或不是普通文件 (" + file.getFileName() + ")");
            return "error";
        }
        try {
            long size = Files.size(file);
            if (size > MAX_EXTERNAL_BYTES) {
                desktop.globalMessage("文件超过 16 MiB，请拆分后再打开：" + file.getFileName());
                return "error";
            }
        } catch (IOException ex) {
            desktop.globalMessage("读取文件信息失败：" + ex.getMessage());
            return "error";
        }

        String name = file.getFileName().toString();
        String ext = extensionOf(name);
        String mode = forcedMode == null ? "" : forcedMode.trim().toLowerCase(Locale.ROOT);

        if ("json".equals(mode)) return openInJsonEditor(desktop, file);
        if ("notes".equals(mode)) return openInNotes(desktop, file);
        if ("logs".equals(mode)) return openInLogsArchive(desktop, file);
        if ("api".equals(mode)) return openInApi(desktop, file);
        if ("xmind".equals(mode)) return openInXmind(desktop, file);

        // Automatic smart routing by extension & lightweight content inspection
        if ("xmind".equals(ext)) {
            return openInXmind(desktop, file);
        }
        if ("json".equals(ext) || "jsonc".equals(ext)) {
            String kind = sniffJsonKind(file);
            if ("postman".equals(kind)) return openPostmanCollection(desktop, file);
            if ("archive".equals(kind)) return openInLogsArchive(desktop, file);
            return openInJsonEditor(desktop, file);
        }
        if ("http".equals(ext) || "rest".equals(ext) || "curl".equals(ext)) {
            return openInApi(desktop, file);
        }
        if ("har".equals(ext)) {
            return openHarFile(desktop, file);
        }
        if ("log".equals(ext) || "ndjson".equals(ext)) {
            if ("archive".equals(sniffJsonKind(file)) || looksLikeLogcatText(file)) return openInLogsArchive(desktop, file);
            return openInNotes(desktop, file);
        }
        if ("docx".equals(ext) || "html".equals(ext) || "htm".equals(ext)) {
            return openInNotes(desktop, file);
        }
        if (isNotesExtension(ext)) {
            return openInNotes(desktop, file);
        }
        // Fallback: if readable small UTF-8 text, open in Notes; otherwise report cleanly
        if (looksLikeUtf8Text(file)) {
            return openInNotes(desktop, file);
        }
        desktop.globalMessage("暂不支持直接打开该二进制文件格式：" + name);
        return "unsupported";
    }

    private static String openInJsonEditor(Desktop desktop, Path file) {
        desktop.workspace.showNetwork("jsoneditor");
        desktop.workspace.network.jsonEditor.openFile(file);
        desktop.globalMessage("已在 JSON 编辑器打开：" + file.getFileName());
        return "json";
    }

    private static String openInXmind(Desktop desktop, Path file) {
        desktop.workspace.showNetwork("xmind");
        XmindWorkspace xw = desktop.workspace.network.ensureXmindPage();
        xw.openExternalFile(file);
        desktop.globalMessage("已在 Xmind 工具箱打开：" + file.getFileName());
        return "xmind";
    }

    private static String openInNotes(Desktop desktop, Path file) {
        try {
            desktop.workspace.showNetwork("notes");
            RichNotesWorkspace nw = desktop.workspace.network.ensureNotesPage();
            nw.openExternalDocument(file);
            desktop.globalMessage("已在随手笔记打开：" + file.getFileName());
            return "notes";
        } catch (Exception ex) {
            desktop.globalMessage("随手笔记打开文件失败：" + ex.getMessage());
            return "error";
        }
    }

    private static String openInLogsArchive(Desktop desktop, Path file) {
        desktop.workspace.showLogs();
        desktop.openArchiveFile(file.toFile());
        return "logs";
    }

    private static String openInApi(Desktop desktop, Path file) {
        try {
            String text = readUtf8(file);
            String trimmed = text.trim();
            if (trimmed.startsWith("{")) {
                String kind = sniffJsonKind(file);
                if ("postman".equals(kind)) return openPostmanCollection(desktop, file);
            }
            Map<String, Object> draft = trimmed.toLowerCase(Locale.ROOT).startsWith("curl ")
                ? parseCurlCommand(trimmed, file.getFileName().toString())
                : parseHttpFile(text, file.getFileName().toString());
            desktop.workspace.showNetwork("api");
            desktop.workspace.network.api.openDraft(draft);
            desktop.globalMessage("已在接口请求载入草稿：" + file.getFileName() + "（未自动发送）");
            return "api";
        } catch (Exception ex) {
            desktop.globalMessage("解析接口文件失败：" + ex.getMessage());
            return "error";
        }
    }

    private static String openPostmanCollection(Desktop desktop, Path file) {
        try {
            String text = readUtf8(file);
            Object parsed = Json.read(text);
            if (!(parsed instanceof Map)) return openInJsonEditor(desktop, file);
            List<Map<String, Object>> imported = new ArrayList<>();
            NetworkWorkspace.importPostman((Map<?, ?>) parsed, imported);
            if (imported.isEmpty()) return openInJsonEditor(desktop, file);
            desktop.workspace.showNetwork("api");
            NetworkWorkspace net = desktop.workspace.network;
            net.collections.addAll(imported);
            net.refreshLists();
            net.save();
            Object firstReq = imported.get(0).get("request");
            if (firstReq instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> reqMap = (Map<String, Object>) firstReq;
                net.api.openDraft(reqMap);
            }
            desktop.globalMessage("已导入 Postman 集合（" + imported.size() + " 个接口）并载入首个请求（未自动发送）");
            return "api-postman";
        } catch (Exception ex) {
            desktop.globalMessage("导入 Postman 集合失败：" + ex.getMessage());
            return "error";
        }
    }

    @SuppressWarnings("unchecked")
    private static String openHarFile(Desktop desktop, Path file) {
        try {
            String text = readUtf8(file);
            Object parsed = Json.read(text);
            if (!(parsed instanceof Map)) return openInJsonEditor(desktop, file);
            Object logObj = ((Map<?, ?>) parsed).get("log");
            if (!(logObj instanceof Map)) return openInJsonEditor(desktop, file);
            Object entriesObj = ((Map<?, ?>) logObj).get("entries");
            if (!(entriesObj instanceof List) || ((List<?>) entriesObj).isEmpty()) return openInJsonEditor(desktop, file);
            desktop.workspace.showNetwork("api");
            Map<?, ?> first = (Map<?, ?>) ((List<?>) entriesObj).get(0);
            Map<?, ?> req = first.get("request") instanceof Map ? (Map<?, ?>) first.get("request") : Collections.emptyMap();
            String method = Objects.toString(req.get("method"), "GET").toUpperCase(Locale.ROOT);
            String url = Objects.toString(req.get("url"), "");
            List<Object> headers = new ArrayList<>();
            if (req.get("headers") instanceof List) {
                for (Object h : (List<?>) req.get("headers")) {
                    if (h instanceof Map) {
                        String k = Objects.toString(((Map<?, ?>) h).get("name"), "");
                        String v = Objects.toString(((Map<?, ?>) h).get("value"), "");
                        if (!k.isEmpty() && !k.startsWith(":")) headers.add(Arrays.asList(k, v));
                    }
                }
            }
            String body = "";
            if (req.get("postData") instanceof Map) {
                body = Objects.toString(((Map<?, ?>) req.get("postData")).get("text"), "");
            }
            Map<String, Object> draft = buildDraftMap(file.getFileName().toString(), method, url, headers, body);
            desktop.workspace.network.api.openDraft(draft);
            desktop.globalMessage("已从 HAR 载入首个请求到接口请求：" + file.getFileName() + "（共 " + ((List<?>) entriesObj).size() + " 条）");
            return "api-har";
        } catch (Exception ex) {
            return openInJsonEditor(desktop, file);
        }
    }

    static String sniffJsonKind(Path file) {
        try {
            String content = readUtf8(file);
            String trimmed = content.trim();
            if (!trimmed.startsWith("{")) return "json";
            Object parsed = Json.read(trimmed);
            if (!(parsed instanceof Map)) return "json";
            Map<?, ?> m = (Map<?, ?>) parsed;
            if (m.get("info") instanceof Map && m.get("item") instanceof List) {
                Map<?, ?> info = (Map<?, ?>) m.get("info");
                String schema = Objects.toString(info.get("schema"), "").toLowerCase(Locale.ROOT);
                if (schema.contains("postman") || info.containsKey("_postman_id")) return "postman";
            }
            if (m.get("logcatMessages") instanceof List || (m.get("records") instanceof List && m.containsKey("filter"))) {
                return "archive";
            }
            return "json";
        } catch (Exception ignored) {
            return "json";
        }
    }

    static Map<String, Object> parseHttpFile(String raw, String defaultName) {
        String method = "GET";
        String url = "";
        List<Object> headers = new ArrayList<>();
        StringBuilder body = new StringBuilder();
        String[] lines = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int state = 0; // 0=request line, 1=headers, 2=body
        for (String line : lines) {
            String t = line.trim();
            if (state == 0) {
                if (t.isEmpty() || t.startsWith("#") || t.startsWith("//") || t.startsWith("###")) continue;
                String[] parts = t.split("\\s+");
                if (parts.length >= 2 && parts[0].matches("(?i)GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS")) {
                    method = parts[0].toUpperCase(Locale.ROOT);
                    url = parts[1];
                } else {
                    url = parts[0];
                }
                state = 1;
            } else if (state == 1) {
                if (t.isEmpty()) { state = 2; continue; }
                if (t.startsWith("###")) break;
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.add(Arrays.asList(line.substring(0, colon).trim(), line.substring(colon + 1).trim()));
                }
            } else {
                if (t.startsWith("###")) break;
                if (body.length() > 0) body.append('\n');
                body.append(line);
            }
        }
        return buildDraftMap(defaultName, method, url, headers, body.toString().trim());
    }

    static Map<String, Object> parseCurlCommand(String raw, String defaultName) {
        String joined = raw.replace("\\\r\n", " ").replace("\\\n", " ").trim();
        List<String> tokens = splitShellTokens(joined);
        String method = "";
        String url = "";
        List<Object> headers = new ArrayList<>();
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < tokens.size(); i++) {
            String tok = tokens.get(i);
            if (i == 0 && "curl".equalsIgnoreCase(tok)) continue;
            if (("-X".equals(tok) || "--request".equals(tok)) && i + 1 < tokens.size()) {
                method = tokens.get(++i).toUpperCase(Locale.ROOT);
            } else if (("-H".equals(tok) || "--header".equals(tok)) && i + 1 < tokens.size()) {
                String h = tokens.get(++i);
                int colon = h.indexOf(':');
                if (colon > 0) headers.add(Arrays.asList(h.substring(0, colon).trim(), h.substring(colon + 1).trim()));
            } else if (("-d".equals(tok) || "--data".equals(tok) || "--data-raw".equals(tok) || "--data-binary".equals(tok) || "--data-urlencode".equals(tok)) && i + 1 < tokens.size()) {
                if (body.length() > 0) body.append('&');
                body.append(tokens.get(++i));
            } else if ("--url".equals(tok) && i + 1 < tokens.size()) {
                url = tokens.get(++i);
            } else if (!tok.startsWith("-") && (tok.startsWith("http://") || tok.startsWith("https://")) && url.isEmpty()) {
                url = tok;
            }
        }
        if (method.isEmpty()) method = body.length() > 0 ? "POST" : "GET";
        return buildDraftMap(defaultName, method, url, headers, body.toString());
    }

    private static List<String> splitShellTokens(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) { quote = 0; }
                else if (c == '\\' && quote == '"' && i + 1 < s.length()) { cur.append(s.charAt(++i)); }
                else cur.append(c);
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (Character.isWhitespace(c)) {
                if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
            } else if (c == '\\' && i + 1 < s.length()) {
                cur.append(s.charAt(++i));
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static Map<String, Object> buildDraftMap(String name, String method, String url, List<Object> headers, String body) {
        String baseUrl = url;
        List<Object> queryPairs = new ArrayList<>();
        int qIdx = url.indexOf('?');
        if (qIdx >= 0) {
            baseUrl = url.substring(0, qIdx);
            String rawQuery = url.substring(qIdx + 1);
            int hashIdx = rawQuery.indexOf('#');
            if (hashIdx >= 0) rawQuery = rawQuery.substring(0, hashIdx);
            for (String part : rawQuery.split("&")) {
                if (part.isEmpty()) continue;
                int eq = part.indexOf('=');
                String k = eq >= 0 ? urlDecode(part.substring(0, eq)) : urlDecode(part);
                String v = eq >= 0 ? urlDecode(part.substring(eq + 1)) : "";
                queryPairs.add(Arrays.asList(k, v));
            }
        }
        Map<String, Object> raw = WorkspaceState.map(
            "name", name == null || name.trim().isEmpty() ? shortUrlName(method, baseUrl) : name.trim(),
            "method", method == null || method.isEmpty() ? "GET" : method,
            "url", baseUrl,
            "queryPairs", queryPairs,
            "headers", headers,
            "body", body == null ? "" : body
        );
        return raw;
    }

    private static String shortUrlName(String method, String url) {
        try {
            URI u = new URI(url);
            String p = u.getPath();
            if (p != null && !p.isEmpty() && !"/".equals(p)) return method + " " + p;
            if (u.getHost() != null) return method + " " + u.getHost();
        } catch (Exception ignored) {
        }
        return method + " 外部请求";
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> map = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) return map;
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String k = eq >= 0 ? urlDecode(pair.substring(0, eq)) : urlDecode(pair);
            String v = eq >= 0 ? urlDecode(pair.substring(eq + 1)) : "";
            map.put(k.toLowerCase(Locale.ROOT), v);
        }
        return map;
    }

    private static String urlDecode(String s) {
        try { return URLDecoder.decode(s, "UTF-8"); }
        catch (Exception e) { return s; }
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 && dot + 1 < name.length() ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    private static boolean isNotesExtension(String ext) {
        switch (ext) {
            case "md": case "markdown": case "txt":
            case "py": case "java": case "kt": case "js": case "ts":
            case "sh": case "ps1": case "bat":
            case "xml": case "yaml": case "yml": case "ini": case "properties":
            case "sql": case "csv":
                return true;
            default:
                return false;
        }
    }

    private static String readUtf8(Path file) throws IOException {
        String value = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        return value.startsWith("\ufeff") ? value.substring(1) : value;
    }

    private static boolean looksLikeLogcatText(Path file) {
        try (BufferedReader br = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            int checked = 0;
            String line;
            while ((line = br.readLine()) != null && checked < 25) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                checked++;
                if (t.startsWith("--------- beginning of ")) return true;
                if (t.matches("^\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3}\\s+\\d+\\s+\\d+\\s+[VDIWEAF]\\s+.*")) return true;
                if (t.matches("^\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3}:\\s+[VDIWEAF]/.*")) return true;
            }
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean looksLikeUtf8Text(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[4096];
            int n = in.read(buf);
            if (n <= 0) return true;
            for (int i = 0; i < n; i++) {
                if (buf[i] == 0) return false;
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
