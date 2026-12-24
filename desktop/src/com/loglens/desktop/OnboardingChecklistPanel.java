package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.net.URI;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/**
 * Orca-style Onboarding Checklist ("入门清单"):
 * Shown automatically after the startup splash on first launch (and permanently reachable in Settings).
 * Left column tracks setup & milestone steps with live progress; right column provides actionable
 * integration cards for Android Studio Logcat Sync, Postman Cloud/JSON Sync, Themes, Devices, and AI.
 */
final class OnboardingChecklistPanel extends JPanel {
    private static final String[][] SETUP_STEPS = {
        {"as-logcat", "Android Studio Logcat 会话"},
        {"postman", "连接 Postman 接口同步"},
        {"theme", "外观与主题配色"},
        {"device", "移动设备与调试环境"},
        {"ai", "配置 AI 日志解析"}
    };
    private static final String[][] MILESTONE_STEPS = {
        {"milestone-tour", "端内功能导览与使用手册"}
    };

    final Desktop owner;
    private final Runnable onEnterHome;
    private final Runnable onOpenAppearance;
    final PostmanCloudSync postmanSync;

    boolean firstLaunchMode;
    boolean launchTourOnFirstExit = true;
    String activeStep = "as-logcat";
    final Set<String> sessionDone = new HashSet<>();

    // Top bar & progress
    final JPanel topBar = new JPanel(new BorderLayout(12, 0));
    final JLabel breadcrumbLabel = new JLabel("设置  >  入门清单");
    final JButton skipToHomeBtn = new JButton("暂不设置，进入 LogLens 首页 →");
    final JLabel setupCountLabel = new JLabel("0/5");
    final JLabel milestoneCountLabel = new JLabel("0/1");
    final Map<String, StepNavRow> stepRows = new LinkedHashMap<>();
    final JPanel detailCards = new JPanel(new CardLayout());
    final JPanel leftCol = new JPanel();
    final JPanel heroPanel = new JPanel();
    final JPanel contentShell = new JPanel(new BorderLayout(0, 0));
    final JLabel heroTitle = new JLabel("入门清单");
    final JLabel heroSubtitle = new JLabel("完成 LogLens 移动端研发与测试工作流的核心准备");

    private final List<JPanel> outerCardContainers = new ArrayList<>();
    private final List<JPanel> subCardContainers = new ArrayList<>();
    private final List<JLabel> primaryTextLabels = new ArrayList<>();
    private final List<JLabel> mutedTextLabels = new ArrayList<>();
    private final List<JComponent> hairlineDividers = new ArrayList<>();
    private final List<JScrollPane> detailScrolls = new ArrayList<>();
    private final List<JLabel> statusPills = new ArrayList<>();

    // Step 1: Android Studio Logcat Sync state & widgets
    AndroidStudioLogcatSync.ScanResult asScan = new AndroidStudioLogcatSync.ScanResult();
    final JLabel asHistoryBadge = statusPill("检测中…", false);
    final JLabel asHistoryDesc = wrappedLabel("正在扫描本机 Android Studio 的 Logcat 历史与收藏过滤词…");
    final JButton asImportFiltersBtn = primaryButton("一键导入收藏与历史");
    final JButton asRescanBtn = ghostButton("重新检测");
    final JLabel asTabsBadge = statusPill("检测中…", false);
    final JLabel asTabsDesc = wrappedLabel("自动发现 Android Studio 中已保存的 Logcat 标签页和 Tag 过滤表达式。");
    final JPanel asTabsListPanel = new JPanel();
    final List<JCheckBox> asTabChecks = new ArrayList<>();
    final List<AndroidStudioLogcatSync.LogcatTab> asTabModels = new ArrayList<>();
    final JButton asImportTabsBtn = primaryButton("一键同步选中会话");
    final JButton asPickProjectBtn = ghostButton("手动选择项目目录…");
    final JLabel asActionFeedback = new JLabel(" ");

    // Step 2: Postman Sync state & widgets
    final JLabel postmanCloudBadge = statusPill("未配置", false);
    final JPasswordField postmanKeyField = new JPasswordField(28);
    final JCheckBox postmanRememberBox = new JCheckBox("在本机加密记住 API Key（DPAPI）", Platform.windows());
    final JButton postmanConnectBtn = primaryButton("连接并拉取列表");
    final JButton postmanClearKeyBtn = ghostButton("清除 Key");
    final JButton postmanSyncSelectedBtn = primaryButton("同步选中集合与环境");
    final JPanel postmanCatalogPanel = new JPanel();
    final List<JCheckBox> postmanColChecks = new ArrayList<>();
    final List<PostmanCloudSync.CollectionMeta> postmanColModels = new ArrayList<>();
    final List<JCheckBox> postmanEnvChecks = new ArrayList<>();
    final List<PostmanCloudSync.EnvironmentMeta> postmanEnvModels = new ArrayList<>();
    final JLabel postmanFeedback = new JLabel(" ");
    final JButton postmanJsonImportBtn = ghostButton("选择本地 Postman JSON 文件…");
    private String lastPostmanUser = "";

    // Step 3: Theme widgets
    final JLabel themeBadge = statusPill("未确认", false);
    final JLabel themeCurrentLabel = new JLabel();

    // Step 4: Device widgets
    final JLabel adbBadge = statusPill("检测中…", false);
    final JLabel adbDesc = wrappedLabel("正在检查 ADB 与已连接 Android 设备…");
    final JLabel iosBadge = statusPill("检测中…", false);
    final JLabel iosDesc = wrappedLabel("正在检查 iOS 采集组件与 iPhone/iPad 连接…");

    // Step 5: AI widgets
    final JLabel aiBadge = statusPill("未配置", false);
    final JLabel aiDesc = wrappedLabel("配置 OpenAI 兼容模型接口后，可在日志详情一键 AI 诊断异常堆栈与 JSON 报文。");

    // Milestone: Feature Tour & Full Usage Manual
    final JLabel msTourBadge = statusPill("待完成", false);
    final JButton replayTourBtn = primaryButton("重新播放全屏引导");
    final JList<ManualEntry> manualList = new JList<>();
    final JLabel manualTitleLabel = new JLabel();
    final JTextArea manualSummaryArea = new JTextArea();
    final JTextArea manualStepsArea = new JTextArea();
    final JTextArea manualBodyArea = new JTextArea();
    final JButton manualOpenToolBtn = primaryButton("立即打开此功能 →");
    final JButton manualAnalyticsDocBtn = ghostButton("打开埋点校验完整文档");
    private ManualEntry selectedManual;

    private boolean asScannedOnce;

    OnboardingChecklistPanel(Desktop owner, Runnable onEnterHome, Runnable onOpenAppearance) {
        super(new BorderLayout(0, 0));
        this.owner = owner;
        this.onEnterHome = onEnterHome;
        this.onOpenAppearance = onOpenAppearance;
        this.postmanSync = PostmanCloudSync.local();
        setName("onboarding-checklist-panel");
        setOpaque(true);

        buildLayout();
        selectStep("as-logcat");
        applyTheme();
    }

    void setFirstLaunchMode(boolean firstLaunch) {
        this.firstLaunchMode = firstLaunch;
        topBar.setVisible(firstLaunch);
        heroPanel.setBorder(firstLaunch ? new EmptyBorder(24, 24, 22, 24) : new EmptyBorder(2, 16, 12, 16));
        leftCol.setPreferredSize(new Dimension(firstLaunch ? 286 : 254, 420));
        leftCol.setBorder(firstLaunch ? new EmptyBorder(4, 24, 24, 20) : new EmptyBorder(4, 14, 24, 10));
        skipToHomeBtn.setText(firstLaunch ? "暂不设置，进入 LogLens 首页 →" : "返回实时日志 →");
        refresh();
        if (!asScannedOnce && !owner.qa) {
            asScannedOnce = true;
            scanAndroidStudioAsync();
        }
        revalidate();
        repaint();
    }

    void onOpened() {
        refresh();
        if (!asScannedOnce && !owner.qa) {
            asScannedOnce = true;
            scanAndroidStudioAsync();
        }
    }

