package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * Built-in Light & Dark color schemes inspired by Google Gemini CLI (/theme),
 * plus the default LogLens light theme. Supports instant live switching without restart.
 */
final class AppTheme {
    static final String DEFAULT_ID = "loglens-light";
    static final String PREF_KEY = "appTheme";

    static final class Spec {
        final String id;
        final String name;
        final String subtitle;
        final boolean dark;
        final Color bg;
        final Color panel;
        final Color chromeBg;
        final Color navSelection;
        final Color inputBg;
        final Color border;
        final Color text;
        final Color muted;
        final Color accent;
        final Color red;
        final Color rowHighlight;
        final Color selectionBg;
        final Color matchOther;
        final Color matchCurrent;
        final Color iconTint;
        final Color[] levelColors; // V, D, I, W, E, A
        final Color[] levelBadges; // V, D, I, W, E, A
        final Color syntaxEvent, syntaxKey, syntaxValue, syntaxNumber, syntaxBool, syntaxLink;
        final Color termBg, termFg;

        Spec(
            String id, String name, String subtitle, boolean dark,
            Color bg, Color panel, Color chromeBg, Color navSelection, Color inputBg,
            Color border, Color text, Color muted, Color accent, Color red,
            Color rowHighlight, Color selectionBg, Color matchOther, Color matchCurrent, Color iconTint,
            Color[] levelColors, Color[] levelBadges,
            Color syntaxEvent, Color syntaxKey, Color syntaxValue, Color syntaxNumber, Color syntaxBool, Color syntaxLink,
            Color termBg, Color termFg
        ) {
            this.id = id;
            this.name = name;
            this.subtitle = subtitle;
            this.dark = dark;
            this.bg = bg;
            this.panel = panel;
            this.chromeBg = chromeBg;
            this.navSelection = navSelection;
            this.inputBg = inputBg;
            this.border = border;
            this.text = text;
            this.muted = muted;
            this.accent = accent;
            this.red = red;
            this.rowHighlight = rowHighlight;
            this.selectionBg = selectionBg;
            this.matchOther = matchOther;
            this.matchCurrent = matchCurrent;
            this.iconTint = iconTint;
            this.levelColors = levelColors;
            this.levelBadges = levelBadges;
            this.syntaxEvent = syntaxEvent;
            this.syntaxKey = syntaxKey;
            this.syntaxValue = syntaxValue;
            this.syntaxNumber = syntaxNumber;
            this.syntaxBool = syntaxBool;
            this.syntaxLink = syntaxLink;
            this.termBg = termBg;
            this.termFg = termFg;
        }

        Color[] swatches() {
            return new Color[]{bg, chromeBg, accent, syntaxEvent, syntaxValue, syntaxNumber, red};
        }
    }

    private static final List<Spec> THEMES = Collections.unmodifiableList(buildThemes());
    private static final Map<String, Spec> BY_ID = new LinkedHashMap<>();
    static {
        for (Spec s : THEMES) BY_ID.put(s.id, s);
    }

    private static volatile Spec current = BY_ID.get(DEFAULT_ID);
    private static Boolean installedDark = null;
    static int themeGeneration = 0;
    private static javax.swing.Timer deferredSyncTimer;

    private AppTheme() {}

    static List<Spec> all() { return THEMES; }
    static Spec current() { return current; }
    static Spec defaultTheme() { return BY_ID.get(DEFAULT_ID); }

    static Spec byId(String id) {
        if (id == null || id.trim().isEmpty()) return defaultTheme();
        Spec found = BY_ID.get(id.trim());
        return found != null ? found : defaultTheme();
    }

    private static Color c(int rgb) { return new Color(rgb); }

