package com.loglens.desktop;

import com.loglens.core.Json;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Official Postman REST API cloud sync client (using user-supplied PMAK API Key).
 * Stores API Key encrypted via Windows DPAPI (LogLensSecrets.exe) and syncs
 * Collections and Environments cleanly into LogLens NetworkWorkspace without executing scripts.
 */
final class PostmanCloudSync {
    static final String DEFAULT_BASE_URL = "https://api.getpostman.com";
    private static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;

    static final class CollectionMeta {
        final String uid, name, updatedAt;
        CollectionMeta(String uid, String name, String updatedAt) {
            this.uid = uid; this.name = name; this.updatedAt = updatedAt;
        }
        @Override public String toString() { return name; }
    }

    static final class EnvironmentMeta {
        final String uid, name, updatedAt;
        EnvironmentMeta(String uid, String name, String updatedAt) {
            this.uid = uid; this.name = name; this.updatedAt = updatedAt;
        }
        @Override public String toString() { return name; }
    }

    static final class AccountCatalog {
        final String userLabel;
        final List<CollectionMeta> collections = new ArrayList<>();
        final List<EnvironmentMeta> environments = new ArrayList<>();
        AccountCatalog(String userLabel) { this.userLabel = userLabel; }
    }

    static final class SyncReport {
        int collectionsSynced;
        int requestsImported;
        int environmentsSynced;
    }

    static final class SavedState {
        String protectedKey = "";
        boolean remember = true;
        String lastUser = "";
        long lastSyncedAt = 0L;
        int lastCollections = 0;
        int lastRequests = 0;
    }

    final Path file;
    final TranslationSettings.Codec codec;
    final String baseUrl;
    private volatile String sessionKey = "";

    PostmanCloudSync(Path file, TranslationSettings.Codec codec, String baseUrl) {
        this.file = file;
        this.codec = codec;
        this.baseUrl = baseUrl == null || baseUrl.trim().isEmpty() ? DEFAULT_BASE_URL : baseUrl.replaceAll("/+$", "");
    }

    static PostmanCloudSync local() {
        TranslationSettings ts = TranslationSettings.local();
        Path settingsFile = StoragePaths.workspace().toAbsolutePath().getParent().resolve("postman-sync.json");
        return new PostmanCloudSync(settingsFile, ts.codec, DEFAULT_BASE_URL);
    }

