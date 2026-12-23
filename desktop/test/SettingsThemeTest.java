package com.loglens.desktop;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Regression test and visual verification for the Settings Center and 14 Gemini CLI Light/Dark themes. */
public final class SettingsThemeTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void render(Desktop d, Path output) throws Exception {
        if (output == null) return;
        Files.createDirectories(output.getParent());
        LightPreview.layout(d);
        BufferedImage img = new BufferedImage(d.root.getWidth(), d.root.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        d.root.paint(g);
        g.dispose();
        ImageIO.write(img, "png", output.toFile());
    }

    public static void main(String[] args) throws Exception {
        Path previewDir = args.length > 0 ? Paths.get(args[0]) : null;
        Path statePath = Files.createTempDirectory("loglens-settings-theme-test").resolve("workspace.json");
        System.setProperty("loglens.statePath", statePath.toString());
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Desktop.theme();
                    Desktop d = LightPreview.fixture();
                    Desktop.Session s = d.active;
                    d.root.setSize(1440, 900);
                    LightPreview.layout(d);

                    // 1. Default theme must remain identical to original LogLens light style
                    check(AppTheme.DEFAULT_ID.equals(d.themeId), "default themeId should be loglens-light");
                    check(Desktop.BG.equals(Color.WHITE), "default Desktop.BG must be white");
                    check(LightWorkspace.CHROME_BACKGROUND.equals(new Color(0xF7, 0xFC, 0xEE)), "default chrome background must be #F7FCEE");
                    check(s.editor.text.getBackground().equals(Color.WHITE), "default log editor background must be white");
                    check("rail-settings".equals(d.workspace.settingsNav.getName()), "rail settings button must be named rail-settings");

                    // Add a custom highlight rule to ensure theme switching never wipes user rules
                    LogColors.Rule customRule = new LogColors.Rule("keyword", "payment_ok", new Color(16, 185, 129));
                    d.logColors.rules.add(customRule);

                    // 2. Open Settings via bottom-left rail gear icon
                    d.workspace.settingsNav.doClick();
                    LightPreview.layout(d);
                    check("settings".equals(d.workspace.network.page), "settings page should be active");
                    check(d.workspace.network.settingsPage != null, "settings page should be lazily mounted");
                    check("设置".equals(d.workspace.network.title.getText()), "settings page title should be 设置");
                    SettingsWorkspace settings = d.workspace.network.settingsPage;

                    // 3. Verify all 7 categories (including Onboarding & Workspaces) and all 14 Gemini CLI themes (7 Light + 7 Dark)
                    List<String> expectedSections = Arrays.asList("onboarding", "workspaces", "appearance", "logs", "colors", "ai", "storage");
                    check(settings.navButtons.keySet().containsAll(expectedSections) && settings.navButtons.size() == 7,
                        "settings must have 7 categories, got " + settings.navButtons.keySet());
                    check(AppTheme.all().size() == 14, "expected 14 themes, got " + AppTheme.all().size());
                    long lightCount = AppTheme.all().stream().filter(t -> !t.dark).count();
                    long darkCount = AppTheme.all().stream().filter(t -> t.dark).count();
                    check(lightCount == 7, "expected 7 light themes, got " + lightCount);
                    check(darkCount == 7, "expected 7 dark themes, got " + darkCount);
                    check(settings.themeCards.size() == 14, "expected 14 theme cards");

                    // Check theme filter pills
                    settings.filterLight.doClick();
                    check(settings.themeGrid.getComponentCount() == 7, "light filter should show 7 cards");
                    settings.filterDark.doClick();
                    check(settings.themeGrid.getComponentCount() == 7, "dark filter should show 7 cards");
                    settings.filterAll.doClick();
                    check(settings.themeGrid.getComponentCount() == 14, "all filter should show 14 cards");

                    // Render light settings preview
                    render(d, previewDir == null ? null : previewDir.resolve("settings-appearance-light.png"));

                    // 4. Switch to Dracula (Dark) and verify live application across every surface
                    AppTheme.Spec dracula = AppTheme.byId("dracula");
                    check(dracula != null && dracula.dark, "dracula theme must exist and be dark");
                    AppTheme.apply(d, dracula, true, false);
                    LightPreview.layout(d);

                    check("dracula".equals(d.themeId), "themeId updated to dracula");
                    check(Desktop.BG.equals(dracula.bg), "Desktop.BG updated to dracula");
                    check(LightWorkspace.CHROME_BACKGROUND.equals(dracula.chromeBg), "chrome background updated to dracula");
                    check(d.workspace.rail.getBackground().equals(dracula.chromeBg), "rail background updated to dracula");
                    check(d.workspace.sidebar.getBackground().equals(dracula.chromeBg), "sidebar background updated to dracula");
                    check(s.editor.text.getBackground().equals(dracula.bg), "log editor background updated to dracula");
                    check(s.footer.getBackground().equals(dracula.panel), "footer background updated to dracula");
                    check(d.levelColors[2].equals(dracula.levelColors[2]), "INFO level color synced to dracula");
                    check(d.logColors.rules.contains(customRule), "custom highlight rules must be preserved on theme switch");
                    check(settings.getBackground().equals(dracula.bg), "settings page background updated to dracula");

                    // Render Dracula settings preview
                    render(d, previewDir == null ? null : previewDir.resolve("settings-appearance-dracula.png"));

                    // Switch back to Logs view, open details overlay & search highlight, render Dracula logs preview
                    d.workspace.showLogs();
                    s.editor.text.setCaretPosition(s.editor.marks.get(Math.min(15, s.editor.marks.size() - 1)).body);
                    s.chrome.openSelectedDetails(false);
                    s.editor.search.setText("onEvent");
                    s.editor.showSearch(true);
                    s.editor.highlight(false);
                    LightPreview.layout(d);
                    check(s.chrome.details.isVisible(), "detail overlay should be visible for dark mode render");
                    check(s.chrome.details.getBackground().equals(dracula.bg), "detail overlay background updated to dracula");
                    render(d, previewDir == null ? null : previewDir.resolve("logs-dracula-theme.png"));

                    // 5. Switch to GitHub Dark & benchmark same-polarity dark->dark switch speed
                    AppTheme.Spec githubDark = AppTheme.byId("github-dark");
                    long t0 = System.nanoTime();
                    AppTheme.apply(d, githubDark, true, false);
                    long samePolarityMs = (System.nanoTime() - t0) / 1_000_000L;
                    System.out.println("Theme switch (dracula -> github-dark, qa full sync): " + samePolarityMs + " ms");
                    LightPreview.layout(d);
                    check(s.editor.text.getBackground().equals(githubDark.bg), "log editor updated to github-dark");
                    render(d, previewDir == null ? null : previewDir.resolve("logs-github-dark-theme.png"));

                    // 5b. Verify all major tool pages adapt cleanly to Dark Mode (Dracula) without white surfaces
                    AppTheme.apply(d, dracula, true, false);
                    for (String toolId : Arrays.asList("jsoneditor", "translate", "qrcode", "capture")) {
                        d.workspace.showNetwork(toolId);
                        LightPreview.layout(d);
                        render(d, previewDir == null ? null : previewDir.resolve("tool-" + toolId + "-dracula.png"));
                    }
                    // Also verify Android Studio-style Terminal adapts live between Dark (Dracula) and Light
                    d.workspace.showNetwork("terminal");
                    TerminalWorkspace term = d.workspace.network.terminal;
                    if (!TerminalShell.available().isEmpty()) {
                        for (Component c : term.getComponents()) {
                            if (c instanceof Container) {
                                for (Component b : ((Container) c).getComponents()) {
                                    if (b instanceof JButton && "新建标签".equals(((JButton) b).getText())) {
                                        ((JButton) b).doClick(0);
                                        break;
                                    }
                                }
                            }
                        }
                        if (term.active != null) {
                            com.jediterm.terminal.Terminal t = term.active.widget.getTerminal();
                            t.writeCharacters("PS D:\\LogLens> adb devices");
                            t.carriageReturn(); t.newLine();
                            t.writeCharacters("List of devices attached");
                            t.carriageReturn(); t.newLine();
                            t.writeCharacters("MZ8PE6SG7HPRJ74X    device  (Android Studio 风格终端配色)");
                            t.carriageReturn(); t.newLine();
                            t.writeCharacters("PS D:\\LogLens> ");
                            check(term.active.settings.effectiveDark(), "terminal follows dark global theme");
                            check(term.active.settings.bgColor().equals(dracula.termBg), "terminal canvas matches dracula termBg");
                        }
                    }
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("tool-terminal-dracula.png"));