    private static List<Spec> buildThemes() {
        List<Spec> list = new ArrayList<>();

        // ==================== LIGHT THEMES (7) ====================

        // 1. LogLens Default (exact pixel-identical legacy palette)
        list.add(new Spec(
            DEFAULT_ID, "LogLens 默认", "柔和米绿浅色（原始默认样式）", false,
            new Color(255, 255, 255), new Color(246, 247, 249), new Color(0xF7FCEE), new Color(0xEAF0E3), new Color(250, 252, 255),
            new Color(229, 233, 239), new Color(37, 43, 53), new Color(112, 125, 144), new Color(57, 119, 232), new Color(203, 66, 86),
            new Color(234, 241, 255), new Color(220, 233, 255), new Color(255, 239, 179), new Color(255, 202, 124), new Color(117, 132, 152),
            new Color[]{new Color(110, 123, 143), new Color(112, 128, 154), new Color(62, 101, 126), new Color(166, 105, 22), new Color(201, 67, 85), new Color(177, 42, 65)},
            new Color[]{new Color(242, 244, 247), new Color(237, 241, 248), new Color(235, 244, 248), new Color(255, 244, 219), new Color(255, 234, 238), new Color(255, 225, 232)},
            new Color(121, 65, 180), new Color(0, 119, 135), new Color(45, 120, 77), new Color(175, 99, 21), new Color(153, 65, 118), new Color(46, 111, 210),
            c(0x16191F), c(0xE6EDF3)
        ));

        // 2. Gemini CLI - Default Light
        list.add(new Spec(
            "default-light", "Default Light", "Gemini CLI 默认浅色 · 谷歌蓝紫高亮", false,
            c(0xFFFFFF), c(0xF5F7FA), c(0xF0F4F9), c(0xE1EBFA), c(0xF8FAFD),
            c(0xDCE3EE), c(0x202124), c(0x5F6368), c(0x1A73E8), c(0xD93025),
            c(0xE8F0FE), c(0xD2E3FC), c(0xFEF0B5), c(0xFCD36E), c(0x5F6368),
            new Color[]{c(0x70757A), c(0x5F6368), c(0x1A73E8), c(0xB06000), c(0xD93025), c(0xA50E0E)},
            new Color[]{c(0xF1F3F4), c(0xE8EEF5), c(0xE8F0FE), c(0xFEF7E0), c(0xFCE8E6), c(0xFAD2CF)},
            c(0x8430CE), c(0x007B83), c(0x137333), c(0xB06000), c(0xA142F4), c(0x1A73E8),
            c(0x1B1F27), c(0xE8EAED)
        ));

        // 3. Gemini CLI - GitHub Light
        list.add(new Spec(
            "github-light", "GitHub Light", "GitHub 经典清爽浅灰白 · 高辨识度", false,
            c(0xFFFFFF), c(0xF6F8FA), c(0xEFF3F6), c(0xDDE8F8), c(0xF6F8FA),
            c(0xD0D7DE), c(0x1F2328), c(0x656D76), c(0x0969DA), c(0xCF222E),
            c(0xDDF4FF), c(0xB6E3FF), c(0xFFF8C5), c(0xFAE17D), c(0x57606A),
            new Color[]{c(0x6E7781), c(0x57606A), c(0x0969DA), c(0x9A6700), c(0xCF222E), c(0xA40E26)},
            new Color[]{c(0xF6F8FA), c(0xEAEEF2), c(0xDDF4FF), c(0xFFF8C5), c(0xFFEBE9), c(0xFFD7D5)},
            c(0x8250DF), c(0x0550AE), c(0x116329), c(0x953800), c(0xCF222E), c(0x0969DA),
            c(0x161B22), c(0xE6EDF3)
        ));

        // 4. Gemini CLI - Google Code
        list.add(new Spec(
            "google-code", "Google Code", "经典 Google Code 语法配色 · 极简白底", false,
            c(0xFFFFFF), c(0xF4F6F8), c(0xEEF2F7), c(0xDCE6F5), c(0xF7F9FB),
            c(0xD7DEE8), c(0x1F2328), c(0x666666), c(0x0066CC), c(0x880000),
            c(0xE6F0FA), c(0xCBE0F5), c(0xFFF2B2), c(0xFFD966), c(0x666666),
            new Color[]{c(0x777777), c(0x555555), c(0x000088), c(0x885500), c(0x880000), c(0x660000)},
            new Color[]{c(0xF2F2F2), c(0xEAEFF5), c(0xE6ECFA), c(0xFFF3D6), c(0xFBE6E6), c(0xF5D0D0)},
            c(0x660066), c(0x006666), c(0x008800), c(0x006666), c(0x000088), c(0x0066CC),
            c(0x1A1D23), c(0xE8ECF2)
        ));

        // 5. Gemini CLI - Ayu Light
        list.add(new Spec(
            "ayu-light", "Ayu Light", "暖纸白底 · 暖橙与翠绿护眼浅色", false,
            c(0xFAFAFA), c(0xF3F4F5), c(0xF5F2EC), c(0xEBE4D8), c(0xF7F6F3),
            c(0xE1DFDA), c(0x5C6166), c(0x8A9199), c(0x399EE6), c(0xF07171),
            c(0xEBF3FA), c(0xD1E4F4), c(0xFBE9B7), c(0xF7CF79), c(0x787E87),
            new Color[]{c(0x8A9199), c(0x6C737A), c(0x399EE6), c(0xE6901A), c(0xF07171), c(0xD94545)},
            new Color[]{c(0xF0F1F2), c(0xEBF0F5), c(0xE6F4FC), c(0xFEF3DB), c(0xFDEAEA), c(0xFAD6D6)},
            c(0xA37ACC), c(0x4CBF99), c(0x86B300), c(0xFA8D3E), c(0xED9366), c(0x399EE6),
            c(0x0F1419), c(0xE6E1CF)
        ));

        // 6. Gemini CLI - Xcode
        list.add(new Spec(
            "xcode", "Xcode", "macOS Xcode 清爽浅灰白 · 紫红语法", false,
            c(0xFFFFFF), c(0xF5F5F7), c(0xEFEFF2), c(0xDFE8FA), c(0xF7F7FA),
            c(0xDCDCE0), c(0x1D1D1F), c(0x6E6E73), c(0x0E7AFE), c(0xC41A16),
            c(0xE8F2FF), c(0xC7E0FF), c(0xFFF1B8), c(0xFFD666), c(0x6E6E73),
            new Color[]{c(0x86868B), c(0x5A5A60), c(0x1C00CF), c(0x8C5800), c(0xC41A16), c(0x9E0F0C)},
            new Color[]{c(0xF2F2F5), c(0xEAEAF0), c(0xE7EEFD), c(0xFFF3D4), c(0xFDE8E8), c(0xFAD2D2)},
            c(0xAD3DA4), c(0x3F6E74), c(0x007400), c(0x1C00CF), c(0xAD3DA4), c(0x0E7AFE),
            c(0x1E1F24), c(0xFFFFFF)
        ));

        // 7. Gemini CLI - ANSI Light
        list.add(new Spec(
            "ansi-light", "ANSI Light", "高对比标准 ANSI 浅色主题", false,
            c(0xFFFFFF), c(0xF2F4F7), c(0xECEFF4), c(0xDDE4F0), c(0xF6F8FB),
            c(0xD5DCE6), c(0x111111), c(0x555555), c(0x005CC5), c(0xCC0000),
            c(0xE4EFFF), c(0xC2DCFF), c(0xFFF0A6), c(0xFFD24D), c(0x555555),
            new Color[]{c(0x666666), c(0x444444), c(0x005CC5), c(0xB35900), c(0xCC0000), c(0x990000)},
            new Color[]{c(0xEFEFEF), c(0xE6ECF5), c(0xE1EEFF), c(0xFFF2CC), c(0xFFE5E5), c(0xFFCCCC)},
            c(0x800080), c(0x007A7A), c(0x008000), c(0xB35900), c(0x800080), c(0x005CC5),
            c(0x121212), c(0xECECEC)
        ));

        // ==================== DARK THEMES (7) ====================

        // 8. Gemini CLI - Default (Dark)
        list.add(new Spec(
            "default-dark", "Default", "Gemini CLI 默认深色 · 暮蓝紫强调色", true,
            c(0x1E1E2E), c(0x181825), c(0x14141F), c(0x2A2D42), c(0x25263A),
            c(0x313244), c(0xCDD6F4), c(0x9399B2), c(0x89B4FA), c(0xF38BA8),
            c(0x2A2F4A), c(0x3B4261), c(0x5B4B2A), c(0x856629), c(0x9399B2),
            new Color[]{c(0x7F849C), c(0x9399B2), c(0x89B4FA), c(0xF9E2AF), c(0xF38BA8), c(0xFF6B8B)},
            new Color[]{c(0x2A2B3D), c(0x272B3F), c(0x22304A), c(0x3D3525), c(0x402430), c(0x4A1E2D)},
            c(0xCBA6F7), c(0x89DCEB), c(0xA6E3A1), c(0xFAB387), c(0xF5C2E7), c(0x89B4FA),
            c(0x181825), c(0xCDD6F4)
        ));

        // 9. Gemini CLI - Dracula
        list.add(new Spec(
            "dracula", "Dracula", "经典紫黑暗色 · 粉紫青高对比", true,
            c(0x282A36), c(0x21222C), c(0x191A21), c(0x343746), c(0x2F3242),
            c(0x3B3E52), c(0xF8F8F2), c(0x8E97B8), c(0xBD93F9), c(0xFF5555),
            c(0x35384B), c(0x44475A), c(0x5C5230), c(0x877233), c(0x9FA8C9),
            new Color[]{c(0x7B84A8), c(0x9FA8C9), c(0x8BE9FD), c(0xFFB86C), c(0xFF5555), c(0xFF6E6E)},
            new Color[]{c(0x313444), c(0x2E344A), c(0x243B46), c(0x453628), c(0x47262C), c(0x52212B)},
            c(0xFF79C6), c(0x8BE9FD), c(0x50FA7B), c(0xFFB86C), c(0xBD93F9), c(0x8BE9FD),
            c(0x21222C), c(0xF8F8F2)
        ));

        // 10. Gemini CLI - Atom One
        list.add(new Spec(
            "atom-one", "Atom One", "经典 One Dark 灰蓝暗色 · 久看不累", true,
            c(0x282C34), c(0x21252B), c(0x1C1F24), c(0x2F3542), c(0x2C313C),
            c(0x3A404D), c(0xABB2BF), c(0x7F848E), c(0x61AFEF), c(0xE06C75),
            c(0x2E3440), c(0x3E4451), c(0x574B2D), c(0x806A33), c(0x9099A8),
            new Color[]{c(0x7F848E), c(0x9099A8), c(0x61AFEF), c(0xE5C07B), c(0xE06C75), c(0xF06875)},
            new Color[]{c(0x303540), c(0x2D3442), c(0x233547), c(0x423A29), c(0x452A2E), c(0x4F242A)},
            c(0xC678DD), c(0x56B6C2), c(0x98C379), c(0xD19A66), c(0xC678DD), c(0x61AFEF),
            c(0x21252B), c(0xABB2BF)
        ));

        // 11. Gemini CLI - Ayu (Dark)
        list.add(new Spec(
            "ayu-dark", "Ayu", "极深墨蓝暗色 · 琥珀暖金高亮", true,
            c(0x0B0E14), c(0x11151C), c(0x0D1017), c(0x1B2230), c(0x151A24),
            c(0x232A38), c(0xBFBDB6), c(0x727A88), c(0xFFB454), c(0xF07178),
            c(0x161D29), c(0x273747), c(0x4A3D1D), c(0x735B22), c(0x8790A0),
            new Color[]{c(0x6C7380), c(0x8790A0), c(0x59C2FF), c(0xFFB454), c(0xF07178), c(0xFF5C6C)},
            new Color[]{c(0x171C26), c(0x16202E), c(0x142638), c(0x332818), c(0x361B22), c(0x401620)},
            c(0xD2A6FF), c(0x95E6CB), c(0xAAD94C), c(0xFFB454), c(0xF29668), c(0x59C2FF),
            c(0x0B0E14), c(0xBFBDB6)
        ));

        // 12. Gemini CLI - GitHub (Dark)
        list.add(new Spec(
            "github-dark", "GitHub", "GitHub Dark 深板岩灰 · 开发者首选", true,
            c(0x0D1117), c(0x161B22), c(0x090D13), c(0x1F2937), c(0x161B22),
            c(0x30363D), c(0xE6EDF3), c(0x8B949E), c(0x58A6FF), c(0xF85149),
            c(0x172233), c(0x264F78), c(0x52421E), c(0x7D6122), c(0x8B949E),
            new Color[]{c(0x7D8590), c(0x8B949E), c(0x58A6FF), c(0xD29922), c(0xF85149), c(0xFF7B72)},
            new Color[]{c(0x1C2128), c(0x1A222E), c(0x16283D), c(0x382B14), c(0x3D1C1F), c(0x49181C)},
            c(0xD2A8FF), c(0x79C0FF), c(0x7EE787), c(0xFFA657), c(0xFF7B72), c(0x58A6FF),
            c(0x0D1117), c(0xE6EDF3)
        ));

        // 13. Tokyo Night (Bonus popular dark scheme)
        list.add(new Spec(
            "tokyo-night", "Tokyo Night", "东京夜景靛蓝暗色 · 柔和霓虹高亮", true,
            c(0x1A1B26), c(0x16161E), c(0x13141C), c(0x282E44), c(0x222436),
            c(0x2F3549), c(0xC0CAF5), c(0x787C99), c(0x7AA2F7), c(0xF7768E),
            c(0x24283B), c(0x364A82), c(0x54462A), c(0x7D6530), c(0x8992B5),
            new Color[]{c(0x6D7394), c(0x8992B5), c(0x7AA2F7), c(0xE0AF68), c(0xF7768E), c(0xFF5D7A)},
            new Color[]{c(0x232638), c(0x232940), c(0x202D47), c(0x3A3122), c(0x3D212B), c(0x471B29)},
            c(0xBB9AF7), c(0x7DCFFF), c(0x9ECE6A), c(0xFF9E64), c(0xBB9AF7), c(0x7AA2F7),
            c(0x16161E), c(0xC0CAF5)
        ));

        // 14. Gemini CLI - ANSI (Dark)
        list.add(new Spec(
            "ansi-dark", "ANSI", "经典终端高对比纯黑深色", true,
            c(0x121212), c(0x1C1C1C), c(0x0D0D0D), c(0x282C34), c(0x222222),
            c(0x333333), c(0xECECEC), c(0x9E9E9E), c(0x5C9EFF), c(0xFF6B6B),
            c(0x1E2633), c(0x2E436E), c(0x57481E), c(0x826B24), c(0xA6A6A6),
            new Color[]{c(0x8C8C8C), c(0xA6A6A6), c(0x5C9EFF), c(0xF2C94C), c(0xFF6B6B), c(0xFF5252)},
            new Color[]{c(0x222222), c(0x222730), c(0x1A2940), c(0x3A3117), c(0x3D1D1D), c(0x4A1818)},
            c(0xD670D6), c(0x4DD0E1), c(0x4EC96B), c(0xF2C94C), c(0xD670D6), c(0x5C9EFF),
            c(0x121212), c(0xECECEC)
        ));

        return list;
    }

