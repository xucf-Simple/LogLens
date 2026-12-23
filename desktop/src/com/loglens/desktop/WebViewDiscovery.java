package com.loglens.desktop;

import com.loglens.core.Json;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-ADB implementation of chrome://inspect/#devices discovery, CDP target actions,
 * and adb reverse port forwarding. Zero external dependencies.
 */
final class WebViewDiscovery {
    private static final Pattern SOCKET_PATTERN = Pattern.compile("@([A-Za-z0-9_.-]*devtools_remote[A-Za-z0-9_.-]*)");
    private static final Pattern PID_SUFFIX = Pattern.compile("_(\\d+)$");

    static final class Target {
        final String id;
        final String title;
        final String url;
        final String type;
        final String webSocketUrl;
        final String devtoolsFrontendUrl;
        final boolean attached;
        final boolean visible;
        final int width;
        final int height;
        final String serial;
        final String socketName;
        final int localPort;
        final String browserLabel;
        final String packageName;

        Target(String id, String title, String url, String type, String webSocketUrl, String devtoolsFrontendUrl,
               boolean attached, boolean visible, int width, int height,
               String serial, String socketName, int localPort, String browserLabel, String packageName) {
            this.id = id;
            this.title = title;
            this.url = url;
            this.type = type;
            this.webSocketUrl = webSocketUrl;
            this.devtoolsFrontendUrl = devtoolsFrontendUrl;
            this.attached = attached;
            this.visible = visible;
            this.width = width;
            this.height = height;
            this.serial = serial;
            this.socketName = socketName;
            this.localPort = localPort;
            this.browserLabel = browserLabel;
            this.packageName = packageName;
        }

        String displayTitle() {
            if (title != null && !title.trim().isEmpty()) return title.trim();
            if (url != null && !url.trim().isEmpty()) return url.trim();
            return "(无标题页面)";
        }

        /** Returns the ws host/path parameter accepted by Chrome DevTools frontend (?ws=...). */
        String wsParam() {
            String ws = webSocketUrl;
            if (ws == null || ws.isEmpty()) {
                return "127.0.0.1:" + localPort + "/devtools/page/" + id;
            }
            if (ws.startsWith("ws://")) ws = ws.substring(5);
            else if (ws.startsWith("wss://")) ws = ws.substring(6);
            // Always rewrite host:port to 127.0.0.1:localPort in case Android returned localhost/0.0.0.0
            int slash = ws.indexOf('/');
            String path = slash >= 0 ? ws.substring(slash) : "/devtools/page/" + id;
            return "127.0.0.1:" + localPort + path;
        }
    }

    static final class BrowserGroup {
        final String serial;
        final String socketName;
        final int localPort;
        final int pid;
        final String packageName;
        final String browserVersion;
        final List<Target> targets;

        BrowserGroup(String serial, String socketName, int localPort, int pid,
                     String packageName, String browserVersion, List<Target> targets) {
            this.serial = serial;
            this.socketName = socketName;
            this.localPort = localPort;
            this.pid = pid;
            this.packageName = packageName;
            this.browserVersion = browserVersion;
            this.targets = targets;
        }

        String displayHeader() {
            StringBuilder sb = new StringBuilder();
            if (packageName != null && !packageName.isEmpty()) {
                sb.append(packageName);
            } else if (socketName.startsWith("chrome_devtools_remote")) {
                sb.append("Chrome 浏览器");
            } else {
                sb.append(socketName);
            }
            if (browserVersion != null && !browserVersion.isEmpty()) {
                sb.append("  (").append(browserVersion).append(")");
            }
            if (pid > 0) {
                sb.append("  · PID ").append(pid);
            }
            return sb.toString();
        }
    }

    static final class DeviceSnapshot {
        final String serial;
        final String model;
        final List<BrowserGroup> groups;
        final String error;

        DeviceSnapshot(String serial, String model, List<BrowserGroup> groups, String error) {
            this.serial = serial;
            this.model = model;
            this.groups = groups;
            this.error = error;
        }
    }

    static final class ReverseRule {
        int devicePort;
        int localPort;
        boolean enabled;

        ReverseRule(int devicePort, int localPort, boolean enabled) {
            this.devicePort = devicePort;
            this.localPort = localPort;
            this.enabled = enabled;
        }
    }

    private final Adb adb;
    // Key: serial + "|" + socketName -> allocated local TCP port
    private final Map<String, Integer> activeForwards = new ConcurrentHashMap<>();

    WebViewDiscovery(Adb adb) {
        this.adb = adb;
    }