                    // Switch to Light theme while Terminal is open -> live switch to Android Studio Light canvas
                    AppTheme.apply(d, AppTheme.defaultTheme(), true, false);
                    LightPreview.layout(d);
                    if (term.active != null) {
                        check(!term.active.settings.effectiveDark(), "terminal follows light global theme");
                        check(term.active.settings.bgColor().equals(AppTheme.defaultTheme().bg), "terminal canvas matches light bg");
                    }
                    render(d, previewDir == null ? null : previewDir.resolve("tool-terminal-light.png"));
                    AppTheme.apply(d, dracula, true, false);
                    check(!d.workspace.network.translation.input.getBackground().equals(Color.WHITE),
                        "translation input must adapt to dark theme");
                    check(d.workspace.network.jsonEditor.current().editor.features.dark,
                        "json editor must sync dark mode with global dark theme");
                    d.workspace.showLogs();

                    // 6. Test syncLogPalette = false preserves custom level color
                    Color customInfo = new Color(11, 222, 133);
                    d.levelColors[2] = customInfo;
                    AppTheme.apply(d, AppTheme.byId("tokyo-night"), false, false);
                    check("tokyo-night".equals(d.themeId), "themeId updated to tokyo-night");
                    check(d.levelColors[2].equals(customInfo), "syncLogPalette=false must preserve custom level colors");

