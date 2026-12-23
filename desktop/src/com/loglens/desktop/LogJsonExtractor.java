package com.loglens.desktop;

import java.util.*;

/** Bounded, lossless extractor for pure, prefixed, multi-segment, and string-wrapped JSON in logs. */
final class LogJsonExtractor {
    static final int MAX_SCAN_CHARS = 2 * 1024 * 1024;
    static final int MAX_SEGMENTS = 16;

    static final class Segment {
        final String label, raw, prefix, type;
        final int start, end, nodeCount;

        Segment(String label, String raw, String prefix, String type, int start, int end, int nodeCount) {
            this.label = label;
            this.raw = raw;
            this.prefix = prefix;
            this.type = type;
            this.start = start;
            this.end = end;
            this.nodeCount = nodeCount;
        }

        @Override
        public String toString() { return label; }
    }

    static final class Result {
        final List<Segment> segments;
        final String malformedCandidate;
        final String malformedError;
        final int malformedOffset;

        Result(List<Segment> segments, String malformedCandidate, String malformedError, int malformedOffset) {
            this.segments = Collections.unmodifiableList(segments);
            this.malformedCandidate = malformedCandidate;
            this.malformedError = malformedError;
            this.malformedOffset = malformedOffset;
        }

        boolean hasJson() { return !segments.isEmpty(); }
        boolean isMalformed() { return segments.isEmpty() && malformedCandidate != null; }
    }

