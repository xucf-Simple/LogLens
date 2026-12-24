package com.loglens.desktop;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Regression test and visual verification for Onboarding Checklist, Android Studio Logcat Sync, and Postman Cloud Sync. */
public final class OnboardingSyncTest {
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

    private static void writeUtf8(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void replyJson(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) { out.write(bytes); }
    }

    public static void main(String[] args) throws Exception {
        Path previewDir = args.length > 0 ? Paths.get(args[0]) : null;
        Path tempRoot = Files.createTempDirectory("loglens-onboarding-sync-test");
        Path statePath = tempRoot.resolve("workspace.json");
        System.setProperty("loglens.statePath", statePath.toString());

        // 1. Build a synthetic Android Studio config directory matching real AS 2026.1.4 XML schema
        Path studioDir = tempRoot.resolve("AndroidStudio2026.1");
        writeUtf8(studioDir.resolve("options/androidLogcatFilterHistory.xml"),
            "<application>\n"
            + "  <component name=\"AndroidLogcatFilterHistory\">\n"
            + "    <option name=\"favorites\">\n"
            + "      <list>\n"
            + "        <option value=\"tag:ShareGoPay level:error\" />\n"
            + "        <option value=\"package:mine tag:Onevent\" />\n"
            + "      </list>\n"
            + "    </option>\n"
            + "    <option name=\"nonFavorites\">\n"
            + "      <list>\n"
            + "        <option value=\"AS.Stats | Onevent\" />\n"
            + "        <option value=\"ShortDramaApi\" />\n"
            + "      </list>\n"
            + "    </option>\n"
            + "    <option name=\"mostRecentlyUsed\" value=\"AS.Stats | Onevent\" />\n"
            + "  </component>\n"
            + "</application>\n");
        writeUtf8(studioDir.resolve("options/recentProjects.xml"),
            "<application>\n"
            + "  <component name=\"RecentProjectsManager\">\n"
            + "    <option name=\"additionalInfo\">\n"
            + "      <map>\n"
            + "        <entry key=\"D:/Work/ShareGoAndroid\">\n"
            + "          <value>\n"
            + "            <RecentProjectMetaInfo projectWorkspaceId=\"ws-sharego-001\" />\n"
            + "          </value>\n"
            + "        </entry>\n"
            + "      </map>\n"
            + "    </option>\n"
            + "  </component>\n"
            + "</application>\n");
        writeUtf8(studioDir.resolve("workspace/ws-sharego-001.xml"),
            "<project version=\"4\">\n"
            + "  <component name=\"ToolWindowManager\">\n"
            + "    <tool-window id=\"Logcat\">\n"
            + "      <tab name=\"埋点与事件\">\n"
            + "        <panel>{'device':{'serialNumber':'MZ8PE6'},'filter':'AS.Stats | Onevent\\u003d1','filterMatchCase':false,'isSoftWrap':true}</panel>\n"
            + "      </tab>\n"
            + "      <tab name=\"Logcat\">\n"
            + "        <panel>{'filter':'tag:FATAL | tag:AndroidRuntime','isSoftWrap':false}</panel>\n"
            + "      </tab>\n"
            + "    </tool-window>\n"
            + "  </component>\n"
            + "</project>\n");

        // Standalone project .idea/workspace.xml
        Path projectDir = tempRoot.resolve("DemoApp");
        writeUtf8(projectDir.resolve(".idea/workspace.xml"),
            "<project version=\"4\">\n"
            + "  <component name=\"ToolWindowManager\">\n"
            + "    <tool-window id=\"Logcat\">\n"
            + "      <tab name=\"支付调试\">\n"
            + "        <panel>{'filter':'tag:BillingClient','isSoftWrap':false}</panel>\n"
            + "      </tab>\n"
            + "    </tool-window>\n"
            + "  </component>\n"
            + "</project>\n");

        AndroidStudioLogcatSync.ScanResult asScan = AndroidStudioLogcatSync.scanConfigDirs(
            Collections.singletonList(studioDir));
        check(asScan.detectedStudio(), "synthetic studio dir should be detected");
        check(asScan.favorites.size() == 2, "expected 2 AS favorites, got " + asScan.favorites);
        check(asScan.favorites.contains("tag:ShareGoPay level:error"), "favorite 1 parsed");
        check(asScan.history.size() == 2, "expected 2 AS history entries, got " + asScan.history);
        check(asScan.tabs.size() == 2, "expected 2 AS saved logcat tabs, got " + asScan.tabs.size());
        check("AS.Stats | Onevent=1".equals(asScan.tabs.get(0).filter),
            "unicode escape \\u003d should decode to '=', got " + asScan.tabs.get(0).filter);
        check("ShareGoAndroid".equals(asScan.tabs.get(0).projectName),
            "project name should resolve via recentProjects.xml, got " + asScan.tabs.get(0).projectName);
        check("埋点与事件".equals(asScan.tabs.get(0).displayTitle()), "named tab title preserved");
        check("tag:FATAL | tag:AndroidRuntime".equals(asScan.tabs.get(1).displayTitle()),
            "generic 'Logcat' tab should use filter as display title");

        List<AndroidStudioLogcatSync.LogcatTab> projTabs = AndroidStudioLogcatSync.scanProjectFolder(projectDir);
        check(projTabs.size() == 1 && "tag:BillingClient".equals(projTabs.get(0).filter),
            "manual project .idea/workspace.xml scan should extract Logcat tab");

        // 2. Spin up local mock Postman REST API server
        HttpServer postmanServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final String expectedKey = "PMAK-test-loglens-key-12345";
        postmanServer.createContext("/me", ex -> {
            if (!expectedKey.equals(ex.getRequestHeaders().getFirst("X-Api-Key"))) {
                replyJson(ex, 401, "{\"error\":{\"message\":\"Invalid API Key\"}}");
                return;
            }
            replyJson(ex, 200, "{\"user\":{\"username\":\"qa_tester\",\"fullName\":\"QA Tester\"}}");
        });
        postmanServer.createContext("/collections", ex -> {
            if (!expectedKey.equals(ex.getRequestHeaders().getFirst("X-Api-Key"))) {
                replyJson(ex, 401, "{\"error\":{\"message\":\"Invalid API Key\"}}");
                return;
            }
            String path = ex.getRequestURI().getPath();
            if ("/collections".equals(path)) {
                replyJson(ex, 200, "{\"collections\":[{\"uid\":\"uid-col-1\",\"name\":\"移动端核心接口\"}]}");
            } else if ("/collections/uid-col-1".equals(path)) {
                replyJson(ex, 200, "{\"collection\":{\"info\":{\"name\":\"移动端核心接口\"},\"item\":["
                    + "{\"name\":\"用户登录\",\"request\":{\"method\":\"POST\",\"url\":\"https://api.example.com/v1/login\",\"body\":{\"mode\":\"raw\",\"raw\":\"{\\\"phone\\\":\\\"13800000000\\\"}\"}}},"
                    + "{\"name\":\"首页推荐\",\"request\":{\"method\":\"GET\",\"url\":\"https://api.example.com/v1/feed\"}}"
                    + "]}}");
            } else {
                replyJson(ex, 404, "{}");
            }
        });
        postmanServer.createContext("/environments", ex -> {
            String path = ex.getRequestURI().getPath();
            if ("/environments".equals(path)) {
                replyJson(ex, 200, "{\"environments\":[{\"uid\":\"uid-env-1\",\"name\":\"Staging 测试环境\"}]}");
            } else if ("/environments/uid-env-1".equals(path)) {
                replyJson(ex, 200, "{\"environment\":{\"name\":\"Staging 测试环境\",\"values\":["
                    + "{\"key\":\"base_url\",\"value\":\"https://staging.example.com\",\"type\":\"default\",\"enabled\":true},"
                    + "{\"key\":\"api_secret\",\"value\":\"super-secret-value\",\"type\":\"secret\",\"enabled\":true},"
                    + "{\"key\":\"disabled_key\",\"value\":\"ignored\",\"enabled\":false}"
                    + "]}}");
            } else {
                replyJson(ex, 404, "{}");
            }
        });
        postmanServer.start();
        String mockBaseUrl = "http://127.0.0.1:" + postmanServer.getAddress().getPort();

        try {
            // Test PostmanCloudSync state codec + catalog fetch + incremental sync
            TranslationSettings.Codec memCodec = new TranslationSettings.Codec() {
                @Override public String protect(String plain) { return "ENC:" + plain; }
                @Override public String unprotect(String encoded) {
                    return encoded.startsWith("ENC:") ? encoded.substring(4) : encoded;
                }
            };
            PostmanCloudSync pmSync = new PostmanCloudSync(tempRoot.resolve("postman-sync.json"), memCodec, mockBaseUrl);
            pmSync.saveState(expectedKey, true, "QA Tester", 123456789L, 1, 2);
            check(pmSync.hasSavedKey(), "saved Postman key should be detected");
            check(expectedKey.equals(pmSync.loadApiKey()), "saved Postman key should round-trip through codec");

            PostmanCloudSync.AccountCatalog catalog = pmSync.fetchCatalog(expectedKey);
            check("QA Tester".equals(catalog.userLabel), "Postman user label parsed: " + catalog.userLabel);
            check(catalog.collections.size() == 1 && "移动端核心接口".equals(catalog.collections.get(0).name),
                "Postman collection catalog parsed");
            check(catalog.environments.size() == 1 && "Staging 测试环境".equals(catalog.environments.get(0).name),
                "Postman environment catalog parsed");

            // Test invalid key produces clear error
            boolean authFailed = false;
            try { pmSync.fetchCatalog("PMAK-wrong"); } catch (IOException ex) { authFailed = ex.getMessage().contains("无效"); }
            check(authFailed, "401 response should produce clear Chinese auth error");

            // 3. UI & Desktop integration verification on EDT
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Desktop.theme();
                    Desktop d = LightPreview.fixture();
                    d.root.setSize(1440, 900);
                    LightPreview.layout(d);

                    // Import AS filters & sessions into Desktop
                    int initialSessions = d.sessions.size();
                    int importedFilters = AndroidStudioLogcatSync.importFiltersInto(d, asScan.favorites, asScan.history);
                    int importedTabs = AndroidStudioLogcatSync.importTabsInto(d, asScan.tabs);
                    check(importedFilters == 4, "expected 4 imported AS filters, got " + importedFilters);
                    check(d.favorites.contains("tag:ShareGoPay level:error"), "AS favorite synced into Desktop");
                    check(importedTabs == 2, "expected 2 imported AS sessions, got " + importedTabs);
                    check(d.sessions.size() == initialSessions + 2, "Desktop session count increased by 2");
                    // Re-importing same tabs must deduplicate
                    int dupTabs = AndroidStudioLogcatSync.importTabsInto(d, asScan.tabs);
                    check(dupTabs == 0, "duplicate AS sessions should be skipped, got " + dupTabs);

                    // Open Onboarding Checklist in post-splash first-launch mode
                    d.openOnboarding(true);
                    LightPreview.layout(d);
                    check("settings".equals(d.workspace.network.page), "onboarding should open inside settings host");
                    SettingsWorkspace settings = d.workspace.network.settingsPage;
                    check("onboarding".equals(settings.activeSection), "onboarding section should be active");
                    check(!settings.navList.isVisible(), "settings left nav should hide during immersive first-launch onboarding");
                    check(!d.workspace.rail.isVisible() && !d.workspace.sidebar.isVisible(),
                        "app rail and sidebar must collapse for full-screen first-launch onboarding");

                    OnboardingChecklistPanel panel = settings.onboardingPanel;
                    check(panel.firstLaunchMode, "firstLaunchMode should be true");
                    check(panel.skipToHomeBtn.getText().contains("暂不设置"), "skip button should offer entering home");
                    check(panel.stepRows.size() == 6, "onboarding must have 5 setup + 1 milestone steps, got " + panel.stepRows.size());
                    // Verify ALL steps start cleanly numbered (0/5 and 0/1) — none pre-checked!
                    check("0/5".equals(panel.setupCountLabel.getText()), "setup steps must start 0/5, got " + panel.setupCountLabel.getText());
                    check("0/1".equals(panel.milestoneCountLabel.getText()), "milestone must start 0/1, got " + panel.milestoneCountLabel.getText());
                    for (OnboardingChecklistPanel.StepNavRow row : panel.stepRows.values()) {
                        check(!row.done, "step " + row.id + " must start numbered, not pre-checked");
                    }
                    // Verify manual milestone has all tool usage guides
                    check(panel.manualList.getModel().getSize() >= 15, "usage manual must include Logs + all 14 tools");
                    // Verify tool page top-right header is uncluttered (no 使用说明 / 切换工具 / 实时日志)
                    check(d.workspace.network.headerActions.getComponentCount() == 0,
                        "debug tool top-right header must not contain redundant buttons");

                    // Sync Postman catalog into NetworkWorkspace while preserving existing local requests
                    NetworkWorkspace net = d.workspace.network;
                    Map<String, Object> localReq = new LinkedHashMap<>();
                    localReq.put("name", "本地自建接口");
                    localReq.put("method", "GET");
                    localReq.put("url", "https://local.test/ping");
                    localReq.put("project", "local-proj");
                    net.collections.add(localReq);
                    PostmanCloudSync.SyncReport rep = pmSync.syncInto(net, expectedKey, catalog.collections, catalog.environments);
                    check(rep.collectionsSynced == 1 && rep.requestsImported == 2 && rep.environmentsSynced == 1,
                        "Postman sync report mismatch: " + rep.collectionsSynced + "/" + rep.requestsImported + "/" + rep.environmentsSynced);
                    boolean keptLocal = false;
                    int postmanReqs = 0;
                    for (Map<String, Object> sr : net.collections) {
                        if ("本地自建接口".equals(sr.get("name")) && "local-proj".equals(sr.get("project"))) keptLocal = true;
                        if ("postman-uid-col-1".equals(sr.get("project"))) postmanReqs++;
                    }
                    check(keptLocal, "existing local requests must never be overwritten by Postman sync");
                    check(postmanReqs == 2, "expected 2 synced Postman requests, got " + postmanReqs);
                    Map<String, Object> envVars = net.environments.variables("postman-uid-col-1");
                    check("https://staging.example.com".equals(envVars.get("base_url")),
                        "default Postman env variable synced, got " + envVars);
                    check("".equals(envVars.get("api_secret")),
                        "secret Postman env variable must be redacted, got " + envVars.get("api_secret"));
                    check(!envVars.containsKey("disabled_key"),
                        "disabled Postman env variable must be skipped");

                    // Populate AS scan result in UI and render Light Mode (Step 1: Android Studio)
                    panel.applyAndroidStudioScan(asScan);
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("onboarding-as-light.png"));

                    // Switch to Step 2: Postman Sync and render Light Mode
                    panel.selectStep("postman");
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("onboarding-postman-light.png"));

