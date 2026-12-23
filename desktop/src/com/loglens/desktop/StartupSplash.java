package com.loglens.desktop;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

final class StartupSplash extends JComponent {
    private static final Color BACKGROUND = LightWorkspace.CHROME_BACKGROUND;
    static final int DURATION_MS = 1000;
    private static final String TITLE = "LogLens";
    private static final String DESCRIPTION = "移动应用测试与问题排查工作台";
    private static final String CAPABILITIES = "设备调试 · 实时日志 · 网络抓包 · 接口测试 · 弱网模拟";
    private static final String RAIN_CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789{}<>/+-";
    private static final Font RAIN_FONT = new Font(Font.MONOSPACED, Font.PLAIN, 14);
    private final BufferedImage logo;
    private final Timer timer;
    private long startedAt;
    private long elapsed;
    private Runnable finished;

    StartupSplash(BufferedImage logo) {
        this.logo = logo;
        setName("startup-splash");
        setOpaque(true);
        setBackground(BACKGROUND);
        timer = new Timer(25, event -> {
            elapsed = (System.nanoTime() - startedAt) / 1_000_000;
            repaint();
            if (elapsed >= DURATION_MS && finished != null) {
                finishAnimation();
            }
        });
    }

    static BufferedImage loadLogo() {
        File home = new File(System.getProperty("loglens.home", System.getProperty("user.dir")));
        for (File path : new File[]{new File(home, "icon.png"), new File(home, "android/res/drawable-nodpi/ic_logo.png")}) {
            try {
                if (path.isFile()) {
                    BufferedImage image = ImageIO.read(path);
                    if (image != null) return image;
                }
            } catch (IOException ignored) {
                // Try the next copy of the app logo.
            }
        }
        return null;
    }

    static java.util.List<java.awt.Image> windowIcons(BufferedImage logo) {
        java.util.List<java.awt.Image> icons = new java.util.ArrayList<>();
        if (logo == null) return icons;
        int[] sizes = {256, 128, 64, 48, 32, 24, 16};
        BufferedImage prev = logo;
        for (int size : sizes) {
            if (prev.getWidth() > size * 2) {
                prev = scaleIcon(prev, Math.max(size, prev.getWidth() / 2));
            }
            BufferedImage scaled = scaleIcon(prev, size);
            icons.add(scaled);
            prev = scaled;
        }
        return icons;
    }

    private static BufferedImage scaleIcon(BufferedImage src, int size) {
        BufferedImage dst = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(src, 0, 0, size, size, null);
        g.dispose();
        return dst;
    }

    void play(Runnable onFinish) {
        elapsed = 0;
        startedAt = System.nanoTime();
        finished = onFinish;
        timer.start();
    }

    private void finishAnimation() {
        timer.stop();
        Runnable action = finished;
        finished = null;
        action.run();
    }

    @Override
    public void removeNotify() {
        timer.stop();
        finished = null;
        super.removeNotify();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        paintFrame((Graphics2D) graphics, elapsed);
    }