    /** Installs FlatLaf & UIManager defaults for {@code spec} and updates global color tokens. */
    static void installLaf(Spec spec) {
        if (spec == null) spec = defaultTheme();
        current = spec;

        Desktop.BG = spec.bg;
        Desktop.PANEL = spec.panel;
        Desktop.TEXT = spec.text;
        Desktop.MUTED = spec.muted;
        Desktop.BORDER = spec.border;
        Desktop.BLUE = spec.accent;
        Desktop.RED = spec.red;

        LightWorkspace.CHROME_BACKGROUND = spec.chromeBg;
        LightWorkspace.NAV_SELECTION = spec.navSelection;
        SearchSurface.BACKGROUND = spec.inputBg;
        SearchSurface.DIVIDER = spec.border;
        ToolLayout.BACK = spec.dark ? spec.bg : new Color(247, 249, 252);
        ToolLayout.LINE = spec.dark ? spec.border : new Color(224, 230, 239);
        ToolLayout.BLUE = spec.accent;
        ToolLayout.MUTED = spec.muted;

        boolean needLafSetup = installedDark == null
            || installedDark.booleanValue() != spec.dark
            || !(UIManager.getLookAndFeel() instanceof com.formdev.flatlaf.FlatLaf);
        Color softBorder = spec.dark ? spec.border : new Color(0xDC, 0xE3, 0xEC);
        Color hoverBorder = spec.dark ? blend(spec.border, spec.muted, 0.45f) : new Color(0xBF, 0xCB, 0xDA);
        Color disabledBorder = spec.dark ? blend(spec.bg, spec.border, 0.65f) : new Color(0xE8, 0xED, 0xF3);
        Color ctrlBg = spec.dark ? spec.panel : Color.WHITE;
        Color inputSurface = spec.dark ? spec.inputBg : Color.WHITE;
        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("@componentBorderColor", hex(softBorder));
        extra.put("Component.borderColor", hex(softBorder));
        extra.put("Component.focusedBorderColor", hex(spec.accent));
        extra.put("Component.disabledBorderColor", hex(disabledBorder));
        extra.put("Component.focusWidth", "1");
        extra.put("Component.innerFocusWidth", "0");
        extra.put("Component.arc", "8");
        extra.put("Button.arc", "8");
        extra.put("TextComponent.arc", "8");
        extra.put("Button.borderColor", hex(softBorder));
        extra.put("Button.hoverBorderColor", hex(hoverBorder));
        extra.put("Button.focusedBorderColor", hex(spec.accent));
        extra.put("Button.disabledBorderColor", hex(disabledBorder));
        extra.put("Button.background", hex(ctrlBg));
        extra.put("Button.hoverBackground", hex(spec.rowHighlight));
        extra.put("TextField.background", hex(inputSurface));
        extra.put("TextField.disabledBackground", hex(spec.panel));
        extra.put("ComboBox.background", hex(inputSurface));
        extra.put("ComboBox.buttonBackground", hex(inputSurface));
        extra.put("ScrollPane.borderColor", hex(softBorder));
        extra.put("TableHeader.bottomSeparatorColor", hex(softBorder));
        extra.put("TableHeader.separatorColor", hex(disabledBorder));
        com.formdev.flatlaf.FlatLaf.setGlobalExtraDefaults(extra);
        if (needLafSetup) {
            ChineseUi.locale();
            if (spec.dark) {
                com.formdev.flatlaf.FlatDarkLaf.setup();
            } else {
                com.formdev.flatlaf.FlatLightLaf.setup();
            }
            installedDark = spec.dark;
            ChineseUi.defaults();

            javax.swing.plaf.FontUIResource ui = new javax.swing.plaf.FontUIResource(new Font("Microsoft YaHei UI", Font.PLAIN, 14));
            for (Object key : UIManager.getDefaults().keySet().toArray()) {
                if (UIManager.get(key) instanceof javax.swing.plaf.FontUIResource) {
                    UIManager.put(key, ui);
                }
            }
        }

        UIManager.put("Component.arc", 8);
        UIManager.put("Button.arc", 8);
        UIManager.put("TextComponent.arc", 8);
        UIManager.put("TabbedPane.showTabSeparators", false);
        UIManager.put("TabbedPane.tabHeight", 40);
        UIManager.put("TabbedPane.tabType", "underlined");
        UIManager.put("TabbedPane.underlineColor", uiColor(spec.bg));
        UIManager.put("TabbedPane.inactiveUnderlineColor", uiColor(spec.bg));
        UIManager.put("TabbedPane.tabSelectionHeight", 0);
        UIManager.put("TabbedPane.background", uiColor(spec.bg));
        UIManager.put("TabbedPane.tabAreaBackground", uiColor(spec.bg));
        UIManager.put("TabbedPane.tabsOpaque", true);

        Color uiPanel = uiColor(spec.panel);
        Color uiText = uiColor(spec.text);
        Color uiBg = uiColor(spec.bg);
        Color uiBorder = uiColor(softBorder);
        Color uiHover = uiColor(spec.rowHighlight);
        for (String k : new String[]{
            "Panel.background", "Viewport.background", "CheckBox.background", "OptionPane.background",
            "MenuItem.background", "Menu.background", "PopupMenu.background", "CheckBoxMenuItem.background",
            "ScrollBar.background", "ScrollBar.track", "ToolTip.background", "List.background", "Table.background", "Tree.background",
            "TableHeader.background"
        }) {
            UIManager.put(k, uiPanel);
        }
        for (String k : new String[]{
            "Button.background", "ToggleButton.background", "TextArea.background", "TextField.background",
            "ComboBox.background", "Spinner.background", "FormattedTextField.background", "PasswordField.background"
        }) {
            UIManager.put(k, uiColor(ctrlBg));
        }
        UIManager.put("ScrollPane.border", BorderFactory.createLineBorder(softBorder, 1));
        for (String k : new String[]{
            "Label.foreground", "TextArea.foreground", "TextField.foreground", "ComboBox.foreground",
            "Button.foreground", "ToggleButton.foreground", "CheckBox.foreground", "OptionPane.messageForeground", "TabbedPane.foreground",
            "MenuItem.foreground", "Menu.foreground", "CheckBoxMenuItem.foreground", "Spinner.foreground",
            "ToolTip.foreground", "List.foreground", "Table.foreground", "Tree.foreground",
            "TableHeader.foreground", "FormattedTextField.foreground", "PasswordField.foreground"
        }) {
            UIManager.put(k, uiText);
        }
        UIManager.put("Component.borderColor", uiBorder);
        UIManager.put("Component.focusedBorderColor", uiColor(spec.accent));
        UIManager.put("Button.borderColor", uiBorder);
        UIManager.put("Button.hoverBackground", uiHover);
        UIManager.put("Button.pressedBackground", uiColor(spec.navSelection));
        UIManager.put("ToggleButton.selectedBackground", uiColor(spec.navSelection));
        UIManager.put("ToggleButton.selectedForeground", uiText);
        UIManager.put("CheckBox.icon.background", uiColor(spec.inputBg));
        UIManager.put("CheckBox.icon.borderColor", uiBorder);
        UIManager.put("CheckBox.icon.selectedBackground", uiColor(spec.accent));
        UIManager.put("CheckBox.icon.selectedBorderColor", uiColor(spec.accent));
        UIManager.put("TabbedPane.selected", uiBg);
        UIManager.put("TabbedPane.focusColor", uiBg);
        UIManager.put("TabbedPane.contentBorderInsets", new Insets(0, 0, 0, 0));
        UIManager.put("TabbedPane.tabInsets", new Insets(2, 8, 2, 8));
        UIManager.put("TextField.caretForeground", uiText);
        UIManager.put("TextArea.caretForeground", uiText);
        UIManager.put("TextPane.caretForeground", uiText);
        UIManager.put("TextPane.background", uiBg);
        UIManager.put("TextPane.foreground", uiText);
        UIManager.put("Button.select", uiHover);
        UIManager.put("ScrollBar.thumb", uiColor(spec.dark ? blend(spec.border, spec.muted, 0.45f) : new Color(195, 204, 216)));
        UIManager.put("ScrollBar.width", 12);
        UIManager.put("MenuItem.selectionBackground", uiHover);
        UIManager.put("MenuItem.selectionForeground", uiText);
        UIManager.put("List.selectionBackground", uiHover);
        UIManager.put("List.selectionForeground", uiText);
        UIManager.put("Table.selectionBackground", uiHover);
        UIManager.put("Table.selectionForeground", uiText);
        UIManager.put("Table.gridColor", uiBorder);
        UIManager.put("SplitPane.background", uiBorder);
        UIManager.put("TitlePane.background", uiColor(spec.chromeBg));
        UIManager.put("TitlePane.foreground", uiText);
        UIManager.put("TitlePane.inactiveBackground", uiColor(spec.chromeBg));
        UIManager.put("TitlePane.inactiveForeground", uiColor(spec.muted));
    }