    private void buildLayout() {
        // 1. Clean Top Breadcrumb + Skip/Home Button Bar (shown on post-splash first launch)
        topBar.setOpaque(false);
        topBar.setBorder(new EmptyBorder(10, 24, 4, 24));
        topBar.setVisible(false);
        breadcrumbLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        mutedTextLabels.add(breadcrumbLabel);
        skipToHomeBtn.setName("onboarding-skip-home");
        skipToHomeBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        skipToHomeBtn.setFocusable(false);
        skipToHomeBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        skipToHomeBtn.addActionListener(e -> finishOnboardingAndGoHome());
        topBar.add(breadcrumbLabel, BorderLayout.WEST);
        topBar.add(skipToHomeBtn, BorderLayout.EAST);

        // 2. Hero Header ("入门清单")
        heroPanel.setLayout(new BoxLayout(heroPanel, BoxLayout.Y_AXIS));
        heroPanel.setOpaque(false);
        heroPanel.setBorder(new EmptyBorder(12, 28, 18, 28));
        heroTitle.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 24));
        heroTitle.setAlignmentX(LEFT_ALIGNMENT);
        primaryTextLabels.add(heroTitle);
        heroSubtitle.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        heroSubtitle.setAlignmentX(LEFT_ALIGNMENT);
        heroSubtitle.setBorder(new EmptyBorder(5, 0, 0, 0));
        mutedTextLabels.add(heroSubtitle);
        heroPanel.add(heroTitle);
        heroPanel.add(heroSubtitle);

        add(topBar, BorderLayout.NORTH);

        // 3. Left Step Checklist Column
        leftCol.setLayout(new BoxLayout(leftCol, BoxLayout.Y_AXIS));
        leftCol.setOpaque(false);
        leftCol.setPreferredSize(new Dimension(254, 420));
        leftCol.setBorder(new EmptyBorder(4, 14, 24, 10));

        leftCol.add(groupHeader("快速配置", setupCountLabel));
        leftCol.add(Box.createVerticalStrut(6));
        int num = 1;
        for (String[] st : SETUP_STEPS) {
            StepNavRow row = new StepNavRow(st[0], num++, st[1]);
            stepRows.put(st[0], row);
            leftCol.add(row);
            leftCol.add(Box.createVerticalStrut(4));
        }

        leftCol.add(Box.createVerticalStrut(18));
        leftCol.add(groupHeader("里程碑", milestoneCountLabel));
        leftCol.add(Box.createVerticalStrut(6));
        for (String[] st : MILESTONE_STEPS) {
            StepNavRow row = new StepNavRow(st[0], num++, st[1]);
            stepRows.put(st[0], row);
            leftCol.add(row);
            leftCol.add(Box.createVerticalStrut(4));
        }
        leftCol.add(Box.createVerticalGlue());

        // 4. Right Detail Cards Area
        detailCards.setOpaque(false);
        detailCards.add(wrapDetailScroll(buildAndroidStudioDetail()), "as-logcat");
        detailCards.add(wrapDetailScroll(buildPostmanDetail()), "postman");
        detailCards.add(wrapDetailScroll(buildThemeDetail()), "theme");
        detailCards.add(wrapDetailScroll(buildDeviceDetail()), "device");
        detailCards.add(wrapDetailScroll(buildAiDetail()), "ai");
        detailCards.add(wrapDetailScroll(buildMilestoneTourManualDetail()), "milestone-tour");

        JPanel centerBody = new JPanel(new BorderLayout(0, 0));
        centerBody.setOpaque(false);
        centerBody.add(leftCol, BorderLayout.WEST);

        JPanel rightWrap = new JPanel(new BorderLayout());
        rightWrap.setOpaque(false);
        rightWrap.setBorder(new EmptyBorder(0, 18, 18, 28));
        hairlineDividers.add(rightWrap);
        rightWrap.add(detailCards, BorderLayout.CENTER);
        centerBody.add(rightWrap, BorderLayout.CENTER);

        contentShell.setOpaque(false);
        contentShell.add(heroPanel, BorderLayout.NORTH);
        contentShell.add(centerBody, BorderLayout.CENTER);

        // Responsive centering container: in full-screen first-launch mode, center to Orca proportions (max 1080px);
        // inside Settings page, fill full available width.
        JPanel stage = new JPanel(null) {
            @Override public void doLayout() {
                int w = getWidth(), h = getHeight();
                if (firstLaunchMode && w > 1120) {
                    int cw = Math.min(1080, w - 96);
                    int x = (w - cw) / 2;
                    contentShell.setBounds(x, 0, cw, h);
                } else {
                    contentShell.setBounds(0, 0, w, h);
                }
            }
            @Override public Dimension getPreferredSize() { return contentShell.getPreferredSize(); }
        };
        stage.setOpaque(false);
        stage.add(contentShell);
        add(stage, BorderLayout.CENTER);
    }

    private JPanel groupHeader(String label, JLabel countLabel) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        p.setAlignmentX(LEFT_ALIGNMENT);
        p.setBorder(new EmptyBorder(0, 6, 0, 6));
        JLabel l = new JLabel(label);
        l.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        mutedTextLabels.add(l);
        countLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        mutedTextLabels.add(countLabel);
        p.add(l, BorderLayout.WEST);
        p.add(countLabel, BorderLayout.EAST);
        return p;
    }

    private JScrollPane wrapDetailScroll(JComponent content) {
        JScrollPane sp = new JScrollPane(content);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(22);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        detailScrolls.add(sp);
        return sp;
    }

    // ==================== Detail Page 1: Android Studio Logcat Sync ====================

    private JPanel buildAndroidStudioDetail() {
        JPanel page = detailPageShell("Android Studio Logcat 会话",
            "无需登录账号，直接读取本机 Android Studio 的 Logcat 收藏过滤词与已保存标签页会话，一键同步到 LogLens。");

        JPanel outer = outerSectionBox(1, "自动发现本机 Android Studio Logcat 配置",
            "扫描 %APPDATA%\\Google\\AndroidStudio*（macOS 为 ~/Library/Application Support/Google/AndroidStudio*）");

        // Sub-card 1: Global favorites & history
        JPanel histCard = subIntegrationCard("Android Studio 过滤历史与收藏",
            "通过 androidLogcatFilterHistory.xml", asHistoryBadge, asImportFiltersBtn);
        histCard.add(asHistoryDesc);
        histCard.add(Box.createVerticalStrut(10));
        JPanel histBtns = flowRow(asRescanBtn);
        histCard.add(histBtns);
        asImportFiltersBtn.setName("onboarding-as-import-filters");
        asImportFiltersBtn.addActionListener(e -> importAsFilters());
        asRescanBtn.addActionListener(e -> scanAndroidStudioAsync());

        // Sub-card 2: Saved Logcat tabs from projects
        JPanel tabsCard = subIntegrationCard("项目 Logcat 标签页会话",
            "通过 workspace/*.xml 与 .idea/workspace.xml", asTabsBadge, asImportTabsBtn);
        tabsCard.add(asTabsDesc);
        tabsCard.add(Box.createVerticalStrut(8));

        asTabsListPanel.setLayout(new BoxLayout(asTabsListPanel, BoxLayout.Y_AXIS));
        asTabsListPanel.setOpaque(false);
        asTabsListPanel.setAlignmentX(LEFT_ALIGNMENT);
        JScrollPane tabsScroll = new JScrollPane(asTabsListPanel);
        tabsScroll.setBorder(BorderFactory.createEmptyBorder());
        tabsScroll.setOpaque(false);
        tabsScroll.getViewport().setOpaque(false);
        tabsScroll.setPreferredSize(new Dimension(540, 150));
        tabsScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 180));
        tabsScroll.setAlignmentX(LEFT_ALIGNMENT);
        tabsCard.add(tabsScroll);
        tabsCard.add(Box.createVerticalStrut(10));
        tabsCard.add(flowRow(asPickProjectBtn));

        asImportTabsBtn.setName("onboarding-as-import-tabs");
        asImportTabsBtn.addActionListener(e -> importSelectedAsTabs());
        asPickProjectBtn.addActionListener(e -> pickManualAndroidProject());

        outer.add(histCard);
        outer.add(Box.createVerticalStrut(12));
        outer.add(tabsCard);
        page.add(outer);

        asActionFeedback.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        asActionFeedback.setBorder(new EmptyBorder(10, 4, 0, 4));
        asActionFeedback.setAlignmentX(LEFT_ALIGNMENT);
        mutedTextLabels.add(asActionFeedback);
        page.add(asActionFeedback);
        return page;
    }

    void scanAndroidStudioAsync() {
        asHistoryBadge.setText("扫描中…");
        asTabsBadge.setText("扫描中…");
        new SwingWorker<AndroidStudioLogcatSync.ScanResult, Void>() {
            @Override protected AndroidStudioLogcatSync.ScanResult doInBackground() {
                return AndroidStudioLogcatSync.scanLocal();
            }
            @Override protected void done() {
                try {
                    applyAndroidStudioScan(get());
                } catch (Exception ex) {
                    asActionFeedback.setText("扫描失败：" + ex.getMessage());
                }
            }
        }.execute();
    }

    void applyAndroidStudioScan(AndroidStudioLogcatSync.ScanResult scan) {
        this.asScan = scan == null ? new AndroidStudioLogcatSync.ScanResult() : scan;
        int favN = asScan.favorites.size(), histN = asScan.history.size();
        if (favN + histN > 0) {
            updatePill(asHistoryBadge, "检测到 " + (favN + histN) + " 条", true);
            StringBuilder preview = new StringBuilder();
            List<String> sample = new ArrayList<>();
            sample.addAll(asScan.favorites);
            sample.addAll(asScan.history);
            for (int i = 0; i < Math.min(5, sample.size()); i++) {
                if (i > 0) preview.append("  ·  ");
                preview.append(sample.get(i));
            }
            if (sample.size() > 5) preview.append("  等共 ").append(sample.size()).append(" 条");
            asHistoryDesc.setText("<html>已检测到 " + asScan.studioConfigDirs.size()
                + " 个 Android Studio 配置目录（收藏 " + favN + " 条 / 历史 " + histN + " 条）：<br>"
                + escapeHtml(preview.toString()) + "</html>");
            asImportFiltersBtn.setEnabled(true);
        } else {
            updatePill(asHistoryBadge, asScan.detectedStudio() ? "暂无记录" : "未检测到", false);
            asHistoryDesc.setText(asScan.detectedStudio()
                ? "已发现本机 Android Studio，但暂未读取到历史 Logcat 过滤记录。"
                : "未在默认目录检测到本机 Android Studio 配置；可点击「重新检测」或下方手动选择工程目录。");
            asImportFiltersBtn.setEnabled(false);
        }

        asTabsListPanel.removeAll();
        asTabChecks.clear();
        asTabModels.clear();
        if (!asScan.tabs.isEmpty()) {
            updatePill(asTabsBadge, "检测到 " + asScan.tabs.size() + " 个会话", true);
            asTabsDesc.setText("勾选下方需要同步到 LogLens 的 Android Studio Logcat 标签页，点击右上「一键同步选中会话」：");
            for (AndroidStudioLogcatSync.LogcatTab tab : asScan.tabs) {
                String label = tab.displayTitle() + (tab.projectName.isEmpty() ? "" : "  [" + tab.projectName + "]");
                JCheckBox cb = new JCheckBox(label, true);
                cb.setOpaque(false);
                cb.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
                cb.setForeground(Desktop.TEXT);
                cb.setToolTipText("过滤条件：" + tab.filter);
                asTabChecks.add(cb);
                asTabModels.add(tab);
                asTabsListPanel.add(cb);
            }
            asImportTabsBtn.setEnabled(true);
        } else {
            updatePill(asTabsBadge, "未检测到", false);
            asTabsDesc.setText("未自动扫描到已保存的 Logcat 标签页，可点击下方「手动选择项目目录…」选择任意 Android 工程目录。");
            asImportTabsBtn.setEnabled(false);
        }
        asTabsListPanel.revalidate();
        asTabsListPanel.repaint();
        refreshStepBadges();
    }

    private void importAsFilters() {
        int added = AndroidStudioLogcatSync.importFiltersInto(owner, asScan.favorites, asScan.history);
        markStepDone("as-logcat");
        asActionFeedback.setText(added > 0
            ? "已成功导入 " + added + " 条 Android Studio 过滤词到 LogLens 收藏与历史筛选！"
            : "所检测到的过滤词均已存在于 LogLens 中，无需重复导入。");
        asActionFeedback.setForeground(AppTheme.current().accent);
        refreshStepBadges();
    }

    private void importSelectedAsTabs() {
        List<AndroidStudioLogcatSync.LogcatTab> chosen = new ArrayList<>();
        for (int i = 0; i < asTabChecks.size(); i++) {
            if (asTabChecks.get(i).isSelected()) chosen.add(asTabModels.get(i));
        }
        if (chosen.isEmpty()) {
            asActionFeedback.setText("请先至少勾选一个 Logcat 会话。");
            return;
        }
        int created = AndroidStudioLogcatSync.importTabsInto(owner, chosen);
        markStepDone("as-logcat");
        asActionFeedback.setText(created > 0
            ? "已成功同步 " + created + " 个 Android Studio Logcat 会话到 LogLens 左侧会话栏！"
            : "所选会话均已存在于当前 LogLens 中。");
        asActionFeedback.setForeground(AppTheme.current().accent);
        refreshStepBadges();
    }

    private void pickManualAndroidProject() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("选择 Android 工程目录（或 workspace.xml）");
        fc.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path p = fc.getSelectedFile().toPath();
        List<AndroidStudioLogcatSync.LogcatTab> extra = AndroidStudioLogcatSync.scanProjectFolder(p);
        if (extra.isEmpty()) {
            asActionFeedback.setText("所选目录下未找到包含 Logcat 标签页的 workspace.xml。");
            return;
        }
        AndroidStudioLogcatSync.ScanResult merged = new AndroidStudioLogcatSync.ScanResult();
        merged.studioConfigDirs.addAll(asScan.studioConfigDirs);
        merged.favorites.addAll(asScan.favorites);
        merged.history.addAll(asScan.history);
        merged.tabs.addAll(asScan.tabs);
        Set<String> seen = new HashSet<>();
        for (AndroidStudioLogcatSync.LogcatTab t : merged.tabs) seen.add(t.filter.toLowerCase(Locale.ROOT));
        int added = 0;
        for (AndroidStudioLogcatSync.LogcatTab t : extra) {
            if (seen.add(t.filter.toLowerCase(Locale.ROOT))) { merged.tabs.add(t); added++; }
        }
        applyAndroidStudioScan(merged);
        asActionFeedback.setText("从所选目录新发现了 " + added + " 个 Logcat 会话，勾选后即可一键同步。");
    }

    // ==================== Detail Page 2: Postman Sync ====================

    private JPanel buildPostmanDetail() {
        JPanel page = detailPageShell("连接 Postman 接口同步",
            "通过官方 Postman API Key 一键拉取云端 Collections 集合与 Environments 环境变量，或直接导入本地 JSON 文件。");

        JPanel outer = outerSectionBox(2, "同步 Postman 接口到 LogLens 接口工作台",
            "仅同步静态接口定义与非敏感环境变量，不执行未知脚本；API Key 在本机 DPAPI 加密存储。");

        // Sub-card 1: Postman Cloud API Key
        JPanel cloudCard = subIntegrationCard("Postman 云端同步",
            "通过官方 REST API (api.getpostman.com)", postmanCloudBadge, postmanConnectBtn);
        JLabel keyNote = wrappedLabel("在 Postman 网页 → Settings → API Keys 生成个人 Key（PMAK- 开头），粘贴后点击「连接并拉取列表」。");
        cloudCard.add(keyNote);
        cloudCard.add(Box.createVerticalStrut(8));

        JPanel keyRow = new JPanel(new BorderLayout(8, 0));
        keyRow.setOpaque(false);
        keyRow.setAlignmentX(LEFT_ALIGNMENT);
        keyRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        postmanKeyField.setName("onboarding-postman-key");
        postmanKeyField.putClientProperty("JTextField.placeholderText", "粘贴 Postman API Key (PMAK-...)");
        JButton openPostmanKeys = ghostButton("获取 API Key ↗");
        openPostmanKeys.addActionListener(e -> {
            try { java.awt.Desktop.getDesktop().browse(new URI("https://web.postman.co/settings/me/api-keys")); }
            catch (Exception ignored) {}
        });
        keyRow.add(postmanKeyField, BorderLayout.CENTER);
        keyRow.add(openPostmanKeys, BorderLayout.EAST);
        cloudCard.add(keyRow);
        cloudCard.add(Box.createVerticalStrut(6));

        postmanRememberBox.setOpaque(false);
        postmanRememberBox.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        postmanRememberBox.setAlignmentX(LEFT_ALIGNMENT);
        cloudCard.add(flowRow(postmanRememberBox, postmanClearKeyBtn));

        postmanCatalogPanel.setLayout(new BoxLayout(postmanCatalogPanel, BoxLayout.Y_AXIS));
        postmanCatalogPanel.setOpaque(false);
        postmanCatalogPanel.setAlignmentX(LEFT_ALIGNMENT);
        postmanCatalogPanel.setVisible(false);
        cloudCard.add(Box.createVerticalStrut(8));
        cloudCard.add(postmanCatalogPanel);
        postmanSyncSelectedBtn.setVisible(false);
        cloudCard.add(Box.createVerticalStrut(6));
        cloudCard.add(flowRow(postmanSyncSelectedBtn));

        postmanConnectBtn.setName("onboarding-postman-connect");
        postmanConnectBtn.addActionListener(e -> connectPostmanAsync());
        postmanClearKeyBtn.addActionListener(e -> {
            postmanSync.clearSavedKey();
            postmanKeyField.setText("");
            postmanCatalogPanel.setVisible(false);
            postmanSyncSelectedBtn.setVisible(false);
            postmanFeedback.setText("已清除本地保存的 Postman API Key。");
            refreshPostmanStatus();
            refreshStepBadges();
        });
        postmanSyncSelectedBtn.addActionListener(e -> syncSelectedPostmanAsync());

        // Sub-card 2: Local JSON file import
        JPanel localCard = subIntegrationCard("本地 Postman JSON 导入",
            "支持 Postman Collection v2.1 导出文件（免 Key）", statusPill("随时可用", true), postmanJsonImportBtn);
        localCard.add(wrappedLabel("如果无法直连 Postman 云端，可在 Postman 客户端右键集合选择 Export 导出 JSON，直接导入到接口工作台。"));
        postmanJsonImportBtn.addActionListener(e -> {
            if (owner.workspace != null && owner.workspace.network != null) {
                owner.workspace.network.postman();
                markStepDone("postman");
                refreshStepBadges();
            }
        });

        outer.add(cloudCard);
        outer.add(Box.createVerticalStrut(12));
        outer.add(localCard);
        page.add(outer);

        postmanFeedback.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        postmanFeedback.setBorder(new EmptyBorder(10, 4, 0, 4));
        postmanFeedback.setAlignmentX(LEFT_ALIGNMENT);
        mutedTextLabels.add(postmanFeedback);
        page.add(postmanFeedback);

        // Pre-populate saved key status
        refreshPostmanStatus();
        return page;
    }

    private void refreshPostmanStatus() {
        PostmanCloudSync.SavedState st = postmanSync.load();
        if (postmanSync.hasSavedKey()) {
            String savedKey = postmanSync.loadApiKey();
            if (!savedKey.isEmpty() && postmanKeyField.getPassword().length == 0) {
                postmanKeyField.setText(savedKey);
            }
            String desc = st.lastCollections > 0
                ? "已连接 · " + st.lastCollections + " 个集合 / " + st.lastRequests + " 个接口"
                : "已保存 Key";
            updatePill(postmanCloudBadge, desc, true);
        } else {
            updatePill(postmanCloudBadge, "未配置", false);
        }
    }

    private void connectPostmanAsync() {
        final String key = new String(postmanKeyField.getPassword()).trim();
        if (key.isEmpty()) {
            postmanFeedback.setText("请先输入 Postman API Key（PMAK- 开头）。");
            return;
        }
        postmanConnectBtn.setEnabled(false);
        postmanFeedback.setText("正在连接 api.getpostman.com 拉取集合与环境列表…");
        new SwingWorker<PostmanCloudSync.AccountCatalog, Void>() {
            @Override protected PostmanCloudSync.AccountCatalog doInBackground() throws Exception {
                return postmanSync.fetchCatalog(key);
            }
            @Override protected void done() {
                postmanConnectBtn.setEnabled(true);
                try {
                    PostmanCloudSync.AccountCatalog cat = get();
                    lastPostmanUser = cat.userLabel;
                    if (!owner.qa) {
                        PostmanCloudSync.SavedState prev = postmanSync.load();
                        postmanSync.saveState(key, postmanRememberBox.isSelected(), cat.userLabel,
                            prev.lastSyncedAt, prev.lastCollections, prev.lastRequests);
                    }
                    renderPostmanCatalog(cat);
                    updatePill(postmanCloudBadge, "已连接 · " + cat.userLabel, true);
                    postmanFeedback.setText("连接成功（" + cat.userLabel + "）：发现 " + cat.collections.size()
                        + " 个接口集合，" + cat.environments.size() + " 个环境变量。勾选后点击「同步选中集合与环境」。");
                    postmanFeedback.setForeground(AppTheme.current().accent);
                    refreshStepBadges();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    updatePill(postmanCloudBadge, "连接失败", false);
                    postmanFeedback.setText("连接失败：" + cause.getMessage());
                    postmanFeedback.setForeground(Desktop.RED);
                }
            }
        }.execute();
    }

    private void renderPostmanCatalog(PostmanCloudSync.AccountCatalog cat) {
        postmanCatalogPanel.removeAll();
        postmanColChecks.clear();
        postmanColModels.clear();
        postmanEnvChecks.clear();
        postmanEnvModels.clear();

        if (!cat.collections.isEmpty()) {
            JLabel h = new JLabel("选择要同步的接口集合 (" + cat.collections.size() + ")：");
            h.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
            h.setForeground(Desktop.TEXT);
            postmanCatalogPanel.add(h);
            for (PostmanCloudSync.CollectionMeta cm : cat.collections) {
                JCheckBox cb = new JCheckBox(cm.name, true);
                cb.setOpaque(false);
                cb.setForeground(Desktop.TEXT);
                cb.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
                postmanColChecks.add(cb);
                postmanColModels.add(cm);
                postmanCatalogPanel.add(cb);
            }
        }
        if (!cat.environments.isEmpty()) {
            postmanCatalogPanel.add(Box.createVerticalStrut(6));
            JLabel h = new JLabel("选择要同步的环境变量 (" + cat.environments.size() + ")：");
            h.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
            h.setForeground(Desktop.TEXT);
            postmanCatalogPanel.add(h);
            for (PostmanCloudSync.EnvironmentMeta em : cat.environments) {
                JCheckBox cb = new JCheckBox(em.name, true);
                cb.setOpaque(false);
                cb.setForeground(Desktop.TEXT);
                cb.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
                postmanEnvChecks.add(cb);
                postmanEnvModels.add(em);
                postmanCatalogPanel.add(cb);
            }
        }
        boolean hasAny = !cat.collections.isEmpty() || !cat.environments.isEmpty();
        postmanCatalogPanel.setVisible(hasAny);
        postmanSyncSelectedBtn.setVisible(hasAny);
        postmanCatalogPanel.revalidate();
        postmanCatalogPanel.repaint();
    }

    private void syncSelectedPostmanAsync() {
        final String key = new String(postmanKeyField.getPassword()).trim();
        final List<PostmanCloudSync.CollectionMeta> cols = new ArrayList<>();
        for (int i = 0; i < postmanColChecks.size(); i++) if (postmanColChecks.get(i).isSelected()) cols.add(postmanColModels.get(i));
        final List<PostmanCloudSync.EnvironmentMeta> envs = new ArrayList<>();
        for (int i = 0; i < postmanEnvChecks.size(); i++) if (postmanEnvChecks.get(i).isSelected()) envs.add(postmanEnvModels.get(i));
        if (cols.isEmpty() && envs.isEmpty()) {
            postmanFeedback.setText("请至少勾选一个集合或环境变量。");
            return;
        }
        postmanSyncSelectedBtn.setEnabled(false);
        postmanFeedback.setText("正在拉取并增量同步到 LogLens 接口工作台…");
        new SwingWorker<PostmanCloudSync.SyncReport, Void>() {
            @Override protected PostmanCloudSync.SyncReport doInBackground() throws Exception {
                return postmanSync.syncInto(owner.workspace.network, key, cols, envs);
            }
            @Override protected void done() {
                postmanSyncSelectedBtn.setEnabled(true);
                try {
                    PostmanCloudSync.SyncReport rep = get();
                    markStepDone("postman");
                    if (!owner.qa) {
                        postmanSync.saveState(key, postmanRememberBox.isSelected(), lastPostmanUser,
                            System.currentTimeMillis(), rep.collectionsSynced, rep.requestsImported);
                    }
                    updatePill(postmanCloudBadge, "已同步 · " + rep.requestsImported + " 个接口", true);
                    postmanFeedback.setText("同步完成：已同步 " + rep.collectionsSynced + " 个集合（共 " + rep.requestsImported
                        + " 个接口）与 " + rep.environmentsSynced + " 个环境，已保存到「接口请求」工作台。");
                    postmanFeedback.setForeground(AppTheme.current().accent);
                    refreshStepBadges();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    postmanFeedback.setText("同步失败：" + cause.getMessage());
                    postmanFeedback.setForeground(Desktop.RED);
                }
            }
        }.execute();
    }

    // ==================== Detail Page 3: Appearance & Theme ====================

    private JPanel buildThemeDetail() {
        JPanel page = detailPageShell("外观与主题配色",
            "默认保持清爽浅色风格，同时内置 14 套 Gemini CLI 深浅色主题，点击下方卡片实时切换。");

        JPanel outer = outerSectionBox(3, "选择你习惯的工作区配色",
            "终端、日志高亮、随手笔记、二维码与抓包页面均会随主题同步适配。");

        JButton openAll = ghostButton("查看全部 14 套主题");
        openAll.addActionListener(e -> { if (onOpenAppearance != null) onOpenAppearance.run(); });
        JPanel card = subIntegrationCard("快速切换精选主题", "免重启即时生效", themeBadge, openAll);
        themeCurrentLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        mutedTextLabels.add(themeCurrentLabel);
        card.add(themeCurrentLabel);
        card.add(Box.createVerticalStrut(10));

        JPanel quickThemes = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        quickThemes.setOpaque(false);
        quickThemes.setAlignmentX(LEFT_ALIGNMENT);
        for (String id : new String[]{"loglens-light", "default-light", "default-dark", "dracula", "github-dark", "tokyo-night"}) {
            AppTheme.Spec spec = AppTheme.byId(id);
            JButton tb = new JButton(spec.name);
            tb.setFocusable(false);
            tb.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            tb.putClientProperty("FlatLaf.style", "arc: 8; background: " + AppTheme.hex(spec.bg)
                + "; foreground: " + AppTheme.hex(spec.text) + "; borderColor: " + AppTheme.hex(spec.accent));
            tb.addActionListener(e -> {
                AppTheme.apply(owner, spec, true, !owner.qa);
                markStepDone("theme");
                refresh();
            });
            quickThemes.add(tb);
        }
        card.add(quickThemes);
        card.add(Box.createVerticalStrut(6));
        JButton keepDefaultTheme = ghostButton("保持当前默认主题");
        keepDefaultTheme.addActionListener(e -> { markStepDone("theme"); refresh(); });
        card.add(flowRow(keepDefaultTheme));
        outer.add(card);
        page.add(outer);
        return page;
    }

    // ==================== Detail Page 4: Devices & Environment ====================

    private JPanel buildDeviceDetail() {
        JPanel page = detailPageShell("移动设备与调试环境",
            "确认本机 ADB 与 iOS 采集环境就绪，随时连接 USB 或无线调试设备。");

        JPanel outer = outerSectionBox(4, "检测本机设备与连接通道",
            "LogLens 已内置 ADB 与 iOS 日志采集组件，无需额外配置环境变量。");

        JButton refreshDev = primaryButton("重新检测");
        refreshDev.addActionListener(e -> {
            if (!owner.qa) {
                owner.work.submit(owner::refreshDevices);
                owner.work.submit(owner::refreshIosDevices);
            }
            markStepDone("device");
            refreshDeviceStatus();
            refreshStepBadges();
        });
        JButton wirelessBtn = ghostButton("无线连接 Android…");
        wirelessBtn.addActionListener(e -> owner.wireless());
        JButton confirmDevBtn = ghostButton("确认设备环境已就绪");
        confirmDevBtn.addActionListener(e -> { markStepDone("device"); refreshStepBadges(); });
        JPanel adbCard = subIntegrationCard("Android (ADB)", "内置 adb：" + (owner.adb != null ? owner.adb.path : "adb"), adbBadge, refreshDev);
        adbCard.add(adbDesc);
        adbCard.add(Box.createVerticalStrut(8));
        adbCard.add(flowRow(wirelessBtn, confirmDevBtn));

        JButton iosHelpBtn = ghostButton("查看 iOS 连接指引");
        iosHelpBtn.addActionListener(e -> owner.iosHelp());
        JPanel iosCard = subIntegrationCard("iPhone / iPad (iOS)", "通过内置 go-ios USB 通道", iosBadge, iosHelpBtn);
        iosCard.add(iosDesc);

        outer.add(adbCard);
        outer.add(Box.createVerticalStrut(12));
        outer.add(iosCard);
        page.add(outer);
        return page;
    }

    private void refreshDeviceStatus() {
        int androidOnline = 0, iosOnline = 0;
        for (Desktop.DeviceInfo d : owner.available) {
            if (!d.online || "file".equals(d.serial)) continue;
            if (d.ios()) iosOnline++; else androidOnline++;
        }
        if (androidOnline > 0) {
            updatePill(adbBadge, "已在线 · " + androidOnline + " 台", true);
            adbDesc.setText("已检测到 " + androidOnline + " 台在线 Android 设备，进入首页后将自动开始采集实时日志。");
        } else {
            updatePill(adbBadge, "等待连接", false);
            adbDesc.setText("内置 ADB 已就绪，当前暂未检测到在线 Android 设备。插上 USB 并开启「USB 调试」或使用上方「无线连接 Android」。");
        }
        boolean iosReady = owner.ios != null && owner.ios.installed();
        if (iosOnline > 0) {
            updatePill(iosBadge, "已在线 · " + iosOnline + " 台", true);
            iosDesc.setText("已检测到 " + iosOnline + " 台在线 iOS 设备，支持直接查看系统与 App 日志。");
        } else {
            updatePill(iosBadge, iosReady ? "组件就绪" : "未安装", iosReady);
            iosDesc.setText(iosReady ? "内置 iOS 采集组件已就绪。连接 iPhone 并信任此电脑即可识别。" : "iOS 采集组件缺失，请重新安装完整客户端。");
        }
    }

    // ==================== Detail Page 5: AI Diagnosis ====================

    private JPanel buildAiDetail() {
        JPanel page = detailPageShell("配置 AI 日志解析（可选）",
            "在日志详情或网络抓包中一键发送脱敏后的异常堆栈给大模型分析，秒出根因与排查建议。");

        JPanel outer = outerSectionBox(5, "接入 OpenAI 兼容模型接口",
            "支持自定义 Base URL 与 API Key，凭证在 Windows 下使用 DPAPI 加密存储。");

        JButton cfgAi = primaryButton("配置 AI 接口…");
        cfgAi.addActionListener(e -> {
            LogAiPanel.openSettings(owner);
            if (owner.logAi != null && owner.logAi.hasKey()) markStepDone("ai");
            refresh();
        });
        JButton skipAi = ghostButton("暂不需要，标记跳过");
        skipAi.addActionListener(e -> {
            markStepDone("ai");
            refreshStepBadges();
        });
        JPanel aiCard = subIntegrationCard("AI 日志与抓包诊断", "支持 LongCat / OpenAI / DeepSeek / 本地 Ollama 等兼容接口", aiBadge, cfgAi);
        aiCard.add(aiDesc);
        aiCard.add(Box.createVerticalStrut(8));
        aiCard.add(flowRow(skipAi));
        outer.add(aiCard);
        page.add(outer);
        return page;
    }

    // ==================== Milestone: Feature Tour & Full Usage Manual ====================

    static final class ManualEntry {
        final String id, title, summary, steps, body;
        ManualEntry(String id, String title, String summary, String steps, String body) {
            this.id = id; this.title = title; this.summary = summary; this.steps = steps; this.body = body;
        }
        @Override public String toString() { return title; }
    }

    private static List<ManualEntry> buildManualEntries() {
        List<ManualEntry> list = new ArrayList<>();
        list.add(new ManualEntry(
            "logs", "实时日志",
            "多设备实时采集、筛选、分屏、书签测时与设备截图录屏。",
            "① 选择在线 Android / iOS 设备　　② 输入筛选语法或右键 Tag　　③ 截图批注 / 录屏 / 导出日志",
            "支持 Android (ADB) 与 iPhone/iPad 实时日志采集及 40,000+ 行流畅检索；支持 package:、tag:、level:、排除语法（-tag:）与正则表达式。\n\n"
            + "右键任意日志行可「仅查看此 Tag」「排除此 Tag」「复制当前行」「添加到随手笔记」「翻译选中文本」；支持 Ctrl+B 书签与耗时起点 Δt 测算；工具栏内置左右/上下分屏、设备截图（支持画笔/矩形/马赛克/文字/OCR 批注）与录屏。"
        ));
        list.add(new ManualEntry(
            "details", "日志详情与 AI 解析",
            "底部浮层查看完整字段、自动解析 JSON、Markdown 富文本 AI 诊断（含一键筛选芯片）与所见即所得加入随手笔记。",
            "① 双击日志或按 Alt+Enter / Space 展开　　② 一键 AI 解析并点击筛选芯片　　③ 复制或「加入随手笔记」",
            "在日志区双击任意日志行（或按 Alt+Enter / Space）即可展开底部日志详情浮层，拖动顶部把手可自由调节高度；展开后单击或按 ↑/↓ 键自动联动切换当前行，按 Esc 或 Space 收起。\n\n"
            + "详情浮层会自动提取正文中的 JSON 片段（支持文本 / 树形 / 表格 / JSONPath / 内层转义 JSON，并可一键在「JSON 编辑器」打开）；点击「AI 解析日志」后右侧以 Markdown 富文本展示彩色结论卡、全量关键字段表、风险判断与可点击的「筛选」芯片（点击自动填入上方筛选框），还可在 AI 设置中补充自定义解析规则；顶部点击「加入随手笔记」可在实时笔记视图中直接点选光标位置插入该日志。"
        ));
        list.add(new ManualEntry(
            "external", "外部打开与在线文档联动",
            "支持系统右键「打开方式」/ 拖拽文件智能路由、loglens:// 协议直达与 Chrome 一键收藏在线文档。",
            "① 右键文件「打开方式 → LogLens」或直接拖入窗口　　② 使用 loglens:// 协议链接　　③ Chrome 一键书签收藏在线文档",
            "智能文件路由（支持单实例热转发，已打开窗口直接置顶展示）：\n"
            + "• .json / .jsonc：普通 JSON 进入 JSON 编辑器；Postman 集合自动导入接口请求；日志归档自动进入实时日志\n"
            + "• .http / .rest / .curl / .har：解析并载入接口请求草稿（绝不自动发送）\n"
            + "• .docx / .html / .md / .txt / 代码文件：进入随手笔记并保留标题、表格、代码块与高亮\n"
            + "• .xmind：进入「Xmind 工具箱」直接渲染端内交互脑图预览（含旧版 Xmind 8 XML 与内嵌截图），支持一键导入测试清单/随手笔记\n\n"
            + "常用 loglens:// 协议示例：\n"
            + "• loglens://notes?url=https://alidocs.dingtalk.com/...&title=短剧池化必读（在随手笔记内嵌打开在线文档）\n"
            + "• loglens://xmind?file=D:/测试用例/用例.xmind　|　loglens://json?file=C:/config.json　|　loglens://api?curl=...\n\n"
            + "Chrome 一键书签：在「随手笔记 → 添加在线文档」中点击「复制 Chrome 一键收藏书签」，保存到书签栏后，浏览钉钉/飞书/语雀文档时点一下即可收进 LogLens。"
        ));
        String[][] tools = {
            {"capture", "网络会话"}, {"api", "接口请求"}, {"exceptions", "异常中心"},
            {"analytics", "埋点校验"}, {"scenarios", "故障场景"}, {"websocket", "WebSocket 调试"},
            {"qrcode", "二维码生成"}, {"deeplink", "Deep Link 调试"}, {"jsoneditor", "JSON 编辑器"},
            {"translate", "翻译工具"}, {"terminal", "终端"}, {"testtools", "测试快捷工具"},
            {"checklist", "测试清单"}, {"notes", "随手笔记"}, {"webview", "WebView 调试"},
            {"xmind", "Xmind 工具箱"},
            {"connect", "代理连接与证书"}, {"throttle", "弱网模拟"}, {"local", "本地映射"},
            {"remote", "远程映射"}, {"breakpoints", "请求与响应断点"}, {"compare", "接口结果对比"},
            {"batch", "批量接口回归"}
        };
        for (String[] t : tools) {
            String id = t[0], name = t[1];
            if ("analytics".equals(id)) {
                list.add(new ManualEntry(
                    id, name,
                    "按轮次实时校验 App 上报埋点事件、字段完整性与参数类型。",
                    "① 配置或导入埋点校验规则　　② 开始轮次录制　　③ 核对命中/缺失结果并导出报告",
                    "埋点校验支持实时监听当前日志会话中的上报事件，按轮次自动核对必传字段、字段值与触发顺序，清晰标记命中、缺失与异常条目。\n\n"
                    + "如需查看完整离线校验规则编写规范、参数表达式与排查案例，可点击上方「打开埋点校验完整文档」按钮阅读完整图文指南。"
                ));
                continue;
            }
            String[] meta = ToolHelp.meta(id);
            if (meta != null && meta.length >= 3) {
                list.add(new ManualEntry(id, name, meta[0], meta[1], meta[2]));
            }
        }
        return list;
    }

    private JPanel buildMilestoneTourManualDetail() {
        JPanel page = detailPageShell("里程碑 · 端内功能导览与使用手册",
            "完成首页全屏交互引导后自动点亮此里程碑；端内全部工具的详细使用说明统一收敛在此，随时可查。");

        JPanel outerTour = outerSectionBox(6, "全屏交互界面引导",
            "从首次启动的入门清单进入首页后自动播放一次，也可随时在此重新体验端内全模块高亮导览。");
        replayTourBtn.setName("onboarding-replay-tour");
        replayTourBtn.addActionListener(e -> {
            markOnboardingSeen();
            if (owner.workspace != null) owner.workspace.showLogs();
            SwingUtilities.invokeLater(() -> owner.startFeatureTour(null));
        });
        JPanel tourCard = subIntegrationCard("端内全模块高亮导览（7 步）",
            "覆盖快捷图标栏、项目分组、当前会话、实时日志、日志详情与 AI 诊断、全 16 项调试工具与设置中心", msTourBadge, replayTourBtn);
        tourCard.add(wrappedLabel("提示：播放全屏引导期间支持键盘 ← / → / Enter 切换步骤、Esc 跳过。"));
        outerTour.add(tourCard);
        page.add(outerTour);
        page.add(Box.createVerticalStrut(12));

        JPanel outerManual = outerSectionBox(7, "端内全部功能使用说明",
            "替代原各工具页右上角「使用说明」，选择下方任意模块即可查看操作步骤、快捷键与详细注意事项。");
        manualAnalyticsDocBtn.setName("onboarding-analytics-doc");
        manualAnalyticsDocBtn.addActionListener(e -> {
            if (owner.workspace != null && owner.workspace.network != null) {
                owner.workspace.network.analyticsGuide.show(owner.workspace.network);
            }
        });
        JPanel manualCard = subIntegrationCard("全功能离线使用手册",
            "实时日志 + 15 项调试工具 + 网络进阶子模块", statusPill("离线内置", true), manualAnalyticsDocBtn);

        DefaultListModel<ManualEntry> model = new DefaultListModel<>();
        for (ManualEntry me : buildManualEntries()) model.addElement(me);
        manualList.setModel(model);
        manualList.setName("onboarding-manual-list");
        manualList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        manualList.setFixedCellHeight(30);
        manualList.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        manualList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) showManualEntry(manualList.getSelectedValue());
        });

        JScrollPane listSp = new JScrollPane(manualList);
        listSp.setPreferredSize(new Dimension(176, 320));
        listSp.setMinimumSize(new Dimension(160, 260));
        detailScrolls.add(listSp);

        JPanel docPanel = new JPanel(new BorderLayout(0, 8));
        docPanel.setOpaque(false);
        docPanel.setBorder(new EmptyBorder(4, 12, 4, 4));

        JPanel docHead = new JPanel(new BorderLayout(8, 0));
        docHead.setOpaque(false);
        docHead.setAlignmentX(LEFT_ALIGNMENT);
        manualTitleLabel.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 15));
        primaryTextLabels.add(manualTitleLabel);
        manualOpenToolBtn.setName("onboarding-manual-open-tool");
        manualOpenToolBtn.addActionListener(e -> {
            if (selectedManual == null) return;
            markOnboardingSeen();
            if ("logs".equals(selectedManual.id)) {
                if (owner.workspace != null) owner.workspace.showLogs();
            } else if ("details".equals(selectedManual.id)) {
                if (owner.workspace != null) owner.workspace.showLogs();
                if (owner.active != null && owner.active.chrome != null) {
                    owner.active.chrome.showDetails = true;
                    owner.active.chrome.revalidate();
                    owner.active.chrome.doLayout();
                    owner.active.chrome.repaint();
                }
            } else if ("external".equals(selectedManual.id)) {
                if (owner.workspace != null) owner.workspace.showNetwork("notes");
            } else if (owner.workspace != null) {
                owner.workspace.showNetwork(selectedManual.id);
            }
        });
        docHead.add(manualTitleLabel, BorderLayout.CENTER);
        docHead.add(manualOpenToolBtn, BorderLayout.EAST);

        JPanel docMeta = new JPanel();
        docMeta.setLayout(new BoxLayout(docMeta, BoxLayout.Y_AXIS));
        docMeta.setOpaque(false);
        docMeta.add(docHead);
        docMeta.add(Box.createVerticalStrut(4));
        manualSummaryArea.setEditable(false);
        manualSummaryArea.setLineWrap(true);
        manualSummaryArea.setWrapStyleWord(true);
        manualSummaryArea.setOpaque(false);
        manualSummaryArea.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        manualSummaryArea.setBorder(new EmptyBorder(0, 0, 2, 0));
        manualSummaryArea.setAlignmentX(LEFT_ALIGNMENT);
        docMeta.add(manualSummaryArea);
        docMeta.add(Box.createVerticalStrut(6));
        manualStepsArea.setEditable(false);
        manualStepsArea.setLineWrap(true);
        manualStepsArea.setWrapStyleWord(true);
        manualStepsArea.setOpaque(true);
        manualStepsArea.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        manualStepsArea.setBorder(new EmptyBorder(6, 10, 6, 10));
        manualStepsArea.setAlignmentX(LEFT_ALIGNMENT);
        docMeta.add(manualStepsArea);

        manualBodyArea.setEditable(false);
        manualBodyArea.setLineWrap(true);
        manualBodyArea.setWrapStyleWord(true);
        manualBodyArea.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        manualBodyArea.setBorder(new EmptyBorder(8, 2, 8, 6));
        manualBodyArea.setOpaque(false);
        JScrollPane bodySp = new JScrollPane(manualBodyArea);
        bodySp.setPreferredSize(new Dimension(420, 220));
        detailScrolls.add(bodySp);

        docPanel.add(docMeta, BorderLayout.NORTH);
        docPanel.add(bodySp, BorderLayout.CENTER);

        JPanel splitWrap = new JPanel(new BorderLayout(8, 0)) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, 350); }
        };
        splitWrap.setOpaque(false);
        splitWrap.setAlignmentX(LEFT_ALIGNMENT);
        splitWrap.setPreferredSize(new Dimension(620, 330));
        splitWrap.add(listSp, BorderLayout.WEST);
        splitWrap.add(docPanel, BorderLayout.CENTER);

        manualCard.add(splitWrap);
        outerManual.add(manualCard);
        page.add(outerManual);

        if (!model.isEmpty()) manualList.setSelectedIndex(0);
        return page;
    }

    private void showManualEntry(ManualEntry entry) {
        if (entry == null) return;
        selectedManual = entry;
        manualTitleLabel.setText(entry.title);
        manualSummaryArea.setText(entry.summary);
        manualStepsArea.setText(entry.steps);
        manualBodyArea.setText(entry.body);
        manualBodyArea.setCaretPosition(0);
    }

    // ==================== Shared Orca-Style Building Blocks ====================

    private static final class TrackWidthPanel extends JPanel implements Scrollable {
        TrackWidthPanel() { setLayout(new BoxLayout(this, BoxLayout.Y_AXIS)); setOpaque(false); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 22; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 120; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private JPanel detailPageShell(String title, String subtitle) {
        JPanel page = new TrackWidthPanel();
        page.setBorder(new EmptyBorder(4, 4, 24, 8));
        JLabel t = new JLabel(title);
        t.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 19));
        t.setAlignmentX(LEFT_ALIGNMENT);
        primaryTextLabels.add(t);
        JLabel s = new JLabel("<html>" + escapeHtml(subtitle) + "</html>");
        s.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        s.setAlignmentX(LEFT_ALIGNMENT);
        s.setBorder(new EmptyBorder(5, 0, 14, 0));
        mutedTextLabels.add(s);
        page.add(t);
        page.add(s);
        return page;
    }

    private JPanel outerSectionBox(int number, String title, String subtitle) {
        JPanel box = new JPanel() {
            @Override public Dimension getMaximumSize() {
                Dimension pref = getPreferredSize();
                return new Dimension(Integer.MAX_VALUE, pref.height);
            }
        };
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setOpaque(true);
        box.setAlignmentX(LEFT_ALIGNMENT);
        box.setBorder(new EmptyBorder(16, 16, 16, 16));
        outerCardContainers.add(box);

        JPanel head = new JPanel(new BorderLayout(10, 0));
        head.setOpaque(false);
        head.setAlignmentX(LEFT_ALIGNMENT);
        head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        JLabel circle = new JLabel(String.valueOf(number), SwingConstants.CENTER) {
            @Override protected void paintComponent(Graphics raw) {
                Graphics2D g = (Graphics2D) raw.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(Desktop.BORDER);
                g.drawOval(1, 1, getWidth() - 3, getHeight() - 3);
                g.dispose();
                super.paintComponent(raw);
            }
        };
        circle.setPreferredSize(new Dimension(24, 24));
        circle.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
        primaryTextLabels.add(circle);

        JPanel titles = new JPanel();
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.setOpaque(false);
        JLabel t = new JLabel(title);
        t.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 13));
        primaryTextLabels.add(t);
        JLabel sub = new JLabel(subtitle);
        sub.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        mutedTextLabels.add(sub);
        titles.add(t);
        titles.add(sub);

        head.add(circle, BorderLayout.WEST);
        head.add(titles, BorderLayout.CENTER);
        box.add(head);
        box.add(Box.createVerticalStrut(12));
        return box;
    }

    private JPanel subIntegrationCard(String title, String subtitle, JLabel badge, JButton primaryBtn) {
        JPanel card = new JPanel() {
            @Override public Dimension getMaximumSize() {
                Dimension pref = getPreferredSize();
                return new Dimension(Integer.MAX_VALUE, pref.height);
            }
        };
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setOpaque(true);
        card.setAlignmentX(LEFT_ALIGNMENT);
        card.setBorder(new EmptyBorder(14, 14, 14, 14));
        subCardContainers.add(card);

        JPanel top = new JPanel(new BorderLayout(10, 0));
        top.setOpaque(false);
        top.setAlignmentX(LEFT_ALIGNMENT);
        top.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));

        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.setOpaque(false);
        JLabel t = new JLabel(title);
        t.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 13));
        primaryTextLabels.add(t);
        JLabel sub = new JLabel(subtitle);
        sub.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        mutedTextLabels.add(sub);
        left.add(t);
        left.add(sub);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        if (primaryBtn != null) right.add(primaryBtn);
        if (badge != null) right.add(badge);

        top.add(left, BorderLayout.CENTER);
        top.add(right, BorderLayout.EAST);
        card.add(top);
        card.add(Box.createVerticalStrut(10));
        return card;
    }

    private JLabel wrappedLabel(String text) {
        JLabel l = new JLabel("<html>" + escapeHtml(text) + "</html>");
        l.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        l.setAlignmentX(LEFT_ALIGNMENT);
        mutedTextLabels.add(l);
        return l;
    }

    private static JPanel flowRow(JComponent... comps) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0)) {
            @Override public Dimension getMaximumSize() {
                Dimension pref = getPreferredSize();
                return new Dimension(Integer.MAX_VALUE, pref.height);
            }
        };
        p.setOpaque(false);
        p.setAlignmentX(LEFT_ALIGNMENT);
        for (JComponent c : comps) p.add(c);
        return p;
    }

    private JLabel statusPill(String text, boolean ok) {
        JLabel l = new JLabel(text);
        l.setOpaque(true);
        l.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        l.setBorder(new EmptyBorder(3, 9, 3, 9));
        updatePill(l, text, ok);
        statusPills.add(l);
        return l;
    }

    private static void updatePill(JLabel l, String text, boolean ok) {
        l.setText(text);
        l.putClientProperty("pill.ok", ok);
        boolean dark = AppTheme.current().dark;
        if (ok) {
            l.setBackground(dark ? new Color(0x1E, 0x3A, 0x2F) : new Color(0xE6, 0xF7, 0xEC));
            l.setForeground(dark ? new Color(0x6E, 0xE7, 0xB7) : new Color(0x15, 0x80, 0x3D));
        } else {
            l.setBackground(dark ? new Color(0x3D, 0x2F, 0x1D) : new Color(0xFE, 0xF3, 0xC7));
            l.setForeground(dark ? new Color(0xFD, 0xBA, 0x74) : new Color(0xB4, 0x53, 0x09));
        }
    }

    private static JButton primaryButton(String text) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private static JButton ghostButton(String text) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    // ==================== Step Navigation, Progress & Theme ====================

    void selectStep(String id) {
        activeStep = id;
        ((CardLayout) detailCards.getLayout()).show(detailCards, id);
        for (StepNavRow row : stepRows.values()) row.repaint();
    }

    void markStepDone(String id) {
        sessionDone.add(id);
        if (!owner.qa) {
            switch (id) {
                case "as-logcat": owner.prefs.putBoolean("onboardingAsDone", true); break;
                case "postman": owner.prefs.putBoolean("onboardingPostmanDone", true); break;
                case "theme": owner.prefs.putBoolean("onboardingThemeDone", true); break;
                case "device": owner.prefs.putBoolean("onboardingDeviceDone", true); break;
                case "ai": owner.prefs.putBoolean("onboardingAiDone", true); break;
                case "milestone-tour": owner.prefs.putBoolean("onboardingTourDone", true); break;
                default: break;
            }
        }
    }

    boolean isStepDone(String id) {
        if (sessionDone.contains(id)) return true;
        if (owner.qa) return false;
        switch (id) {
            case "as-logcat":
                return owner.prefs.getBoolean("onboardingAsDone", false);
            case "postman":
                return owner.prefs.getBoolean("onboardingPostmanDone", false);
            case "theme":
                return owner.prefs.getBoolean("onboardingThemeDone", false);
            case "device":
                return owner.prefs.getBoolean("onboardingDeviceDone", false);
            case "ai":
                return owner.prefs.getBoolean("onboardingAiDone", false)
                    || owner.prefs.getBoolean("onboardingAiSkipped", false);
            case "milestone-tour":
                return owner.prefs.getBoolean("onboardingTourDone", false);
            default:
                return false;
        }
    }

    int completedSetupCount() {
        int n = 0;
        for (String[] s : SETUP_STEPS) if (isStepDone(s[0])) n++;
        return n;
    }

    void refreshStepBadges() {
        int setupDone = 0;
        for (String[] s : SETUP_STEPS) {
            boolean done = isStepDone(s[0]);
            if (done) setupDone++;
            StepNavRow row = stepRows.get(s[0]);
            if (row != null) row.setDone(done);
        }
        setupCountLabel.setText(setupDone + "/" + SETUP_STEPS.length);

        int msDone = 0;
        for (String[] s : MILESTONE_STEPS) {
            boolean done = isStepDone(s[0]);
            if (done) msDone++;
            StepNavRow row = stepRows.get(s[0]);
            if (row != null) row.setDone(done);
        }
        milestoneCountLabel.setText(msDone + "/" + MILESTONE_STEPS.length);

        boolean tourOk = isStepDone("milestone-tour");
        updatePill(msTourBadge, tourOk ? "已完成 ✓" : "待完成", tourOk);
        boolean aiOk = isStepDone("ai");
        updatePill(aiBadge, aiOk ? "已完成" : "未配置", aiOk);
        boolean themeOk = isStepDone("theme");
        themeCurrentLabel.setText("当前已启用主题：" + AppTheme.current().name + "（" + AppTheme.current().subtitle + "）");
        updatePill(themeBadge, themeOk ? "已选择 · " + AppTheme.current().name : "默认 · " + AppTheme.current().name, themeOk);
    }

    void refresh() {
        refreshDeviceStatus();
        refreshPostmanStatus();
        refreshStepBadges();
    }

    void markOnboardingSeen() {
        boolean wasFirstLaunch = firstLaunchMode;
        if (!owner.qa) {
            owner.prefs.putBoolean("onboardingShownV1", true);
            owner.prefs.putBoolean("onboardingShownV2", true);
        }
        firstLaunchMode = false;
        if (wasFirstLaunch && owner.workspace != null && owner.workspace.network != null && owner.workspace.network.settingsPage != null) {
            owner.workspace.network.settingsPage.onFirstLaunchOnboardingExited();
        }
    }

    private void finishOnboardingAndGoHome() {
        boolean wasFirstLaunch = firstLaunchMode;
        markOnboardingSeen();
        boolean triggerTour = wasFirstLaunch && launchTourOnFirstExit && !isStepDone("milestone-tour");
        if (triggerTour) owner.pendingFirstTour = false;
        if (onEnterHome != null) onEnterHome.run();
        if (triggerTour) {
            SwingUtilities.invokeLater(() -> owner.startFeatureTour(null));
        }
    }

    void applyTheme() {
        AppTheme.Spec theme = AppTheme.current();
        setBackground(Desktop.BG);
        for (JLabel l : primaryTextLabels) l.setForeground(Desktop.TEXT);
        for (JLabel l : mutedTextLabels) l.setForeground(Desktop.MUTED);
        for (JPanel box : outerCardContainers) {
            box.setBackground(theme.dark ? theme.panel : Color.WHITE);
            box.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
                new EmptyBorder(16, 16, 16, 16)));
        }
        for (JPanel sub : subCardContainers) {
            sub.setBackground(theme.dark ? AppTheme.blend(theme.bg, theme.panel, 0.45f) : new Color(0xFA, 0xFB, 0xFD));
            sub.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
                new EmptyBorder(14, 14, 14, 14)));
        }
        for (JComponent div : hairlineDividers) {
            div.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, Desktop.BORDER),
                new EmptyBorder(0, 16, 18, 12)));
        }
        for (JScrollPane sp : detailScrolls) {
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.getViewport().setBackground(Desktop.BG);
        }
        postmanRememberBox.setForeground(Desktop.TEXT);
        for (JCheckBox cb : asTabChecks) cb.setForeground(Desktop.TEXT);
        for (JCheckBox cb : postmanColChecks) cb.setForeground(Desktop.TEXT);
        for (JCheckBox cb : postmanEnvChecks) cb.setForeground(Desktop.TEXT);
        for (JLabel pill : statusPills) {
            updatePill(pill, pill.getText(), Boolean.TRUE.equals(pill.getClientProperty("pill.ok")));
        }
        String primaryStyle = theme.dark
            ? "arc: 8; background: " + AppTheme.hex(theme.accent) + "; foreground: #FFFFFF; borderWidth: 0"
            : "arc: 8; background: #18181B; foreground: #FFFFFF; borderWidth: 0";
        for (JButton pb : new JButton[]{asImportFiltersBtn, asImportTabsBtn, postmanConnectBtn, postmanSyncSelectedBtn, replayTourBtn, manualOpenToolBtn}) {
            pb.putClientProperty("FlatLaf.style", primaryStyle);
        }
        manualList.setBackground(theme.dark ? theme.bg : new Color(0xFA, 0xFB, 0xFD));
        manualList.setForeground(Desktop.TEXT);
        manualSummaryArea.setForeground(Desktop.MUTED);
        manualBodyArea.setForeground(Desktop.TEXT);
        manualStepsArea.setBackground(theme.dark ? AppTheme.blend(theme.panel, theme.accent, 0.22f) : new Color(0xEE, 0xF4, 0xFF));
        manualStepsArea.setForeground(theme.accent);
        skipToHomeBtn.putClientProperty("FlatLaf.style",
            "arc: 8; background: " + AppTheme.hex(theme.panel) + "; foreground: " + AppTheme.hex(theme.text)
            + "; borderColor: " + AppTheme.hex(theme.border));
        for (StepNavRow row : stepRows.values()) row.applyTheme();
        refresh();
        revalidate();
        repaint();
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    final class StepNavRow extends JPanel {
        final String id;
        final int number;
        final String title;
        boolean done;
        boolean hovered;
        private final JLabel titleLabel;

        StepNavRow(String id, int number, String title) {
            super(new BorderLayout(10, 0));
            this.id = id;
            this.number = number;
            this.title = title;
            setName("onboarding-step-" + id);
            setOpaque(false);
            setAlignmentX(LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
            setPreferredSize(new Dimension(246, 36));
            setBorder(new EmptyBorder(6, 8, 6, 8));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            JComponent badge = new JComponent() {
                @Override public Dimension getPreferredSize() { return new Dimension(20, 20); }
                @Override protected void paintComponent(Graphics raw) {
                    Graphics2D g = (Graphics2D) raw.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    AppTheme.Spec theme = AppTheme.current();
                    if (done) {
                        g.setColor(theme.dark ? theme.accent : new Color(0x18, 0x18, 0x1B));
                        g.fillOval(1, 1, 18, 18);
                        g.setColor(Color.WHITE);
                        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        g.drawLine(6, 10, 9, 13);
                        g.drawLine(9, 13, 14, 7);
                    } else {
                        g.setColor(Desktop.BORDER);
                        g.drawOval(1, 1, 17, 17);
                        g.setColor(activeStep.equals(id) ? Desktop.TEXT : Desktop.MUTED);
                        g.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 10));
                        String s = String.valueOf(number);
                        FontMetrics fm = g.getFontMetrics();
                        g.drawString(s, (20 - fm.stringWidth(s)) / 2, 14);
                    }
                    g.dispose();
                }
            };
            titleLabel = new JLabel(title);
            titleLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
            add(badge, BorderLayout.WEST);
            add(titleLabel, BorderLayout.CENTER);

            addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) { selectStep(id); }
                @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
            });
        }

        void setDone(boolean value) {
            this.done = value;
            repaint();
        }

        void applyTheme() {
            titleLabel.setForeground(activeStep.equals(id) ? Desktop.TEXT : Desktop.MUTED);
            repaint();
        }

        @Override protected void paintComponent(Graphics raw) {
            boolean selected = activeStep.equals(id);
            titleLabel.setForeground(selected ? Desktop.TEXT : (done ? Desktop.TEXT : Desktop.MUTED));
            titleLabel.setFont(new Font("Microsoft YaHei UI", selected ? Font.BOLD : Font.PLAIN, 13));
            if (selected || hovered) {
                Graphics2D g = (Graphics2D) raw.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                AppTheme.Spec theme = AppTheme.current();
                g.setColor(selected ? (theme.dark ? theme.navSelection : new Color(0xF1, 0xF3, 0xF5))
                    : (theme.dark ? theme.panel : new Color(0xF7, 0xF8, 0xFA)));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                g.dispose();
            }
            super.paintComponent(raw);
        }
    }
}
