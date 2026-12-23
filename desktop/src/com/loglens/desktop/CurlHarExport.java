package com.loglens.desktop;

import com.loglens.core.Json;
import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Generates portable cURL commands and standard HAR 1.2 archives from flows and API drafts. */
final class CurlHarExport {
    private CurlHarExport() {}

    static String shellQuote(String value) {
        if (value == null) return "''";
        return "'" + value.replace("'", "'\\''") + "'";
    }

    static List<List<String>> normalizeHeaders(Object raw) {
        List<List<String>> out = new ArrayList<>();
        if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                if (item instanceof List && ((List<?>) item).size() >= 2) {
                    String k = Objects.toString(((List<?>) item).get(0), "").trim();
                    String v = Objects.toString(((List<?>) item).get(1), "").trim();
                    if (!k.isEmpty()) out.add(Arrays.asList(k, v));
                } else if (item instanceof Map) {
                    Map<?, ?> m = (Map<?, ?>) item;
                    String k = Objects.toString(m.get("name"), Objects.toString(m.get("key"), "")).trim();
                    String v = Objects.toString(m.get("value"), "").trim();
                    if (!k.isEmpty()) out.add(Arrays.asList(k, v));
                }
            }
        } else if (raw instanceof Map) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet()) {
                String k = Objects.toString(entry.getKey(), "").trim();
                String v = Objects.toString(entry.getValue(), "").trim();
                if (!k.isEmpty()) out.add(Arrays.asList(k, v));
            }
        }
        return out;
    }

    static String toCurl(String method, String url, Object headers, String body) {
        String verb = (method == null || method.trim().isEmpty()) ? "GET" : method.trim().toUpperCase(Locale.ROOT);
        String target = url == null ? "" : url.trim();
        StringBuilder sb = new StringBuilder("curl");
        if (!"GET".equals(verb) || (body != null && !body.isEmpty())) {
            sb.append(" -X ").append(verb);
        }
        sb.append(' ').append(shellQuote(target));
        for (List<String> pair : normalizeHeaders(headers)) {
            String k = pair.get(0);
            String lower = k.toLowerCase(Locale.ROOT);
            if (lower.startsWith(":") || "content-length".equals(lower) || "host".equals(lower)) continue;
            sb.append(" \\\n  -H ").append(shellQuote(k + ": " + pair.get(1)));
        }
        if (body != null && !body.isEmpty()) {
            sb.append(" \\\n  --data-raw ").append(shellQuote(body));
        }
        return sb.toString();
    }

    static String fromFlow(Map<String, Object> flow) {
        if (flow == null) return "";
        String method = Objects.toString(flow.get("method"), "GET");
        String url = Objects.toString(flow.get("originalURL"), Objects.toString(flow.get("url"), ""));
        String body = Objects.toString(flow.get("requestBody"), "");
        return toCurl(method, url, flow.get("requestHeaders"), body);
    }

    static String fromDraft(Map<String, Object> draft) {
        if (draft == null) return "";
        String method = Objects.toString(draft.get("method"), "GET");
        String url = Objects.toString(draft.get("url"), "");
        Object paramsObj = draft.get("params");
        if (paramsObj instanceof List && !((List<?>) paramsObj).isEmpty()) {
            StringBuilder q = new StringBuilder();
            for (Object item : (List<?>) paramsObj) {
                if (item instanceof List && ((List<?>) item).size() >= 2) {
                    if (q.length() > 0) q.append('&');
                    try {
                        q.append(java.net.URLEncoder.encode(Objects.toString(((List<?>) item).get(0), ""), "UTF-8"))
                            .append('=')
                            .append(java.net.URLEncoder.encode(Objects.toString(((List<?>) item).get(1), ""), "UTF-8"));
                    } catch (Exception ignored) {}
                }
            }
            if (q.length() > 0) {
                url += (url.contains("?") ? "&" : "?") + q;
            }
        }
        List<List<String>> headers = new ArrayList<>(normalizeHeaders(draft.get("headers")));
        String body = Objects.toString(draft.get("body"), "");
        if (Boolean.TRUE.equals(draft.get("editorJson")) && !body.isEmpty()) {
            try { body = JsonComments.clean(body).text; } catch (Exception ignored) {}
            boolean hasCt = false;
            for (List<String> h : headers) if ("content-type".equalsIgnoreCase(h.get(0))) { hasCt = true; break; }
            if (!hasCt) headers.add(Arrays.asList("Content-Type", "application/json"));
        }
        return toCurl(method, url, headers, body);
    }

    static String toHar(List<Map<String, Object>> flows) {
        List<Object> entries = new ArrayList<>();
        for (Map<String, Object> flow : flows) {
            double epochSeconds = NetworkWorkspace.num(flow.get("time"));
            long millis = epochSeconds > 1_000_000_000_000d ? (long) epochSeconds : (long) (epochSeconds * 1000.0);
            if (millis <= 0) millis = System.currentTimeMillis();
            String started = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(millis));
            double elapsed = Math.max(0, NetworkWorkspace.num(flow.get("elapsedMs")));
            String rawUrl = NetworkState.safeUrl(Objects.toString(flow.get("url"), ""));
            String method = Objects.toString(flow.get("method"), "GET");
            String httpVersion = Objects.toString(flow.get("protocol"), "HTTP/1.1");
            int statusCode = flow.get("status") instanceof Number ? ((Number) flow.get("status")).intValue() : 0;

            List<List<String>> reqHeaders = normalizeHeaders(NetworkState.safeHeaders(flow.get("requestHeaders")));
            List<List<String>> resHeaders = normalizeHeaders(NetworkState.safeHeaders(flow.get("responseHeaders")));
            String reqMime = headerValue(reqHeaders, "content-type", "text/plain");
            String resMime = headerValue(resHeaders, "content-type", "text/plain");
            String reqBody = Objects.toString(flow.get("requestBody"), "");
            String resBody = Objects.toString(flow.get("responseBody"), "");

            Map<String, Object> request = WorkspaceState.map(
                "method", method,
                "url", rawUrl,
                "httpVersion", httpVersion,
                "cookies", Collections.emptyList(),
                "headers", harPairs(reqHeaders),
                "queryString", parseQuery(rawUrl),
                "headersSize", -1,
                "bodySize", reqBody.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
            );
            if (!reqBody.isEmpty()) {
                request.put("postData", WorkspaceState.map("mimeType", reqMime, "text", reqBody));
            }
            Map<String, Object> content = WorkspaceState.map(
                "size", resBody.getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
                "mimeType", resMime,
                "text", resBody
            );
            Map<String, Object> response = WorkspaceState.map(
                "status", statusCode,
                "statusText", "",
                "httpVersion", Objects.toString(flow.get("upstreamProtocol"), httpVersion),
                "cookies", Collections.emptyList(),
                "headers", harPairs(resHeaders),
                "content", content,
                "redirectURL", headerValue(resHeaders, "location", ""),
                "headersSize", -1,
                "bodySize", flow.get("downloadBytes") instanceof Number ? flow.get("downloadBytes") : content.get("size")
            );
            entries.add(WorkspaceState.map(
                "startedDateTime", started,
                "time", elapsed,
                "request", request,
                "response", response,
                "cache", Collections.emptyMap(),
                "timings", WorkspaceState.map("send", 0, "wait", elapsed, "receive", 0)
            ));
        }
        Map<String, Object> har = WorkspaceState.map(
            "log", WorkspaceState.map(
                "version", "1.2",
                "creator", WorkspaceState.map("name", "LogLens", "version", "0.8.56"),
                "entries", entries
            )
        );
        return Json.write(har);
    }

    private static List<Object> harPairs(List<List<String>> pairs) {
        List<Object> out = new ArrayList<>(pairs.size());
        for (List<String> pair : pairs) {
            out.add(WorkspaceState.map("name", pair.get(0), "value", pair.get(1)));
        }
        return out;
    }

    private static String headerValue(List<List<String>> headers, String target, String fallback) {
        for (List<String> pair : headers) {
            if (pair.get(0).equalsIgnoreCase(target)) return pair.get(1);
        }
        return fallback;
    }

    private static List<Object> parseQuery(String url) {
        List<Object> out = new ArrayList<>();
        try {
            String query = new URI(url).getRawQuery();
            if (query == null || query.isEmpty()) return out;
            for (String part : query.split("&")) {
                if (part.isEmpty()) continue;
                int eq = part.indexOf('=');
                String k = eq < 0 ? part : part.substring(0, eq);
                String v = eq < 0 ? "" : part.substring(eq + 1);
                out.add(WorkspaceState.map("name", k, "value", v));
            }
        } catch (Exception ignored) {}
        return out;
    }

    static String hostOf(String url) {
        if (url == null || url.isEmpty()) return "";
        try {
            String host = new URI(url).getHost();
            return host == null ? "" : host;
        } catch (Exception ignored) {
            return "";
        }
    }
}
