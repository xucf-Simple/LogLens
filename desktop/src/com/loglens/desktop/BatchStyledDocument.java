package com.loglens.desktop;

import javax.swing.text.*;
import java.awt.Color;
import java.util.*;

/** DefaultStyledDocument subclass exposing atomic batch ElementSpec[] insertion for high-throughput log rendering. */
final class BatchStyledDocument extends DefaultStyledDocument {
    void insertBatch(int offset, ElementSpec[] specs) throws BadLocationException {
        if (specs == null || specs.length == 0) return;
        insert(offset, specs);
    }

    /** Accumulates styled log runs and newline paragraph splits into a single ElementSpec[] batch. */
    static final class Builder {
        private final ArrayList<ElementSpec> specs = new ArrayList<>(256);
        private final SimpleAttributeSet lineParaAttrs;
        private final StringBuilder runBuf = new StringBuilder(128);
        private AttributeSet runAttrs;
        int length;

        Builder() {
            lineParaAttrs = new SimpleAttributeSet();
            StyleConstants.setLineSpacing(lineParaAttrs, .10f);
        }

        int specCount() {
            return specs.size();
        }

        private void flushRun() {
            if (runBuf.length() == 0) return;
            char[] chunk = new char[runBuf.length()];
            runBuf.getChars(0, chunk.length, chunk, 0);
            specs.add(new ElementSpec(runAttrs, ElementSpec.ContentType, chunk, 0, chunk.length));
            runBuf.setLength(0);
            runAttrs = null;
        }

        void append(String text, AttributeSet attrs) {
            if (text == null || text.isEmpty()) return;
            int start = 0, n = text.length();
            while (start < n) {
                int nl = text.indexOf('\n', start);
                if (nl < 0) {
                    if (runBuf.length() > 0 && runAttrs != attrs) flushRun();
                    runAttrs = attrs;
                    runBuf.append(text, start, n);
                    break;
                }
                if (runBuf.length() > 0 && runAttrs != attrs) flushRun();
                runAttrs = attrs;
                if (nl > start) runBuf.append(text, start, nl);
                runBuf.append('\n');
                flushRun();
                specs.add(new ElementSpec(lineParaAttrs, ElementSpec.EndTagType));
                specs.add(new ElementSpec(lineParaAttrs, ElementSpec.StartTagType));
                start = nl + 1;
            }
            length += n;
        }

        void appendStyledBody(String rendered, String baseFamily, int fontSize, Color baseColor,
                List<LogColors.Span> colorSpans, List<LinkSpan> linkSpans, LogEditor ownerEditor) {
            if (rendered.isEmpty()) return;
            if ((colorSpans == null || colorSpans.isEmpty()) && (linkSpans == null || linkSpans.isEmpty())) {
                append(rendered, ownerEditor.cachedAttrs(baseFamily, fontSize, baseColor, null, null));
                return;
            }
            int len = rendered.length();
            // Collect sorted unique boundary offsets across color spans and link spans.
            int cap = 2 + (colorSpans == null ? 0 : colorSpans.size() * 2) + (linkSpans == null ? 0 : linkSpans.size() * 2);
            int[] raw = new int[cap];
            int count = 0;
            raw[count++] = 0;
            raw[count++] = len;
            if (colorSpans != null) {
                for (LogColors.Span s : colorSpans) {
                    int a = Math.max(0, Math.min(len, s.start)), b = Math.max(a, Math.min(len, s.end));
                    if (b > a) { raw[count++] = a; raw[count++] = b; }
                }
            }
            if (linkSpans != null) {
                for (LinkSpan s : linkSpans) {
                    int a = Math.max(0, Math.min(len, s.start)), b = Math.max(a, Math.min(len, s.end));
                    if (b > a) { raw[count++] = a; raw[count++] = b; }
                }
            }
            Arrays.sort(raw, 0, count);
            for (int k = 0; k < count - 1; k++) {
                int a = raw[k], b = raw[k + 1];
                if (b <= a) continue;
                Color fg = baseColor;
                if (colorSpans != null) {
                    for (LogColors.Span s : colorSpans) {
                        if (s.start <= a && s.end >= b) fg = s.color;
                    }
                }
                String linkTarget = null;
                if (linkSpans != null) {
                    for (LinkSpan s : linkSpans) {
                        if (s.start <= a && s.end >= b) {
                            linkTarget = s.target;
                            if (s.color != null) fg = s.color;
                        }
                    }
                }
                append(rendered.substring(a, b), ownerEditor.cachedAttrs(baseFamily, fontSize, fg, null, linkTarget));
            }
        }

        ElementSpec[] toSpecs(boolean afterNewline) {
            flushRun();
            if (specs.isEmpty()) return new ElementSpec[0];
            ArrayList<ElementSpec> out = afterNewline ? new ArrayList<>(specs.size() + 2) : specs;
            if (afterNewline) {
                out.add(new ElementSpec(lineParaAttrs, ElementSpec.EndTagType));
                out.add(new ElementSpec(lineParaAttrs, ElementSpec.StartTagType));
                out.addAll(specs);
            }
            ElementSpec last = out.get(out.size() - 1);
            if (last.getType() == ElementSpec.StartTagType) {
                last.setDirection(afterNewline ? ElementSpec.JoinNextDirection : ElementSpec.JoinFractureDirection);
            }
            return out.toArray(new ElementSpec[0]);
        }

        SimpleAttributeSet lineParaAttrs() {
            return lineParaAttrs;
        }
    }

    static final class LinkSpan {
        final int start, end;
        final String target;
        final Color color;
        LinkSpan(int start, int end, String target, Color color) {
            this.start = start; this.end = end; this.target = target; this.color = color;
        }
    }
}