                    // 7. Test Ctrl+, shortcut opens Settings from logs view
                    Action openSettingsAction = d.root.getActionMap().get("open-settings");
                    check(openSettingsAction != null, "Ctrl+, action must be registered");
                    openSettingsAction.actionPerformed(new ActionEvent(d.root, ActionEvent.ACTION_PERFORMED, "open-settings"));
                    LightPreview.layout(d);
                    check("settings".equals(d.workspace.network.page), "Ctrl+, should open settings page");

                    // 8. Test switching to logs section & saving inline log settings
                    settings.selectSection("logs");
                    check("logs".equals(settings.activeSection), "activeSection should be logs");
                    settings.cacheKbSpinner.setValue(32768);
                    settings.defaultFilterField.setText("level:WARN");
                    settings.ignoredTagsArea.setText("NoiseTag1\nNoiseTag2");
                    settings.saveLogSettingsBtn.doClick();
                    check(d.capacity == 32768 * 1024, "cache KB saved from settings page");
                    check("level:WARN".equals(d.defaultQuery), "defaultFilter saved from settings page");
                    check(d.ignoredTags.contains("NoiseTag1") && d.ignoredTags.contains("NoiseTag2"), "ignoredTags saved from settings page");

                    // Also exercise remaining sections
                    for (String sec : Arrays.asList("colors", "ai", "storage", "appearance")) {
                        settings.selectSection(sec);
                        check(sec.equals(settings.activeSection), "section switch to " + sec);
                    }

                    // 9. Test WorkspaceState persistence of dark theme
                    AppTheme.apply(d, dracula, true, false);
                    WorkspaceState.save(d);

                    // Reset to default light first, then load saved Dracula workspace
                    AppTheme.apply(d, AppTheme.defaultTheme(), true, false);
                    check(AppTheme.DEFAULT_ID.equals(AppTheme.current().id), "reset to default theme before restore");

                    Desktop restored = new Desktop(true);
                    restored.sessions.clear();
                    restored.tabs.removeAll();
                    check(WorkspaceState.load(restored), "workspace with dark theme must load cleanly");
                    check("dracula".equals(restored.themeId), "restored desktop must keep dracula themeId");
                    check("dracula".equals(AppTheme.current().id), "restored workspace must activate dracula LAF");
                    check(Desktop.BG.equals(dracula.bg), "restored workspace Desktop.BG must match dracula");

                    // 10. Clean switch back to default loglens-light
                    AppTheme.apply(restored, AppTheme.defaultTheme(), true, false);
                    check(Desktop.BG.equals(Color.WHITE), "restoring default theme returns white Desktop.BG");
                    check(LightWorkspace.CHROME_BACKGROUND.equals(new Color(0xF7, 0xFC, 0xEE)), "restoring default theme returns #F7FCEE chrome");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            System.out.println("PASS settings center, 14 Gemini CLI light/dark themes, live hot-swap, inline log settings and workspace persistence");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
