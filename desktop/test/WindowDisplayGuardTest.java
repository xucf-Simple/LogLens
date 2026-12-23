package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/** Verifies multi-monitor HDMI hot-plug window recovery and monospace font prioritization. */
public final class WindowDisplayGuardTest {
    static int checks;
    static void check(boolean cond, String why) {
        checks++;
        if (!cond) throw new AssertionError(why);
    }

    public static void main(String[] args) throws Exception {
        Rectangle laptop = new Rectangle(0, 0, 1280, 680);
        Rectangle externalRight = new Rectangle(1920, 0, 1920, 1040);
        Rectangle externalLeft = new Rectangle(-1920, 0, 1920, 1040);
        List<Rectangle> laptopOnly = Collections.singletonList(laptop);
        List<Rectangle> dual = Arrays.asList(laptop, externalRight);

        // 1. Window visibly on laptop stays untouched
        check(WindowDisplayGuard.recoverBounds(new Rectangle(100, 50, 1000, 600), laptopOnly, laptop) == null,
            "normal window on primary laptop screen stays unchanged");

        // 2. Window visibly on external right monitor stays untouched while plugged in
        check(WindowDisplayGuard.recoverBounds(new Rectangle(2000, 40, 1600, 900), dual, laptop) == null,
            "normal window on active external screen stays unchanged");

        // 3. HDMI unplugged: window stranded at x=2000 (external monitor vanished) is pulled back onto laptop
        Rectangle recoveredRight = WindowDisplayGuard.recoverBounds(new Rectangle(2000, 40, 1600, 900), laptopOnly, laptop);
        check(recoveredRight != null && laptop.contains(recoveredRight),
            "off-screen right external window recovered inside laptop usable bounds");
        check(recoveredRight.width <= laptop.width && recoveredRight.height <= laptop.height,
            "recovered oversized window clamped to laptop dimensions");

        // 4. HDMI unplugged from left monitor (negative x) is recovered cleanly
        Rectangle recoveredLeft = WindowDisplayGuard.recoverBounds(new Rectangle(-1800, 100, 1400, 800), laptopOnly, laptop);
        check(recoveredLeft != null && laptop.contains(recoveredLeft),
            "off-screen negative-x external window recovered inside primary screen");

        // 5. Title bar pushed above top edge (unreachable) is recovered
        Rectangle unreachableTitle = WindowDisplayGuard.recoverBounds(new Rectangle(100, -120, 900, 600), laptopOnly, laptop);
        check(unreachableTitle != null && unreachableTitle.y >= laptop.y,
            "window with unreachable title bar above screen top is recovered");

        // 6. Degenerate 0x0 or tiny bounds after display switch recovered safely
        Rectangle degenerate = WindowDisplayGuard.recoverBounds(new Rectangle(100, 100, 10, 10), laptopOnly, laptop);
        check(degenerate != null && degenerate.width >= 800 && degenerate.height >= 450 && laptop.contains(degenerate),
            "degenerate window size recovered to usable centered dimensions");

        // 7. Initial startup size clamps cleanly on 150%-scaled laptop screen
        Dimension clamped = WindowDisplayGuard.clampInitialSize(1680, 960, laptop);
        check(clamped.width <= laptop.width - 32 && clamped.height <= laptop.height - 32,
            "initial window size clamped within scaled laptop screen");

        // 8. Monospace prioritization in ColorSettings
        String[] ordered = ColorSettings.orderedFontFamilies();
        check(ordered.length > 0 && ColorSettings.isMonospace(ordered[0]),
            "first font in log font picker is a recommended monospace font: " + (ordered.length > 0 ? ordered[0] : "none"));
        check(ColorSettings.isMonospace("JetBrains Mono") && ColorSettings.isMonospace("Consolas"),
            "JetBrains Mono and Consolas recognized as monospace");
        check(!ColorSettings.isMonospace("Segoe UI") && !ColorSettings.isMonospace("Microsoft YaHei UI"),
            "Segoe UI and Microsoft YaHei UI flagged as non-monospace");

        // 9. Native Windows chrome configuration does NOT use setUndecorated(true) or setShape(...)
        if (!GraphicsEnvironment.isHeadless()) {
            SwingUtilities.invokeAndWait(() -> {
                Desktop.theme();
                JFrame probe = new JFrame("");
                Desktop.configureWindowChrome(probe);
                check(!probe.isUndecorated(), "main frame uses native decorations rather than undecorated SetWindowRgn hack");
                check(probe.getShape() == null, "main frame has no fragile setShape clipping");
                probe.dispose();
            });
        }

        System.out.println("PASS window display guard & monospace picker: " + checks + " assertions");
        System.exit(0);
    }
}