                    // Switch to Dracula Dark theme and render Dark Mode
                    AppTheme.apply(d, AppTheme.byId("dracula"), true, false);
                    panel.selectStep("as-logcat");
                    LightPreview.layout(d);
                    check(panel.getBackground().equals(AppTheme.byId("dracula").bg), "onboarding bg follows Dracula dark");
                    render(d, previewDir == null ? null : previewDir.resolve("onboarding-as-dracula.png"));

                    // Reset to default light and test normal Settings > 入门清单 (with navList visible) + Milestone Usage Manual
                    AppTheme.apply(d, AppTheme.defaultTheme(), true, false);
                    panel.setFirstLaunchMode(false);
                    settings.syncLayoutMode();
                    check(settings.navList.isVisible(), "settings left nav must be visible when opened from Settings");
                    panel.selectStep("milestone-tour");
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("onboarding-manual-light.png"));

                    // Test Settings > 工作区与路径 (8 unified workspace directories incl. xmind)
                    settings.selectSection("workspaces");
                    check(settings.workspaceRows.size() == 8, "expected 8 unified workspace rows, got " + settings.workspaceRows.size());
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("settings-workspaces-light.png"));

                    // Clicking skip/home button from first-launch enters Logs home view cleanly, restores rail/sidebar, and supports Spotlight Tour
                    panel.launchTourOnFirstExit = false;
                    panel.setFirstLaunchMode(true);
                    settings.selectSection("onboarding");
                    panel.skipToHomeBtn.doClick();
                    LightPreview.layout(d);
                    check(!d.workspace.network.isVisible(), "clicking skip/home button must enter Logs home view");
                    check(d.workspace.rail.isVisible() && d.workspace.sidebar.isVisible(),
                        "exiting full-screen onboarding must restore rail and sidebar");
                    // Re-opening Settings via bottom-left gear must show full Settings sidebar (navList) and normal section, never stuck in immersive onboarding
                    d.workspace.showNetwork("settings");
                    LightPreview.layout(d);
                    check(settings.navList.isVisible(), "opening Settings after exiting onboarding must show left settings navList");
                    check("appearance".equals(settings.activeSection), "opening Settings after exiting first-launch onboarding must land on normal appearance settings, got: " + settings.activeSection);
                    settings.selectSection("onboarding");
                    check(settings.navList.isVisible(), "selecting 入门清单 from Settings sidebar must keep navList visible");
                    d.workspace.showLogs();
                    LightPreview.layout(d);

                    // Test full-screen FeatureTourOverlay across all 7 steps (including auto-expanding Log Details step) + milestone completion
                    FeatureTourOverlay tour = d.startFeatureTour(null);
                    check(tour != null && tour.isVisible(), "feature tour overlay must be visible");
                    check(FeatureTourOverlay.STEPS.size() == 7, "feature tour must have 7 steps");
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("tour-step1-light.png"));
                    tour.goTo(4); // Log Details step -> auto-expands details overlay & spotlights it
                    LightPreview.layout(d);
                    check(d.active.chrome.showDetails && d.active.chrome.details.isVisible(), "details tour step must auto-expand log details overlay");
                    render(d, previewDir == null ? null : previewDir.resolve("tour-step5-details-light.png"));
                    AppTheme.apply(d, AppTheme.byId("dracula"), true, false);
                    tour.goTo(4);
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("tour-step5-details-dracula.png"));
                    AppTheme.apply(d, AppTheme.defaultTheme(), true, false);
                    tour.goTo(5); // Debug tools step -> auto-restores details closed
                    LightPreview.layout(d);
                    check(!d.active.chrome.showDetails, "leaving details tour step must restore details collapsed");
                    render(d, previewDir == null ? null : previewDir.resolve("tour-step6-tools-light.png"));
                    tour.goTo(6);
                    tour.next(); // Complete tour
                    check(d.activeTour == null, "completing tour must dismiss overlay");
                    check(panel.isStepDone("milestone-tour"), "completing tour must mark milestone-tour done");
                    // Verify per-install onboarding trigger: every new install/overwrite/reinstall shows checklist + tour once, normal restart does not
                    d.prefs.putBoolean("onboardingShownV2", true);
                    d.prefs.putBoolean("onboardingTourDone", true);
                    check(Desktop.consumeFreshInstallOnboarding(d.prefs, "install-v1"), "new install id must trigger onboarding and tour once");
                    check(!d.prefs.getBoolean("onboardingShownV2", true) && !d.prefs.getBoolean("onboardingTourDone", true), "fresh install must reset onboarding and tour flags");
                    d.prefs.putBoolean("onboardingShownV2", true);
                    d.prefs.putBoolean("onboardingTourDone", true);
                    check(!Desktop.consumeFreshInstallOnboarding(d.prefs, "install-v1"), "normal restart with same install id must NOT re-trigger onboarding");
                    check(Desktop.consumeFreshInstallOnboarding(d.prefs, "install-v2"), "overwrite or reinstall with new install id must trigger onboarding again");
                    check("1/1".equals(panel.milestoneCountLabel.getText()), "milestone counter must update to 1/1");

                    // Test Current Sessions ⋮ -> 清除全部会话记录 (preserves favorites, clears open & recent sessions, creates 1 blank session)
                    d.favorites.add("tag:KeepMe");
                    d.workspace.clearAllSessionsConfirmation = () -> true;
                    LogActionMenu moreMenu = d.workspace.currentSessionsMoreMenu(d.workspace.sidebar);
                    boolean foundClearAll = false;
                    for (Component mc : moreMenu.getComponents()) {
                        if (mc instanceof JMenuItem && "sidebar-clear-all-sessions".equals(mc.getName())) {
                            foundClearAll = true;
                            ((JMenuItem) mc).doClick();
                            break;
                        }
                    }
                    check(foundClearAll, "current sessions ⋮ menu must contain 清除全部会话记录");
                    check(d.tabs.getTabCount() == 1, "clear all sessions must leave 1 fresh blank tab, got " + d.tabs.getTabCount());
                    check(d.recentSessions.isEmpty(), "clear all sessions must clear recentSessions");
                    check(d.favorites.contains("tag:KeepMe"), "clear all sessions must preserve favorite filters");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            System.out.println("PASS onboarding checklist, Android Studio Logcat XML sync, Postman Cloud REST sync and Light/Dark UI");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        } finally {
            postmanServer.stop(0);
        }
    }
}