    private static javax.swing.plaf.ColorUIResource uiColor(Color c) {
        return new javax.swing.plaf.ColorUIResource(c);
    }

    /** Applies the theme's level & syntax colors into {@code owner}, preserving user custom rules. */
    static void applyLogPalette(Desktop owner, Spec spec) {
        if (owner == null || spec == null) return;
        System.arraycopy(spec.levelColors, 0, owner.levelColors, 0, Math.min(owner.levelColors.length, spec.levelColors.length));
        owner.logColors.colors.put("event", spec.syntaxEvent);
        owner.logColors.colors.put("key", spec.syntaxKey);
        owner.logColors.colors.put("value", spec.syntaxValue);
        owner.logColors.colors.put("number", spec.syntaxNumber);
        owner.logColors.colors.put("boolean", spec.syntaxBool);
        owner.logColors.colors.put("link", spec.syntaxLink);
        owner.logColors.attributes.clear();
    }

    /** Live hot-apply: switches LAF, updates visible subtree immediately (<30ms) and syncs hidden pages lazily/deferred. */
    static void apply(Desktop owner, Spec spec, boolean syncLogPalette, boolean persist) {
        if (spec == null) spec = defaultTheme();
        boolean sameTheme = owner != null && spec.id.equals(owner.themeId) && spec.id.equals(current.id)
            && installedDark != null && installedDark.booleanValue() == spec.dark;
        if (sameTheme && !syncLogPalette) return;

        installLaf(spec);
        themeGeneration++;
        if (owner == null) return;
        owner.themeId = spec.id;
        if (syncLogPalette) {
            applyLogPalette(owner, spec);
        }

        if (owner.frame != null) {
            JRootPane rp = owner.frame.getRootPane();
            if (rp != null) {
                rp.putClientProperty(com.formdev.flatlaf.FlatClientProperties.TITLE_BAR_BACKGROUND, spec.chromeBg);
                rp.putClientProperty(com.formdev.flatlaf.FlatClientProperties.TITLE_BAR_FOREGROUND, spec.text);
            }
        }

        if (owner.qa || owner.workspace == null) {
            Component treeRoot = owner.frame != null ? owner.frame : owner.root;
            updateSubtreeUI(treeRoot);
            owner.applyTheme(spec, true);
        } else {
            // Phase 1 (instant): only rebuild ComponentUI for the currently visible chrome + active page/tab!
            updateSubtreeUI(owner.workspace.rail);
            if (owner.workspace.sidebar.isVisible()) {
                updateSubtreeUI(owner.workspace.sidebar);
            }
            if (owner.workspace.network != null && owner.workspace.network.isVisible()) {
                owner.workspace.network.updateVisibleUI();
            } else {
                Component selectedTab = owner.tabs.getSelectedComponent();
                if (selectedTab != null) updateSubtreeUI(selectedTab);
            }
            owner.applyTheme(spec, false);

            // Phase 2 (coalesced): sync hidden tabs/pages gently once user pauses clicking
            final int gen = themeGeneration;
            final Spec targetSpec = spec;
            if (deferredSyncTimer != null) deferredSyncTimer.stop();
            deferredSyncTimer = new javax.swing.Timer(90, e -> {
                if (gen != themeGeneration) return;
                owner.syncHiddenThemes(targetSpec, gen);
            });
            deferredSyncTimer.setRepeats(false);
            deferredSyncTimer.start();
        }

        if (persist && !owner.qa) {
            owner.prefs.put(PREF_KEY, spec.id);
            owner.saveWorkspace();
        }
    }

