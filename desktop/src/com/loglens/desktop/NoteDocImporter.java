package com.loglens.desktop;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Pure-Java, offline importer for HTML (clipboard fragments, .html files, live JCEF DOM snapshots)
 * and Word (.docx) documents into LogLens RichNotesWorkspace runs (including real tables, headings,
 * code blocks, lists, inline styles, and hyperlinks).
 */
final class NoteDocImporter {
    static final long MAX_IMPORT_BYTES = 16L * 1024 * 1024;
    private static final int MAX_TABLE_ROWS = 120;
    private static final int MAX_TABLE_COLS = 16;

    static final class ParsedDoc {
        final String title;
        final List<Map<String, Object>> runs;
        final String plainPreview;

        ParsedDoc(String title, List<Map<String, Object>> runs, String plainPreview) {
            this.title = title == null ? "" : title;
            this.runs = runs;
            this.plainPreview = plainPreview == null ? "" : plainPreview;
        }
    }

    private NoteDocImporter() {}

    // ==================== HTML Importer (Clipboard, .html, JCEF Snapshot) ====================

    private static final Pattern STRIP_NOISE = Pattern.compile(
        "(?is)<(script|style|noscript|svg|iframe|canvas|head|template)\\b[^>]*>.*?</\\1>|<!--.*?-->");
    private static final Pattern TITLE_TAG = Pattern.compile("(?is)<title\\b[^>]*>(.*?)</title>");
    private static final Pattern TAG_TOKEN = Pattern.compile("(?is)<(/?)([a-zA-Z][a-zA-Z0-9:-]*)([^>]*)>");
    private static final Pattern HREF_ATTR = Pattern.compile("(?is)\\bhref\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Pattern STYLE_ATTR = Pattern.compile("(?is)\\bstyle\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

    static ParsedDoc parseHtml(String rawHtml, String fallbackTitle) {
        if (rawHtml == null || rawHtml.trim().isEmpty()) {
            return new ParsedDoc(fallbackTitle, new ArrayList<>(), "");
        }
        String extractedTitle = fallbackTitle == null ? "" : fallbackTitle.trim();
        Matcher tm = TITLE_TAG.matcher(rawHtml);
        if (extractedTitle.isEmpty() && tm.find()) {
            extractedTitle = decodeEntities(tm.group(1).replaceAll("(?s)<[^>]+>", "")).trim();
        }

        String work = rawHtml;
        int sf = work.indexOf("<!--StartFragment-->");
        int ef = work.indexOf("<!--EndFragment-->");
        if (sf >= 0 && ef > sf) {
            work = work.substring(sf + "<!--StartFragment-->".length(), ef);
        }
        work = STRIP_NOISE.matcher(work).replaceAll("");

        List<Map<String, Object>> runs = new ArrayList<>();
        StringBuilder plain = new StringBuilder();

        // Parse top-level flow, intercepting <table> blocks cleanly into RichTableBlock runs
        int pos = 0;
        Pattern tableStart = Pattern.compile("(?is)<table\\b[^>]*>");
        while (pos < work.length()) {
            Matcher m = tableStart.matcher(work);
            if (!m.find(pos)) {
                parseHtmlFlow(work.substring(pos), runs, plain);
                break;
            }
            if (m.start() > pos) {
                parseHtmlFlow(work.substring(pos, m.start()), runs, plain);
            }
            int endIdx = findMatchingCloseTag(work, m.end(), "table");
            String tableInner = work.substring(m.end(), endIdx >= 0 ? endIdx : work.length());
            List<List<String>> rows = extractHtmlTable(tableInner);
            if (!rows.isEmpty()) {
                ensureTrailingNewline(runs, plain);
                Map<String, Object> tblRun = new LinkedHashMap<>();
                tblRun.put("table", rows);
                runs.add(tblRun);
                appendTextRun(runs, plain, "\n", false, false, false, false, false, 0, null);
                for (List<String> row : rows) {
                    plain.append(String.join(" | ", row)).append('\n');
                }
            }
            if (endIdx < 0) break;
            int closeEnd = work.indexOf('>', endIdx);
            pos = closeEnd >= 0 ? closeEnd + 1 : work.length();
        }

        trimLeadingBlankRuns(runs);
        String cleanPlain = plain.toString().replaceAll("\n{3,}", "\n\n").trim();
        return new ParsedDoc(extractedTitle, runs, cleanPlain);
    }

    private static int findMatchingCloseTag(String html, int from, String tagName) {
        Pattern p = Pattern.compile("(?is)<(/?)" + tagName + "\\b[^>]*>");
        Matcher m = p.matcher(html);
        int depth = 1;
        int idx = from;
        while (m.find(idx)) {
            boolean closing = "/".equals(m.group(1));
            if (closing) {
                depth--;
                if (depth == 0) return m.start();
            } else {
                depth++;
            }
            idx = m.end();
        }
        return -1;
    }

    private static List<List<String>> extractHtmlTable(String tableInner) {
        List<List<String>> rows = new ArrayList<>();
        Pattern trPat = Pattern.compile("(?is)<tr\\b[^>]*>(.*?)</tr>");
        Pattern cellPat = Pattern.compile("(?is)<(th|td)\\b[^>]*>(.*?)</\\1>");
        Matcher trM = trPat.matcher(tableInner);
        int maxCols = 0;
        while (trM.find() && rows.size() < MAX_TABLE_ROWS) {
            List<String> row = new ArrayList<>();
            Matcher cellM = cellPat.matcher(trM.group(1));
            while (cellM.find() && row.size() < MAX_TABLE_COLS) {
                String rawCell = cellM.group(2)
                    .replaceAll("(?is)<br\\s*/?>", "\n")
                    .replaceAll("(?is)</(p|div|li|pre)>", "\n")
                    .replaceAll("(?is)<[^>]+>", "");
                String txt = decodeEntities(rawCell).replace('\u00A0', ' ').replaceAll("[ \\t]+", " ").replaceAll("\\n{2,}", "\n").trim();
                row.add(txt);
            }
            if (!row.isEmpty()) {
                rows.add(row);
                maxCols = Math.max(maxCols, row.size());
            }
        }
        if (rows.isEmpty() || maxCols == 0) return Collections.emptyList();
        for (List<String> row : rows) {
            while (row.size() < maxCols) row.add("");
        }
        return rows;
    }

    private static void parseHtmlFlow(String html, List<Map<String, Object>> runs, StringBuilder plain) {
        int bold = 0, italic = 0, underline = 0, strike = 0, code = 0, pre = 0;
        int heading = 0;
        Deque<String> linkStack = new ArrayDeque<>();
        Deque<Integer> listOrderStack = new ArrayDeque<>(); // >=1 means <ol> counter, 0 means <ul>

        Matcher m = TAG_TOKEN.matcher(html);
        int pos = 0;
        while (m.find(pos)) {
            if (m.start() > pos) {
                String rawTxt = html.substring(pos, m.start());
                String txt = decodeEntities(rawTxt).replace('\u00A0', ' ');
                if (pre == 0) {
                    txt = txt.replace("\r", "").replace("\n", " ").replaceAll("[ \\t]+", " ");
                } else {
                    txt = txt.replace("\r\n", "\n").replace('\r', '\n');
                }
                if (!txt.isEmpty() && (pre > 0 || !txt.equals(" ") || endsWithVisibleChar(plain))) {
                    String link = linkStack.isEmpty() ? null : linkStack.peek();
                    appendTextRun(runs, plain, txt, bold > 0, italic > 0, underline > 0, strike > 0, code > 0 || pre > 0, heading, link);
                }
            }
            boolean closing = "/".equals(m.group(1));
            String tag = m.group(2).toLowerCase(Locale.ROOT);
            String attrs = m.group(3) == null ? "" : m.group(3);
            boolean selfClosing = attrs.trim().endsWith("/") || "br".equals(tag) || "hr".equals(tag) || "img".equals(tag);

            switch (tag) {
                case "b": case "strong":
                    bold = Math.max(0, bold + (closing ? -1 : 1));
                    break;
                case "i": case "em":
                    italic = Math.max(0, italic + (closing ? -1 : 1));
                    break;
                case "u":
                    underline = Math.max(0, underline + (closing ? -1 : 1));
                    break;
                case "s": case "strike": case "del":
                    strike = Math.max(0, strike + (closing ? -1 : 1));
                    break;
                case "code": case "tt": case "kbd":
                    code = Math.max(0, code + (closing ? -1 : 1));
                    break;
                case "pre":
                    if (!closing) {
                        ensureTrailingNewline(runs, plain);
                        pre++;
                    } else {
                        pre = Math.max(0, pre - 1);
                        ensureTrailingNewline(runs, plain);
                    }
                    break;
                case "h1": case "h2": case "h3": case "h4":
                    int lvl = tag.charAt(1) - '0';
                    if (!closing) {
                        ensureTrailingNewline(runs, plain);
                        heading = Math.min(3, lvl);
                    } else {
                        heading = 0;
                        ensureTrailingNewline(runs, plain);
                    }
                    break;
                case "ol":
                    if (!closing) {
                        ensureTrailingNewline(runs, plain);
                        listOrderStack.push(1);
                    } else if (!listOrderStack.isEmpty()) {
                        listOrderStack.pop();
                        ensureTrailingNewline(runs, plain);
                    }
                    break;
                case "ul":
                    if (!closing) {
                        ensureTrailingNewline(runs, plain);
                        listOrderStack.push(0);
                    } else if (!listOrderStack.isEmpty()) {
                        listOrderStack.pop();
                        ensureTrailingNewline(runs, plain);
                    }
                    break;
                case "li":
                    if (!closing) {
                        ensureTrailingNewline(runs, plain);
                        String prefix = "• ";
                        if (!listOrderStack.isEmpty()) {
                            int cur = listOrderStack.pop();
                            if (cur >= 1) {
                                prefix = cur + ". ";
                                listOrderStack.push(cur + 1);
                            } else {
                                listOrderStack.push(0);
                            }
                        }
                        appendTextRun(runs, plain, prefix, false, false, false, false, false, 0, null);
                    } else {
                        ensureTrailingNewline(runs, plain);
                    }
                    break;
                case "a":
                    if (!closing) {
                        Matcher hm = HREF_ATTR.matcher(attrs);
                        String href = null;
                        if (hm.find()) {
                            href = hm.group(1) != null ? hm.group(1) : hm.group(2) != null ? hm.group(2) : hm.group(3);
                        }
                        if (href != null && (href.startsWith("http://") || href.startsWith("https://"))) {
                            linkStack.push(href);
                        } else {
                            linkStack.push("");
                        }
                    } else if (!linkStack.isEmpty()) {
                        linkStack.pop();
                    }
                    break;
                case "br":
                    appendTextRun(runs, plain, "\n", false, false, false, false, false, 0, null);
                    break;
                case "hr":
                    ensureTrailingNewline(runs, plain);
                    appendTextRun(runs, plain, "────────────────────────\n", false, false, false, false, false, 0, null);
                    break;
                case "p": case "div": case "section": case "article": case "blockquote":
                    if (!selfClosing) {
                        if (closing) ensureTrailingNewline(runs, plain);
                        else if (plain.length() > 0 && plain.charAt(plain.length() - 1) != '\n') {
                            ensureTrailingNewline(runs, plain);
                        }
                        // Respect inline style bold on span/div if present
                    }
                    break;
                case "span":
                    if (!closing) {
                        Matcher sm = STYLE_ATTR.matcher(attrs);
                        if (sm.find()) {
                            String st = (sm.group(1) != null ? sm.group(1) : sm.group(2)).toLowerCase(Locale.ROOT);
                            if (st.contains("font-weight:bold") || st.contains("font-weight: bold") || st.contains("font-weight:700") || st.contains("font-weight: 700")) {
                                bold++;
                            }
                        }
                    } else if (bold > 0) {
                        // Safe balance only if previously opened; keep conservative so unstyled spans don't break <b>
                    }
                    break;
                default:
                    break;
            }
            pos = m.end();
        }
        if (pos < html.length()) {
            String txt = decodeEntities(html.substring(pos)).replace('\u00A0', ' ');
            if (pre == 0) txt = txt.replace("\r", "").replace("\n", " ").replaceAll("[ \\t]+", " ");
            if (!txt.trim().isEmpty()) {
                appendTextRun(runs, plain, txt, bold > 0, italic > 0, underline > 0, strike > 0, code > 0 || pre > 0, heading, linkStack.isEmpty() ? null : linkStack.peek());
            }
        }
    }

    // ==================== Word (.docx) Importer ====================

    static ParsedDoc parseDocx(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) throw new IOException("文件不存在");
        if (Files.size(file) > MAX_IMPORT_BYTES) throw new IOException("Word 文档超过 16 MiB，请拆分后再导入");

        byte[] docXml = null;
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(file))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    docXml = PackageInfo.readBounded(zis, (int) MAX_IMPORT_BYTES);
                    break;
                }
            }
        }
        if (docXml == null) throw new IOException("无效的 .docx 文件（缺少 word/document.xml）");

        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            Document xml = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(docXml));

            List<Map<String, Object>> runs = new ArrayList<>();
            StringBuilder plain = new StringBuilder();
            NodeList bodies = xml.getElementsByTagNameNS("*", "body");
            if (bodies.getLength() > 0) {
                Node body = bodies.item(0);
                NodeList children = body.getChildNodes();
                for (int i = 0; i < children.getLength(); i++) {
                    Node child = children.item(i);
                    if (!(child instanceof Element)) continue;
                    String local = localName(child);
                    if ("p".equals(local)) {
                        parseDocxParagraph((Element) child, runs, plain);
                    } else if ("tbl".equals(local)) {
                        List<List<String>> tableRows = parseDocxTable((Element) child);
                        if (!tableRows.isEmpty()) {
                            ensureTrailingNewline(runs, plain);
                            Map<String, Object> tblRun = new LinkedHashMap<>();
                            tblRun.put("table", tableRows);
                            runs.add(tblRun);
                            appendTextRun(runs, plain, "\n", false, false, false, false, false, 0, null);
                            for (List<String> r : tableRows) {
                                plain.append(String.join(" | ", r)).append('\n');
                            }
                        }
                    }
                }
            }
            trimLeadingBlankRuns(runs);
            String title = file.getFileName().toString().replaceFirst("(?i)\\.docx$", "");
            return new ParsedDoc(title, runs, plain.toString().replaceAll("\n{3,}", "\n\n").trim());
        } catch (IOException ioe) {
            throw ioe;
        } catch (Exception ex) {
            throw new IOException("解析 .docx 文档失败：" + ex.getMessage(), ex);
        }
    }

    private static void parseDocxParagraph(Element p, List<Map<String, Object>> runs, StringBuilder plain) {
        int heading = detectDocxHeadingLevel(p);
        boolean isList = hasDirectChild(p, "pPr") && hasDescendant(p, "numPr");
        StringBuilder paraPlain = new StringBuilder();
        List<Map<String, Object>> paraRuns = new ArrayList<>();
        if (isList) {
            appendTextRun(paraRuns, paraPlain, "• ", false, false, false, false, false, 0, null);
        }

        NodeList children = p.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node ch = children.item(i);
            if (!(ch instanceof Element)) continue;
            String local = localName(ch);
            if ("r".equals(local)) {
                collectDocxRun((Element) ch, heading, paraRuns, paraPlain);
            } else if ("hyperlink".equals(local)) {
                NodeList hKids = ch.getChildNodes();
                for (int j = 0; j < hKids.getLength(); j++) {
                    if (hKids.item(j) instanceof Element && "r".equals(localName(hKids.item(j)))) {
                        collectDocxRun((Element) hKids.item(j), heading, paraRuns, paraPlain);
                    }
                }
            }
        }
        if (paraPlain.length() > 0) {
            runs.addAll(paraRuns);
            plain.append(paraPlain);
            appendTextRun(runs, plain, "\n", false, false, false, false, false, 0, null);
        }
    }

    private static void collectDocxRun(Element r, int heading, List<Map<String, Object>> runs, StringBuilder plain) {
        boolean bold = false, italic = false, underline = false, strike = false, code = false;
        NodeList children = r.getChildNodes();
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < children.getLength(); i++) {
            Node ch = children.item(i);
            if (!(ch instanceof Element)) continue;
            String local = localName(ch);
            if ("rPr".equals(local)) {
                bold = isDocxFlagOn((Element) ch, "b");
                italic = isDocxFlagOn((Element) ch, "i");
                underline = isDocxFlagOn((Element) ch, "u");
                strike = isDocxFlagOn((Element) ch, "strike");
                NodeList fonts = ((Element) ch).getElementsByTagNameNS("*", "rFonts");
                for (int f = 0; f < fonts.getLength(); f++) {
                    Element fe = (Element) fonts.item(f);
                    String ascii = fe.getAttribute("w:ascii") + fe.getAttribute("ascii");
                    String low = ascii.toLowerCase(Locale.ROOT);
                    if (low.contains("mono") || low.contains("consolas") || low.contains("courier")) code = true;
                }
            } else if ("t".equals(local)) {
                text.append(ch.getTextContent());
            } else if ("tab".equals(local)) {
                text.append("    ");
            } else if ("br".equals(local)) {
                text.append('\n');
            }
        }
        if (text.length() > 0) {
            appendTextRun(runs, plain, text.toString(), bold, italic, underline, strike, code, heading, null);
        }
    }

    private static List<List<String>> parseDocxTable(Element tbl) {
        List<List<String>> rows = new ArrayList<>();
        int maxCols = 0;
        NodeList kids = tbl.getChildNodes();
        for (int i = 0; i < kids.getLength() && rows.size() < MAX_TABLE_ROWS; i++) {
            Node tr = kids.item(i);
            if (!(tr instanceof Element) || !"tr".equals(localName(tr))) continue;
            List<String> row = new ArrayList<>();
            NodeList cells = tr.getChildNodes();
            for (int j = 0; j < cells.getLength() && row.size() < MAX_TABLE_COLS; j++) {
                Node tc = cells.item(j);
                if (!(tc instanceof Element) || !"tc".equals(localName(tc))) continue;
                StringBuilder cellTxt = new StringBuilder();
                NodeList ps = ((Element) tc).getElementsByTagNameNS("*", "p");
                for (int k = 0; k < ps.getLength(); k++) {
                    String pt = ps.item(k).getTextContent().trim();
                    if (!pt.isEmpty()) {
                        if (cellTxt.length() > 0) cellTxt.append('\n');
                        cellTxt.append(pt);
                    }
                }
                row.add(cellTxt.toString());
            }
            if (!row.isEmpty()) {
                rows.add(row);
                maxCols = Math.max(maxCols, row.size());
            }
        }
        for (List<String> r : rows) {
            while (r.size() < maxCols) r.add("");
        }
        return rows;
    }

    private static int detectDocxHeadingLevel(Element p) {
        NodeList pStyles = p.getElementsByTagNameNS("*", "pStyle");
        for (int i = 0; i < pStyles.getLength(); i++) {
            Element el = (Element) pStyles.item(i);
            String val = el.getAttribute("w:val");
            if (val.isEmpty()) val = el.getAttribute("val");
            String low = val.toLowerCase(Locale.ROOT);
            if (low.contains("heading1") || low.equals("1") || low.contains("title") || low.contains("标题 1") || low.contains("标题1")) return 1;
            if (low.contains("heading2") || low.equals("2") || low.contains("标题 2") || low.contains("标题2")) return 2;
            if (low.contains("heading3") || low.equals("3") || low.contains("标题 3") || low.contains("标题3")) return 3;
        }
        return 0;
    }

    private static boolean isDocxFlagOn(Element rPr, String tag) {
        NodeList nodes = rPr.getElementsByTagNameNS("*", tag);
        if (nodes.getLength() == 0) return false;
        Element el = (Element) nodes.item(0);
        String val = el.getAttribute("w:val");
        if (val.isEmpty()) val = el.getAttribute("val");
        return !("0".equals(val) || "false".equalsIgnoreCase(val) || "none".equalsIgnoreCase(val));
    }

    private static boolean hasDirectChild(Element el, String local) {
        NodeList kids = el.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            if (kids.item(i) instanceof Element && local.equals(localName(kids.item(i)))) return true;
        }
        return false;
    }

    private static boolean hasDescendant(Element el, String local) {
        return el.getElementsByTagNameNS("*", local).getLength() > 0;
    }

    private static String localName(Node n) {
        String ln = n.getLocalName();
        if (ln != null) return ln;
        String name = n.getNodeName();
        int idx = name.indexOf(':');
        return idx >= 0 ? name.substring(idx + 1) : name;
    }

    // ==================== Run helpers ====================

    private static void appendTextRun(List<Map<String, Object>> runs, StringBuilder plain, String text,
                                      boolean bold, boolean italic, boolean underline, boolean strike,
                                      boolean code, int heading, String link) {
        if (text == null || text.isEmpty()) return;
        plain.append(text);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("t", text);
        if (bold) item.put("b", true);
        if (italic) item.put("i", true);
        if (underline) item.put("u", true);
        if (strike) item.put("s", true);
        if (code) item.put("code", true);
        if (heading > 0) item.put("h", heading);
        if (link != null && !link.isEmpty()) item.put("lnk", link);
        runs.add(item);
    }

    private static void ensureTrailingNewline(List<Map<String, Object>> runs, StringBuilder plain) {
        if (plain.length() == 0 || plain.charAt(plain.length() - 1) == '\n') return;
        appendTextRun(runs, plain, "\n", false, false, false, false, false, 0, null);
    }

    private static boolean endsWithVisibleChar(StringBuilder plain) {
        if (plain.length() == 0) return false;
        char c = plain.charAt(plain.length() - 1);
        return c != '\n' && c != ' ' && c != '\t';
    }

    private static void trimLeadingBlankRuns(List<Map<String, Object>> runs) {
        while (!runs.isEmpty()) {
            Map<String, Object> first = runs.get(0);
            if (first.containsKey("table") || first.containsKey("callout") || first.containsKey("img")) break;
            String t = Objects.toString(first.get("t"), "");
            if (t.trim().isEmpty()) runs.remove(0);
            else break;
        }
    }

    static String decodeEntities(String s) {
        if (s == null || s.indexOf('&') < 0) return s == null ? "" : s;
        String out = s.replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–");
        // Numeric HTML entities (&#123; and &#x1F600;)
        Matcher m = Pattern.compile("&#(x?[0-9a-fA-F]+);").matcher(out);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            try {
                String num = m.group(1);
                int cp = num.startsWith("x") || num.startsWith("X")
                    ? Integer.parseInt(num.substring(1), 16)
                    : Integer.parseInt(num, 10);
                if (Character.isValidCodePoint(cp)) {
                    m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
                    continue;
                }
            } catch (Exception ignored) {
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
        }
        m.appendTail(sb);
        return sb.toString().replace("&amp;", "&");
    }
}