    /** Scan a single Android device for all debuggable Chrome / WebView sockets and targets. */
    DeviceSnapshot scanDevice(String serial, String model) {
        if (serial == null || serial.trim().isEmpty()) {
            return new DeviceSnapshot("", "", Collections.emptyList(), "未选择 Android 设备");
        }
        try {
            String unixOut = adb.exec(6000L, "-s", serial, "shell", "cat", "/proc/net/unix");
            List<String> sockets = parseDevToolsSockets(unixOut);
            if (sockets.isEmpty()) {
                return new DeviceSnapshot(serial, model, Collections.emptyList(), null);
            }
            Map<Integer, String> pidMap = readPidMap(serial);
            List<BrowserGroup> groups = new ArrayList<>();
            for (String socket : sockets) {
                int pid = extractPid(socket);
                int port = ensureForward(serial, socket);
                if (port <= 0) continue;

                Map<?, ?> versionInfo = fetchJsonMap("http://127.0.0.1:" + port + "/json/version");
                String browserVer = versionInfo != null ? Objects.toString(versionInfo.get("Browser"), "") : "";
                String pkg = versionInfo != null ? Objects.toString(versionInfo.get("Android-Package"), "") : "";
                if (pkg.isEmpty() && pid > 0) pkg = pidMap.getOrDefault(pid, "");
                if (pkg.isEmpty() && socket.startsWith("chrome_devtools_remote")) pkg = "com.android.chrome";

                List<Target> targets = fetchTargets(serial, socket, port, browserVer, pkg);
                // Even if targets is empty (e.g. Chrome open with no pages), include Chrome/WebView if version succeeded
                if (!targets.isEmpty() || !browserVer.isEmpty()) {
                    groups.add(new BrowserGroup(serial, socket, port, pid, pkg, browserVer, targets));
                }
            }
            return new DeviceSnapshot(serial, model, groups, null);
        } catch (Exception ex) {
            return new DeviceSnapshot(serial, model, Collections.emptyList(), ex.getMessage());
        }
    }

    static List<String> parseDevToolsSockets(String procNetUnix) {
        if (procNetUnix == null || procNetUnix.isEmpty()) return Collections.emptyList();
        LinkedHashSet<String> found = new LinkedHashSet<>();
        Matcher m = SOCKET_PATTERN.matcher(procNetUnix);
        while (m.find()) {
            String name = m.group(1).trim();
            if (!name.isEmpty()) found.add(name);
        }
        return new ArrayList<>(found);
    }

