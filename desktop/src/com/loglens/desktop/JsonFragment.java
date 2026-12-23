package com.loglens.desktop;

import com.loglens.core.Json;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lossless detector for copied JSON key-value fragments (missing outer braces or trailing commas)
 * and extractor for copying inner object fields without outer braces.
 */
final class JsonFragment {
    private static final Pattern UNQUOTED_COLON = Pattern.compile("^([A-Za-z_$][A-Za-z0-9_$.-]*)\\s*:\\s*(.+)$", Pattern.DOTALL);
    private static final Pattern UNQUOTED_EQUALS = Pattern.compile("^([A-Za-z_$][A-Za-z0-9_$.-]*)\\s*=\\s*(.+)$", Pattern.DOTALL);

    static final class Result {
        final String wrapped;
        final String description;

        Result(String wrapped, String description) {
            this.wrapped = wrapped;
            this.description = description;
        }
    }

    private JsonFragment() {}

    /**
     * Detects a key-value JSON fragment only when {@code raw} is NOT already valid strict JSON.
     * Supports:
     * 1) One or more quoted {@code "key": value} entries (with optional trailing comma)
     * 2) Single unquoted {@code key: value} entry (with optional trailing comma)
     * 3) Single log/code assignment {@code key = value} (with optional trailing comma or semicolon)
     */
    static Result detect(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > JsonStructure.MAX_TEXT - 8) return null;
        // Never intercept already-valid strict JSON or broken {...} / [...] blocks
        char first = trimmed.charAt(0);
        if (first == '{' || first == '[') return null;
        try {
            new JsonStructure(trimmed);
            return null;
        } catch (JsonStructure.Invalid ignored) {
        }

        // Case 1: Quoted key-value entry or multiple sibling entries: "k": v, "k2": v2,
        if (first == '"') {
            String body = stripTrailingPunct(trimmed, false);
            if (!body.isEmpty()) {
                String candidate = "{\n" + body + "\n}";
                if (isValidNonEmptyObject(candidate)) {
                    return new Result(candidate, "键值对片段");
                }
            }
        }

        // Case 2: Unquoted identifier with colon: inter_ad_url: { ... },
        Matcher mColon = UNQUOTED_COLON.matcher(trimmed);
        if (mColon.matches()) {
            String key = mColon.group(1).trim();
            String val = stripTrailingPunct(mColon.group(2).trim(), false);
            if (!val.isEmpty()) {
                String candidate = "{" + Json.write(key) + ": " + val + "}";
                if (isValidNonEmptyObject(candidate)) {
                    return new Result(candidate, "无引号键值对片段");
                }
            }
        }

        // Case 3: Log/code assignment: info = { ... } or config = [1, 2];
        Matcher mEq = UNQUOTED_EQUALS.matcher(trimmed);
        if (mEq.matches()) {
            String key = mEq.group(1).trim();
            String val = stripTrailingPunct(mEq.group(2).trim(), true);
            if (!val.isEmpty()) {
                String candidate = "{" + Json.write(key) + ": " + val + "}";
                if (isValidNonEmptyObject(candidate)) {
                    return new Result(candidate, "赋值键值对片段");
                }
            }
        }

        return null;
    }

    /**
     * Extracts formatted inner key-value lines of a JSON object without its outermost {@code { }} braces,
     * unindented by one level so it can be pasted directly back inside another JSON object.
     */
    static String extractInnerFields(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("当前文档为空");
        }
        String valid = raw;
        try {
            JsonStructure parsed = new JsonStructure(valid);
            if (!"object".equals(parsed.root.type)) {
                throw new IllegalArgumentException("仅支持从 JSON 对象（{ ... }）提取内部字段");
            }
            if (parsed.root.children.isEmpty()) {
                throw new IllegalArgumentException("当前 JSON 对象为空，无内部字段可复制");
            }
        } catch (JsonStructure.Invalid ex) {
            Result frag = detect(raw);
            if (frag == null) throw ex;
            valid = frag.wrapped;
        }
        String pretty = JsonStructure.format(valid, true);
        String[] lines = pretty.split("\n", -1);
        if (lines.length <= 2) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 1; i < lines.length - 1; i++) {
            if (i > 1) out.append('\n');
            String line = lines[i];
            out.append(line.startsWith("  ") ? line.substring(2) : line);
        }
        return out.toString();
    }

    private static boolean isValidNonEmptyObject(String candidate) {
        try {
            JsonStructure parsed = new JsonStructure(candidate);
            return "object".equals(parsed.root.type) && !parsed.root.children.isEmpty();
        } catch (JsonStructure.Invalid ignored) {
            return false;
        }
    }

    private static String stripTrailingPunct(String s, boolean allowSemicolon) {
        int end = s.length();
        while (end > 0) {
            char c = s.charAt(end - 1);
            if (Character.isWhitespace(c) || c == ',' || (allowSemicolon && c == ';')) {
                end--;
            } else {
                break;
            }
        }
        return s.substring(0, end);
    }
}
