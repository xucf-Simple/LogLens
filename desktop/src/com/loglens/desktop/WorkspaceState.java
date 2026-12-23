package com.loglens.desktop;

import com.loglens.core.*;
import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;

/** Saves configuration to workspace.json and activity history separately to activity.json. */
final class WorkspaceState {
    private static final Object IO_LOCK = new Object();
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "loglens-state-writer");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicReference<PendingWrite> PENDING_WORKSPACE = new AtomicReference<>();
    private static final AtomicReference<PendingWrite> PENDING_ACTIVITY = new AtomicReference<>();

    private static final class PendingWrite {
        final Path path;
        final Map<String, Object> data;
        final Desktop owner;
        final String label;

        PendingWrite(Path path, Map<String, Object> data, Desktop owner, String label) {
            this.path = path;
            this.data = data;
            this.owner = owner;
            this.label = label;
        }
    }

    static Path path() { return StoragePaths.workspace(); }
    static Path activityPath() { return StoragePaths.activity(); }

    static Map<String, Object> map(Object... fields) {
        Map<String, Object> value = new LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) value.put(fields[i].toString(), fields[i + 1]);
        return value;
    }

    static Object panel(Component component) {
        if (component instanceof Desktop.Session) {
            Desktop.Session s = (Desktop.Session) component;
            Desktop.DeviceInfo d = (Desktop.DeviceInfo) s.device.getSelectedItem();
            return map(
                "type", "session",
                "platformPreference", s.platformPreference,
                "query", s.queryText.getText(),
                "case", false,
                "format", s.editor.format.data(),
                "wrap", s.editor.wrap,
                "displayLimit", s.displayLimit,
                "details", s.chrome.showDetails,
                "detailHeight", s.chrome.detailHeight,
                "targetApp", s.applications.selected == null ? null : s.applications.selected.data(),
                "targetDevice", s.applications.selectedDevice,
                "device", d == null ? null : map("serial", d.serial, "label", d.label),
                "file", s.filePath,
                "mine", new ArrayList<>(s.mine),
                "proguard", s.mapping == null ? "" : s.mapping.path.toString()
            );
        }
        JSplitPane split = (JSplitPane) component;
        int extent = split.getOrientation() == JSplitPane.HORIZONTAL_SPLIT ? split.getWidth() : split.getHeight();
        double ratio = extent <= 0 ? .5 : (double) split.getDividerLocation() / extent;
        return map(
            "type", "split",
            "orientation", split.getOrientation(),
            "ratio", Math.max(.1, Math.min(.9, ratio)),
            "first", panel(split.getLeftComponent()),
            "second", panel(split.getRightComponent())
        );
    }

    static Map<String, Object> snapshotWorkspace(Desktop desktop) {
        List<Object> tabs = new ArrayList<>();
        for (int i = 0; i < desktop.tabs.getTabCount(); i++) {
            tabs.add(map("name", desktop.tabs.getTitleAt(i), "panel", panel(desktop.tabs.getComponentAt(i))));
        }
        List<Map<String, String>> recent = new ArrayList<>();
        for (Map<String, String> item : desktop.recentSessions) recent.add(new LinkedHashMap<>(item));
        return map(
            "version", 1,
            "logDisplayVersion", 2,
            "themeVersion", 1,
            "appTheme", desktop.themeId,
            "tabs", tabs,
            "selected", desktop.tabs.getSelectedIndex(),
            "history", new ArrayList<>(desktop.history),
            "recentSessions", recent,
            "favorites", new ArrayList<>(desktop.favorites),
            "ignoredTags", new ArrayList<>(desktop.ignoredTags),
            "ignoredApps", new ArrayList<>(desktop.ignoredApps),
            "foldRules", new ArrayList<>(desktop.foldRules),
            "colors", desktop.paletteData(),
            "sidebar", desktop.workspace.sidebarState(),
            "formatViews", desktop.formatViews.data()
        );
    }

    static Map<String, Object> snapshotActivity(Desktop desktop) {
        return map("version", 1, "records", desktop.workspace.toolActivity.snapshot());
    }

    /** Synchronous write of workspace config and activity store (used on shutdown and tests). */
    static void save(Desktop desktop) throws Exception {
        Map<String, Object> workspaceData = snapshotWorkspace(desktop);
        List<Map<String, Object>> activityRecords = desktop.workspace.toolActivity.snapshot();
        Map<String, Object> activityData = map("version", 1, "records", activityRecords);
        Path workspaceTarget = path();
        Path activityTarget = activityPath();
        PENDING_WORKSPACE.set(null);
        PENDING_ACTIVITY.set(null);
        synchronized (IO_LOCK) {
            writeAtomicJson(workspaceTarget, workspaceData);
            if (!activityRecords.isEmpty() || Files.exists(activityTarget)) {
                writeAtomicJson(activityTarget, activityData);
            }
        }
    }

    /** Captures a lean workspace snapshot on the EDT and writes asynchronously on a single writer thread. */
    static void saveAsync(Desktop desktop) {
        if (desktop.qa) return;
        PendingWrite next = new PendingWrite(path(), snapshotWorkspace(desktop), desktop, "保存工作区失败");
        if (PENDING_WORKSPACE.getAndSet(next) == null) {
            WRITER.submit(() -> drain(PENDING_WORKSPACE));
        }
    }

    /** Captures tool activity snapshot on the EDT and writes activity.json asynchronously without touching workspace.json. */
    static void saveActivityAsync(Desktop desktop) {
        if (desktop.qa) return;
        PendingWrite next = new PendingWrite(activityPath(), snapshotActivity(desktop), desktop, "保存活动记录失败");
        if (PENDING_ACTIVITY.getAndSet(next) == null) {
            WRITER.submit(() -> drain(PENDING_ACTIVITY));
        }
    }

    private static void drain(AtomicReference<PendingWrite> slot) {
        while (true) {
            PendingWrite job = slot.getAndSet(null);
            if (job == null) return;
            try {
                synchronized (IO_LOCK) {
                    writeAtomicJson(job.path, job.data);
                }
            } catch (Exception error) {
                if (job.owner != null && !job.owner.qa) {
                    SwingUtilities.invokeLater(() -> job.owner.globalMessage(job.label + "：" + error.getMessage()));
                }
            }
        }
    }

    private static void writeAtomicJson(Path target, Map<String, Object> data) throws IOException {
        StoragePaths.atomic(target, Json.write(data).getBytes(StandardCharsets.UTF_8));
    }

    private static void loadActivity(Desktop desktop) {
        Path file = activityPath();
        if (!Files.isRegularFile(file)) return;
        try {
            if (Files.size(file) > 32L * 1024 * 1024) return;
            Object parsed = Json.read(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (parsed instanceof Map) {
                Object records = ((Map<?, ?>) parsed).get("records");
                if (records instanceof List) desktop.workspace.toolActivity.restore(records);
            } else if (parsed instanceof List) {
                desktop.workspace.toolActivity.restore(parsed);
            }
        } catch (Exception ignored) {
            // Keep any legacy activity already restored or start cleanly without breaking workspace startup.
        }
    }

    static boolean load(Desktop desktop) {
        try {
            Path target = path();
            if (!Files.isRegularFile(target) || Files.size(target) > 32L * 1024 * 1024) return false;
            Object parsed = Json.read(new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
            Map<?, ?> state = (Map<?, ?>) parsed;
            List<?> tabs = (List<?>) state.get("tabs");
            if (tabs.isEmpty() || tabs.size() > 40) return false;
            if (state.get("formatViews") instanceof Map) desktop.formatViews.restore((Map<?, ?>) state.get("formatViews"));
            desktop.history.clear();
            desktop.favorites.clear();
            for (Object q : (List<?>) state.get("history")) desktop.history.add(q.toString());
            for (Object q : (List<?>) state.get("favorites")) desktop.favorites.add(q.toString());
            copy(state, "ignoredTags", desktop.ignoredTags);
            copy(state, "ignoredApps", desktop.ignoredApps);
            copy(state, "foldRules", desktop.foldRules);
            boolean restoredPalette = false;
            if (state.get("themeVersion") instanceof Number && ((Number) state.get("themeVersion")).intValue() == 1 && state.get("colors") instanceof Map) {
                desktop.restorePalette((Map<?, ?>) state.get("colors"));
                restoredPalette = true;
            }
            AppTheme.Spec savedTheme = state.get("appTheme") instanceof String ? AppTheme.byId(state.get("appTheme").toString()) : null;
            if (savedTheme != null) {
                desktop.themeId = savedTheme.id;
            }
            for (Object item : tabs) {
                Map<?, ?> tab = (Map<?, ?>) item;
                Component panel = restore(desktop, (Map<?, ?>) tab.get("panel"), 0);
                desktop.tabs.addTab(ChineseUi.tab(tab.get("name").toString()), panel);
                desktop.installTabHeader(desktop.tabs.getTabCount() - 1);
            }
            if (savedTheme != null && !savedTheme.id.equals(AppTheme.current().id)) {
                AppTheme.apply(desktop, savedTheme, !restoredPalette, false);
            }
            if (!(state.get("logDisplayVersion") instanceof Number) || ((Number) state.get("logDisplayVersion")).intValue() < 2) {
                desktop.formatViews.standard.time = true;
                desktop.formatViews.standard.tag = true;
                desktop.formatViews.standard.app = true;
                for (Desktop.Session session : desktop.sessions) {
                    session.editor.format.time = true;
                    session.editor.format.tag = true;
                    session.editor.format.app = true;
                    session.editor.format.duplicates = false;
                    session.editor.format.repeatTag = true;
                    session.editor.format.repeatApp = true;
                }
            }
            if (state.get("recentSessions") instanceof List) {
                desktop.recentSessions.clear();
                for (Object entry : (List<?>) state.get("recentSessions")) {
                    if (!(entry instanceof Map)) continue;
                    Map<?, ?> value = (Map<?, ?>) entry;
                    Map<String, String> saved = new LinkedHashMap<>();
                    for (String key : Arrays.asList("title", "query", "file")) saved.put(key, Objects.toString(value.get(key), ""));
                    if (value.get("sessionId") instanceof String) saved.put("sessionId", value.get("sessionId").toString());
                    desktop.recentSessions.add(saved);
                    if (desktop.recentSessions.size() >= Desktop.MAX_RECENT_SESSIONS) break;
                }
            }
            if (!(state.get("themeVersion") instanceof Number)) {
                migrateLight(desktop.formatViews.standard);
                for (Desktop.Session s : desktop.sessions) migrateLight(s.editor.format);
            }
            if (state.get("sidebar") instanceof Map) desktop.workspace.restoreSidebar((Map<?, ?>) state.get("sidebar"));
            else desktop.workspace.library.restore(null);
            loadActivity(desktop);
            desktop.tabCount = desktop.tabs.getTabCount();
            desktop.tabs.setSelectedIndex(Math.max(0, Math.min(desktop.tabs.getTabCount() - 1, ((Number) state.get("selected")).intValue())));
            desktop.activate(desktop.first(desktop.tabs.getSelectedComponent()));
            if (!desktop.qa) {
                try { save(desktop); }
                catch (Exception saveError) { desktop.globalMessage("筛选已忽略大小写，配置保存失败：" + saveError.getMessage()); }
            }
            return true;
        } catch (Exception e) {
            for (Desktop.Session s : desktop.sessions) s.halt(false);
            desktop.sessions.clear();
            desktop.tabs.removeAll();
            desktop.globalMessage("恢复工作区失败：" + e.getMessage());
            return false;
        }
    }

    static void migrateLight(LogFormat f) {
        if (f.mode.equals("Standard") && f.date && f.pid && f.tagWidth == 23 && f.appWidth == 35) {
            f.date = false; f.pid = false; f.tagWidth = 25; f.appWidth = 26;
        }
    }

    static void copy(Map<?, ?> state, String key, Collection<String> dest) {
        Object value = state.get(key);
        if (value instanceof List) for (Object item : (List<?>) value) dest.add(item.toString());
    }

    static Component restore(Desktop desktop, Map<?, ?> data, int depth) {
        if (depth > 12) throw new IllegalArgumentException("分屏嵌套层数过多");
        if ("split".equals(data.get("type"))) {
            JSplitPane split = new JSplitPane(((Number) data.get("orientation")).intValue());
            split.setDividerSize(4); split.setBorder(null); split.setResizeWeight(.5);
            split.setLeftComponent(restore(desktop, (Map<?, ?>) data.get("first"), depth + 1));
            split.setRightComponent(restore(desktop, (Map<?, ?>) data.get("second"), depth + 1));
            double ratio = ((Number) data.get("ratio")).doubleValue();
            SwingUtilities.invokeLater(() -> split.setDividerLocation(ratio));
            return split;
        }
        Desktop.Session s = desktop.new Session();
        desktop.sessions.add(s);
        s.platformPreference = "iPhone/iPad".equals(data.get("platformPreference")) ? "iPhone/iPad" : "Android".equals(data.get("platformPreference")) ? "Android" : "";
        s.updating = true;
        s.editor.format.restore((Map<?, ?>) data.get("format"));
        s.editor.setWrap(Boolean.TRUE.equals(data.get("wrap")));
        Object range = data.get("displayLimit");
        int limit = range instanceof Number ? ((Number) range).intValue() : 0;
        s.displayLimit = LogWindow.supported(limit) ? limit : 0;
        s.range.setText(s.displayLimit == 0 ? "显示：全部" : "显示：最近 " + s.displayLimit + " 行");
        copy(data, "mine", s.mine);
        s.queryText.setText(String.valueOf(data.get("query")));
        s.queryText.discardUndo();
        s.filter();
        Object selected = data.get("device");
        if (selected instanceof Map) {
            Map<?, ?> d = (Map<?, ?>) selected;
            Desktop.DeviceInfo device = new Desktop.DeviceInfo(d.get("serial").toString(), d.get("label").toString(), false, "offline");
            s.device.addItem(device);
            s.device.setSelectedItem(device);
            s.serial = device.serial;
            s.wanted = true;
        }
        s.filePath = Objects.toString(data.get("file"), "");
        String mapping = Objects.toString(data.get("proguard"), "");
        if (!mapping.isEmpty()) {
            try { s.mapping = ProguardSupport.open(Paths.get(mapping)); s.editor.rewrite = s.mapping::rewrite; }
            catch (Exception e) { s.message("无法恢复混淆映射：" + e.getMessage()); }
        }
        if (data.get("targetApp") instanceof Map) {
            try { s.applications.selected = AppInfo.from((Map<?, ?>) data.get("targetApp")); s.applications.selectedDevice = Objects.toString(data.get("targetDevice"), ""); }
            catch (IllegalArgumentException ignored) {}
        }
        s.chrome.showDetails = Boolean.TRUE.equals(data.get("details"));
        Object savedHeight = data.get("detailHeight");
        if (savedHeight instanceof Number) {
            int h = ((Number) savedHeight).intValue();
            if (h >= 140 && h <= 2000) s.chrome.detailHeight = h;
        }
        s.updating = false;
        if (!s.filePath.isEmpty()) { s.file = true; s.loadFile(Paths.get(s.filePath), false); }
        return s;
    }
}
