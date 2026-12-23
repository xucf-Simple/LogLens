package com.loglens.desktop;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Comprehensive verification of device screenshot editing:
 * Rectangle, Ellipse, Arrow, Pen, Highlighter, Mosaic (brush & box), Step badges, Inline Text,
 * Crop, Undo/Redo, Rotation preservation, Watermark (tiled & corner), Pin-to-Screen, Offline OCR,
 * Copy, and Share menu (PNG file clipboard, Bug report card, Send to Translation).
 */
public final class ScreenshotEditorTest {
    static int checks;

    static void check(boolean ok, String why) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + why);
    }

    /** Builds a realistic synthetic phone UI screenshot (720 x 1280) with Chinese text, list rows, and a checkerboard secret area. */
    static BufferedImage syntheticPhoneScreen() {
        int w = 720, h = 1280;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        ScreenshotEditor.setupQuality(g);

        // Dark top app bar
        g.setColor(new Color(28, 30, 34));
        g.fillRect(0, 0, w, 170);
        g.setColor(new Color(76, 217, 100));
        g.fillRoundRect(w - 92, 24, 56, 24, 8, 8);
        g.setColor(Color.WHITE);
        g.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 20));
        g.drawString("18:30", 32, 43);
        g.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 30));
        g.drawString("←   选择文件", 36, 122);

        // White rounded sheet body
        g.setColor(new Color(248, 249, 251));
        g.fillRoundRect(0, 148, w, h - 148, 36, 36);

        g.setColor(new Color(25, 29, 36));
        g.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 24));
        g.drawString("408 个文件 · 共 9.11 GB", 210, 212);

        // Secret token area with high-frequency black/white vertical stripes at y=245..295, x=60..360 (for mosaic variance check)
        for (int x = 60; x < 360; x++) {
            g.setColor((x % 2 == 0) ? Color.BLACK : Color.WHITE);
            g.fillRect(x, 250, 1, 40);
        }
        g.setColor(new Color(80, 90, 105));
        g.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 18));
        g.drawString("账号 ID: 13800138000", 380, 277);

        String[][] apps = {
            {"收音机", "9.9 MB", "#FF6B35"},
            {"健康数据平台", "554 KB", "#10B981"},
            {"搜索服务", "15.5 MB", "#0EA5E9"},
            {"边角刘海屏适配", "20 KB", "#2563EB"},
            {"电话/短信存储", "1.8 MB", "#22C55E"},
            {"安全键盘组件", "630 KB", "#059669"},
            {"智能侧边栏", "57.3 MB", "#7C3AED"}
        };
        int y = 335;
        for (String[] row : apps) {
            g.setColor(Color.WHITE);
            g.fillRoundRect(32, y, w - 64, 102, 20, 20);
            g.setColor(Color.decode(row[2]));
            g.fillRoundRect(54, y + 18, 66, 66, 18, 18);
            g.setColor(new Color(25, 29, 36));
            g.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 23));
            g.drawString(row[0], 144, y + 48);
            g.setColor(new Color(134, 144, 156));
            g.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 18));
            g.drawString(row[1], 144, y + 78);
            g.setColor(new Color(90, 98, 112));
            g.drawOval(w - 86, y + 36, 28, 28);
            g.drawLine(w - 79, y + 50, w - 65, y + 50);
            y += 116;
        }

        // Bottom CTA bar
        g.setColor(Color.WHITE);
        g.fillRect(0, h - 130, w, 130);
        g.setColor(new Color(120, 128, 140));
        g.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 20));
        g.drawString("已选 408 项", 52, h - 66);
        g.setColor(new Color(22, 93, 255));
        g.fillRoundRect(360, h - 104, 308, 68, 16, 16);
        g.setColor(Color.WHITE);
        g.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 22));
        g.drawString("发送", 492, h - 62);

        g.dispose();
        return img;
    }

    static long pixelDiffCount(BufferedImage a, BufferedImage b, Rectangle region) {
        long diff = 0;
        int maxX = Math.min(a.getWidth(), region.x + region.width);
        int maxY = Math.min(a.getHeight(), region.y + region.height);
        for (int y = Math.max(0, region.y); y < maxY; y++) {
            for (int x = Math.max(0, region.x); x < maxX; x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) diff++;
            }
        }
        return diff;
    }

    static double horizontalAdjacentDiff(BufferedImage img, Rectangle r) {
        long sum = 0, count = 0;
        for (int y = r.y; y < r.y + r.height; y++) {
            for (int x = r.x; x < r.x + r.width - 1; x++) {
                int c1 = img.getRGB(x, y) & 0xff;
                int c2 = img.getRGB(x + 1, y) & 0xff;
                sum += Math.abs(c1 - c2);
                count++;
            }
        }
        return count == 0 ? 0 : (sum / (double) count);
    }

    static void dragOnCanvas(ScreenshotEditor.Canvas canvas, Point imgA, Point imgB, int modifiers) {
        Point sA = canvas.imageToScreen(imgA.x, imgA.y);
        Point sB = canvas.imageToScreen(imgB.x, imgB.y);
        long now = System.currentTimeMillis();
        canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, now, modifiers | InputEvent.BUTTON1_DOWN_MASK, sA.x, sA.y, 1, false, MouseEvent.BUTTON1));
        int midX = (sA.x + sB.x) / 2, midY = (sA.y + sB.y) / 2;
        canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_DRAGGED, now + 10, modifiers | InputEvent.BUTTON1_DOWN_MASK, midX, midY, 0, false, MouseEvent.BUTTON1));
        canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_DRAGGED, now + 20, modifiers | InputEvent.BUTTON1_DOWN_MASK, sB.x, sB.y, 0, false, MouseEvent.BUTTON1));
        canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, now + 30, modifiers, sB.x, sB.y, 1, false, MouseEvent.BUTTON1));
    }

    public static void main(String[] args) throws Exception {
        final Path outDir = Paths.get(args.length > 0 ? args[0] : "build/screenshot-editor-test").toAbsolutePath();
        Files.createDirectories(outDir);
        System.setProperty("loglens.statePath", outDir.resolve("workspace.json").toString());

        final AtomicReference<Transferable> lastClipboard = new AtomicReference<>();
        ScreenshotExtras.clipboardHook = lastClipboard::set;
        ScreenshotExtras.ocrRunner = (img, call) -> "选择文件\n408 个文件 · 共 9.11 GB\n收音机 9.9 MB\n健康数据平台 554 KB";

        try {
            final ScreenshotExtras.OcrPanel[] ocrRef = {null};
            final Desktop[] desktopRef = {null};

            SwingUtilities.invokeAndWait(() -> {
                try {
                    Desktop.theme();
                    Desktop d = new Desktop(true);
                    d.refreshTimer.stop();
                    desktopRef[0] = d;

                    BufferedImage phone = syntheticPhoneScreen();
                    DeviceTools.Screenshot shot = d.deviceTools.new Screenshot("MZ8PE6SG7HPRJ74X", phone);
                    shot.session = d.active;

                    JPanel root = shot.buildContent();
                    root.setSize(1140, 840);
                    shot.updateControls();
                    for (int i = 0; i < 6; i++) Desktop.layout(root);

                    // 1. Default state & clean passthrough
                    check(!shot.styleStrip.isVisible(), "style strip hidden in default browse mode");
                    check(!shot.undoButton.isEnabled() && !shot.redoButton.isEnabled() && !shot.clearButton.isEnabled(),
                        "undo/redo/clear disabled before edits");
                    BufferedImage cleanOut = shot.output();
                    check(cleanOut.getWidth() == 720 && cleanOut.getHeight() == 1280, "clean output preserves full 720x1280 resolution");
                    check(pixelDiffCount(phone, cleanOut, new Rectangle(0, 0, 720, 1280)) == 0, "unannotated output is pixel-identical to original");

                    // 2. Interactive mouse drawing: Rectangle, Ellipse, Arrow, Pen, Highlighter
                    shot.toolButtons.get(ScreenshotEditor.Tool.RECT).doClick();
                    for (int i = 0; i < 4; i++) Desktop.layout(root);
                    check(shot.styleStrip.isVisible() && shot.colorGroup.isVisible(), "selecting Rectangle reveals color & thickness bar");
                    dragOnCanvas(shot.editor.canvas, new Point(348, 1166), new Point(678, 1252), 0); // around "发送" CTA
                    check(shot.editor.annotationCount() == 1 && shot.undoButton.isEnabled(), "rectangle annotation recorded");

                    // Arrow pointing to CTA
                    shot.toolButtons.get(ScreenshotEditor.Tool.ARROW).doClick();
                    dragOnCanvas(shot.editor.canvas, new Point(235, 1120), new Point(342, 1185), 0);
                    check(shot.editor.annotationCount() == 2, "arrow annotation recorded");

                    // Ellipse around file count
                    shot.colorButtons.get(4).doClick(); // tech blue
                    shot.toolButtons.get(ScreenshotEditor.Tool.ELLIPSE).doClick();
                    dragOnCanvas(shot.editor.canvas, new Point(195, 180), new Point(515, 228), 0);
                    check(shot.editor.annotationCount() == 3, "ellipse annotation recorded");

                    // Freehand Pen curve
                    shot.colorButtons.get(3).doClick(); // green
                    shot.toolButtons.get(ScreenshotEditor.Tool.PEN).doClick();
                    dragOnCanvas(shot.editor.canvas, new Point(540, 385), new Point(605, 355), 0);
                    check(shot.editor.annotationCount() == 4, "pen stroke recorded");

                    // Highlighter over "健康数据平台" title: semi-transparent yellow should preserve dark text contrast!
                    shot.colorButtons.get(2).doClick(); // fluorescent yellow
                    shot.toolButtons.get(ScreenshotEditor.Tool.HIGHLIGHT).doClick();
                    dragOnCanvas(shot.editor.canvas, new Point(140, 488), new Point(318, 488), InputEvent.SHIFT_DOWN_MASK);
                    check(shot.editor.annotationCount() == 5, "highlighter stroke recorded");
                    BufferedImage afterHighlight = shot.output();
                    check(pixelDiffCount(phone, afterHighlight, new Rectangle(140, 474, 178, 28)) > 500, "highlighter tinted target region");
                    // Ensure dark glyphs beneath highlight are still darker than tinted white background (semi-transparent, not opaque!)
                    int minLuma = 255, maxLuma = 0;
                    for (int x = 148; x < 280; x++) {
                        int rgb = afterHighlight.getRGB(x, 488);
                        int luma = (((rgb >> 16) & 0xff) * 299 + ((rgb >> 8) & 0xff) * 587 + (rgb & 0xff) * 114) / 1000;
                        if (luma < minLuma) minLuma = luma;
                        if (luma > maxLuma) maxLuma = luma;
                    }
                    check(maxLuma - minLuma > 60, "highlighter is semi-transparent and preserves underlying text legibility");

                    // 3. Mosaic (Shift-box over high-frequency stripe area x=60..360, y=250..290 + brush over phone number)
                    double beforeVar = horizontalAdjacentDiff(phone, new Rectangle(70, 255, 260, 30));
                    check(beforeVar > 200, "synthetic secret area initially has high pixel variance");
                    shot.toolButtons.get(ScreenshotEditor.Tool.MOSAIC).doClick();
                    for (int i = 0; i < 3; i++) Desktop.layout(root);
                    check(shot.styleStrip.isVisible() && !shot.colorGroup.isVisible(), "mosaic hides irrelevant color picker");
                    dragOnCanvas(shot.editor.canvas, new Point(56, 246), new Point(365, 294), InputEvent.SHIFT_DOWN_MASK);
                    dragOnCanvas(shot.editor.canvas, new Point(445, 270), new Point(595, 270), 0); // brush over 13800138000
                    BufferedImage afterMosaic = shot.output();
                    double afterVar = horizontalAdjacentDiff(afterMosaic, new Rectangle(70, 255, 260, 30));
                    check(afterVar < 30, "mosaic homogenized high-frequency sensitive region (" + beforeVar + " -> " + afterVar + ")");

                    // Verify renderForOcr keeps mosaic redaction while excluding arrows/highlights!
                    BufferedImage ocrClean = shot.editor.renderForOcr();
                    check(horizontalAdjacentDiff(ocrClean, new Rectangle(70, 255, 260, 30)) < 30,
                        "OCR clean image preserves mosaic privacy redaction");
                    check(pixelDiffCount(phone, ocrClean, new Rectangle(140, 474, 178, 28)) == 0,
                        "OCR clean image omits highlighter overlay for maximum recognition accuracy");

                    // 4. Step badges (① click stamp, ② click-drag with pointer arrow)
                    shot.colorButtons.get(0).doClick(); // vivid red
                    shot.toolButtons.get(ScreenshotEditor.Tool.STEP).doClick();
                    dragOnCanvas(shot.editor.canvas, new Point(42, 204), new Point(42, 204), 0); // #1
                    dragOnCanvas(shot.editor.canvas, new Point(190, 1205), new Point(345, 1205), 0); // #2 with arrow
                    check(shot.editor.nextStepNumber == 3, "step counter auto-increments to 3");

                    // 5. Inline Text annotation (Chinese)
                    shot.toolButtons.get(ScreenshotEditor.Tool.TEXT).doClick();
                    Point screenPt = shot.editor.canvas.imageToScreen(370, 355);
                    shot.editor.canvas.dispatchEvent(new MouseEvent(shot.editor.canvas, MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, screenPt.x, screenPt.y, 1, false, MouseEvent.BUTTON1));
                    // Type via programmatic commit on inline editor
                    shot.editor.addAnnotation(new ScreenshotEditor.TextItem(375, 360, "此处按钮点击无响应\n请排查点击事件", ScreenshotEditor.PALETTE[0], 1));
                    shot.editor.canvas.cancelInlineText(false);
                    int totalAnn = shot.editor.annotationCount();
                    check(totalAnn == 10, "all 10 annotations added cleanly");

                    // 6. Watermark (Corner badge & Tiled diagonal) + render visual editor preview!
                    shot.editor.watermark.enabled = true;
                    shot.editor.watermark.mode = ScreenshotEditor.WatermarkMode.CORNER;
                    shot.editor.watermark.text = "内部提单 · ShareGo v4.2";
                    shot.toolButtons.get(ScreenshotEditor.Tool.ARROW).doClick();
                    for (int i = 0; i < 6; i++) Desktop.layout(root);

                    BufferedImage windowSnap = new BufferedImage(root.getWidth(), root.getHeight(), BufferedImage.TYPE_INT_RGB);
                    Graphics2D wg = windowSnap.createGraphics();
                    root.paint(wg);
                    wg.dispose();
                    ImageIO.write(windowSnap, "png", outDir.resolve("screenshot-editor-window.png").toFile());

                    // Tiled watermark check
                    shot.editor.watermark.mode = ScreenshotEditor.WatermarkMode.TILED;
                    BufferedImage tiledOut = shot.output();
                    ImageIO.write(tiledOut, "png", outDir.resolve("screenshot-watermark-tiled.png").toFile());
                    shot.editor.watermark.enabled = false;
                    BufferedImage noWmOut = shot.output();
                    check(pixelDiffCount(tiledOut, noWmOut, new Rectangle(0, 0, 720, 1280)) > 2000,
                        "tiled watermark renders across output and disables cleanly");

                    // 7. Undo / Redo & Crop + Rotation preservation
                    shot.undoButton.doClick();
                    check(shot.editor.annotationCount() == totalAnn - 1 && shot.redoButton.isEnabled(), "undo removes last annotation and enables redo");
                    shot.redoButton.doClick();
                    check(shot.editor.annotationCount() == totalAnn, "redo restores annotation");

                    check(shot.editor.applyCrop(new Rectangle(20, 150, 680, 900)), "crop applies valid sub-region");
                    BufferedImage croppedOut = shot.output();
                    check(croppedOut.getWidth() == 680 && croppedOut.getHeight() == 900, "cropped output matches 680x900");
                    shot.undoButton.doClick();
                    check(shot.output().getWidth() == 720 && shot.output().getHeight() == 1280 && shot.editor.annotationCount() == totalAnn,
                        "undoing crop restores full 720x1280 image and all 10 annotations");

                    shot.rotateRight.doClick();
                    check(shot.rotation == 1 && shot.output().getWidth() == 1280 && shot.output().getHeight() == 720 && shot.editor.annotationCount() == totalAnn,
                        "rotating annotated screenshot rotates dimensions and retains annotations");
                    shot.undoButton.doClick();
                    check(shot.rotation == 0 && shot.output().getWidth() == 720 && shot.output().getHeight() == 1280,
                        "undoing rotation restores portrait orientation");

                    // 8. Copy Image & Share Actions (PNG file clipboard, Bug report card, Send to Translation)
                    shot.copyButton.doClick();
                    Transferable copiedImg = lastClipboard.get();
                    check(copiedImg != null && copiedImg.isDataFlavorSupported(DataFlavor.imageFlavor), "copy button writes imageFlavor to clipboard");
                    BufferedImage clipBitmap = (BufferedImage) copiedImg.getTransferData(DataFlavor.imageFlavor);
                    check(clipBitmap.getWidth() == 720 && clipBitmap.getHeight() == 1280, "clipboard bitmap has full annotated resolution");

                    Path sharedPng = ScreenshotExtras.copyAsPngFile(shot.output(), "bug-share-test.png");
                    Transferable fileClip = lastClipboard.get();
                    check(Files.isRegularFile(sharedPng) && Files.size(sharedPng) > 1024, "share PNG file written to disk");
                    check(fileClip.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && fileClip.isDataFlavorSupported(DataFlavor.imageFlavor),
                        "share PNG clipboard exposes both javaFileListFlavor and imageFlavor");
                    @SuppressWarnings("unchecked")
                    List<File> clipFiles = (List<File>) fileClip.getTransferData(DataFlavor.javaFileListFlavor);
                    check(clipFiles.size() == 1 && clipFiles.get(0).toPath().equals(sharedPng), "clipboard file list points to generated PNG");

                    BufferedImage bugCard = ScreenshotExtras.buildBugCardImage(shot.output(),
                        "MZ8PE6SG7HPRJ74X", "sharego.shareit.transfer.files", "2026-12-08 18:35:00");
                    check(bugCard.getWidth() >= 760 && bugCard.getHeight() > 1360, "bug report card wraps screenshot + device metadata footer");
                    ImageIO.write(bugCard, "png", outDir.resolve("screenshot-bug-card.png").toFile());

                    // 9. Pin to Screen surface verification
                    ScreenshotExtras.PinSurface pin = ScreenshotExtras.pinToScreen(d, root, shot.output(), "pin.png", shot.status::setText);
                    check(pin != null && pin.scaledWidth() > 100 && pin.scaledHeight() > 150, "pin surface initializes with screen-fitted size");
                    int oldPinW = pin.scaledWidth();
                    pin.setScale(pin.scale * 1.25);
                    check(pin.scaledWidth() > oldPinW && !pin.zoomHud.isEmpty(), "pin wheel zoom updates dimensions and HUD");
                    pin.setSize(pin.getPreferredSize());
                    BufferedImage pinPaint = new BufferedImage(pin.getWidth(), pin.getHeight(), BufferedImage.TYPE_INT_ARGB);
                    Graphics2D pg = pinPaint.createGraphics();
                    pin.paint(pg);
                    pg.dispose();

                    // 10. Share -> Send to Translation Tool (Image OCR tab)
                    ScreenshotExtras.sendToTranslationTool(d, shot.output(), null, true);
                    TranslationWorkspace tw = d.workspace.network.translation;
                    check("translation".equals(d.workspace.network.page) && tw.modes.getSelectedIndex() == 1 && tw.loadedImage != null,
                        "send screenshot to Translation Tool opens Image OCR tab with loaded screenshot");

                    // 11. Offline Extract Text (OCR) async flow -> Send recognized text to Text Translation tab
                    ocrRef[0] = ScreenshotExtras.showOcrDialog(null, d, shot.editor::renderForOcr, shot.status::setText);
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });

            // Wait for async OCR SwingWorker completion
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline) {
                final boolean[] ready = {false};
                SwingUtilities.invokeAndWait(() -> ready[0] = ocrRef[0].area.getText().contains("健康数据平台"));
                if (ready[0]) break;
                Thread.sleep(25);
            }

            SwingUtilities.invokeAndWait(() -> {
                ScreenshotExtras.OcrPanel ocr = ocrRef[0];
                Desktop d = desktopRef[0];
                check(ocr.area.getText().contains("408 个文件") && ocr.copyAllBtn.isEnabled() && ocr.toTranslateBtn.isEnabled(),
                    "offline OCR populates editable text area and enables copy/translate actions");
                ocr.toTranslateBtn.doClick();
                TranslationWorkspace tw = d.workspace.network.translation;
                check(tw.modes.getSelectedIndex() == 0 && tw.input.getText().contains("健康数据平台"),
                    "clicking Send to Translation in OCR dialog populates Text Translation input");

                ScreenshotExtras.closeAllPins();
                for (Desktop.Session s : d.sessions) { s.halt(false); s.editor.disposeQueue(); }
                d.work.shutdownNow();
                d.logFilterWork.shutdownNow();
                d.monitor.shutdownNow();
            });

            System.out.println("PASS screenshot editor: " + checks + " assertions; rect/ellipse/arrow/pen/highlight/mosaic/step/text/crop, undo/redo/rotation, watermark, pin, offline OCR and multi-flavor share");
            System.exit(0);
        } finally {
            ScreenshotExtras.clipboardHook = null;
        }
    }
}