    void paintFrame(Graphics2D graphics, long milliseconds) {
        int width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            float centerX = width / 2f, centerY = height * .48f;
            g.setPaint(new RadialGradientPaint(centerX, centerY, Math.max(width, height) * .64f,
                new float[]{0, .50f, 1}, new Color[]{Desktop.BG, new Color(0xF9FCF5), BACKGROUND}));
            g.fillRect(0, 0, width, height);
            paintRain(g, width, height, milliseconds);
            g.setPaint(new RadialGradientPaint(centerX, centerY, Math.min(width * .54f, height * .75f),
                new float[]{0, .42f, 1}, new Color[]{new Color(255, 255, 255, 244), new Color(255, 255, 255, 174), new Color(255, 255, 255, 0)}));
            g.fillRect(0, 0, width, height);
            paintBrand(g, width, centerY, milliseconds);
        } finally {
            g.dispose();
        }
    }

    private void paintRain(Graphics2D g, int width, int height, long milliseconds) {
        g.setFont(RAIN_FONT);
        int cellWidth = width >= 1100 ? 24 : 22;
        int cellHeight = 19;
        int totalRows = height / cellHeight + 1;
        int columns = width / cellWidth;
        int left = (width - columns * cellWidth) / 2;
        for (int column = 0; column < columns; column++) {
            if (noise(column, 0) % 11 < 2) continue;
            int length = 10 + noise(column, 1) % 20;
            double speed = 4.0 + noise(column, 2) % 65 / 10.0;
            double travel = milliseconds * speed / 1000.0;
            int period = totalRows + length + 5;
            int base = noise(column, 3) % period;
            int steps = base + (int) travel;
            int head = steps % period;
            int yOffset = (int) ((travel - (int) travel) * cellHeight);
            int x = left + column * cellWidth + 5;
            for (int tail = 0; tail < length; tail++) {
                int row = head - tail;
                int y = row * cellHeight + yOffset;
                if (y < 0 || y > height + cellHeight) continue;
                int index = noise(column, (steps / period) * 131 + row + 41) % RAIN_CHARACTERS.length();
                int opacity = (int) ((1 - tail / (float) length) * (62 + noise(column, 4) % 52));
                Color tint = tail == 0 ? new Color(79, 115, 101, Math.min(151, opacity + 38))
                    : new Color(96, 131, 115, opacity);
                g.setColor(tint);
                g.drawString(RAIN_CHARACTERS.substring(index, index + 1), x, y);
            }
        }
    }

    private void paintBrand(Graphics2D g, int width, float centerY, long milliseconds) {
        Font ui = getFont();
        if (ui == null) ui = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
        Font titleFont = new Font(Font.SANS_SERIF, Font.BOLD, width < 700 ? 46 : 58);
        Font descriptionFont = ui.deriveFont(Font.PLAIN, 19f);
        Font capabilitiesFont = ui.deriveFont(Font.PLAIN, 14f);
        float logoProgress = progress(milliseconds, 35, 295);
        float titleProgress = progress(milliseconds, 340, 315);
        float textProgress = progress(milliseconds, 535, 240);
        int size = width < 700 ? 55 : 66;
        int gap = width < 700 ? 14 : 20;
        g.setFont(titleFont);
        FontMetrics metrics = g.getFontMetrics();
        int titleWidth = metrics.stringWidth(TITLE);
        float groupLeft = (width - titleWidth - (logo == null ? 0 : size + gap)) / 2f;
        float logoY = centerY - 38 - size / 2f;
        if (logo != null && logoProgress > 0) {
            float logoX = groupLeft + 30 * (1 - logoProgress);
            Graphics2D icon = (Graphics2D) g.create();
            icon.setComposite(AlphaComposite.SrcOver.derive(logoProgress));
            icon.clip(new RoundRectangle2D.Float(logoX, logoY, size, size, size * .32f, size * .32f));
            icon.drawImage(logo, Math.round(logoX), Math.round(logoY), size, size, null);
            icon.dispose();
        }
        if (titleProgress > 0) {
            float titleX = groupLeft + (logo == null ? 0 : size + gap) + 34 * (1 - titleProgress);
            float baseline = centerY - 38 + (metrics.getAscent() - metrics.getDescent()) / 2f;
            g.setComposite(AlphaComposite.SrcOver.derive(titleProgress));
            g.setColor(Desktop.TEXT);
            g.drawString(TITLE, titleX, baseline);
        }
        if (textProgress > 0) {
            g.setComposite(AlphaComposite.SrcOver.derive(textProgress));
            g.setFont(descriptionFont);
            g.setColor(new Color(0x43534D));
            drawCentered(g, DESCRIPTION, width, centerY + 34);
            g.setFont(capabilitiesFont);
            g.setColor(new Color(0x596B63));
            drawCentered(g, CAPABILITIES, width, centerY + 69);
        }
    }

    private static void drawCentered(Graphics2D g, String text, int width, float baseline) {
        g.drawString(text, (width - g.getFontMetrics().stringWidth(text)) / 2f, baseline);
    }

    private static float progress(long milliseconds, int delay, int duration) {
        float time = Math.max(0, Math.min(1, (milliseconds - delay) / (float) duration));
        float remaining = 1 - time;
        return 1 - remaining * remaining * remaining;
    }

    private static int noise(int column, int row) {
        int value = column * 0x1f123bb5 + row * 0x5f356495 + 0x621b;
        value ^= value >>> 15;
        value *= 0x45d9f3b;
        return (value ^ (value >>> 16)) & Integer.MAX_VALUE;
    }
}

