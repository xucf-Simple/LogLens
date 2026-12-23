package com.loglens.desktop;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Productivity companions for device screenshots:
 * Pin-to-Screen floating sticker window, Windows offline OCR dialog, Watermark configurator,
 * Bug-report card generator, and multi-flavor Windows Share actions.
 */
final class ScreenshotExtras {
    interface OcrRunner {
        String recognize(BufferedImage image, TranslationService.Call call) throws Exception;
    }

    static volatile OcrRunner ocrRunner = (img, call) -> TranslationExtras.ocrImage(img, "auto", call);
    static volatile Consumer<Transferable> clipboardHook; // optional test hook

    static final Set<Window> ACTIVE_PINS = ConcurrentHashMap.newKeySet();

    private ScreenshotExtras() {}

    static void closeAllPins() {
        for (Window w : new ArrayList<>(ACTIVE_PINS)) {
            ACTIVE_PINS.remove(w);
            try { w.dispose(); } catch (Exception ignored) {}
        }
    }

    // ==================== Clipboard & Share Helpers ====================

    static void setClipboard(Transferable content) {
        if (clipboardHook != null) {
            clipboardHook.accept(content);
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(content, null);
    }

    static void copyImage(BufferedImage image) {
        if (image == null) throw new IllegalArgumentException("图片为空");
        setClipboard(new Transferable() {
            @Override public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{DataFlavor.imageFlavor};
            }
            @Override public boolean isDataFlavorSupported(DataFlavor flavor) {
                return DataFlavor.imageFlavor.equals(flavor);
            }
            @Override public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
                return image;
            }
        });
    }

    static Path writeShareTempPng(BufferedImage image, String fileName) throws IOException {
        Path dir = Paths.get(System.getProperty("java.io.tmpdir"), "LogLens-Share");
        Files.createDirectories(dir);
        String clean = (fileName == null || fileName.trim().isEmpty())
            ? "截图-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".png"
            : fileName.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (!clean.toLowerCase(Locale.ROOT).endsWith(".png")) clean += ".png";
        Path target = dir.resolve(clean);
        if (!ImageIO.write(image, "png", target.toFile())) {
            throw new IOException("无法写入临时 PNG 文件");
        }
        target.toFile().deleteOnExit();
        return target;
    }

    static Path copyAsPngFile(BufferedImage image, String fileName) throws IOException {
        final Path file = writeShareTempPng(image, fileName);
        final List<File> fileList = Collections.singletonList(file.toFile());
        setClipboard(new Transferable() {
            @Override public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{DataFlavor.javaFileListFlavor, DataFlavor.imageFlavor};
            }
            @Override public boolean isDataFlavorSupported(DataFlavor flavor) {
                return DataFlavor.javaFileListFlavor.equals(flavor) || DataFlavor.imageFlavor.equals(flavor);
            }
            @Override public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                if (DataFlavor.javaFileListFlavor.equals(flavor)) return fileList;
                if (DataFlavor.imageFlavor.equals(flavor)) return image;
                throw new UnsupportedFlavorException(flavor);
            }
        });
        return file;
    }

    /** Generates a clean Bug Report Card PNG combining the edited screenshot with structured device/app/time footer. */
    static BufferedImage buildBugCardImage(BufferedImage shot, String deviceLabel, String appPackage, String timestamp) {
        int pad = 20;
        int minCardW = Math.max(shot.getWidth() + pad * 2, 460);
        int footerH = 74;
        int cardH = pad + shot.getHeight() + 14 + footerH + pad;

        BufferedImage card = new BufferedImage(minCardW, cardH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = card.createGraphics();
        ScreenshotEditor.setupQuality(g);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);

        // Soft neutral card background
        g.setColor(new Color(244, 246, 250));
        g.fillRoundRect(0, 0, minCardW, cardH, 18, 18);
        g.setColor(new Color(216, 222, 233));
        g.setStroke(new BasicStroke(1.5f));
        g.drawRoundRect(0, 0, minCardW - 1, cardH - 1, 18, 18);

        // Centered screenshot with subtle shadow
        int sx = (minCardW - shot.getWidth()) / 2;
        int sy = pad;
        g.setColor(new Color(15, 23, 42, 26));
        g.fillRoundRect(sx - 2, sy + 2, shot.getWidth() + 4, shot.getHeight() + 4, 10, 10);
        g.drawImage(shot, sx, sy, null);
        g.setColor(new Color(203, 213, 225));
        g.setStroke(new BasicStroke(1f));
        g.drawRect(sx - 1, sy - 1, shot.getWidth() + 1, shot.getHeight() + 1);

        // Structured metadata footer bar
        int fy = sy + shot.getHeight() + 14;
        int fx = pad;
        int fw = minCardW - pad * 2;
        g.setColor(Color.WHITE);
        g.fill(new RoundRectangle2D.Double(fx, fy, fw, footerH, 12, 12));
        g.setColor(new Color(226, 232, 240));
        g.draw(new RoundRectangle2D.Double(fx, fy, fw, footerH, 12, 12));

        // Left accent stripe
        g.setColor(new Color(22, 93, 255));
        g.fill(new RoundRectangle2D.Double(fx + 10, fy + 14, 4, footerH - 28, 4, 4));

        String dev = (deviceLabel == null || deviceLabel.isEmpty()) ? "Android 设备" : deviceLabel;
        String app = (appPackage == null || appPackage.isEmpty()) ? "未指定应用" : appPackage;
        String ts = (timestamp == null || timestamp.isEmpty())
            ? new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()) : timestamp;

        g.setColor(new Color(29, 33, 41));
        g.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 14));
        g.drawString("设备：" + dev + "   ·   应用：" + app, fx + 24, fy + 30);

        g.setColor(new Color(100, 116, 139));
        g.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        g.drawString("分辨率：" + shot.getWidth() + " × " + shot.getHeight() + " px   ·   时间：" + ts + "   ·   日志镜 LogLens", fx + 24, fy + 54);

        g.dispose();
        return card;
    }

    static JPopupMenu buildShareMenu(
        Desktop owner,
        Component parentWindow,
        Supplier<BufferedImage> imageSupplier,
        Supplier<String> fileNameSupplier,
        String deviceLabel,
        String appPackage,
        String captureTime,
        Consumer<String> statusFeedback
    ) {
        JPopupMenu menu = new JPopupMenu();

        JMenuItem copyFile = new JMenuItem("复制为 PNG 文件（可直接粘贴到飞书 / 微信 / 文件夹）");
        copyFile.addActionListener(e -> {
            try {
                Path p = copyAsPngFile(imageSupplier.get(), fileNameSupplier.get());
                statusFeedback.accept("已复制 PNG 文件到剪贴板：" + p.getFileName());
                if (owner != null) owner.workspace.toolActivity.add("logs", "截图分享", "复制 PNG 文件");
            } catch (Exception ex) {
                statusFeedback.accept("复制文件失败：" + ex.getMessage());
            }
        });
        menu.add(copyFile);

        JMenuItem copyCard = new JMenuItem("复制「截图 + 设备环境信息」提单卡片");
        copyCard.addActionListener(e -> {
            try {
                BufferedImage card = buildBugCardImage(imageSupplier.get(), deviceLabel, appPackage, captureTime);
                copyImage(card);
                statusFeedback.accept("已复制提单卡片（含设备、包名、分辨率与时间）");
                if (owner != null) owner.workspace.toolActivity.add("logs", "截图分享", "复制提单卡片");
            } catch (Exception ex) {
                statusFeedback.accept("生成提单卡片失败：" + ex.getMessage());
            }
        });
        menu.add(copyCard);

        menu.addSeparator();

        JMenuItem saveAndReveal = new JMenuItem("快速保存并在资源管理器中定位");
        saveAndReveal.addActionListener(e -> {
            try {
                Path folder = Paths.get(owner != null
                    ? owner.prefs.get("screenshotFolder", StoragePaths.directory("Screenshots").toString())
                    : StoragePaths.directory("Screenshots").toString());
                Files.createDirectories(folder);
                Path out = folder.resolve(fileNameSupplier.get());
                ImageIO.write(imageSupplier.get(), "png", out.toFile());
                if (owner != null && !owner.qa) {
                    owner.prefs.putInt("mediaCounter", owner.prefs.getInt("mediaCounter", 1) + 1);
                }
                statusFeedback.accept("已保存至：" + out);
                revealInExplorer(out);
            } catch (Exception ex) {
                statusFeedback.accept("保存失败：" + ex.getMessage());
            }
        });
        menu.add(saveAndReveal);

        JMenuItem openSystem = new JMenuItem("用系统看图 / 画图打开（调用 Windows 分享）");
        openSystem.addActionListener(e -> {
            try {
                Path p = writeShareTempPng(imageSupplier.get(), fileNameSupplier.get());
                if (!GraphicsEnvironment.isHeadless() && java.awt.Desktop.isDesktopSupported()) {
                    java.awt.Desktop.getDesktop().open(p.toFile());
                }
                statusFeedback.accept("已在系统默认图片应用中打开");
            } catch (Exception ex) {
                statusFeedback.accept("打开失败：" + ex.getMessage());
            }
        });
        menu.add(openSystem);

        if (owner != null) {
            menu.addSeparator();
            JMenuItem toTranslateOcr = new JMenuItem("发送到「翻译工具 · 图片 OCR」");
            toTranslateOcr.addActionListener(e -> {
                BufferedImage img = imageSupplier.get();
                sendToTranslationTool(owner, img, null, true);
                statusFeedback.accept("已发送到「翻译工具 · 图片 OCR」");
            });
            menu.add(toTranslateOcr);
        }

        return menu;
    }

    static void revealInExplorer(Path file) {
        if (GraphicsEnvironment.isHeadless() || file == null) return;
        try {
            if (Platform.windows()) {
                new ProcessBuilder("explorer.exe", "/select," + file.toAbsolutePath()).start();
            } else if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().open(file.getParent().toFile());
            }
        } catch (Exception ignored) {}
    }

    static void sendToTranslationTool(Desktop owner, BufferedImage image, String prefilledText, boolean imageTab) {
        if (owner == null) return;
        owner.workspace.showNetwork("translation");
        TranslationWorkspace tw = owner.workspace.network.translation;
        if (imageTab && image != null) {
            tw.modes.setSelectedIndex(1);
            tw.setLoadedImage(image, null, "设备截图");
            if (prefilledText != null && !prefilledText.trim().isEmpty()) {
                tw.ocrSource.setText(prefilledText.trim());
                tw.ocrSource.setCaretPosition(0);
                tw.updateActions();
            }
        } else if (prefilledText != null) {
            tw.modes.setSelectedIndex(0);
            tw.input.setText(prefilledText.trim());
            tw.input.setCaretPosition(0);
        }
        if (owner.frame != null && !GraphicsEnvironment.isHeadless()) {
            owner.frame.toFront();
        }
    }

    // ==================== Pin to Screen (Floating Sticker) ====================

    static final class PinSurface extends JPanel {
        final BufferedImage image;
        double scale;
        float opacity = 1.0f;
        boolean alwaysOnTop = true;
        boolean hoverClose;
        boolean showClosePill;
        String zoomHud = "";
        long zoomHudUntil;
        Runnable onRequestClose = () -> {};
        Runnable onGeometryChanged = () -> {};

        PinSurface(BufferedImage image, double initialScale) {
            super(null);
            this.image = image;
            this.scale = Math.max(0.15, Math.min(3.0, initialScale));
            setOpaque(true);
            setBackground(Color.WHITE);
        }

        int scaledWidth() { return Math.max(64, (int) Math.round(image.getWidth() * scale)); }
        int scaledHeight() { return Math.max(64, (int) Math.round(image.getHeight() * scale)); }

        void setScale(double newScale) {
            this.scale = Math.max(0.15, Math.min(3.0, newScale));
            this.zoomHud = Math.round(this.scale * 100) + "%";
            this.zoomHudUntil = System.currentTimeMillis() + 950;
            onGeometryChanged.run();
            revalidate();
            repaint();
        }

        Rectangle closePillBounds() {
            return new Rectangle(Math.max(4, getWidth() - 28), 6, 22, 22);
        }

        @Override public Dimension getPreferredSize() {
            return new Dimension(scaledWidth(), scaledHeight());
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            ScreenshotEditor.setupQuality(g2);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(image, 0, 0, getWidth(), getHeight(), null);

            // Crisp floating accent border
            g2.setColor(new Color(22, 93, 255, 210));
            g2.setStroke(new BasicStroke(2f));
            g2.drawRect(1, 1, Math.max(1, getWidth() - 2), Math.max(1, getHeight() - 2));

            if (showClosePill) {
                Rectangle cb = closePillBounds();
                g2.setColor(hoverClose ? new Color(245, 63, 63, 235) : new Color(20, 24, 33, 175));
                g2.fillOval(cb.x, cb.y, cb.width, cb.height);
                g2.setColor(Color.WHITE);
                g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(cb.x + 7, cb.y + 7, cb.x + cb.width - 7, cb.y + cb.height - 7);
                g2.drawLine(cb.x + cb.width - 7, cb.y + 7, cb.x + 7, cb.y + cb.height - 7);
            }

            if (!zoomHud.isEmpty() && System.currentTimeMillis() < zoomHudUntil) {
                g2.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
                FontMetrics fm = g2.getFontMetrics();
                int bw = fm.stringWidth(zoomHud) + 14, bh = fm.getHeight() + 6;
                g2.setColor(new Color(20, 24, 33, 195));
                g2.fillRoundRect(8, 8, bw, bh, 8, 8);
                g2.setColor(Color.WHITE);
                g2.drawString(zoomHud, 15, 8 + 3 + fm.getAscent());
            }
            g2.dispose();
        }
    }

    static PinSurface pinToScreen(Desktop owner, Component anchor, BufferedImage image, String fileName, Consumer<String> feedback) {
        if (image == null) return null;
        Dimension screen = GraphicsEnvironment.isHeadless()
            ? new Dimension(1920, 1080)
            : Toolkit.getDefaultToolkit().getScreenSize();
        double maxH = screen.height * 0.62;
        double maxW = screen.width * 0.55;
        double initScale = Math.min(1.0, Math.min(maxW / Math.max(1, image.getWidth()), maxH / Math.max(1, image.getHeight())));
        initScale = Math.max(0.2, initScale);

        PinSurface surface = new PinSurface(image, initScale);
        if (GraphicsEnvironment.isHeadless()) {
            surface.setSize(surface.getPreferredSize());
            if (feedback != null) feedback.accept("已生成悬浮贴图（" + surface.scaledWidth() + " × " + surface.scaledHeight() + "）");
            return surface;
        }

        final JFrame win = new JFrame("贴图 · LogLens");
        win.setUndecorated(true);
        win.setAlwaysOnTop(true);
        try { win.setType(Window.Type.UTILITY); } catch (Exception ignored) {}
        win.setContentPane(surface);
        win.pack();

        if (anchor != null && anchor.isShowing()) {
            Point p = anchor.getLocationOnScreen();
            int x = Math.max(20, Math.min(screen.width - win.getWidth() - 20, p.x + 36));
            int y = Math.max(20, Math.min(screen.height - win.getHeight() - 20, p.y + 36));
            win.setLocation(x, y);
        } else {
            win.setLocationRelativeTo(null);
        }

        Runnable closePin = () -> {
            ACTIVE_PINS.remove(win);
            win.dispose();
        };
        surface.onRequestClose = closePin;
        surface.onGeometryChanged = () -> {
            Point center = new Point(win.getX() + win.getWidth() / 2, win.getY() + win.getHeight() / 2);
            int nw = surface.scaledWidth(), nh = surface.scaledHeight();
            win.setBounds(center.x - nw / 2, center.y - nh / 2, nw, nh);
        };

        javax.swing.Timer hudTimer = new javax.swing.Timer(250, e -> {
            if (!win.isDisplayable()) ((javax.swing.Timer) e.getSource()).stop();
            else if (!surface.zoomHud.isEmpty() && System.currentTimeMillis() >= surface.zoomHudUntil) {
                surface.zoomHud = "";
                surface.repaint();
            }
        });
        hudTimer.start();

        JPopupMenu popup = buildPinMenu(win, surface, fileName, owner, feedback);

        final Point[] dragOffset = {null};
        MouseAdapter ma = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                surface.showClosePill = true;
                surface.repaint();
            }
            @Override public void mouseExited(MouseEvent e) {
                surface.showClosePill = false;
                surface.hoverClose = false;
                surface.repaint();
            }
            @Override public void mouseMoved(MouseEvent e) {
                boolean over = surface.closePillBounds().contains(e.getPoint());
                if (over != surface.hoverClose) {
                    surface.hoverClose = over;
                    surface.setCursor(over ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    surface.repaint();
                }
            }
            @Override public void mousePressed(MouseEvent e) {
                win.requestFocus();
                if (e.isPopupTrigger()) { popup.show(surface, e.getX(), e.getY()); return; }
                if (SwingUtilities.isLeftMouseButton(e)) {
                    if (surface.closePillBounds().contains(e.getPoint())) {
                        closePin.run();
                        return;
                    }
                    dragOffset[0] = e.getPoint();
                }
            }
            @Override public void mouseReleased(MouseEvent e) {
                dragOffset[0] = null;
                if (e.isPopupTrigger()) popup.show(surface, e.getX(), e.getY());
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (dragOffset[0] != null) {
                    Point screenPt = e.getLocationOnScreen();
                    win.setLocation(screenPt.x - dragOffset[0].x, screenPt.y - dragOffset[0].y);
                }
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    closePin.run();
                }
            }
            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                double factor = e.getWheelRotation() < 0 ? 1.12 : (1.0 / 1.12);
                surface.setScale(surface.scale * factor);
            }
        };
        surface.addMouseListener(ma);
        surface.addMouseMotionListener(ma);
        surface.addMouseWheelListener(ma);
        surface.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));

        surface.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close-pin");
        surface.getActionMap().put("close-pin", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { closePin.run(); }
        });
        surface.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK), "copy-pin");
        surface.getActionMap().put("copy-pin", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { copyImage(image); }
        });

        ACTIVE_PINS.add(win);
        win.setVisible(true);
        if (owner != null) owner.workspace.toolActivity.add("logs", "截图贴到屏幕", "已置顶悬浮");
        if (feedback != null) feedback.accept("已贴到屏幕（拖动移位 · 滚轮缩放 · 右键菜单 · 双击或 Esc 关闭）");
        return surface;
    }

    private static JPopupMenu buildPinMenu(JFrame win, PinSurface surface, String fileName, Desktop owner, Consumer<String> feedback) {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem copyImg = new JMenuItem("复制图片 (Ctrl+C)");
        copyImg.addActionListener(e -> {
            copyImage(surface.image);
            if (feedback != null) feedback.accept("已从悬浮贴图复制图片");
        });
        menu.add(copyImg);

        JMenuItem copyFile = new JMenuItem("复制为 PNG 文件");
        copyFile.addActionListener(e -> {
            try { copyAsPngFile(surface.image, fileName); } catch (Exception ignored) {}
        });
        menu.add(copyFile);

        JMenuItem saveAs = new JMenuItem("另存为 PNG…");
        saveAs.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser(owner != null
                ? owner.prefs.get("screenshotFolder", StoragePaths.directory("Screenshots").toString())
                : StoragePaths.directory("Screenshots").toString());
            chooser.setSelectedFile(new File(fileName));
            if (chooser.showSaveDialog(win) == JFileChooser.APPROVE_OPTION) {
                try { ImageIO.write(surface.image, "png", chooser.getSelectedFile()); } catch (Exception ignored) {}
            }
        });
        menu.add(saveAs);
        menu.addSeparator();

        JMenu zoomMenu = new JMenu("缩放大小");
        for (int pct : new int[]{50, 75, 100, 150, 200}) {
            JMenuItem item = new JMenuItem(pct + "%");
            item.addActionListener(e -> surface.setScale(pct / 100.0));
            zoomMenu.add(item);
        }
        menu.add(zoomMenu);

        JMenu opacityMenu = new JMenu("透明度");
        for (int pct : new int[]{100, 85, 70, 50, 35}) {
            JMenuItem item = new JMenuItem(pct + "%");
            item.addActionListener(e -> {
                surface.opacity = pct / 100.0f;
                try { win.setOpacity(surface.opacity); } catch (Exception ignored) {}
            });
            opacityMenu.add(item);
        }
        menu.add(opacityMenu);

        JCheckBoxMenuItem topItem = new JCheckBoxMenuItem("始终置顶", surface.alwaysOnTop);
        topItem.addActionListener(e -> {
            surface.alwaysOnTop = topItem.isSelected();
            win.setAlwaysOnTop(surface.alwaysOnTop);
        });
        menu.add(topItem);

        menu.addSeparator();
        JMenuItem closeItem = new JMenuItem("关闭贴图 (双击 / Esc)");
        closeItem.addActionListener(e -> surface.onRequestClose.run());
        menu.add(closeItem);
        return menu;
    }

    // ==================== Watermark Configuration Dialog ====================

    static JPanel buildWatermarkPanel(ScreenshotEditor editor, Runnable onLiveUpdate) {
        ScreenshotEditor.WatermarkConfig wm = editor.watermark;
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 14, 12, 14));

        JCheckBox enableBox = new JCheckBox("启用截图水印（复制、保存、贴图与分享时自动合成）", wm.enabled);
        enableBox.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 13));

        JComboBox<ScreenshotEditor.WatermarkMode> modeCombo = new JComboBox<>(ScreenshotEditor.WatermarkMode.values());
        modeCombo.setSelectedItem(wm.mode);

        JTextField textField = new JTextField(wm.text, 24);
        JPanel presets = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        presets.add(new JLabel("快捷文案："));
        for (String preset : new String[]{"内部测试 · 请勿外传", "Bug 复现截图", "敏感数据 · 严禁外发"}) {
            JButton b = new JButton(preset);
            b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            b.setMargin(new Insets(1, 6, 1, 6));
            b.addActionListener(e -> {
                textField.setText(preset);
                if (!enableBox.isSelected()) enableBox.setSelected(true);
                wm.enabled = true;
                wm.text = preset;
                onLiveUpdate.run();
            });
            presets.add(b);
        }

        String metaSample = editor.buildMetaLine();
        JCheckBox metaBox = new JCheckBox("附带设备环境与时间（" + (metaSample.isEmpty() ? "设备序列号 · 包名 · 时间" : metaSample) + "）", wm.includeDeviceMeta);

        JSlider opacitySlider = new JSlider(8, 60, Math.max(8, Math.min(60, wm.opacityPercent)));
        JLabel opacityVal = new JLabel(opacitySlider.getValue() + "%");

        Runnable sync = () -> {
            wm.enabled = enableBox.isSelected();
            wm.mode = (ScreenshotEditor.WatermarkMode) modeCombo.getSelectedItem();
            wm.text = textField.getText();
            wm.includeDeviceMeta = metaBox.isSelected();
            wm.opacityPercent = opacitySlider.getValue();
            opacityVal.setText(wm.opacityPercent + "%");
            editor.saveWatermarkPrefs();
            editor.canvas.repaint();
            onLiveUpdate.run();
        };

        enableBox.addActionListener(e -> sync.run());
        modeCombo.addActionListener(e -> sync.run());
        metaBox.addActionListener(e -> sync.run());
        opacitySlider.addChangeListener(e -> sync.run());
        Desktop.changed(textField, sync);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 4, 5, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridx = 0; c.gridy = 0; c.gridwidth = 2; c.weightx = 1.0;
        form.add(enableBox, c);

        c.gridy = 1; c.gridwidth = 1; c.weightx = 0;
        form.add(new JLabel("水印样式："), c);
        c.gridx = 1; c.weightx = 1.0;
        form.add(modeCombo, c);

        c.gridx = 0; c.gridy = 2; c.weightx = 0;
        form.add(new JLabel("水印文案："), c);
        c.gridx = 1; c.weightx = 1.0;
        form.add(textField, c);

        c.gridx = 1; c.gridy = 3;
        form.add(presets, c);

        c.gridx = 0; c.gridy = 4; c.gridwidth = 2;
        form.add(metaBox, c);

        c.gridy = 5; c.gridwidth = 1; c.weightx = 0;
        form.add(new JLabel("水印浓度："), c);
        JPanel sliderRow = new JPanel(new BorderLayout(8, 0));
        sliderRow.add(opacitySlider, BorderLayout.CENTER);
        sliderRow.add(opacityVal, BorderLayout.EAST);
        c.gridx = 1; c.weightx = 1.0;
        form.add(sliderRow, c);

        root.add(form, BorderLayout.CENTER);
        return root;
    }

    static void showWatermarkDialog(Window parent, ScreenshotEditor editor, Runnable onLiveUpdate) {
        JDialog dlg = new JDialog(parent, "截图水印设置", Dialog.ModalityType.MODELESS);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel body = buildWatermarkPanel(editor, onLiveUpdate);
        JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        JButton done = new JButton("完成");
        done.addActionListener(e -> dlg.dispose());
        south.add(done);
        body.add(south, BorderLayout.SOUTH);
        dlg.setContentPane(body);
        dlg.pack();
        dlg.setLocationRelativeTo(parent);
        dlg.setVisible(true);
    }

    // ==================== Offline OCR Extraction Panel & Dialog ====================

    static final class OcrPanel extends JPanel {
        final Desktop owner;
        final Supplier<BufferedImage> imageSupplier;
        final JLabel status = new JLabel("正在准备离线 OCR 文字识别…");
        final JTextArea area = new JTextArea(12, 46);
        final JButton copyAllBtn = new JButton("复制全部文字");
        final JButton copySelBtn = new JButton("复制选中");
        final JButton toTranslateBtn = new JButton("发送到翻译工具");
        final JButton retryBtn = new JButton("重新识别");
        final JButton cancelBtn = new JButton("取消");
        private TranslationService.Call activeCall;

        OcrPanel(Desktop owner, Supplier<BufferedImage> imageSupplier, Consumer<String> parentFeedback) {
            super(new BorderLayout(8, 8));
            this.owner = owner;
            this.imageSupplier = imageSupplier;
            setBorder(new EmptyBorder(12, 14, 12, 14));

            JPanel top = new JPanel(new BorderLayout(8, 0));
            status.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
            status.setForeground(new Color(22, 93, 255));
            top.add(status, BorderLayout.CENTER);
            JPanel topRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            topRight.add(cancelBtn);
            topRight.add(retryBtn);
            top.add(topRight, BorderLayout.EAST);

            area.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
            area.setLineWrap(true);
            area.setWrapStyleWord(true);
            area.setMargin(new Insets(8, 10, 8, 10));

            JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            copyAllBtn.addActionListener(e -> {
                String txt = area.getText();
                if (txt == null || txt.isEmpty()) return;
                LogDetails.copyLog(owner, ToolActivity.COPY_BODY, txt);
                status.setText("已复制全部识别文字（" + txt.length() + " 字符）");
                status.setForeground(new Color(0, 130, 105));
                if (parentFeedback != null) parentFeedback.accept("已复制提取的文字");
            });
            copySelBtn.addActionListener(e -> {
                String sel = area.getSelectedText();
                if (sel == null || sel.isEmpty()) sel = area.getText();
                if (sel == null || sel.isEmpty()) return;
                LogDetails.copyLog(owner, ToolActivity.COPY_SELECTION, sel);
                status.setText("已复制选中文字（" + sel.length() + " 字符）");
                status.setForeground(new Color(0, 130, 105));
            });
            toTranslateBtn.addActionListener(e -> {
                sendToTranslationTool(owner, imageSupplier.get(), area.getText(), false);
                if (parentFeedback != null) parentFeedback.accept("已将识别文本发送到翻译工具");
            });
            retryBtn.addActionListener(e -> startOcr());
            cancelBtn.addActionListener(e -> cancelOcr());

            bottom.add(copyAllBtn);
            bottom.add(copySelBtn);
            if (owner != null) bottom.add(toTranslateBtn);

            add(top, BorderLayout.NORTH);
            add(new JScrollPane(area), BorderLayout.CENTER);
            add(bottom, BorderLayout.SOUTH);
        }

        void startOcr() {
            cancelOcr();
            BufferedImage img = imageSupplier.get();
            if (img == null) {
                status.setText("当前没有可识别的截图");
                status.setForeground(Desktop.RED);
                return;
            }
            final TranslationService.Call call = new TranslationService.Call();
            activeCall = call;
            status.setText("正在执行 Windows 本机离线 OCR 识别（零上传）…");
            status.setForeground(new Color(22, 93, 255));
            cancelBtn.setEnabled(true);
            retryBtn.setEnabled(false);
            copyAllBtn.setEnabled(false);
            copySelBtn.setEnabled(false);
            toTranslateBtn.setEnabled(false);

            new SwingWorker<String, Void>() {
                @Override protected String doInBackground() throws Exception {
                    return ocrRunner.recognize(img, call);
                }
                @Override protected void done() {
                    if (activeCall != call) return;
                    activeCall = null;
                    cancelBtn.setEnabled(false);
                    retryBtn.setEnabled(true);
                    try {
                        String text = get();
                        area.setText(text);
                        area.setCaretPosition(0);
                        int lines = text.isEmpty() ? 0 : text.split("\n").length;
                        status.setText("识别完成 · 共 " + lines + " 行 / " + text.length() + " 字符（可自由编辑或复制）");
                        status.setForeground(new Color(0, 130, 105));
                        boolean has = !text.trim().isEmpty();
                        copyAllBtn.setEnabled(has);
                        copySelBtn.setEnabled(has);
                        toTranslateBtn.setEnabled(has);
                        if (owner != null) owner.workspace.toolActivity.details("logs", "截图提取文字", "完成", text);
                    } catch (Exception ex) {
                        Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                        status.setText("识别未完成：" + Objects.toString(cause.getMessage(), cause.toString()));
                        status.setForeground(Desktop.RED);
                    }
                }
            }.execute();
        }

        void cancelOcr() {
            if (activeCall != null) {
                activeCall.cancel();
                activeCall = null;
                cancelBtn.setEnabled(false);
                retryBtn.setEnabled(true);
                status.setText("已取消文字识别");
                status.setForeground(Desktop.MUTED);
            }
        }
    }

    static OcrPanel showOcrDialog(Window parent, Desktop owner, Supplier<BufferedImage> ocrImageSupplier, Consumer<String> feedback) {
        OcrPanel panel = new OcrPanel(owner, ocrImageSupplier, feedback);
        if (!GraphicsEnvironment.isHeadless()) {
            JDialog dlg = new JDialog(parent, "提取图片文字（离线 OCR）", Dialog.ModalityType.MODELESS);
            dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            dlg.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent e) { panel.cancelOcr(); }
                @Override public void windowClosed(WindowEvent e) { panel.cancelOcr(); }
            });
            dlg.setContentPane(panel);
            dlg.setSize(600, 440);
            dlg.setLocationRelativeTo(parent);
            dlg.setVisible(true);
        }
        panel.startOcr();
        return panel;
    }
}
