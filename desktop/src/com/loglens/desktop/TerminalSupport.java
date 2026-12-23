package com.loglens.desktop;

import com.jediterm.terminal.model.hyperlinks.HyperlinkFilter;
import com.jediterm.terminal.model.hyperlinks.LinkInfo;
import com.jediterm.terminal.model.hyperlinks.LinkResult;
import com.jediterm.terminal.model.hyperlinks.LinkResultItem;

import java.awt.*;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Font discovery/fallback, path quoting, URL hyperlink filtering, and scroll-jump parsing for TerminalWorkspace. */
final class TerminalSupport {
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>'\"\\)\\]\\}]+");
    private static final String[] PREFERRED_MONO = {
        "Consolas", "Cascadia Mono", "Cascadia Code", "JetBrains Mono", "Sarasa Mono SC",
        "Sarasa Term SC", "Fira Code", "Source Code Pro", "Menlo", "SF Mono", "Monaco",
        "Courier New", "Lucida Console", "DejaVu Sans Mono", "Ubuntu Mono", Font.MONOSPACED
    };
    private static final String[] PREFERRED_CJK = {
        "Microsoft YaHei UI", "Microsoft YaHei", "NSimSun", "SimSun", "SimHei", "DengXian",
        "PingFang SC", "Hiragino Sans GB", "STHeiti", "Noto Sans CJK SC", "Source Han Sans SC",
        "WenQuanYi Micro Hei", Font.MONOSPACED, Font.DIALOG
    };

    static String defaultMonoFont() {
        List<String> available = availableMonoFonts();
        String ideal = Platform.windows() ? "Consolas" : "Menlo";
        if (available.contains(ideal)) return ideal;
        return available.isEmpty() ? Font.MONOSPACED : available.get(0);
    }

    static String defaultCjkFont() {
        List<String> available = availableCjkFonts();
        String ideal = Platform.windows() ? "Microsoft YaHei UI" : "PingFang SC";
        if (available.contains(ideal)) return ideal;
        return available.isEmpty() ? Font.MONOSPACED : available.get(0);
    }

    static List<String> availableMonoFonts() {
        Set<String> installed = installedFontFamilies();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String name : PREFERRED_MONO) {
            if (Font.MONOSPACED.equals(name) || installed.contains(name)) out.add(name);
        }
        for (String name : installed) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.contains("mono") || lower.contains("code") || lower.contains("consol")
                    || lower.contains("courier") || lower.contains("term") || lower.contains("fixed")) {
                out.add(name);
            }
        }
        out.add(Font.MONOSPACED);
        return new ArrayList<>(out);
    }

    static List<String> availableCjkFonts() {
        Set<String> installed = installedFontFamilies();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String name : PREFERRED_CJK) {
            if (Font.MONOSPACED.equals(name) || Font.DIALOG.equals(name) || installed.contains(name)) {
                Font f = new Font(name, Font.PLAIN, 14);
                if (f.canDisplay('中') && f.canDisplay('文')) out.add(name);
            }
        }
        if (out.isEmpty()) out.add(Font.MONOSPACED);
        return new ArrayList<>(out);
    }

    private static Set<String> installedFontFamilies() {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        try {
            String[] names = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
            Collections.addAll(set, names);
        } catch (Throwable ignored) {}
        return set;
    }

    static Font resolveDisplayFont(Font base, String cjkFamily, int style, float size,
                                   char[] text, int start, int end, Map<Integer, Font> cjkCache) {
        if (base == null || text == null || start < 0 || end <= start || end > text.length) return base;
        boolean ascii = true;
        for (int i = start; i < end; i++) {
            if (text[i] >= 0x80) { ascii = false; break; }
        }
        if (ascii || base.canDisplayUpTo(text, start, end) == -1) return base;
        int key = style * 1000 + Math.round(size * 10f);
        Font fallback = cjkCache.get(key);
        if (fallback == null) {
            String family = cjkFamily == null || cjkFamily.trim().isEmpty() ? defaultCjkFont() : cjkFamily.trim();
            // Slightly scale proportional UI CJK fonts so Chinese characters sit comfortably inside 2 terminal cells.
            float adjusted = family.toLowerCase(Locale.ROOT).contains("yahei") ? Math.max(9f, size - 0.5f) : size;
            fallback = new Font(family, style, Math.round(adjusted)).deriveFont(style, adjusted);
            cjkCache.put(key, fallback);
        }
        if (fallback.canDisplayUpTo(text, start, end) == -1) return fallback;
        Font logical = new Font(Font.MONOSPACED, style, Math.round(size)).deriveFont(style, size);
        return logical.canDisplayUpTo(text, start, end) == -1 ? logical : fallback;
    }

    static String formatDroppedFiles(List<File> files) {
        if (files == null || files.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (File file : files) {
            if (file == null) continue;
            if (sb.length() > 0) sb.append(' ');
            String path = file.getAbsolutePath();
            boolean needsQuote = false;
            for (int i = 0; i < path.length(); i++) {
                char c = path.charAt(i);
                if (c >= 0x80 || Character.isWhitespace(c) || "&()^;'$`\"!".indexOf(c) >= 0) {
                    needsQuote = true;
                    break;
                }
            }
            if (needsQuote) {
                sb.append('"').append(path.replace("\"", "\\\"")).append('"');
            } else {
                sb.append(path);
            }
        }
        return sb.toString();
    }

    static HyperlinkFilter urlHyperlinkFilter(Consumer<String> onOpen) {
        return line -> {
            if (line == null || (!line.contains("http://") && !line.contains("https://"))) return null;
            Matcher m = URL_PATTERN.matcher(line);
            List<LinkResultItem> items = null;
            while (m.find()) {
                int start = m.start(), end = m.end();
                while (end > start && ".,;:!?".indexOf(line.charAt(end - 1)) >= 0) end--;
                if (end <= start + 8) continue;
                String url = line.substring(start, end);
                if (items == null) items = new ArrayList<>(2);
                items.add(new LinkResultItem(start, end, new LinkInfo(() -> onOpen.accept(url))));
            }
            return items == null ? null : new LinkResult(items);
        };
    }

    /**
     * Parses a jump expression ("top", "bottom", "50%", or 1-based line number) into a BoundedRangeModel value.
     * Returns null when input is invalid.
     */
    static Integer parseJumpTarget(String raw, int minScroll, int maxScroll, int totalLines) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return null;
        if (s.equals("top") || s.equals("start") || s.equals("顶部") || s.equals("最前面") || s.equals("开头")) {
            return minScroll;
        }
        if (s.equals("bottom") || s.equals("end") || s.equals("底部") || s.equals("最后面") || s.equals("末尾")) {
            return maxScroll;
        }
        if (s.endsWith("%")) {
            try {
                double pct = Double.parseDouble(s.substring(0, s.length() - 1).trim());
                pct = Math.max(0.0, Math.min(100.0, pct));
                int span = Math.max(0, maxScroll - minScroll);
                return minScroll + (int) Math.round(span * pct / 100.0);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        try {
            int line = Integer.parseInt(s);
            if (line < 1) line = 1;
            int clamped = Math.min(Math.max(1, totalLines), line);
            int target = minScroll + (clamped - 1);
            return Math.max(minScroll, Math.min(maxScroll, target));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
