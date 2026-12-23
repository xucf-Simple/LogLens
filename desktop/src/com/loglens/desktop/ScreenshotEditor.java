package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * Full-resolution vector annotation, mosaic redaction, crop, step-badge, and watermark engine
 * for captured Android device screenshots.
 */
final class ScreenshotEditor {
    enum Tool {
        NONE("浏览", "浏览与拖动画面（Esc 切回浏览）", "pointer"),
        RECT("矩形", "矩形标注 · 按住 Shift 画正方形", "rect"),
        ELLIPSE("椭圆", "椭圆标注 · 按住 Shift 画正圆", "ellipse"),
        ARROW("箭头", "箭头标注 · 按住 Shift 锁定 45° 方向", "arrow"),
        PEN("画笔", "画笔自由涂鸦", "pen"),
        HIGHLIGHT("高亮", "荧光笔高亮 · 半透明不遮挡文字（按住 Shift 水平直线高亮）", "highlight"),
        MOSAIC("马赛克", "马赛克脱敏 · 拖动涂抹，按住 Shift 框选矩形打码", "mosaic"),
        STEP("序号", "步骤序号圆标（1, 2, 3…）· 单击盖章，按住拖动可拉出指向箭头", "step"),
        TEXT("文本", "文字批注 · 点击画面输入，Ctrl+Enter 确认", "text"),
        CROP("裁剪", "局部裁剪 · 框选区域后点击“确认裁剪”或按 Enter", "crop");

        final String label, tip, iconKind;
        Tool(String label, String tip, String iconKind) {
            this.label = label;
            this.tip = tip;
            this.iconKind = iconKind;
        }
    }

    static final Color[] PALETTE = {
        new Color(245, 63, 63),   // 醒目红
        new Color(255, 125, 0),   // 活力橙
        new Color(250, 219, 20),  // 荧光黄
        new Color(0, 180, 42),    // 翠绿
        new Color(22, 93, 255),   // 科技蓝
        new Color(114, 46, 209),  // 魅紫
        new Color(255, 255, 255), // 纯白
        new Color(29, 33, 41)     // 深黑
    };

    static final String[] PALETTE_NAMES = {
        "醒目红", "活力橙", "荧光黄", "翠绿", "科技蓝", "魅紫", "纯白", "深黑"
    };

    /** Size index: 0 = 细 (S), 1 = 中 (M), 2 = 粗 (L). */
    static final String[] SIZE_LABELS = {"细", "中", "粗"};