    static int extractPid(String socketName) {
        if (socketName == null) return -1;
        Matcher m = PID_SUFFIX.matcher(socketName);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
        }
        return -1;
    }

    private Map<Integer, String> readPidMap(String serial) {
        Map<Integer, String> map = new HashMap<>();
        try {
            String out;
            try {
                out = adb.exec(4000L, "-s", serial, "shell", "ps", "-A", "-o", "PID,NAME");
            } catch (IOException fallback) {
                out = adb.exec(4000L, "-s", serial, "shell", "ps");
            }
            for (String line : out.split("\r?\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                String[] parts = trimmed.split("\\s+");
                if (parts.length < 2) continue;
                // Handle either "PID NAME" or "USER PID ... NAME"
                Integer pid = tryParseInt(parts[0]);
                String name = parts[parts.length - 1];
                if (pid == null && parts.length >= 2) pid = tryParseInt(parts[1]);
                if (pid != null && pid > 0 && name != null && !name.isEmpty()) {
                    map.put(pid, name);
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    private static Integer tryParseInt(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return null; }
    }

    int ensureForward(String serial, String socketName) throws IOException {
        String key = serial + "|" + socketName;
        Integer existing = activeForwards.get(key);
        if (existing != null && existing > 0) {
            // Re-verify forward still answers or re-establish cleanly
            try {
                adb.exec(3000L, "-s", serial, "forward", "tcp:" + existing, "localabstract:" + socketName);
                return existing;
            } catch (IOException ignored) {
                activeForwards.remove(key);
            }
        }
        int freePort = allocateLocalPort();
        adb.exec(4000L, "-s", serial, "forward", "tcp:" + freePort, "localabstract:" + socketName);
        activeForwards.put(key, freePort);
        return freePort;
    }

    private static int allocateLocalPort() throws IOException {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            s.setReuseAddress(true);
            return s.getLocalPort();
        }
    }

    private List<Target> fetchTargets(String serial, String socket, int localPort, String browserVer, String pkg) {
        Object parsed = fetchJson("http://127.0.0.1:" + localPort + "/json/list");
        if (!(parsed instanceof List)) {
            parsed = fetchJson("http://127.0.0.1:" + localPort + "/json");
        }
        if (!(parsed instanceof List)) return Collections.emptyList();
        List<Target> out = new ArrayList<>();
        for (Object item : (List<?>) parsed) {
            if (!(item instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) item;
            String id = Objects.toString(m.get("id"), "");
            String title = Objects.toString(m.get("title"), "");
            String url = Objects.toString(m.get("url"), "");
            String type = Objects.toString(m.get("type"), "page");
            String ws = Objects.toString(m.get("webSocketDebuggerUrl"), "");
            String fe = Objects.toString(m.get("devtoolsFrontendUrl"), "");
            boolean attached = false, visible = true;
            int w = 0, h = 0;
            String descRaw = Objects.toString(m.get("description"), "").trim();
            if (descRaw.startsWith("{")) {
                try {
                    Object dp = Json.read(descRaw);
                    if (dp instanceof Map) {
                        Map<?, ?> dm = (Map<?, ?>) dp;
                        attached = Boolean.TRUE.equals(dm.get("attached"));
                        if (dm.containsKey("visible")) visible = Boolean.TRUE.equals(dm.get("visible"));
                        if (dm.get("width") instanceof Number) w = ((Number) dm.get("width")).intValue();
                        if (dm.get("height") instanceof Number) h = ((Number) dm.get("height")).intValue();
                    }
                } catch (Exception ignored) {
                }
            }
            out.add(new Target(id, title, url, type, ws, fe, attached, visible, w, h,
                serial, socket, localPort, browserVer, pkg));
        }
        return out;
    }

    /** Activate/focus a tab on the device. */
    void activateTarget(Target t) throws IOException {
        httpGet("http://127.0.0.1:" + t.localPort + "/json/activate/" + URLEncoder.encode(t.id, "UTF-8"), "GET");
    }

    /** Close a tab on the device. */
    void closeTarget(Target t) throws IOException {
        httpGet("http://127.0.0.1:" + t.localPort + "/json/close/" + URLEncoder.encode(t.id, "UTF-8"), "GET");
    }

    /** Open a new URL tab inside a browser group (e.g. Chrome on Android). */
    void openNewTab(BrowserGroup group, String url) throws IOException {
        String targetUrl = url == null ? "" : url.trim();
        if (!targetUrl.isEmpty() && !targetUrl.contains("://")) targetUrl = "https://" + targetUrl;
        String endpoint = "http://127.0.0.1:" + group.localPort + "/json/new"
            + (targetUrl.isEmpty() ? "" : "?" + URLEncoder.encode(targetUrl, "UTF-8"));
        try {
            httpGet(endpoint, "PUT");
        } catch (IOException fallback) {
            httpGet(endpoint, "GET");
        }
    }

    /** Apply adb reverse port forwarding rules (phone localhost:devicePort -> PC localhost:localPort). */
    void applyReverseRules(String serial, List<ReverseRule> rules) throws IOException {
        if (serial == null || serial.isEmpty()) return;
        try {
            adb.exec(4000L, "-s", serial, "reverse", "--remove-all");
        } catch (IOException ignored) {
        }
        for (ReverseRule r : rules) {
            if (r.enabled && r.devicePort > 0 && r.localPort > 0) {
                adb.exec(4000L, "-s", serial, "reverse", "tcp:" + r.devicePort, "tcp:" + r.localPort);
            }
        }
    }

    /** Cleanly remove all ADB forwards created by this discovery instance. */
    void dispose() {
        for (Map.Entry<String, Integer> e : activeForwards.entrySet()) {
            String key = e.getKey();
            int sep = key.indexOf('|');
            if (sep > 0) {
                String serial = key.substring(0, sep);
                try {
                    adb.exec(2000L, "-s", serial, "forward", "--remove", "tcp:" + e.getValue());
                } catch (Exception ignored) {
                }
            }
        }
        activeForwards.clear();
    }

    private static Map<?, ?> fetchJsonMap(String url) {
        Object v = fetchJson(url);
        return v instanceof Map ? (Map<?, ?>) v : null;
    }

    private static Object fetchJson(String url) {
        try {
            String body = httpGet(url, "GET");
            if (body == null || body.trim().isEmpty()) return null;
            return Json.read(body);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String httpGet(String urlStr, String method) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection(Proxy.NO_PROXY);
        conn.setRequestMethod(method);
        conn.setConnectTimeout(1800);
        conn.setReadTimeout(2500);
        conn.setUseCaches(false);
        int code = conn.getResponseCode();
        InputStream in = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
        if (in == null) {
            if (code >= 400) throw new IOException("HTTP " + code);
            return "";
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
            if (code >= 400) throw new IOException("HTTP " + code + ": " + text);
            return text;
        } finally {
            conn.disconnect();
        }
    }
}