    SavedState load() {
        SavedState state = new SavedState();
        if (!Files.isRegularFile(file)) return state;
        try {
            if (Files.size(file) > 65536) return state;
            Object raw = Json.read(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (!(raw instanceof Map)) return state;
            Map<?, ?> m = (Map<?, ?>) raw;
            state.protectedKey = Objects.toString(m.get("protectedKey"), "");
            state.remember = !Boolean.FALSE.equals(m.get("remember"));
            state.lastUser = Objects.toString(m.get("lastUser"), "");
            if (m.get("lastSyncedAt") instanceof Number) state.lastSyncedAt = ((Number) m.get("lastSyncedAt")).longValue();
            if (m.get("lastCollections") instanceof Number) state.lastCollections = ((Number) m.get("lastCollections")).intValue();
            if (m.get("lastRequests") instanceof Number) state.lastRequests = ((Number) m.get("lastRequests")).intValue();
        } catch (Exception ignored) {
        }
        return state;
    }

    String loadApiKey() {
        if (!sessionKey.isEmpty()) return sessionKey;
        SavedState state = load();
        if (state.protectedKey.isEmpty()) return "";
        try {
            String key = codec.unprotect(state.protectedKey);
            if (key != null) sessionKey = key.trim();
            return sessionKey;
        } catch (Exception ignored) {
            return "";
        }
    }

    boolean hasSavedKey() {
        if (!sessionKey.isEmpty()) return true;
        return !load().protectedKey.isEmpty();
    }

    void saveState(String apiKey, boolean remember, String userLabel, long syncedAt, int collections, int requests) throws IOException {
        String clean = apiKey == null ? "" : apiKey.trim();
        this.sessionKey = clean;
        String encoded = remember && !clean.isEmpty() ? codec.protect(clean) : "";
        Map<String, Object> payload = WorkspaceState.map(
            "version", 1,
            "protectedKey", encoded,
            "remember", remember,
            "lastUser", userLabel == null ? "" : userLabel,
            "lastSyncedAt", syncedAt,
            "lastCollections", collections,
            "lastRequests", requests
        );
        StoragePaths.atomic(file, Json.write(payload).getBytes(StandardCharsets.UTF_8));
    }

    void clearSavedKey() {
        sessionKey = "";
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }

    AccountCatalog fetchCatalog(String apiKey) throws IOException {
        String clean = validateKey(apiKey);
        String userLabel = "Postman 账号";
        try {
            Map<?, ?> me = getJson("/me", clean);
            if (me.get("user") instanceof Map) {
                Map<?, ?> u = (Map<?, ?>) me.get("user");
                String name = Objects.toString(u.get("fullName"), "").trim();
                String username = Objects.toString(u.get("username"), "").trim();
                String email = Objects.toString(u.get("email"), "").trim();
                if (!name.isEmpty()) userLabel = name;
                else if (!username.isEmpty()) userLabel = username;
                else if (!email.isEmpty()) userLabel = email;
            }
        } catch (IOException ex) {
            if (ex.getMessage() != null && (ex.getMessage().contains("401") || ex.getMessage().contains("403"))) throw ex;
            // /me is optional for restricted keys; proceed directly to /collections
        }

        AccountCatalog catalog = new AccountCatalog(userLabel);
        Map<?, ?> colsResp = getJson("/collections", clean);
        if (colsResp.get("collections") instanceof List) {
            for (Object entry : (List<?>) colsResp.get("collections")) {
                if (!(entry instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) entry;
                String uid = Objects.toString(m.get("uid"), Objects.toString(m.get("id"), "")).trim();
                String name = Objects.toString(m.get("name"), "未命名集合").trim();
                String updated = Objects.toString(m.get("updatedAt"), "");
                if (!uid.isEmpty()) catalog.collections.add(new CollectionMeta(uid, name, updated));
            }
        }
        try {
            Map<?, ?> envsResp = getJson("/environments", clean);
            if (envsResp.get("environments") instanceof List) {
                for (Object entry : (List<?>) envsResp.get("environments")) {
                    if (!(entry instanceof Map)) continue;
                    Map<?, ?> m = (Map<?, ?>) entry;
                    String uid = Objects.toString(m.get("uid"), Objects.toString(m.get("id"), "")).trim();
                    String name = Objects.toString(m.get("name"), "未命名环境").trim();
                    String updated = Objects.toString(m.get("updatedAt"), "");
                    if (!uid.isEmpty()) catalog.environments.add(new EnvironmentMeta(uid, name, updated));
                }
            }
        } catch (IOException ignored) {
        }
        return catalog;
    }

    SyncReport syncInto(NetworkWorkspace net, String apiKey, List<CollectionMeta> selectedCollections, List<EnvironmentMeta> selectedEnvs) throws IOException {
        String clean = validateKey(apiKey);
        SyncReport report = new SyncReport();
        String firstProjectId = "";

        if (selectedCollections != null) {
            for (CollectionMeta meta : selectedCollections) {
                Map<?, ?> resp = getJson("/collections/" + URLEncoder.encode(meta.uid, "UTF-8"), clean);
                Object colObj = resp.get("collection");
                if (!(colObj instanceof Map)) continue;
                List<Map<String, Object>> imported = new ArrayList<>();
                NetworkWorkspace.importPostman((Map<?, ?>) colObj, imported);

                String projectId = "postman-" + meta.uid.replaceAll("[^A-Za-z0-9_-]", "_");
                if (firstProjectId.isEmpty()) firstProjectId = projectId;
                net.collectionProjects.put(projectId, "Postman · " + meta.name);

                for (Map<String, Object> item : imported) {
                    item.put("project", projectId);
                    String reqName = Objects.toString(item.get("name"), "导入请求");
                    int existingIdx = -1;
                    for (int i = 0; i < net.collections.size(); i++) {
                        Map<String, Object> cur = net.collections.get(i);
                        if (projectId.equals(Objects.toString(cur.get("project"), ""))
                            && reqName.equals(Objects.toString(cur.get("name"), ""))) {
                            existingIdx = i;
                            break;
                        }
                    }
                    if (existingIdx >= 0) net.collections.set(existingIdx, item);
                    else net.collections.add(item);
                    report.requestsImported++;
                }
                report.collectionsSynced++;
            }
        }

        if (selectedEnvs != null && !selectedEnvs.isEmpty()) {
            String targetProject = firstProjectId;
            if (targetProject.isEmpty()) {
                targetProject = "postman-environments";
                net.collectionProjects.putIfAbsent(targetProject, "Postman 环境");
            }
            for (EnvironmentMeta envMeta : selectedEnvs) {
                Map<?, ?> resp = getJson("/environments/" + URLEncoder.encode(envMeta.uid, "UTF-8"), clean);
                if (!(resp.get("environment") instanceof Map)) continue;
                Map<?, ?> env = (Map<?, ?>) resp.get("environment");
                Map<String, Object> vars = new LinkedHashMap<>();
                if (env.get("values") instanceof List) {
                    for (Object v : (List<?>) env.get("values")) {
                        if (!(v instanceof Map)) continue;
                        Map<?, ?> vm = (Map<?, ?>) v;
                        if (Boolean.FALSE.equals(vm.get("enabled"))) continue;
                        String k = Objects.toString(vm.get("key"), "").trim();
                        if (k.isEmpty()) continue;
                        String val = Objects.toString(vm.get("value"), "");
                        // Do not persist obvious secret tokens or Postman secret-typed variables in plaintext
                        boolean isSecretType = "secret".equalsIgnoreCase(Objects.toString(vm.get("type"), ""));
                        if ((isSecretType || NetworkState.secret(k)) && !val.isEmpty()) val = "";
                        vars.put(k, val);
                    }
                }
                net.environments.put(targetProject, envMeta.name, vars);
                report.environmentsSynced++;
            }
        }

        net.refreshLists();
        net.save();
        return report;
    }

    private static String validateKey(String apiKey) throws IOException {
        String clean = apiKey == null ? "" : apiKey.trim();
        if (clean.isEmpty()) throw new IOException("请输入 Postman API Key（以 PMAK- 开头）");
        if (clean.length() > 256 || clean.matches(".*[\\r\\n\\t].*")) throw new IOException("Postman API Key 格式无效");
        return clean;
    }

    private Map<?, ?> getJson(String path, String apiKey) throws IOException {
        URL url = URI.create(baseUrl + path).toURL();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("X-Api-Key", apiKey);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("User-Agent", "LogLens-Desktop");
        int code = conn.getResponseCode();
        InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        String body = readLimited(stream, MAX_RESPONSE_BYTES);
        if (code == 401 || code == 403) throw new IOException("Postman API Key 无效或无访问权限（HTTP " + code + "）");
        if (code == 429) throw new IOException("Postman API 请求频率超限（HTTP 429），请稍后重试");
        if (code < 200 || code >= 300) throw new IOException("Postman API 返回 HTTP " + code);
        Object parsed = Json.read(body);
        if (!(parsed instanceof Map)) throw new IOException("Postman API 返回格式无效");
        return (Map<?, ?>) parsed;
    }

    private static String readLimited(InputStream in, int limit) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            if (out.size() + n > limit) throw new IOException("Postman 响应体积超出上限");
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
