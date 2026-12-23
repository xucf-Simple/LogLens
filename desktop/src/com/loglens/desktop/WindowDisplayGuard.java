package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;

/**
 * Protects top-level frames from becoming invisible or unreachable after Windows
 * HDMI / external monitor hot-plug, DPI changes, sleep/wake, or display topology shifts.
 */
final class WindowDisplayGuard {
    static final int MIN_VISIBLE_W = 160;
    static final int MIN_VISIBLE_H = 60;
    static final int TITLE_REACH_MARGIN = 48;

    private WindowDisplayGuard() {}

    /**
     * Installs display-change, activation, deiconification, and state-change guards on the frame.
     */
    static void install(JFrame frame) {
        if (frame == null) return;
        javax.swing.Timer settle = new javax.swing.Timer(180, e -> ensureVisible(frame));
        settle.setRepeats(false);
        Runnable schedule = () -> {
            if (!frame.isDisplayable()) return;
            settle.restart();
        };

        frame.addPropertyChangeListener("graphicsConfiguration", e -> schedule.run());
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) { schedule.run(); }
            @Override public void windowActivated(WindowEvent e) { schedule.run(); }
            @Override public void windowDeiconified(WindowEvent e) { schedule.run(); }
        });
        frame.addWindowStateListener(e -> {
            int oldState = e.getOldState();
            int newState = e.getNewState();
            if ((oldState & Frame.ICONIFIED) != 0 && (newState & Frame.ICONIFIED) == 0) {
                schedule.run();
            } else if ((newState & Frame.MAXIMIZED_BOTH) != 0) {
                schedule.run();
            }
        });
    }

    /** Returns usable (taskbar-inset-adjusted) rectangles for all currently connected monitors. */
    static List<Rectangle> activeScreenBounds() {
        List<Rectangle> result = new ArrayList<>();
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            Toolkit toolkit = Toolkit.getDefaultToolkit();
            for (GraphicsDevice device : ge.getScreenDevices()) {
                GraphicsConfiguration gc = device.getDefaultConfiguration();
                if (gc == null) continue;
                Rectangle b = gc.getBounds();
                if (b == null || b.width <= 0 || b.height <= 0) continue;
                Insets insets = toolkit.getScreenInsets(gc);
                Rectangle usable = new Rectangle(
                    b.x + insets.left,
                    b.y + insets.top,
                    Math.max(100, b.width - insets.left - insets.right),
                    Math.max(100, b.height - insets.top - insets.bottom)
                );
                result.add(usable);
            }
        } catch (HeadlessException ignored) {
        }
        return result;
    }

    /** Returns the primary monitor's usable bounds, or a sensible fallback in headless environments. */
    static Rectangle primaryScreenBounds() {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            GraphicsDevice primary = ge.getDefaultScreenDevice();
            GraphicsConfiguration gc = primary.getDefaultConfiguration();
            Rectangle b = gc.getBounds();
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            return new Rectangle(
                b.x + insets.left,
                b.y + insets.top,
                Math.max(320, b.width - insets.left - insets.right),
                Math.max(240, b.height - insets.top - insets.bottom)
            );
        } catch (HeadlessException ignored) {
            return new Rectangle(0, 0, 1440, 900);
        }
    }

    /** Clamps an initial startup window size so it never exceeds the primary screen on scaled laptops. */
    static Dimension clampInitialSize(int preferredW, int preferredH, Rectangle primary) {
        if (primary == null || primary.width <= 0 || primary.height <= 0) {
            return new Dimension(preferredW, preferredH);
        }
        int maxW = Math.max(640, primary.width - 32);
        int maxH = Math.max(420, primary.height - 32);
        return new Dimension(Math.min(preferredW, maxW), Math.min(preferredH, maxH));
    }

    /**
     * Pure geometry decision: returns null if {@code current} is safely visible and reachable on at least
     * one active screen; otherwise returns a recovered rectangle inside {@code primary}.
     */
    static Rectangle recoverBounds(Rectangle current, List<Rectangle> screens, Rectangle primary) {
        if (primary == null || primary.width <= 0 || primary.height <= 0) return null;
        if (screens == null || screens.isEmpty()) screens = Collections.singletonList(primary);

        boolean degenerate = current == null || current.width < 200 || current.height < 150;
        if (!degenerate) {
            int reqW = Math.min(MIN_VISIBLE_W, Math.max(80, current.width / 3));
            int reqH = Math.min(MIN_VISIBLE_H, Math.max(40, current.height / 3));
            for (Rectangle screen : screens) {
                Rectangle hit = current.intersection(screen);
                boolean enoughArea = !hit.isEmpty() && hit.width >= reqW && hit.height >= reqH;
                boolean titleReachable = current.y >= screen.y - 8 && current.y <= screen.y + screen.height - TITLE_REACH_MARGIN;
                if (enoughArea && titleReachable) {
                    return null;
                }
            }
        }

        int targetW = degenerate ? Math.min(1440, primary.width - 32) : Math.min(current.width, Math.max(640, primary.width - 24));
        int targetH = degenerate ? Math.min(860, primary.height - 32) : Math.min(current.height, Math.max(420, primary.height - 24));
        targetW = Math.max(Math.min(800, primary.width), Math.min(targetW, primary.width));
        targetH = Math.max(Math.min(450, primary.height), Math.min(targetH, primary.height));
        int targetX = primary.x + Math.max(0, (primary.width - targetW) / 2);
        int targetY = primary.y + Math.max(0, (primary.height - targetH) / 2);
        return new Rectangle(targetX, targetY, targetW, targetH);
    }

    /** Ensures the live frame is visible on an active monitor, clearing any stale window shape and refreshing layout. */
    static void ensureVisible(JFrame frame) {
        if (frame == null || !frame.isDisplayable() || !frame.isVisible()) return;
        int state = frame.getExtendedState();
        if ((state & Frame.ICONIFIED) != 0) return;

        // Clear any stray shape clipping if present
        if (frame.getShape() != null) {
            try { frame.setShape(null); } catch (Exception ignored) {}
        }

        List<Rectangle> screens = activeScreenBounds();
        Rectangle primary = primaryScreenBounds();
        Rectangle current = frame.getBounds();
        Rectangle recovered = recoverBounds(current, screens, primary);
        if (recovered != null) {
            boolean wasMaximized = (state & Frame.MAXIMIZED_BOTH) != 0;
            if (wasMaximized) {
                frame.setExtendedState(state & ~Frame.MAXIMIZED_BOTH);
            }
            frame.setBounds(recovered);
            if (wasMaximized) {
                SwingUtilities.invokeLater(() -> {
                    if (frame.isDisplayable() && frame.isVisible()) {
                        frame.setExtendedState(frame.getExtendedState() | Frame.MAXIMIZED_BOTH);
                        frame.validate();
                        frame.repaint();
                    }
                });
            }
        }
        frame.validate();
        frame.repaint();
    }
}