    static Result extract(String text) {
        if (text == null) return new Result(Collections.emptyList(), null, null, 0);
        String trimmed = text.trim();
        if (trimmed.isEmpty() || text.length() > MAX_SCAN_CHARS) {
            return new Result(Collections.emptyList(), null, null, 0);
        }

        // 1. Whole log body is a valid JSON object or array
        JsonStructure.Invalid wholeError = null;
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            try {
                JsonStructure parsed = new JsonStructure(trimmed);
                Segment seg = new Segment("完整正文 JSON", trimmed, "", parsed.root.type, 0, trimmed.length(), parsed.count);
                return new Result(Collections.singletonList(seg), null, null, 0);
            } catch (JsonStructure.Invalid err) {
                wholeError = err;
            }
        } else if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length() >= 4) {
            // 2. Whole log body is a JSON string wrapping a JSON object/array (e.g. "{\"code\":200}")
            Segment unwrapped = tryUnwrapJsonString(trimmed, 0, trimmed.length(), "外层为转义 JSON 字符串");
            if (unwrapped != null) {
                return new Result(Collections.singletonList(unwrapped), null, null, 0);
            }
        }

        // 3. Scan for embedded balanced JSON object(s) / array(s)
        List<Segment> found = new ArrayList<>();
        int len = text.length();
        int i = 0;
        while (i < len && found.size() < MAX_SEGMENTS) {
            char c = text.charAt(i);
            if (c == '{' || c == '[') {
                int end = findBalancedEnd(text, i);
                if (end > i + 1) {
                    String candidate = text.substring(i, end);
                    try {
                        JsonStructure parsed = new JsonStructure(candidate);
                        if (!isMeaningfulEmbeddedJson(parsed)) {
                            i++;
                            continue;
                        }
                        String prefix = compactPrefix(text, i);
                        String typeName = "array".equals(parsed.root.type) ? "数组" : "对象";
                        String label = "JSON #" + (found.size() + 1) + "（" + typeName + " · " + parsed.count + " 节点）";
                        found.add(new Segment(label, candidate, prefix, parsed.root.type, i, end, parsed.count));
                        i = end;
                        continue;
                    } catch (JsonStructure.Invalid ignored) {
                        // Not valid JSON (e.g. Java Map {a=b}); keep scanning forward
                    }
                }
            }
            i++;
        }

        // 4. Fallback: scan for embedded escaped JSON string literals (e.g. payload="{\"code\":0}")
        if (found.isEmpty()) {
            i = 0;
            while (i < len && found.size() < MAX_SEGMENTS) {
                if (text.charAt(i) == '"') {
                    int end = findStringEnd(text, i);
                    if (end > i + 3) {
                        String literal = text.substring(i, end);
                        if (literal.contains("\\\"") && (literal.contains("{") || literal.contains("["))) {
                            String prefix = compactPrefix(text, i);
                            Segment unwrapped = tryUnwrapJsonString(literal, i, end, prefix.isEmpty() ? "提取自转义 JSON 字符串" : prefix);
                            if (unwrapped != null) {
                                found.add(unwrapped);
                                i = end;
                                continue;
                            }
                        }
                        i = end;
                        continue;
                    }
                }
                i++;
            }
        }

        if (!found.isEmpty()) {
            return new Result(found, null, null, 0);
        }
        if (wholeError != null && looksLikeIntendedJson(trimmed)) {
            return new Result(Collections.emptyList(), trimmed, wholeError.getMessage(), wholeError.offset);
        }
        return new Result(Collections.emptyList(), null, null, 0);
    }

    /**
     * Avoid false positives in plain/mixed Android logs such as "14:40:53[100] doReceive...",
     * "flags=[0, 1]", or "extras={}". Embedded JSON must carry real structured payload.
     */
    static boolean isMeaningfulEmbeddedJson(JsonStructure parsed) {
        if (parsed == null || parsed.root == null) return false;
        if ("object".equals(parsed.root.type)) {
            return !parsed.root.children.isEmpty();
        }
        if ("array".equals(parsed.root.type)) {
            if (parsed.root.children.isEmpty()) return false;
            int stringCount = 0;
            for (JsonStructure.Node child : parsed.root.children) {
                if ("object".equals(child.type) || "array".equals(child.type)) return true;
                if ("string".equals(child.type)) stringCount++;
            }
            return stringCount >= 2;
        }
        return false;
    }

    /** Distinguish genuinely truncated/malformed JSON from bracketed prefixes like "[MainThread] ..." or Java maps "{a=b}". */
    static boolean looksLikeIntendedJson(String trimmed) {
        if (trimmed == null || trimmed.length() < 4) return false;
        if (trimmed.startsWith("{")) {
            return hasQuotedJsonKey(trimmed);
        }
        if (trimmed.startsWith("[")) {
            int close = trimmed.indexOf(']');
            if (close > 0 && close < 80 && close < trimmed.length() - 1) {
                // Prefix tag like "[100] doReceive..." or "[MainThread] msg"
                return false;
            }
            int i = 1;
            while (i < trimmed.length() && Character.isWhitespace(trimmed.charAt(i))) i++;
            if (i >= trimmed.length()) return false;
            char first = trimmed.charAt(i);
            if (first == '{') return hasQuotedJsonKey(trimmed.substring(i));
            if (first == '"') return trimmed.indexOf(',', i) > i;
        }
        return false;
    }

    private static boolean hasQuotedJsonKey(String text) {
        int limit = Math.min(text.length(), 4096);
        boolean inStr = false, esc = false;
        int strStart = -1;
        for (int i = 0; i < limit; i++) {
            char c = text.charAt(i);
            if (inStr) {
                if (c == '\n' || c == '\r') { inStr = false; continue; }
                if (c == '"' && !esc) {
                    inStr = false;
                    if (i > strStart + 1) {
                        int j = i + 1;
                        while (j < limit && (text.charAt(j) == ' ' || text.charAt(j) == '\t')) j++;
                        if (j < limit && text.charAt(j) == ':') return true;
                    }
                }
                esc = (c == '\\' && !esc);
            } else if (c == '"') {
                inStr = true;
                esc = false;
                strStart = i;
            }
        }
        return false;
    }

    private static Segment tryUnwrapJsonString(String literal, int start, int end, String prefix) {
        try {
            JsonStructure outer = new JsonStructure(literal);
            if (!"string".equals(outer.root.type) || outer.root.string == null) return null;
            String inner = outer.root.string.trim();
            if (!(inner.startsWith("{") || inner.startsWith("["))) return null;
            JsonStructure parsed = new JsonStructure(inner);
            String typeName = "array".equals(parsed.root.type) ? "数组" : "对象";
            return new Segment("转义内层 JSON（" + typeName + " · " + parsed.count + " 节点）",
                inner, prefix, parsed.root.type, start, end, parsed.count);
        } catch (JsonStructure.Invalid ignored) {
            return null;
        }
    }

    private static String compactPrefix(String text, int start) {
        if (start <= 0) return "";
        int from = Math.max(0, start - 160);
        String raw = text.substring(from, start).trim().replaceAll("\\s+", " ");
        if (from > 0 && !raw.isEmpty()) raw = "…" + raw;
        return raw.length() > 140 ? raw.substring(raw.length() - 140) : raw;
    }

    static int findBalancedEnd(String text, int start) {
        int len = text.length();
        Deque<Character> stack = new ArrayDeque<>();
        boolean inString = false, escaped = false;
        for (int i = start; i < len; i++) {
            char c = text.charAt(i);
            if (inString) {
                if (c == '"' && !escaped) inString = false;
                escaped = (c == '\\' && !escaped);
                continue;
            }
            if (c == '"') {
                inString = true;
                escaped = false;
            } else if (c == '{') {
                stack.push('}');
                if (stack.size() > JsonStructure.MAX_DEPTH + 4) return -1;
            } else if (c == '[') {
                stack.push(']');
                if (stack.size() > JsonStructure.MAX_DEPTH + 4) return -1;
            } else if (c == '}' || c == ']') {
                if (stack.isEmpty() || stack.peek() != c) return -1;
                stack.pop();
                if (stack.isEmpty()) return i + 1;
            }
        }
        return -1;
    }

    private static int findStringEnd(String text, int start) {
        int len = text.length();
        boolean escaped = false;
        for (int i = start + 1; i < len; i++) {
            char c = text.charAt(i);
            if (c == '"' && !escaped) return i + 1;
            escaped = (c == '\\' && !escaped);
            if (c == '\n' || c == '\r') return -1;
        }
        return -1;
    }

    /** Collect string nodes whose decoded value is itself a valid JSON object or array. */
    static List<JsonStructure.Node> nestedJsonNodes(JsonStructure model, int limit) {
        List<JsonStructure.Node> out = new ArrayList<>();
        if (model == null || model.root == null) return out;
        collectNested(model.root, out, limit);
        return out;
    }

    private static void collectNested(JsonStructure.Node node, List<JsonStructure.Node> out, int limit) {
        if (out.size() >= limit) return;
        if ("string".equals(node.type) && node.string != null && node.string.length() >= 2 && node.string.length() <= 512 * 1024) {
            String t = node.string.trim();
            if ((t.startsWith("{") && t.endsWith("}")) || (t.startsWith("[") && t.endsWith("]"))) {
                try {
                    new JsonStructure(t);
                    out.add(node);
                } catch (JsonStructure.Invalid ignored) {}
            }
        }
        for (JsonStructure.Node child : node.children) {
            if (out.size() >= limit) break;
            collectNested(child, out, limit);
        }
    }
}