    enum WatermarkMode {
        TILED("斜向平铺防泄密"),
        CORNER("右下角设备信息角标");
        final String label;
        WatermarkMode(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    static final class WatermarkConfig {
        boolean enabled;
        WatermarkMode mode = WatermarkMode.TILED;
        String text = "内部测试 · 请勿外传";
        boolean includeDeviceMeta = true;
        int opacityPercent = 22; // 8..65

        WatermarkConfig copy() {
            WatermarkConfig c = new WatermarkConfig();
            c.enabled = enabled;
            c.mode = mode;
            c.text = text;
            c.includeDeviceMeta = includeDeviceMeta;
            c.opacityPercent = opacityPercent;
            return c;
        }
    }

    interface Annotation {
        void paint(Graphics2D g, BufferedImage baseImage, MosaicCache mosaicCache, double resScale);
        Annotation translate(int dx, int dy);
        Annotation rotate90(boolean clockwise, int oldW, int oldH);
    }

    static final class ShapeItem implements Annotation {
        final Tool kind; // RECT, ELLIPSE, ARROW
        final int x1, y1, x2, y2;
        final Color color;
        final int sizeIdx;

        ShapeItem(Tool kind, int x1, int y1, int x2, int y2, Color color, int sizeIdx) {
            this.kind = kind;
            this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2;
            this.color = color;
            this.sizeIdx = sizeIdx;
        }

        @Override public void paint(Graphics2D g, BufferedImage base, MosaicCache cache, double resScale) {
            float strokeW = strokePx(sizeIdx, resScale);
            Graphics2D g2 = (Graphics2D) g.create();
            setupQuality(g2);
            g2.setColor(color);
            if (kind == Tool.RECT) {
                int rx = Math.min(x1, x2), ry = Math.min(y1, y2);
                int rw = Math.max(1, Math.abs(x2 - x1)), rh = Math.max(1, Math.abs(y2 - y1));
                g2.setStroke(new BasicStroke(strokeW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                double arc = Math.min(8 * resScale, Math.min(rw, rh) * 0.12);
                g2.draw(new RoundRectangle2D.Double(rx, ry, rw, rh, arc, arc));
            } else if (kind == Tool.ELLIPSE) {
                int rx = Math.min(x1, x2), ry = Math.min(y1, y2);
                int rw = Math.max(1, Math.abs(x2 - x1)), rh = Math.max(1, Math.abs(y2 - y1));
                g2.setStroke(new BasicStroke(strokeW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(new Ellipse2D.Double(rx, ry, rw, rh));
            } else if (kind == Tool.ARROW) {
                drawArrow(g2, x1, y1, x2, y2, strokeW);
            }
            g2.dispose();
        }

        @Override public Annotation translate(int dx, int dy) {
            return new ShapeItem(kind, x1 + dx, y1 + dy, x2 + dx, y2 + dy, color, sizeIdx);
        }

        @Override public Annotation rotate90(boolean cw, int oldW, int oldH) {
            Point p1 = rotPt(x1, y1, cw, oldW, oldH);
            Point p2 = rotPt(x2, y2, cw, oldW, oldH);
            return new ShapeItem(kind, p1.x, p1.y, p2.x, p2.y, color, sizeIdx);
        }
    }

    static final class StrokeItem implements Annotation {
        final Tool kind; // PEN or HIGHLIGHT
        final List<Point> points;
        final Color color;
        final int sizeIdx;

        StrokeItem(Tool kind, List<Point> pts, Color color, int sizeIdx) {
            this.kind = kind;
            this.points = Collections.unmodifiableList(new ArrayList<>(pts));
            this.color = color;
            this.sizeIdx = sizeIdx;
        }

        @Override public void paint(Graphics2D g, BufferedImage base, MosaicCache cache, double resScale) {
            if (points.isEmpty()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            setupQuality(g2);
            float w = kind == Tool.HIGHLIGHT
                ? highlightPx(sizeIdx, resScale)
                : strokePx(sizeIdx, resScale);
            if (kind == Tool.HIGHLIGHT) {
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.38f));
                g2.setStroke(new BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            } else {
                g2.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            }
            g2.setColor(color);
            g2.draw(buildSmoothPath(points));
            g2.dispose();
        }

        @Override public Annotation translate(int dx, int dy) {
            List<Point> moved = new ArrayList<>(points.size());
            for (Point p : points) moved.add(new Point(p.x + dx, p.y + dy));
            return new StrokeItem(kind, moved, color, sizeIdx);
        }

        @Override public Annotation rotate90(boolean cw, int oldW, int oldH) {
            List<Point> rot = new ArrayList<>(points.size());
            for (Point p : points) rot.add(rotPt(p.x, p.y, cw, oldW, oldH));
            return new StrokeItem(kind, rot, color, sizeIdx);
        }
    }

    static final class MosaicItem implements Annotation {
        final boolean boxMode;
        final List<Point> points; // size 2 for boxMode, N>=1 for brush
        final int sizeIdx;

        MosaicItem(boolean boxMode, List<Point> pts, int sizeIdx) {
            this.boxMode = boxMode;
            this.points = Collections.unmodifiableList(new ArrayList<>(pts));
            this.sizeIdx = sizeIdx;
        }

        @Override public void paint(Graphics2D g, BufferedImage base, MosaicCache cache, double resScale) {
            if (points.isEmpty() || base == null) return;
            int blockPx = Math.max(6, (int) Math.round((sizeIdx == 0 ? 10 : sizeIdx == 1 ? 16 : 24) * resScale));
            BufferedImage pixelated = cache != null ? cache.get(base, blockPx) : pixelate(base, blockPx);
            int imgW = base.getWidth(), imgH = base.getHeight();
            if (boxMode && points.size() >= 2) {
                Point a = points.get(0), b = points.get(points.size() - 1);
                int rx = Math.max(0, Math.min(a.x, b.x));
                int ry = Math.max(0, Math.min(a.y, b.y));
                int rw = Math.min(imgW - rx, Math.abs(b.x - a.x));
                int rh = Math.min(imgH - ry, Math.abs(b.y - a.y));
                if (rw <= 0 || rh <= 0) return;
                g.drawImage(pixelated, rx, ry, rx + rw, ry + rh, rx, ry, rx + rw, ry + rh, null);
                return;
            }
            float brushW = Math.max(12f, (float) ((sizeIdx == 0 ? 18 : sizeIdx == 1 ? 30 : 46) * resScale));
            int pad = (int) Math.ceil(brushW) + 2;
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
            for (Point p : points) {
                if (p.x < minX) minX = p.x;
                if (p.y < minY) minY = p.y;
                if (p.x > maxX) maxX = p.x;
                if (p.y > maxY) maxY = p.y;
            }
            int bx = Math.max(0, minX - pad), by = Math.max(0, minY - pad);
            int bw = Math.min(imgW - bx, (maxX + pad) - bx);
            int bh = Math.min(imgH - by, (maxY + pad) - by);
            if (bw <= 0 || bh <= 0) return;

            BufferedImage mask = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D mg = mask.createGraphics();
            setupQuality(mg);
            mg.translate(-bx, -by);
            mg.setColor(Color.WHITE);
            mg.setStroke(new BasicStroke(brushW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            mg.draw(buildSmoothPath(points));
            mg.translate(bx, by);
            mg.setComposite(AlphaComposite.SrcIn);
            mg.drawImage(pixelated, 0, 0, bw, bh, bx, by, bx + bw, by + bh, null);
            mg.dispose();
            g.drawImage(mask, bx, by, null);
        }

        @Override public Annotation translate(int dx, int dy) {
            List<Point> moved = new ArrayList<>(points.size());
            for (Point p : points) moved.add(new Point(p.x + dx, p.y + dy));
            return new MosaicItem(boxMode, moved, sizeIdx);
        }

        @Override public Annotation rotate90(boolean cw, int oldW, int oldH) {
            List<Point> rot = new ArrayList<>(points.size());
            for (Point p : points) rot.add(rotPt(p.x, p.y, cw, oldW, oldH));
            return new MosaicItem(boxMode, rot, sizeIdx);
        }
    }

    static final class StepItem implements Annotation {
        final int number;
        final int cx, cy;
        final int tipX, tipY;
        final boolean hasArrow;
        final Color color;
        final int sizeIdx;

        StepItem(int number, int cx, int cy, int tipX, int tipY, boolean hasArrow, Color color, int sizeIdx) {
            this.number = number;
            this.cx = cx; this.cy = cy;
            this.tipX = tipX; this.tipY = tipY;
            this.hasArrow = hasArrow;
            this.color = color;
            this.sizeIdx = sizeIdx;
        }

        @Override public void paint(Graphics2D g, BufferedImage base, MosaicCache cache, double resScale) {
            Graphics2D g2 = (Graphics2D) g.create();
            setupQuality(g2);
            double r = (sizeIdx == 0 ? 12 : sizeIdx == 1 ? 15 : 19) * resScale;
            float strokeW = strokePx(sizeIdx, resScale);

            if (hasArrow) {
                double dx = tipX - cx, dy = tipY - cy;
                double dist = Math.hypot(dx, dy);
                if (dist > r + 6 * resScale) {
                    int sx = (int) Math.round(cx + dx * (r * 0.85) / dist);
                    int sy = (int) Math.round(cy + dy * (r * 0.85) / dist);
                    g2.setColor(color);
                    drawArrow(g2, sx, sy, tipX, tipY, strokeW);
                }
            }

            // Subtle drop shadow
            g2.setColor(new Color(0, 0, 0, 55));
            g2.fill(new Ellipse2D.Double(cx - r, cy - r + Math.max(1.0, 1.5 * resScale), r * 2, r * 2));

            // White outer contrast ring + solid fill
            double ring = Math.max(1.5, 2.0 * resScale);
            g2.setColor(Color.WHITE);
            g2.fill(new Ellipse2D.Double(cx - r - ring, cy - r - ring, (r + ring) * 2, (r + ring) * 2));
            g2.setColor(color);
            g2.fill(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));

            boolean lightFill = (color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114) / 1000 > 185;
            g2.setColor(lightFill ? new Color(29, 33, 41) : Color.WHITE);
            int fontPx = Math.max(10, (int) Math.round(r * (number >= 10 ? 1.05 : 1.22)));
            Font font = new Font("Microsoft YaHei UI", Font.BOLD, fontPx);
            g2.setFont(font);
            String label = String.valueOf(number);
            FontMetrics fm = g2.getFontMetrics();
            int tw = fm.stringWidth(label);
            int ty = (int) Math.round(cy + (fm.getAscent() - fm.getDescent()) / 2.0 - 0.5);
            g2.drawString(label, Math.round(cx - tw / 2.0f), ty);
            g2.dispose();
        }

        @Override public Annotation translate(int dx, int dy) {
            return new StepItem(number, cx + dx, cy + dy, tipX + dx, tipY + dy, hasArrow, color, sizeIdx);
        }

        @Override public Annotation rotate90(boolean cw, int oldW, int oldH) {
            Point c = rotPt(cx, cy, cw, oldW, oldH);
            Point t = rotPt(tipX, tipY, cw, oldW, oldH);
            return new StepItem(number, c.x, c.y, t.x, t.y, hasArrow, color, sizeIdx);
        }
    }

    static final class TextItem implements Annotation {
        final int x, y;
        final String text;
        final Color color;
        final int sizeIdx;

        TextItem(int x, int y, String text, Color color, int sizeIdx) {
            this.x = x; this.y = y;
            this.text = text;
            this.color = color;
            this.sizeIdx = sizeIdx;
        }

        @Override public void paint(Graphics2D g, BufferedImage base, MosaicCache cache, double resScale) {
            if (text == null || text.trim().isEmpty()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            setupQuality(g2);
            int fontPx = Math.max(12, (int) Math.round((sizeIdx == 0 ? 15 : sizeIdx == 1 ? 20 : 27) * resScale));
            Font font = new Font("Microsoft YaHei UI", Font.BOLD, fontPx);
            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();
            String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
            int lineH = fm.getHeight();
            int maxW = 0;
            for (String line : lines) maxW = Math.max(maxW, fm.stringWidth(line));

            int padX = Math.max(6, (int) Math.round(8 * resScale));
            int padY = Math.max(4, (int) Math.round(5 * resScale));
            int boxW = maxW + padX * 2;
            int boxH = lines.length * lineH + padY * 2;
            double arc = Math.max(6, 8 * resScale);

            boolean lightText = (color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114) / 1000 > 195;
            Color pillBg = lightText ? new Color(20, 24, 32, 185) : new Color(255, 255, 255, 215);
            Color pillBorder = new Color(color.getRed(), color.getGreen(), color.getBlue(), 180);

            g2.setColor(pillBg);
            g2.fill(new RoundRectangle2D.Double(x, y, boxW, boxH, arc, arc));
            g2.setColor(pillBorder);
            g2.setStroke(new BasicStroke((float) Math.max(1.0, 1.4 * resScale)));
            g2.draw(new RoundRectangle2D.Double(x, y, boxW, boxH, arc, arc));

            g2.setColor(color);
            int curY = y + padY + fm.getAscent();
            for (String line : lines) {
                g2.drawString(line, x + padX, curY);
                curY += lineH;
            }
            g2.dispose();
        }

        @Override public Annotation translate(int dx, int dy) {
            return new TextItem(x + dx, y + dy, text, color, sizeIdx);
        }

        @Override public Annotation rotate90(boolean cw, int oldW, int oldH) {
            Point p = rotPt(x, y, cw, oldW, oldH);
            return new TextItem(p.x, p.y, text, color, sizeIdx);
        }
    }

    static final class MosaicCache {
        private BufferedImage lastSource;
        private final Map<Integer, BufferedImage> byBlock = new HashMap<>();

        synchronized BufferedImage get(BufferedImage src, int blockPx) {
            if (src != lastSource) {
                lastSource = src;
                byBlock.clear();
            }
            BufferedImage cached = byBlock.get(blockPx);
            if (cached == null) {
                cached = pixelate(src, blockPx);
                byBlock.put(blockPx, cached);
            }
            return cached;
        }

        synchronized void clear() {
            lastSource = null;
            byBlock.clear();
        }
    }

    static BufferedImage pixelate(BufferedImage src, int block) {
        int w = src.getWidth(), h = src.getHeight();
        int b = Math.max(2, block);
        int[] pixels = src.getRGB(0, 0, w, h, null, 0, w);
        int[] out = new int[pixels.length];
        for (int y = 0; y < h; y += b) {
            int bh = Math.min(b, h - y);
            for (int x = 0; x < w; x += b) {
                int bw = Math.min(b, w - x);
                long r = 0, g = 0, bl = 0, a = 0;
                int count = bw * bh;
                for (int dy = 0; dy < bh; dy++) {
                    int row = (y + dy) * w + x;
                    for (int dx = 0; dx < bw; dx++) {
                        int argb = pixels[row + dx];
                        a += (argb >>> 24) & 0xff;
                        r += (argb >>> 16) & 0xff;
                        g += (argb >>> 8) & 0xff;
                        bl += argb & 0xff;
                    }
                }
                int avg = ((int) (a / count) << 24) | ((int) (r / count) << 16) | ((int) (g / count) << 8) | (int) (bl / count);
                for (int dy = 0; dy < bh; dy++) {
                    int row = (y + dy) * w + x;
                    Arrays.fill(out, row, row + bw, avg);
                }
            }
        }
        BufferedImage res = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        res.setRGB(0, 0, w, h, out, 0, w);
        return res;
    }

    private static final class Snapshot {
        final int rotation;
        final Rectangle crop; // null = full oriented image
        final List<Annotation> annotations;
        final int nextStep;

        Snapshot(int rotation, Rectangle crop, List<Annotation> annotations, int nextStep) {
            this.rotation = rotation;
            this.crop = crop == null ? null : new Rectangle(crop);
            this.annotations = new ArrayList<>(annotations);
            this.nextStep = nextStep;
        }
    }

    // ==================== Editor State ====================

    private final Desktop owner;
    private final IntSupplier rotationGetter;
    private final IntConsumer rotationSetter;
    private final Runnable onChanged;

    private BufferedImage sourceImage;
    private int cachedOrientRot = -1;
    private BufferedImage cachedOriented;
    private Rectangle cropRect; // in oriented coordinates
    private final List<Annotation> annotations = new ArrayList<>();
    private final Deque<Snapshot> undoStack = new ArrayDeque<>();
    private final Deque<Snapshot> redoStack = new ArrayDeque<>();
    private final MosaicCache mosaicCache = new MosaicCache();

    Tool activeTool = Tool.NONE;
    Color activeColor = PALETTE[0];
    int activeSizeIdx = 1; // 0=S, 1=M, 2=L
    int nextStepNumber = 1;
    final WatermarkConfig watermark = new WatermarkConfig();
    String deviceMetaLabel = "";
    String captureTimeLabel = "";

    // View zoom: 0 means "Fit to viewport", >0 means explicit zoom percentage (e.g. 100 = 1:1)
    int viewZoomPercent = 0;

    final Canvas canvas;

    ScreenshotEditor(Desktop owner, IntSupplier rotationGetter, IntConsumer rotationSetter, Runnable onChanged) {
        this.owner = owner;
        this.rotationGetter = rotationGetter;
        this.rotationSetter = rotationSetter;
        this.onChanged = onChanged;
        loadWatermarkPrefs();
        this.canvas = new Canvas();
    }

    private void loadWatermarkPrefs() {
        if (owner == null || owner.qa) return;
        watermark.enabled = owner.prefs.getBoolean("screenshot.wm.enabled", false);
        String mode = owner.prefs.get("screenshot.wm.mode", WatermarkMode.TILED.name());
        try { watermark.mode = WatermarkMode.valueOf(mode); } catch (Exception ignored) { watermark.mode = WatermarkMode.TILED; }
        watermark.text = owner.prefs.get("screenshot.wm.text", "内部测试 · 请勿外传");
        watermark.includeDeviceMeta = owner.prefs.getBoolean("screenshot.wm.meta", true);
        watermark.opacityPercent = Math.max(8, Math.min(65, owner.prefs.getInt("screenshot.wm.opacity", 22)));
    }

    void saveWatermarkPrefs() {
        if (owner == null || owner.qa) return;
        owner.prefs.putBoolean("screenshot.wm.enabled", watermark.enabled);
        owner.prefs.put("screenshot.wm.mode", watermark.mode.name());
        owner.prefs.put("screenshot.wm.text", watermark.text);
        owner.prefs.putBoolean("screenshot.wm.meta", watermark.includeDeviceMeta);
        owner.prefs.putInt("screenshot.wm.opacity", watermark.opacityPercent);
    }

    void setSourceImage(BufferedImage image, String metaLabel) {
        canvas.cancelInlineText(false);
        canvas.pendingCrop = null;
        this.sourceImage = image;
        this.cachedOriented = null;
        this.cachedOrientRot = -1;
        this.cropRect = null;
        this.annotations.clear();
        this.undoStack.clear();
        this.redoStack.clear();
        this.mosaicCache.clear();
        this.nextStepNumber = 1;
        this.deviceMetaLabel = metaLabel == null ? "" : metaLabel;
        this.captureTimeLabel = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
        canvas.revalidate();
        canvas.repaint();
    }

    boolean hasImage() { return sourceImage != null; }
    boolean canUndo() { return !undoStack.isEmpty(); }
    boolean canRedo() { return !redoStack.isEmpty(); }
    boolean hasEdits() { return !annotations.isEmpty() || cropRect != null; }
    int annotationCount() { return annotations.size(); }
    Rectangle currentCrop() { return cropRect == null ? null : new Rectangle(cropRect); }

    void selectTool(Tool tool) {
        if (tool == null) tool = Tool.NONE;
        if (activeTool == Tool.TEXT && tool != Tool.TEXT) canvas.commitInlineText();
        if (activeTool == Tool.CROP && tool != Tool.CROP) canvas.pendingCrop = null;
        activeTool = tool;
        if (tool == Tool.HIGHLIGHT && activeColor.equals(PALETTE[0])) {
            activeColor = PALETTE[2]; // auto-pick fluorescent yellow when switching from default red
        }
        canvas.updateCursor();
        canvas.repaint();
        notifyChanged();
    }

    private void pushUndo() {
        undoStack.push(new Snapshot(rotationGetter.getAsInt(), cropRect, annotations, nextStepNumber));
        while (undoStack.size() > 60) undoStack.removeLast();
        redoStack.clear();
    }

    void undo() {
        canvas.commitInlineText();
        if (canvas.pendingCrop != null) {
            canvas.pendingCrop = null;
            canvas.repaint();
            notifyChanged();
            return;
        }
        if (undoStack.isEmpty()) return;
        redoStack.push(new Snapshot(rotationGetter.getAsInt(), cropRect, annotations, nextStepNumber));
        restore(undoStack.pop());
    }

    void redo() {
        canvas.commitInlineText();
        if (redoStack.isEmpty()) return;
        undoStack.push(new Snapshot(rotationGetter.getAsInt(), cropRect, annotations, nextStepNumber));
        restore(redoStack.pop());
    }

    private void restore(Snapshot snap) {
        rotationSetter.accept(snap.rotation);
        this.cropRect = snap.crop == null ? null : new Rectangle(snap.crop);
        this.annotations.clear();
        this.annotations.addAll(snap.annotations);
        this.nextStepNumber = snap.nextStep;
        this.mosaicCache.clear();
        canvas.pendingCrop = null;
        canvas.revalidate();
        canvas.repaint();
        notifyChanged();
    }

    void clearAnnotations() {
        canvas.cancelInlineText(false);
        canvas.pendingCrop = null;
        if (annotations.isEmpty() && cropRect == null) return;
        pushUndo();
        annotations.clear();
        cropRect = null;
        nextStepNumber = 1;
        mosaicCache.clear();
        canvas.revalidate();
        canvas.repaint();
        notifyChanged();
    }

    void rotate(boolean clockwise) {
        canvas.commitInlineText();
        canvas.pendingCrop = null;
        int oldRot = rotationGetter.getAsInt();
        int newRot = (oldRot + (clockwise ? 1 : 3)) % 4;
        if (sourceImage != null && (!annotations.isEmpty() || cropRect != null)) {
            pushUndo();
            BufferedImage oldOriented = orientedSource(oldRot);
            int fullOldW = oldOriented.getWidth(), fullOldH = oldOriented.getHeight();
            int baseOldW = cropRect != null ? cropRect.width : fullOldW;
            int baseOldH = cropRect != null ? cropRect.height : fullOldH;
            List<Annotation> rotatedList = new ArrayList<>(annotations.size());
            for (Annotation a : annotations) {
                rotatedList.add(a.rotate90(clockwise, baseOldW, baseOldH));
            }
            annotations.clear();
            annotations.addAll(rotatedList);
            if (cropRect != null) {
                if (clockwise) {
                    cropRect = new Rectangle(fullOldH - (cropRect.y + cropRect.height), cropRect.x, cropRect.height, cropRect.width);
                } else {
                    cropRect = new Rectangle(cropRect.y, fullOldW - (cropRect.x + cropRect.width), cropRect.height, cropRect.width);
                }
            }
        }
        rotationSetter.accept(newRot);
        mosaicCache.clear();
        canvas.revalidate();
        canvas.repaint();
        notifyChanged();
    }

    void addAnnotation(Annotation item) {
        if (item == null || sourceImage == null) return;
        pushUndo();
        annotations.add(item);
        if (item instanceof StepItem) {
            nextStepNumber = Math.max(nextStepNumber, ((StepItem) item).number + 1);
        }
        canvas.repaint();
        notifyChanged();
    }

    boolean applyCrop(Rectangle rectInBase) {
        if (sourceImage == null || rectInBase == null) return false;
        BufferedImage base = currentBaseImage();
        Rectangle clamped = rectInBase.intersection(new Rectangle(0, 0, base.getWidth(), base.getHeight()));
        if (clamped.width < 12 || clamped.height < 12) return false;
        if (clamped.width == base.getWidth() && clamped.height == base.getHeight()) {
            canvas.pendingCrop = null;
            canvas.repaint();
            return false;
        }
        pushUndo();
        int ox = cropRect == null ? 0 : cropRect.x;
        int oy = cropRect == null ? 0 : cropRect.y;
        cropRect = new Rectangle(ox + clamped.x, oy + clamped.y, clamped.width, clamped.height);
        if (!annotations.isEmpty()) {
            List<Annotation> shifted = new ArrayList<>(annotations.size());
            for (Annotation a : annotations) shifted.add(a.translate(-clamped.x, -clamped.y));
            annotations.clear();
            annotations.addAll(shifted);
        }
        mosaicCache.clear();
        canvas.pendingCrop = null;
        if (activeTool == Tool.CROP) activeTool = Tool.NONE;
        canvas.updateCursor();
        canvas.revalidate();
        canvas.repaint();
        notifyChanged();
        return true;
    }

    // ==================== Rendering Pipeline ====================

    private BufferedImage orientedSource(int rot) {
        if (sourceImage == null) return null;
        rot = ((rot % 4) + 4) % 4;
        if (cachedOriented != null && cachedOrientRot == rot) return cachedOriented;
        if (rot == 0) {
            cachedOriented = sourceImage;
            cachedOrientRot = 0;
            return sourceImage;
        }
        int sw = sourceImage.getWidth(), sh = sourceImage.getHeight();
        int w = (rot & 1) == 0 ? sw : sh;
        int h = (rot & 1) == 0 ? sh : sw;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        if (rot == 1) { g.translate(w, 0); g.rotate(Math.PI / 2); }
        else if (rot == 2) { g.translate(w, h); g.rotate(Math.PI); }
        else if (rot == 3) { g.translate(0, h); g.rotate(-Math.PI / 2); }
        g.drawImage(sourceImage, 0, 0, null);
        g.dispose();
        cachedOriented = out;
        cachedOrientRot = rot;
        return out;
    }

    /** Full-resolution oriented & cropped base image (before vector annotations). */
    BufferedImage currentBaseImage() {
        BufferedImage oriented = orientedSource(rotationGetter.getAsInt());
        if (oriented == null) return null;
        if (cropRect == null) return oriented;
        Rectangle r = cropRect.intersection(new Rectangle(0, 0, oriented.getWidth(), oriented.getHeight()));
        if (r.width <= 0 || r.height <= 0) return oriented;
        if (r.x == 0 && r.y == 0 && r.width == oriented.getWidth() && r.height == oriented.getHeight()) return oriented;
        BufferedImage sub = new BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sub.createGraphics();
        g.drawImage(oriented, 0, 0, r.width, r.height, r.x, r.y, r.x + r.width, r.y + r.height, null);
        g.dispose();
        return sub;
    }

    /** Clean image for OCR: oriented + cropped + mosaic redaction applied, without arrows/watermarks obscuring text. */
    BufferedImage renderForOcr() {
        BufferedImage base = currentBaseImage();
        if (base == null) return null;
        boolean hasMosaic = false;
        for (Annotation a : annotations) if (a instanceof MosaicItem) { hasMosaic = true; break; }
        if (!hasMosaic) return base;
        BufferedImage out = new BufferedImage(base.getWidth(), base.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(base, 0, 0, null);
        double resScale = resolutionScale(base.getWidth(), base.getHeight());
        for (Annotation a : annotations) {
            if (a instanceof MosaicItem) a.paint(g, base, mosaicCache, resScale);
        }
        g.dispose();
        return out;
    }

    /** Renders full-resolution composited image (base + annotations + optional live drag + watermark), scaled to percent and clipped to decorationIndex. */
    BufferedImage renderOutput(int percent, int decorationIndex) {
        BufferedImage base = currentBaseImage();
        if (base == null) throw new IllegalStateException("截图尚未完成");
        int w = base.getWidth(), h = base.getHeight();
        boolean plainFastPath = annotations.isEmpty() && !watermark.enabled && decorationIndex == 0 && percent == 100 && cropRect == null && rotationGetter.getAsInt() == 0;
        if (plainFastPath) {
            BufferedImage copy = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D cg = copy.createGraphics();
            cg.drawImage(base, 0, 0, null);
            cg.dispose();
            return copy;
        }

        // Composite at native resolution first so annotations & watermark stay crisp
        BufferedImage full = renderFullComposite(base, null);
        int outW = Math.max(1, w * percent / 100);
        int outH = Math.max(1, h * percent / 100);
        if (outW == w && outH == h && decorationIndex == 0) {
            return full;
        }
        BufferedImage out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        setupQuality(g);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.scale(outW / (double) w, outH / (double) h);
        if (decorationIndex == 1) {
            double arc = Math.min(w, h) * 0.055;
            g.setClip(new RoundRectangle2D.Double(0, 0, w, h, arc, arc));
        } else if (decorationIndex == 2) {
            g.setClip(new Ellipse2D.Double(0, 0, w, h));
        }
        g.drawImage(full, 0, 0, null);
        g.dispose();
        return out;
    }

    BufferedImage renderFullComposite(BufferedImage base, Annotation previewItem) {
        int w = base.getWidth(), h = base.getHeight();
        BufferedImage full = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = full.createGraphics();
        setupQuality(g);
        g.drawImage(base, 0, 0, null);
        double resScale = resolutionScale(w, h);
        for (Annotation a : annotations) {
            a.paint(g, base, mosaicCache, resScale);
        }
        if (previewItem != null) {
            previewItem.paint(g, base, mosaicCache, resScale);
        }
        if (watermark.enabled) {
            paintWatermark(g, w, h, resScale);
        }
        g.dispose();
        return full;
    }

    private void paintWatermark(Graphics2D g, int w, int h, double resScale) {
        String custom = watermark.text == null ? "" : watermark.text.trim();
        String meta = watermark.includeDeviceMeta ? buildMetaLine() : "";
        if (custom.isEmpty() && meta.isEmpty()) return;

        Graphics2D g2 = (Graphics2D) g.create();
        setupQuality(g2);
        float alpha = Math.max(0.06f, Math.min(0.75f, watermark.opacityPercent / 100.0f));

        if (watermark.mode == WatermarkMode.CORNER) {
            String line1 = custom;
            String line2 = meta;
            if (line1.isEmpty()) { line1 = line2; line2 = ""; }
            int fontPx = Math.max(11, (int) Math.round(13 * resScale));
            Font f1 = new Font("Microsoft YaHei UI", Font.BOLD, fontPx);
            Font f2 = new Font("Microsoft YaHei UI", Font.PLAIN, Math.max(10, fontPx - 2));
            g2.setFont(f1);
            FontMetrics fm1 = g2.getFontMetrics();
            g2.setFont(f2);
            FontMetrics fm2 = g2.getFontMetrics();
            int tw = fm1.stringWidth(line1);
            if (!line2.isEmpty()) tw = Math.max(tw, fm2.stringWidth(line2));
            int padX = Math.max(8, (int) Math.round(10 * resScale));
            int padY = Math.max(5, (int) Math.round(6 * resScale));
            int boxW = tw + padX * 2;
            int boxH = fm1.getHeight() + (line2.isEmpty() ? 0 : fm2.getHeight() + 2) + padY * 2;
            int margin = Math.max(8, (int) Math.round(12 * resScale));
            int bx = Math.max(4, w - boxW - margin);
            int by = Math.max(4, h - boxH - margin);
            double arc = Math.max(6, 8 * resScale);

            float bgAlpha = Math.min(0.85f, Math.max(0.45f, alpha * 2.4f));
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, bgAlpha));
            g2.setColor(new Color(20, 24, 33));
            g2.fill(new RoundRectangle2D.Double(bx, by, boxW, boxH, arc, arc));

            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(0.96f, bgAlpha + 0.15f)));
            g2.setColor(Color.WHITE);
            g2.setFont(f1);
            int cy = by + padY + fm1.getAscent();
            g2.drawString(line1, bx + padX, cy);
            if (!line2.isEmpty()) {
                g2.setColor(new Color(210, 220, 235));
                g2.setFont(f2);
                g2.drawString(line2, bx + padX, cy + fm2.getHeight() + 2);
            }
        } else {
            String fullText = custom.isEmpty() ? meta : (meta.isEmpty() ? custom : custom + "  ·  " + meta);
            int fontPx = Math.max(13, (int) Math.round(18 * resScale));
            Font font = new Font("Microsoft YaHei UI", Font.BOLD, fontPx);
            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();
            int stepX = Math.max(140, fm.stringWidth(fullText) + (int) Math.round(90 * resScale));
            int stepY = Math.max(80, (int) Math.round(115 * resScale));
            int diag = (int) Math.ceil(Math.hypot(w, h));

            g2.translate(w / 2.0, h / 2.0);
            g2.rotate(Math.toRadians(-26));
            int rowIdx = 0;
            for (int y = -diag; y <= diag; y += stepY, rowIdx++) {
                int offset = (rowIdx & 1) == 1 ? stepX / 2 : 0;
                for (int x = -diag + offset; x <= diag; x += stepX) {
                    // Dual shadow+fill so watermark stays visible on both white and dark UIs
                    g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha * 0.55f));
                    g2.setColor(Color.WHITE);
                    g2.drawString(fullText, x + 1, y + 1);
                    g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
                    g2.setColor(new Color(35, 42, 56));
                    g2.drawString(fullText, x, y);
                }
            }
        }
        g2.dispose();
    }

    String buildMetaLine() {
        StringBuilder sb = new StringBuilder();
        if (!deviceMetaLabel.isEmpty()) sb.append(deviceMetaLabel);
        if (!captureTimeLabel.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(captureTimeLabel);
        }
        return sb.toString();
    }

    private void notifyChanged() {
        if (onChanged != null) onChanged.run();
    }

    // ==================== Geometry & Drawing Helpers ====================

    static double resolutionScale(int w, int h) {
        int shortSide = Math.max(1, Math.min(w, h));
        return Math.max(0.75, Math.min(3.2, shortSide / 540.0));
    }

    static float strokePx(int sizeIdx, double resScale) {
        double base = sizeIdx == 0 ? 2.2 : sizeIdx == 1 ? 3.8 : 6.2;
        return (float) Math.max(1.5, base * resScale);
    }

    static float highlightPx(int sizeIdx, double resScale) {
        double base = sizeIdx == 0 ? 12.0 : sizeIdx == 1 ? 20.0 : 30.0;
        return (float) Math.max(8.0, base * resScale);
    }

    static void setupQuality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    static void drawArrow(Graphics2D g2, int x1, int y1, int x2, int y2, float strokeW) {
        double dx = x2 - x1, dy = y2 - y1;
        double len = Math.hypot(dx, dy);
        if (len < 2) return;
        double angle = Math.atan2(dy, dx);
        double headLen = Math.min(len * 0.65, Math.max(12.0, strokeW * 4.4));
        double headAngle = Math.toRadians(27);

        double leftX = x2 - headLen * Math.cos(angle - headAngle);
        double leftY = y2 - headLen * Math.sin(angle - headAngle);
        double rightX = x2 - headLen * Math.cos(angle + headAngle);
        double rightY = y2 - headLen * Math.sin(angle + headAngle);
        double neckX = x2 - headLen * 0.72 * Math.cos(angle);
        double neckY = y2 - headLen * 0.72 * Math.sin(angle);

        g2.setStroke(new BasicStroke(strokeW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new Line2D.Double(x1, y1, neckX, neckY));

        Path2D head = new Path2D.Double();
        head.moveTo(x2, y2);
        head.lineTo(leftX, leftY);
        head.lineTo(neckX, neckY);
        head.lineTo(rightX, rightY);
        head.closePath();
        g2.fill(head);
    }

    static Path2D buildSmoothPath(List<Point> pts) {
        Path2D path = new Path2D.Double();
        Point first = pts.get(0);
        path.moveTo(first.x, first.y);
        if (pts.size() == 1) {
            path.lineTo(first.x + 0.1, first.y + 0.1);
            return path;
        }
        if (pts.size() == 2) {
            Point second = pts.get(1);
            path.lineTo(second.x, second.y);
            return path;
        }
        for (int i = 1; i < pts.size() - 1; i++) {
            Point curr = pts.get(i);
            Point next = pts.get(i + 1);
            double midX = (curr.x + next.x) / 2.0;
            double midY = (curr.y + next.y) / 2.0;
            path.quadTo(curr.x, curr.y, midX, midY);
        }
        Point last = pts.get(pts.size() - 1);
        path.lineTo(last.x, last.y);
        return path;
    }

    static Point rotPt(int x, int y, boolean cw, int oldW, int oldH) {
        return cw ? new Point(oldH - y, x) : new Point(y, oldW - x);
    }

    // ==================== Interactive Canvas ====================

    final class Canvas extends JPanel {
        private Point dragStartImg;
        private Point dragCurrImg;
        private boolean dragShift;
        private final List<Point> dragPoints = new ArrayList<>();
        Rectangle pendingCrop; // in base image coordinates
        private Point panStartScreen;
        private Point panStartView;

        // Inline text input popup inside canvas
        private final JPanel inlineBox = new JPanel(new BorderLayout(4, 4));
        private final JTextArea inlineArea = new JTextArea(2, 16);
        private Point inlineImgPos;

        // Floating crop confirmation bar
        private final JPanel cropBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));

        Canvas() {
            super(null);
            setBackground(new Color(240, 242, 246));
            setOpaque(true);
            setFocusable(true);

            buildInlineTextOverlay();
            buildCropBar();

            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { onMousePressed(e); }
                @Override public void mouseDragged(MouseEvent e) { onMouseDragged(e); }
                @Override public void mouseReleased(MouseEvent e) { onMouseReleased(e); }
                @Override public void mouseWheelMoved(MouseWheelEvent e) { onMouseWheel(e); }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
        }

        private void buildInlineTextOverlay() {
            inlineBox.setBackground(Color.WHITE);
            inlineBox.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(22, 93, 255), 2, true),
                new EmptyBorder(4, 6, 4, 6)));
            inlineArea.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 14));
            inlineArea.setLineWrap(true);
            inlineArea.setWrapStyleWord(true);
            inlineArea.setBorder(new EmptyBorder(2, 2, 2, 2));

            inlineArea.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.CTRL_DOWN_MASK), "commit-text");
            inlineArea.getActionMap().put("commit-text", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { commitInlineText(); }
            });
            inlineArea.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancel-text");
            inlineArea.getActionMap().put("cancel-text", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { cancelInlineText(true); }
            });

            JPanel bar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            bar.setOpaque(false);
            JLabel hint = new JLabel("Ctrl+Enter 确认");
            hint.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            hint.setForeground(Desktop.MUTED);
            JButton ok = smallBtn("确认", () -> commitInlineText());
            JButton cancel = smallBtn("取消", () -> cancelInlineText(true));
            bar.add(hint);
            bar.add(cancel);
            bar.add(ok);

            inlineBox.add(new JScrollPane(inlineArea), BorderLayout.CENTER);
            inlineBox.add(bar, BorderLayout.SOUTH);
            inlineBox.setVisible(false);
            add(inlineBox);
        }

        private void buildCropBar() {
            cropBar.setBackground(new Color(29, 33, 41, 235));
            cropBar.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
            JButton applyBtn = smallBtn("确认裁剪 (Enter)", () -> {
                if (pendingCrop != null) applyCrop(pendingCrop);
            });
            JButton cancelBtn = smallBtn("取消 (Esc)", () -> {
                pendingCrop = null;
                cropBar.setVisible(false);
                repaint();
            });
            cropBar.add(applyBtn);
            cropBar.add(cancelBtn);
            cropBar.setVisible(false);
            add(cropBar);
        }

        private JButton smallBtn(String text, Runnable action) {
            JButton b = new JButton(text);
            b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            b.setMargin(new Insets(1, 7, 1, 7));
            b.setFocusPainted(false);
            b.addActionListener(e -> action.run());
            return b;
        }

        void updateCursor() {
            if (activeTool == Tool.NONE) setCursor(Cursor.getDefaultCursor());
            else if (activeTool == Tool.TEXT) setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
            else setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        }

        double currentDisplayScale() {
            BufferedImage base = currentBaseImage();
            if (base == null) return 1.0;
            if (viewZoomPercent > 0) return viewZoomPercent / 100.0;
            Container p = getParent();
            int vw = p instanceof JViewport ? p.getWidth() : getWidth();
            int vh = p instanceof JViewport ? p.getHeight() : getHeight();
            if (vw <= 40 || vh <= 40) { vw = 880; vh = 620; }
            double sx = (vw - 36.0) / Math.max(1, base.getWidth());
            double sy = (vh - 36.0) / Math.max(1, base.getHeight());
            return Math.max(0.12, Math.min(1.0, Math.min(sx, sy)));
        }

        Rectangle imageBoundsOnCanvas() {
            BufferedImage base = currentBaseImage();
            if (base == null) return new Rectangle(0, 0, 0, 0);
            double s = currentDisplayScale();
            int dw = Math.max(1, (int) Math.round(base.getWidth() * s));
            int dh = Math.max(1, (int) Math.round(base.getHeight() * s));
            int cw = Math.max(getWidth(), dw + 32);
            int ch = Math.max(getHeight(), dh + 32);
            int x = (cw - dw) / 2;
            int y = (ch - dh) / 2;
            return new Rectangle(x, y, dw, dh);
        }

        @Override public Dimension getPreferredSize() {
            BufferedImage base = currentBaseImage();
            if (base == null) return new Dimension(640, 420);
            double s = currentDisplayScale();
            int dw = Math.max(1, (int) Math.round(base.getWidth() * s));
            int dh = Math.max(1, (int) Math.round(base.getHeight() * s));
            return new Dimension(dw + 32, dh + 32);
        }

        @Override public void doLayout() {
            if (inlineBox.isVisible() && inlineImgPos != null) {
                Point sp = imageToScreen(inlineImgPos.x, inlineImgPos.y);
                int w = 230, h = 96;
                int x = Math.max(4, Math.min(Math.max(4, getWidth() - w - 4), sp.x));
                int y = Math.max(4, Math.min(Math.max(4, getHeight() - h - 4), sp.y));
                inlineBox.setBounds(x, y, w, h);
            }
            if (pendingCrop != null && pendingCrop.width >= 12 && pendingCrop.height >= 12) {
                Point br = imageToScreen(pendingCrop.x + pendingCrop.width, pendingCrop.y + pendingCrop.height);
                Dimension pref = cropBar.getPreferredSize();
                int x = Math.max(6, Math.min(Math.max(6, getWidth() - pref.width - 6), br.x - pref.width));
                int y = br.y + 6;
                if (y + pref.height > getHeight() - 4) y = Math.max(4, br.y - pref.height - 6);
                cropBar.setBounds(x, y, pref.width, pref.height);
                cropBar.setVisible(true);
            } else {
                cropBar.setVisible(false);
            }
        }

        Point screenToImage(Point sp, boolean clamp) {
            BufferedImage base = currentBaseImage();
            if (base == null) return new Point(0, 0);
            Rectangle r = imageBoundsOnCanvas();
            if (r.width <= 0 || r.height <= 0) return new Point(0, 0);
            double ix = (sp.x - r.x) * (base.getWidth() / (double) r.width);
            double iy = (sp.y - r.y) * (base.getHeight() / (double) r.height);
            int x = (int) Math.round(ix), y = (int) Math.round(iy);
            if (clamp) {
                x = Math.max(0, Math.min(base.getWidth(), x));
                y = Math.max(0, Math.min(base.getHeight(), y));
            }
            return new Point(x, y);
        }

        Point imageToScreen(int ix, int iy) {
            BufferedImage base = currentBaseImage();
            if (base == null) return new Point(0, 0);
            Rectangle r = imageBoundsOnCanvas();
            int sx = r.x + (int) Math.round(ix * (r.width / (double) Math.max(1, base.getWidth())));
            int sy = r.y + (int) Math.round(iy * (r.height / (double) Math.max(1, base.getHeight())));
            return new Point(sx, sy);
        }

        private void onMouseWheel(MouseWheelEvent e) {
            if (!e.isControlDown() || sourceImage == null) {
                if (getParent() != null) getParent().dispatchEvent(SwingUtilities.convertMouseEvent(this, e, getParent()));
                return;
            }
            int current = viewZoomPercent > 0 ? viewZoomPercent : (int) Math.round(currentDisplayScale() * 100);
            int delta = e.getWheelRotation() < 0 ? 15 : -15;
            viewZoomPercent = Math.max(15, Math.min(300, current + delta));
            revalidate();
            repaint();
            notifyChanged();
            e.consume();
        }

        private void onMousePressed(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e) || sourceImage == null) return;
            requestFocusInWindow();
            if (inlineBox.isVisible()) {
                commitInlineText();
                if (activeTool == Tool.TEXT) return;
            }
            Rectangle r = imageBoundsOnCanvas();
            if (activeTool == Tool.NONE) {
                if (getParent() instanceof JViewport) {
                    panStartScreen = e.getLocationOnScreen();
                    panStartView = ((JViewport) getParent()).getViewPosition();
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
                return;
            }
            if (!r.contains(e.getPoint()) && activeTool != Tool.CROP) return;
            Point ip = screenToImage(e.getPoint(), true);
            if (activeTool == Tool.TEXT) {
                openInlineText(ip);
                return;
            }
            dragStartImg = ip;
            dragCurrImg = ip;
            dragShift = e.isShiftDown();
            dragPoints.clear();
            dragPoints.add(ip);
            if (activeTool == Tool.CROP) {
                pendingCrop = null;
                cropBar.setVisible(false);
            }
            repaint();
        }

        private void onMouseDragged(MouseEvent e) {
            if (sourceImage == null) return;
            if (activeTool == Tool.NONE && panStartScreen != null && getParent() instanceof JViewport) {
                JViewport vp = (JViewport) getParent();
                Point now = e.getLocationOnScreen();
                int nx = Math.max(0, Math.min(Math.max(0, getWidth() - vp.getWidth()), panStartView.x - (now.x - panStartScreen.x)));
                int ny = Math.max(0, Math.min(Math.max(0, getHeight() - vp.getHeight()), panStartView.y - (now.y - panStartScreen.y)));
                vp.setViewPosition(new Point(nx, ny));
                return;
            }
            if (dragStartImg == null) return;
            dragShift = e.isShiftDown();
            Point ip = screenToImage(e.getPoint(), true);
            dragCurrImg = constrainPoint(dragStartImg, ip, activeTool, dragShift);
            if (activeTool == Tool.PEN || activeTool == Tool.HIGHLIGHT || (activeTool == Tool.MOSAIC && !dragShift)) {
                if (activeTool == Tool.HIGHLIGHT && dragShift) {
                    dragPoints.clear();
                    dragPoints.add(dragStartImg);
                    dragPoints.add(new Point(ip.x, dragStartImg.y));
                } else {
                    Point last = dragPoints.get(dragPoints.size() - 1);
                    if (last.distance(ip) >= 2.0) dragPoints.add(ip);
                }
            } else if (activeTool == Tool.CROP) {
                pendingCrop = normalizedRect(dragStartImg, dragCurrImg);
                doLayout();
            }
            repaint();
        }

        private void onMouseReleased(MouseEvent e) {
            if (activeTool == Tool.NONE) {
                panStartScreen = null;
                panStartView = null;
                updateCursor();
                return;
            }
            if (dragStartImg == null || sourceImage == null) return;
            dragShift = e.isShiftDown();
            Point ip = screenToImage(e.getPoint(), true);
            dragCurrImg = constrainPoint(dragStartImg, ip, activeTool, dragShift);

            if (activeTool == Tool.CROP) {
                Rectangle cr = normalizedRect(dragStartImg, dragCurrImg);
                pendingCrop = (cr.width >= 12 && cr.height >= 12) ? cr : null;
                dragStartImg = null;
                dragCurrImg = null;
                doLayout();
                repaint();
                notifyChanged();
                return;
            }

            Annotation built = buildLiveAnnotation();
            dragStartImg = null;
            dragCurrImg = null;
            dragPoints.clear();
            if (built != null) {
                addAnnotation(built);
            } else {
                repaint();
            }
        }

        private Point constrainPoint(Point start, Point curr, Tool tool, boolean shift) {
            if (!shift) return curr;
            int dx = curr.x - start.x, dy = curr.y - start.y;
            if (tool == Tool.RECT || tool == Tool.ELLIPSE) {
                int side = Math.max(Math.abs(dx), Math.abs(dy));
                return new Point(start.x + (dx < 0 ? -side : side), start.y + (dy < 0 ? -side : side));
            }
            if (tool == Tool.ARROW) {
                double dist = Math.hypot(dx, dy);
                double snapped = Math.round(Math.atan2(dy, dx) / (Math.PI / 4.0)) * (Math.PI / 4.0);
                return new Point((int) Math.round(start.x + dist * Math.cos(snapped)),
                    (int) Math.round(start.y + dist * Math.sin(snapped)));
            }
            return curr;
        }

        private Annotation buildLiveAnnotation() {
            if (dragStartImg == null || dragCurrImg == null) return null;
            switch (activeTool) {
                case RECT:
                case ELLIPSE:
                    if (Math.abs(dragCurrImg.x - dragStartImg.x) < 3 && Math.abs(dragCurrImg.y - dragStartImg.y) < 3) return null;
                    return new ShapeItem(activeTool, dragStartImg.x, dragStartImg.y, dragCurrImg.x, dragCurrImg.y, activeColor, activeSizeIdx);
                case ARROW:
                    if (dragStartImg.distance(dragCurrImg) < 5) return null;
                    return new ShapeItem(Tool.ARROW, dragStartImg.x, dragStartImg.y, dragCurrImg.x, dragCurrImg.y, activeColor, activeSizeIdx);
                case PEN:
                case HIGHLIGHT:
                    if (dragPoints.isEmpty()) return null;
                    return new StrokeItem(activeTool, dragPoints, activeColor, activeSizeIdx);
                case MOSAIC:
                    if (dragShift) {
                        if (Math.abs(dragCurrImg.x - dragStartImg.x) < 4 || Math.abs(dragCurrImg.y - dragStartImg.y) < 4) return null;
                        return new MosaicItem(true, Arrays.asList(dragStartImg, dragCurrImg), activeSizeIdx);
                    }
                    return dragPoints.isEmpty() ? null : new MosaicItem(false, dragPoints, activeSizeIdx);
                case STEP:
                    boolean arrow = dragStartImg.distance(dragCurrImg) >= 16;
                    return new StepItem(nextStepNumber, dragStartImg.x, dragStartImg.y, dragCurrImg.x, dragCurrImg.y, arrow, activeColor, activeSizeIdx);
                default:
                    return null;
            }
        }

        void openInlineText(Point imgPos) {
            inlineImgPos = imgPos;
            inlineArea.setText("");
            inlineArea.setForeground(activeColor.equals(Color.WHITE) ? new Color(29, 33, 41) : activeColor);
            inlineBox.setVisible(true);
            doLayout();
            inlineArea.requestFocusInWindow();
            repaint();
        }

        void commitInlineText() {
            if (!inlineBox.isVisible()) return;
            String txt = inlineArea.getText();
            Point pos = inlineImgPos;
            inlineBox.setVisible(false);
            inlineImgPos = null;
            if (pos != null && txt != null && !txt.trim().isEmpty()) {
                addAnnotation(new TextItem(pos.x, pos.y, txt.trim(), activeColor, activeSizeIdx));
            } else {
                repaint();
            }
        }

        void cancelInlineText(boolean refocus) {
            if (!inlineBox.isVisible()) return;
            inlineBox.setVisible(false);
            inlineImgPos = null;
            if (refocus) requestFocusInWindow();
            repaint();
        }

        private Rectangle normalizedRect(Point a, Point b) {
            int x = Math.min(a.x, b.x), y = Math.min(a.y, b.y);
            return new Rectangle(x, y, Math.abs(b.x - a.x), Math.abs(b.y - a.y));
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            setupQuality(g2);

            BufferedImage base = currentBaseImage();
            if (base == null) {
                g2.setColor(Desktop.MUTED);
                g2.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 14));
                String msg = "正在等待设备截图画面…";
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(msg, (getWidth() - fm.stringWidth(msg)) / 2, getHeight() / 2);
                g2.dispose();
                return;
            }

            Rectangle r = imageBoundsOnCanvas();
            // Subtle drop shadow card around screenshot
            g2.setColor(new Color(15, 23, 42, 24));
            g2.fillRoundRect(r.x - 2, r.y + 2, r.width + 4, r.height + 4, 8, 8);

            Annotation live = (activeTool != Tool.CROP && dragStartImg != null) ? buildLiveAnnotation() : null;
            BufferedImage composited = renderFullComposite(base, live);

            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(composited, r.x, r.y, r.width, r.height, null);
            g2.setColor(new Color(203, 213, 225));
            g2.drawRect(r.x - 1, r.y - 1, r.width + 1, r.height + 1);

            // Crop dimming mask & dashed selection box
            if (pendingCrop != null && pendingCrop.width > 0 && pendingCrop.height > 0) {
                Point tl = imageToScreen(pendingCrop.x, pendingCrop.y);
                Point br = imageToScreen(pendingCrop.x + pendingCrop.width, pendingCrop.y + pendingCrop.height);
                Rectangle sr = new Rectangle(tl.x, tl.y, Math.max(1, br.x - tl.x), Math.max(1, br.y - tl.y));

                Area mask = new Area(r);
                mask.subtract(new Area(sr));
                g2.setColor(new Color(0, 0, 0, 125));
                g2.fill(mask);

                g2.setColor(new Color(22, 93, 255));
                g2.setStroke(new BasicStroke(1.8f));
                g2.draw(sr);
                g2.setColor(Color.WHITE);
                g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{4f, 4f}, 0f));
                g2.draw(sr);

                // Dimension badge
                String dim = pendingCrop.width + " × " + pendingCrop.height + " px";
                g2.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
                FontMetrics fm = g2.getFontMetrics();
                int bw = fm.stringWidth(dim) + 12, bh = fm.getHeight() + 4;
                int bx = sr.x, by = sr.y - bh - 4;
                if (by < r.y + 2) by = sr.y + 4;
                g2.setColor(new Color(22, 93, 255, 225));
                g2.fillRoundRect(bx, by, bw, bh, 6, 6);
                g2.setColor(Color.WHITE);
                g2.drawString(dim, bx + 6, by + 2 + fm.getAscent());
            }
            g2.dispose();
        }
    }

    // ==================== Crisp Vector Icons for Toolbar ====================

    static Icon icon(String kind, Color tint) {
        return new ToolVectorIcon(kind, tint);
    }

    static Icon colorSwatch(Color c, boolean selected) {
        return new Icon() {
            @Override public int getIconWidth() { return 18; }
            @Override public int getIconHeight() { return 18; }
            @Override public void paintIcon(Component comp, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                setupQuality(g2);
                if (selected) {
                    g2.setColor(new Color(22, 93, 255));
                    g2.setStroke(new BasicStroke(2f));
                    g2.drawOval(x + 1, y + 1, 16, 16);
                }
                g2.setColor(c);
                g2.fillOval(x + 3, y + 3, 12, 12);
                g2.setColor(new Color(0, 0, 0, 45));
                g2.setStroke(new BasicStroke(1f));
                g2.drawOval(x + 3, y + 3, 12, 12);
                g2.dispose();
            }
        };
    }

    private static final class ToolVectorIcon implements Icon {
        private final String kind;
        private final Color tint;

        ToolVectorIcon(String kind, Color tint) {
            this.kind = kind;
            this.tint = tint;
        }

        @Override public int getIconWidth() { return 14; }
        @Override public int getIconHeight() { return 14; }

        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            setupQuality(g2);
            g2.translate(x, y);
            boolean enabled = c == null || c.isEnabled();
            Color fg = !enabled ? new Color(165, 173, 186) : (tint != null ? tint : new Color(45, 55, 72));
            g2.setColor(fg);
            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            switch (kind) {
                case "pointer": {
                    Path2D p = new Path2D.Double();
                    p.moveTo(3, 2); p.lineTo(3, 11.5); p.lineTo(5.8, 9.2); p.lineTo(7.8, 12.5);
                    p.lineTo(9.3, 11.8); p.lineTo(7.3, 8.5); p.lineTo(10.8, 8.5); p.closePath();
                    g2.draw(p);
                    break;
                }
                case "rect":
                    g2.drawRoundRect(2, 3, 10, 8, 2, 2);
                    break;
                case "ellipse":
                    g2.drawOval(1, 3, 12, 8);
                    break;
                case "arrow":
                    g2.drawLine(2, 11, 11, 2);
                    g2.drawLine(6, 2, 11, 2);
                    g2.drawLine(11, 2, 11, 7);
                    break;
                case "pen": {
                    Path2D p = new Path2D.Double();
                    p.moveTo(2, 11); p.quadTo(4.5, 3, 7, 7.5); p.quadTo(9.5, 11.5, 12, 3);
                    g2.draw(p);
                    break;
                }
                case "highlight":
                    g2.setColor(enabled ? new Color(245, 180, 0, 110) : new Color(180, 180, 180, 90));
                    g2.fillRoundRect(1, 5, 12, 6, 3, 3);
                    g2.setColor(fg);
                    g2.drawLine(3, 8, 11, 8);
                    break;
                case "mosaic":
                    for (int r = 0; r < 3; r++) {
                        for (int col = 0; col < 3; col++) {
                            if (((r + col) & 1) == 0) g2.fillRect(2 + col * 3 + (col > 0 ? 1 : 0), 2 + r * 3 + (r > 0 ? 1 : 0), 3, 3);
                            else g2.drawRect(2 + col * 3 + (col > 0 ? 1 : 0), 2 + r * 3 + (r > 0 ? 1 : 0), 3, 3);
                        }
                    }
                    break;
                case "step":
                    g2.drawOval(1, 1, 12, 12);
                    g2.setFont(new Font("SansSerif", Font.BOLD, 9));
                    g2.drawString("1", 5, 10);
                    break;
                case "text":
                    g2.drawLine(3, 3, 11, 3);
                    g2.drawLine(7, 3, 7, 12);
                    g2.drawLine(5, 12, 9, 12);
                    break;
                case "crop":
                    g2.drawLine(4, 1, 4, 10);
                    g2.drawLine(4, 10, 13, 10);
                    g2.drawLine(1, 4, 10, 4);
                    g2.drawLine(10, 4, 10, 13);
                    break;
                case "undo":
                    g2.drawArc(3, 4, 9, 8, 0, 180);
                    g2.drawLine(3, 8, 3, 4);
                    g2.drawLine(3, 8, 7, 8);
                    break;
                case "redo":
                    g2.drawArc(2, 4, 9, 8, 0, 180);
                    g2.drawLine(11, 8, 11, 4);
                    g2.drawLine(11, 8, 7, 8);
                    break;
                case "pin":
                    g2.drawLine(4, 3, 10, 3);
                    g2.drawLine(5, 3, 5, 8);
                    g2.drawLine(9, 3, 9, 8);
                    g2.drawLine(3, 8, 11, 8);
                    g2.drawLine(7, 8, 7, 13);
                    break;
                case "ocr":
                    g2.drawLine(2, 2, 5, 2); g2.drawLine(2, 2, 2, 5);
                    g2.drawLine(12, 2, 9, 2); g2.drawLine(12, 2, 12, 5);
                    g2.drawLine(2, 12, 5, 12); g2.drawLine(2, 12, 2, 9);
                    g2.drawLine(12, 12, 9, 12); g2.drawLine(12, 12, 12, 9);
                    g2.drawLine(5, 6, 9, 6); g2.drawLine(7, 6, 7, 10);
                    break;
                case "watermark":
                    g2.drawRoundRect(1, 3, 12, 8, 3, 3);
                    g2.drawLine(4, 9, 10, 5);
                    break;
                case "share":
                    g2.fillOval(9, 1, 3, 3);
                    g2.fillOval(2, 5, 3, 3);
                    g2.fillOval(9, 10, 3, 3);
                    g2.drawLine(4, 6, 10, 3);
                    g2.drawLine(4, 7, 10, 11);
                    break;
                default:
                    g2.drawRect(2, 2, 10, 10);
            }
            g2.dispose();
        }
    }
}