    static void updateSubtreeUI(Component root) {
        if (root == null) return;
        detachTabbedPaneScrollListeners(root);
        SwingUtilities.updateComponentTreeUI(root);
    }

    /**
     * Losslessly adapts hardcoded light neutral backgrounds/foregrounds/borders/tables/JSON editors
     * inside {@code root} to {@code spec}, storing original light colors so returning to default
     * light mode restores every pixel identically.
     */
    static void rethemeTree(Component root, Spec spec) {
        if (root == null || spec == null) return;
        if (root instanceof JComponent) {
            JComponent jc = (JComponent) root;
            if (Boolean.TRUE.equals(jc.getClientProperty("loglens.skipRetheme"))) return;
            if (jc instanceof SettingsWorkspace.ThemeCard || jc instanceof RichNotesWorkspace.MinimapPanel) return;
            // Do not override terminal PTY canvas or LogEditor text (they manage their own theme)
            String cls = jc.getClass().getName();
            if (cls.contains("JediTerm") || cls.contains("TerminalPanel") || cls.contains("ScreenshotEditor")) return;

            if (jc instanceof ApiJsonEditor) {
                ApiJsonEditor aje = (ApiJsonEditor) jc;
                if (aje.features != null) aje.features.setDark(spec.dark);
            }

            rethemeComponentColors(jc, spec);
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                rethemeTree(child, spec);
            }
        }
    }

    private static void rethemeComponentColors(JComponent jc, Spec spec) {
        boolean isDefaultLight = DEFAULT_ID.equals(spec.id);
        boolean dark = spec.dark;

        // 1. Background adaptation (for opaque panels, viewports, editors, lists, tables, trees, tabs)
        if (jc instanceof JViewport || jc instanceof JPanel || jc instanceof javax.swing.text.JTextComponent
            || jc instanceof JTable || jc instanceof JList || jc instanceof JTree || jc instanceof JTabbedPane
            || jc instanceof JScrollPane) {
            Color bg = jc.getBackground();
            if (bg != null && !(bg instanceof javax.swing.plaf.UIResource)) {
                Color origBg = (Color) jc.getClientProperty("loglens.origBg");
                if (origBg == null && isLightNeutral(bg)) {
                    origBg = bg;
                    jc.putClientProperty("loglens.origBg", origBg);
                }
                if (origBg != null) {
                    if (isDefaultLight) {
                        jc.setBackground(origBg);
                    } else if (dark) {
                        boolean pureWhite = origBg.getRed() >= 252 && origBg.getGreen() >= 252 && origBg.getBlue() >= 252;
                        jc.setBackground((pureWhite || jc instanceof javax.swing.text.JTextComponent || jc instanceof JViewport) ? spec.bg : spec.panel);
                    } else {
                        boolean pureWhite = origBg.getRed() >= 252 && origBg.getGreen() >= 252 && origBg.getBlue() >= 252;
                        jc.setBackground(pureWhite ? spec.bg : spec.panel);
                    }
                }
            }
        }

        // 2. Foreground adaptation (dark neutral inks -> theme text / muted)
        if (jc instanceof JLabel || jc instanceof javax.swing.text.JTextComponent || jc instanceof AbstractButton
            || jc instanceof JTable || jc instanceof JList || jc instanceof JTree || jc instanceof JTabbedPane) {
            Color fg = jc.getForeground();
            if (fg != null && !(fg instanceof javax.swing.plaf.UIResource)) {
                Color origFg = (Color) jc.getClientProperty("loglens.origFg");
                if (origFg == null && isDarkNeutral(fg)) {
                    origFg = fg;
                    jc.putClientProperty("loglens.origFg", origFg);
                }
                if (origFg != null) {
                    if (isDefaultLight) {
                        jc.setForeground(origFg);
                    } else {
                        int lum = (origFg.getRed() + origFg.getGreen() + origFg.getBlue()) / 3;
                        jc.setForeground(lum <= 72 ? spec.text : spec.muted);
                    }
                }
            }
        }

        // 3. Text component caret & selection
        if (jc instanceof javax.swing.text.JTextComponent) {
            javax.swing.text.JTextComponent tc = (javax.swing.text.JTextComponent) jc;
            tc.setCaretColor(spec.text);
            tc.setSelectionColor(spec.selectionBg);
        }

        // 4. JTable selection, header & grid
        if (jc instanceof JTable) {
            JTable t = (JTable) jc;
            t.setSelectionBackground(spec.rowHighlight);
            t.setSelectionForeground(spec.text);
            t.setGridColor(spec.border);
            if (t.getTableHeader() != null) {
                t.getTableHeader().setBackground(spec.panel);
                t.getTableHeader().setForeground(spec.muted);
            }
        }

        // 5. JList selection
        if (jc instanceof JList) {
            JList<?> l = (JList<?>) jc;
            l.setSelectionBackground(spec.rowHighlight);
            l.setSelectionForeground(spec.text);
        }

        // 6. JTabbedPane accent underline style
        if (jc instanceof JTabbedPane) {
            Object style = jc.getClientProperty("FlatLaf.style");
            if (style instanceof String && ((String) style).contains("underlineColor")) {
                String orig = (String) jc.getClientProperty("loglens.origStyle");
                if (orig == null) {
                    orig = (String) style;
                    jc.putClientProperty("loglens.origStyle", orig);
                }
                if (isDefaultLight) {
                    jc.putClientProperty("FlatLaf.style", orig);
                } else {
                    String accent = hex(spec.accent);
                    jc.putClientProperty("FlatLaf.style", "underlineColor: " + accent + "; inactiveUnderlineColor: " + accent + "; tabSelectionHeight: 2; selectedForeground: " + accent);
                }
            }
        }

        // 7. Light MatteBorder / LineBorder adaptation
        javax.swing.border.Border b = jc.getBorder();
        if (b != null) {
            javax.swing.border.Border origB = (javax.swing.border.Border) jc.getClientProperty("loglens.origBorder");
            if (origB == null && hasLightBorderColor(b)) {
                origB = b;
                jc.putClientProperty("loglens.origBorder", origB);
            }
            if (origB != null) {
                jc.setBorder(isDefaultLight ? origB : replaceBorderColor(origB, spec.border));
            }
        }
    }

    private static boolean isLightNeutral(Color c) {
        int r = c.getRed(), g = c.getGreen(), b = c.getBlue();
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return min >= 232 && (max - min) <= 22;
    }

    private static boolean isDarkNeutral(Color c) {
        int r = c.getRed(), g = c.getGreen(), b = c.getBlue();
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max <= 160 && (max - min) <= 42;
    }

    private static boolean hasLightBorderColor(javax.swing.border.Border b) {
        if (b instanceof javax.swing.border.LineBorder) {
            Color c = ((javax.swing.border.LineBorder) b).getLineColor();
            return c != null && c.getRed() >= 195 && c.getGreen() >= 195 && c.getBlue() >= 195;
        }
        if (b instanceof javax.swing.border.MatteBorder) {
            Color c = ((javax.swing.border.MatteBorder) b).getMatteColor();
            return c != null && c.getRed() >= 195 && c.getGreen() >= 195 && c.getBlue() >= 195;
        }
        if (b instanceof javax.swing.border.CompoundBorder) {
            javax.swing.border.CompoundBorder cb = (javax.swing.border.CompoundBorder) b;
            return hasLightBorderColor(cb.getOutsideBorder()) || hasLightBorderColor(cb.getInsideBorder());
        }
        return false;
    }

    private static javax.swing.border.Border replaceBorderColor(javax.swing.border.Border b, Color target) {
        if (b instanceof javax.swing.border.LineBorder) {
            javax.swing.border.LineBorder lb = (javax.swing.border.LineBorder) b;
            return new javax.swing.border.LineBorder(target, lb.getThickness(), lb.getRoundedCorners());
        }
        if (b instanceof javax.swing.border.MatteBorder) {
            javax.swing.border.MatteBorder mb = (javax.swing.border.MatteBorder) b;
            return BorderFactory.createMatteBorder(mb.getBorderInsets().top, mb.getBorderInsets().left, mb.getBorderInsets().bottom, mb.getBorderInsets().right, target);
        }
        if (b instanceof javax.swing.border.CompoundBorder) {
            javax.swing.border.CompoundBorder cb = (javax.swing.border.CompoundBorder) b;
            return BorderFactory.createCompoundBorder(replaceBorderColor(cb.getOutsideBorder(), target), replaceBorderColor(cb.getInsideBorder(), target));
        }
        return b;
    }

    /**
     * Prevents JDK BasicTabbedPaneUI$ScrollableTabSupport NPE when queued viewport
     * resize events fire after updateComponentTreeUI() uninstalls the previous TabbedPaneUI.
     */
    private static void detachTabbedPaneScrollListeners(Component root) {
        if (!(root instanceof Container)) return;
        Container container = (Container) root;
        if (container instanceof JTabbedPane) {
            for (Component child : container.getComponents()) {
                if (child instanceof JViewport) {
                    JViewport vp = (JViewport) child;
                    for (javax.swing.event.ChangeListener l : vp.getChangeListeners()) {
                        vp.removeChangeListener(l);
                    }
                    Component view = vp.getView();
                    if (view != null) {
                        for (java.awt.event.ComponentListener cl : view.getComponentListeners()) {
                            if (cl.getClass().getName().contains("JViewport$ViewListener")) {
                                view.removeComponentListener(cl);
                            }
                        }
                    }
                }
            }
        }
        for (Component child : container.getComponents()) {
            detachTabbedPaneScrollListeners(child);
        }
    }

    static Color blend(Color a, Color b, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(a.getRed() * (1 - t) + b.getRed() * t);
        int g = Math.round(a.getGreen() * (1 - t) + b.getGreen() * t);
        int bl = Math.round(a.getBlue() * (1 - t) + b.getBlue() * t);
        return new Color(r, g, bl);
    }

    static String hex(Color color) {
        return String.format("#%06X", color.getRGB() & 0xFFFFFF);
    }
}
