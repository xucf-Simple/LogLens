package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/**
 * Formal Settings Center page: Appearance & Themes (Gemini CLI Light/Dark schemes),
 * Log & Cache preferences, Colors & Fonts, AI & Translation, Terminal & Storage.
 */
final class SettingsWorkspace extends JPanel {
    private static final String[][] SECTIONS = {
        {"onboarding", "入门清单", "batch"},
        {"workspaces", "工作区与路径", "folder"},
        {"appearance", "外观与主题", "format"},
        {"logs", "日志与缓存", "filter"},
        {"colors", "颜色与字体", "star"},
        {"ai", "AI 与翻译", "translate"},
        {"storage", "终端与媒体", "terminal"}
    };

    final Desktop owner;
    final JPanel navList = new JPanel();
    final Map<String, JButton> navButtons = new LinkedHashMap<>();
    final JPanel cards = new JPanel(new CardLayout());
    final OnboardingChecklistPanel onboardingPanel;
    String activeSection = "appearance";

    // Appearance controls
    final JToggleButton filterAll = new JToggleButton();
    final JToggleButton filterLight = new JToggleButton();
    final JToggleButton filterDark = new JToggleButton();
    final JCheckBox syncLogPaletteBox = new JCheckBox("切换主题时同步更新日志配色（保留自定义高亮规则）", true);
    final JPanel themeGrid = new JPanel(new GridLayout(0, 3, 12, 12));
    final Map<String, ThemeCard> themeCards = new LinkedHashMap<>();
    final JTextPane themeLogPreview = new JTextPane();
    final JLabel themeFeedback = new JLabel(" ");
    final JSpinner commonToolLimitSpinner = new JSpinner(new SpinnerNumberModel(ToolOrder.COMMON_LIMIT, 1, LightWorkspace.TOOLS.length, 1));
    private boolean syncingToolLimit;
    private String themeFilter = "all";

    // Log & cache controls
    final JSpinner cacheKbSpinner = new JSpinner(new SpinnerNumberModel(16384, 1, 102400, 1024));
    final JTextField defaultFilterField = new JTextField();
    final JTextField sourceRootField = new JTextField();
    final JComboBox<String> scrollSpeedBox = new JComboBox<>(new String[]{"即时", "1 行/秒", "2 行/秒", "5 行/秒", "10 行/秒", "20 行/秒", "40 行/秒", "80 行/秒"});
    private static final int[] SCROLL_RATES = {0, 1, 2, 5, 10, 20, 40, 80};
    final JCheckBox historyCompletionBox = new JCheckBox("自动补全中包含历史筛选条件");
    final JCheckBox mruDefaultBox = new JCheckBox("新标签页默认使用最近一次筛选条件");
    final JTextArea ignoredTagsArea = new JTextArea(3, 28);
    final JTextArea ignoredAppsArea = new JTextArea(3, 28);
    final JTextArea foldRulesArea = new JTextArea(3, 28);
    final JButton saveLogSettingsBtn = new JButton("保存日志设置");
    final JLabel logSettingsStatus = new JLabel(" ");

    // Summary labels in other sections
    final JLabel colorSummaryLabel = new JLabel();
    final JLabel aiSummaryLabel = new JLabel();
    final JLabel translateSummaryLabel = new JLabel();
    final JLabel terminalSummaryLabel = new JLabel();
    final JLabel mediaSummaryLabel = new JLabel();
    final JLabel storageSummaryLabel = new JLabel();

    // Unified Workspace Paths controls
    final JTextField workspaceRootField = new JTextField();
    final JLabel workspaceFeedback = new JLabel(" ");
    final Map<String, WorkspacePathRow> workspaceRows = new LinkedHashMap<>();
    private final List<JPanel> workspaceSubCards = new ArrayList<>();

    private final List<JPanel> themedCards = new ArrayList<>();
    private final List<JScrollPane> themedScrolls = new ArrayList<>();
    private final List<JLabel> mutedLabels = new ArrayList<>();

    SettingsWorkspace(Desktop owner) {
        super(new BorderLayout(16, 0));
        this.owner = owner;
        setName("settings-workspace");
        setOpaque(true);
        setBackground(Desktop.BG);

        buildSidebarNav();
        cards.setOpaque(false);
        this.onboardingPanel = new OnboardingChecklistPanel(owner,
            () -> { if (owner.workspace != null) owner.workspace.showLogs(); },
            () -> selectSection("appearance"));
        cards.add(onboardingPanel, "onboarding");
        cards.add(wrapScroll(buildWorkspacesPage()), "workspaces");
        cards.add(wrapScroll(buildAppearancePage()), "appearance");
        cards.add(wrapScroll(buildLogsPage()), "logs");
        cards.add(wrapScroll(buildColorsPage()), "colors");
        cards.add(wrapScroll(buildAiPage()), "ai");
        cards.add(wrapScroll(buildStoragePage()), "storage");

        add(navList, BorderLayout.WEST);
        add(cards, BorderLayout.CENTER);
        selectSection("appearance");
        refresh();
    }

    private void buildSidebarNav() {
        navList.setLayout(new BoxLayout(navList, BoxLayout.Y_AXIS));
        navList.setPreferredSize(new Dimension(188, 400));
        navList.setOpaque(true);
        navList.setBackground(Desktop.PANEL);
        navList.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
            new EmptyBorder(10, 8, 10, 8)));

        JLabel title = new JLabel("设置分类");
        title.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        title.setForeground(Desktop.MUTED);
        title.setBorder(new EmptyBorder(2, 10, 8, 6));
        title.setAlignmentX(LEFT_ALIGNMENT);
        navList.add(title);

        for (String[] sec : SECTIONS) {
            final String id = sec[0];
            JButton btn = new JButton(sec[1], new StudioIcon(sec[2]));
            btn.setName("settings-nav-" + id);
            btn.setHorizontalAlignment(SwingConstants.LEFT);
            btn.setIconTextGap(10);
            btn.setAlignmentX(LEFT_ALIGNMENT);
            btn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
            btn.setPreferredSize(new Dimension(170, 38));
            btn.setMargin(new Insets(6, 10, 6, 10));
            btn.setFocusPainted(false);
            btn.setBorderPainted(false);
            btn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
            btn.addActionListener(e -> selectSection(id));
            navButtons.put(id, btn);
            navList.add(btn);
            navList.add(Box.createVerticalStrut(4));
        }
        navList.add(Box.createVerticalGlue());
    }

    void selectSection(String id) {
        activeSection = id;
        ((CardLayout) cards.getLayout()).show(cards, id);
        if ("onboarding".equals(id)) {
            onboardingPanel.onOpened();
        } else if (onboardingPanel.firstLaunchMode) {
            onboardingPanel.markOnboardingSeen();
        }
        syncLayoutMode();
        syncNavButtons();
        refresh();
    }

    void onFirstLaunchOnboardingExited() {
        if ("onboarding".equals(activeSection)) {
            activeSection = "appearance";
            ((CardLayout) cards.getLayout()).show(cards, "appearance");
        }
        syncLayoutMode();
        syncNavButtons();
    }

    void syncLayoutMode() {
        boolean immersiveOnboarding = "onboarding".equals(activeSection) && onboardingPanel != null && onboardingPanel.firstLaunchMode;
        navList.setVisible(!immersiveOnboarding);
        if (owner.workspace != null && owner.workspace.network != null) {
            JPanel heading = (JPanel) ((BorderLayout) owner.workspace.network.main.getLayout()).getLayoutComponent(BorderLayout.NORTH);
            if (heading != null && "settings".equals(owner.workspace.network.page)) {
                heading.setVisible(!immersiveOnboarding);
            }
            owner.workspace.revalidate();
            owner.workspace.doLayout();
            owner.workspace.repaint();
        }
        revalidate();
        repaint();
    }

    private void syncNavButtons() {
        AppTheme.Spec theme = AppTheme.current();
        for (Map.Entry<String, JButton> entry : navButtons.entrySet()) {
            boolean sel = entry.getKey().equals(activeSection);
            JButton b = entry.getValue();
            if ("onboarding".equals(entry.getKey()) && onboardingPanel != null) {
                b.setText("入门清单  " + onboardingPanel.completedSetupCount() + "/5");
            }
            b.setContentAreaFilled(sel);
            b.setBackground(sel ? theme.rowHighlight : Desktop.PANEL);
            b.setForeground(sel ? Desktop.BLUE : Desktop.TEXT);
            b.setFont(new Font("Microsoft YaHei UI", sel ? Font.BOLD : Font.PLAIN, 13));
        }
    }

    private JScrollPane wrapScroll(JComponent content) {
        JScrollPane sp = new JScrollPane(content);
        sp.setBorder(null);
        sp.getViewport().setBackground(Desktop.BG);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        themedScrolls.add(sp);
        return sp;
    }

    // ==================== Section 1: Appearance & Themes ====================

    private JPanel buildAppearancePage() {
        JPanel page = new JPanel();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(4, 4, 24, 10));

        JPanel headCard = sectionCard("外观与配色主题（Gemini CLI Schemes）",
            "默认保持 LogLens 现有浅色风格；支持一键切换 Google Gemini CLI 内置全部深色与浅色主题，免重启实时生效。");

        JPanel filterRow = new JPanel(new BorderLayout(8, 6));
        filterRow.setOpaque(false);
        filterRow.setAlignmentX(LEFT_ALIGNMENT);

        int total = AppTheme.all().size(), lightCount = 0, darkCount = 0;
        for (AppTheme.Spec s : AppTheme.all()) {
            if (s.dark) darkCount++; else lightCount++;
        }
        filterAll.setText("全部 (" + total + ")");
        filterLight.setText("浅色 (" + lightCount + ")");
        filterDark.setText("深色 (" + darkCount + ")");
        filterAll.setName("theme-filter-all");
        filterLight.setName("theme-filter-light");
        filterDark.setName("theme-filter-dark");

        ButtonGroup fg = new ButtonGroup();
        JPanel pills = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        pills.setOpaque(false);
        for (JToggleButton tb : new JToggleButton[]{filterAll, filterLight, filterDark}) {
            fg.add(tb);
            tb.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            tb.setFocusPainted(false);
            tb.setMargin(new Insets(4, 12, 4, 12));
            tb.putClientProperty("JButton.buttonType", "roundRect");
            pills.add(tb);
        }
        filterAll.setSelected(true);
        filterAll.addActionListener(e -> { themeFilter = "all"; rebuildThemeGrid(); });
        filterLight.addActionListener(e -> { themeFilter = "light"; rebuildThemeGrid(); });
        filterDark.addActionListener(e -> { themeFilter = "dark"; rebuildThemeGrid(); });

        syncLogPaletteBox.setOpaque(false);
        syncLogPaletteBox.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));

        filterRow.add(pills, BorderLayout.WEST);
        filterRow.add(syncLogPaletteBox, BorderLayout.EAST);
        headCard.add(Box.createVerticalStrut(10));
        headCard.add(filterRow);

        themeGrid.setOpaque(false);
        themeGrid.setAlignmentX(LEFT_ALIGNMENT);
        for (AppTheme.Spec spec : AppTheme.all()) {
            ThemeCard card = new ThemeCard(spec);
            themeCards.put(spec.id, card);
        }
        headCard.add(Box.createVerticalStrut(12));
        headCard.add(themeGrid);

        themeFeedback.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        themeFeedback.setForeground(Desktop.MUTED);
        themeFeedback.setAlignmentX(LEFT_ALIGNMENT);
        headCard.add(Box.createVerticalStrut(8));
        headCard.add(themeFeedback);
        page.add(headCard);
        page.add(Box.createVerticalStrut(14));

        // Live Log Preview Card
        JPanel previewCard = sectionCard("实时日志配色预览", "切换上方主题卡片后，下方示例与主界面会同步即时更新。");
        themeLogPreview.setEditable(false);
        themeLogPreview.setBorder(new EmptyBorder(10, 12, 10, 12));
        JScrollPane pScroll = new JScrollPane(themeLogPreview);
        pScroll.setPreferredSize(new Dimension(680, 136));
        pScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 146));
        pScroll.setAlignmentX(LEFT_ALIGNMENT);
        previewCard.add(Box.createVerticalStrut(8));
        previewCard.add(pScroll);
        page.add(previewCard);
        page.add(Box.createVerticalStrut(14));

        // Sidebar Quick Tool Limit Card
        JPanel sidebarCard = sectionCard("侧边栏快捷入口", "收起左侧栏后，最左侧图标栏按「调试工具」拖拽顺序展示前 N 项（在侧栏「调试工具 ⋮」也可随时切换）。");
        JPanel limitRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        limitRow.setOpaque(false);
        limitRow.setAlignmentX(LEFT_ALIGNMENT);
        JLabel limitLbl = new JLabel("收起侧栏展示调试工具数：");
        limitLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        commonToolLimitSpinner.setName("settings-common-tool-limit");
        commonToolLimitSpinner.setPreferredSize(new Dimension(78, 30));
        commonToolLimitSpinner.addChangeListener(e -> {
            if (syncingToolLimit || owner.workspace == null) return;
            owner.workspace.setCommonToolLimit(((Number) commonToolLimitSpinner.getValue()).intValue());
        });
        JButton defaultFiveBtn = ToolLayout.action("默认 5 个", () -> {
            if (owner.workspace != null) owner.workspace.setCommonToolLimit(ToolOrder.COMMON_LIMIT);
        });
        JButton showAllBtn = ToolLayout.action("全部（" + LightWorkspace.TOOLS.length + " 个）", () -> {
            if (owner.workspace != null) owner.workspace.setCommonToolLimit(LightWorkspace.TOOLS.length);
        });
        limitRow.add(limitLbl);
        limitRow.add(commonToolLimitSpinner);
        limitRow.add(defaultFiveBtn);
        limitRow.add(showAllBtn);
        sidebarCard.add(Box.createVerticalStrut(10));
        sidebarCard.add(limitRow);
        page.add(sidebarCard);

        rebuildThemeGrid();
        return page;
    }

    private void rebuildThemeGrid() {
        themeGrid.removeAll();
        for (AppTheme.Spec spec : AppTheme.all()) {
            if ("light".equals(themeFilter) && spec.dark) continue;
            if ("dark".equals(themeFilter) && !spec.dark) continue;
            ThemeCard card = themeCards.get(spec.id);
            card.refreshState();
            themeGrid.add(card);
        }
        themeGrid.revalidate();
        themeGrid.repaint();
    }

    void chooseTheme(AppTheme.Spec spec) {
        if (spec == null || spec.id.equals(AppTheme.current().id)) return;
        AppTheme.apply(owner, spec, syncLogPaletteBox.isSelected(), true);
        if (owner.workspace != null) {
            owner.workspace.toolActivity.add("settings", "切换外观主题", spec.name);
        }
        themeFeedback.setText("已切换主题：" + spec.name + "（" + (spec.dark ? "深色" : "浅色") + "），已自动保存至本机");
        themeFeedback.setForeground(Desktop.BLUE);
    }

    private void updateThemePreview() {
        AppTheme.Spec spec = AppTheme.current();
        themeLogPreview.setBackground(spec.bg);
        themeLogPreview.setForeground(spec.text);
        themeLogPreview.setText("");
        StyledDocument doc = themeLogPreview.getStyledDocument();
        String fontFamily = owner.active != null ? owner.active.editor.format.fontFamily : Font.MONOSPACED;
        int fontSize = owner.active != null ? owner.active.editor.format.fontSize : 13;

        Object[][] rows = {
            {"18:02:11.204", "AdStats", "com.demo.app", "I", 2, "onEvent(): AD_M_SHOW, info={source=Mintegral, ecpm=1.3013, is_union=false}"},
            {"18:02:11.618", "Glide", "com.demo.app", "W", 3, "Load failed for [/sdcard/video/demo.flv] status=0x80000000 retry=true"},
            {"18:02:12.045", "Network", "com.demo.app", "E", 4, "POST https://api.example.com/v2/report failed: timeout_ms=5000 code=504"}
        };
        try {
            for (Object[] r : rows) {
                int sev = (Integer) r[4];
                appendPreview(doc, r[0] + "  ", fontFamily, fontSize, spec.muted, null);
                appendPreview(doc, String.format("%-9s ", r[1]), fontFamily, fontSize, spec.accent, null);
                appendPreview(doc, String.format("%-14s ", r[2]), fontFamily, fontSize, spec.muted, null);
                appendPreview(doc, " " + r[3] + " ", fontFamily, fontSize, owner.levelColors[sev], spec.levelBadges[sev]);
                appendPreview(doc, " ", fontFamily, fontSize, owner.levelColors[sev], null);
                int bodyStart = doc.getLength();
                String body = (String) r[5];
                appendPreview(doc, body + "\n", fontFamily, fontSize, owner.levelColors[sev], null);
                owner.logColors.decorate(doc, bodyStart, body);
            }
        } catch (Exception ignored) {}
        themeLogPreview.setCaretPosition(0);
    }

    private static void appendPreview(StyledDocument doc, String text, String font, int size, Color fg, Color bg) throws Exception {
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        StyleConstants.setFontFamily(attrs, LogFonts.readable(new Font(font, Font.PLAIN, size), text).getFamily());
        StyleConstants.setFontSize(attrs, size);
        StyleConstants.setForeground(attrs, fg);
        if (bg != null) StyleConstants.setBackground(attrs, bg);
        doc.insertString(doc.getLength(), text, attrs);
    }

    // ==================== Section 2: Logs & Cache ====================

    private JPanel buildLogsPage() {
        JPanel page = new JPanel();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(4, 4, 24, 10));

        JPanel card = sectionCard("日志缓存与筛选行为", "修改后会立即应用到所有已打开的日志会话并保存到本机。");
        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        form.setAlignmentX(LEFT_ALIGNMENT);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(6, 4, 6, 8);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        addFormRow(form, c, 0, "日志缓存容量（KB）", cacheKbSpinner);
        addFormRow(form, c, 1, "新标签页默认筛选条件", defaultFilterField);

        JPanel srcRow = new JPanel(new BorderLayout(6, 0));
        srcRow.setOpaque(false);
        srcRow.add(sourceRootField, BorderLayout.CENTER);
        JButton browseSrc = new JButton("浏览…");
        browseSrc.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(sourceRootField.getText().trim().isEmpty() ? null : sourceRootField.getText().trim());
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                sourceRootField.setText(fc.getSelectedFile().getAbsolutePath());
            }
        });
        srcRow.add(browseSrc, BorderLayout.EAST);
        addFormRow(form, c, 2, "堆栈源码所在目录", srcRow);
        addFormRow(form, c, 3, "新日志自动滚动速度", scrollSpeedBox);

        c.gridx = 0; c.gridy = 4; c.gridwidth = 2; c.weightx = 1.0;
        historyCompletionBox.setOpaque(false);
        form.add(historyCompletionBox, c);
        c.gridy = 5;
        mruDefaultBox.setOpaque(false);
        form.add(mruDefaultBox, c);

        c.gridwidth = 1;
        addFormRow(form, c, 6, "忽略的标签（每行一个）", new JScrollPane(ignoredTagsArea));
        addFormRow(form, c, 7, "忽略的应用包名（每行一个）", new JScrollPane(ignoredAppsArea));
        addFormRow(form, c, 8, "日志折叠规则（每行一条）", new JScrollPane(foldRulesArea));

        card.add(Box.createVerticalStrut(10));
        card.add(form);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        footer.setOpaque(false);
        footer.setAlignmentX(LEFT_ALIGNMENT);
        saveLogSettingsBtn.setName("settings-save-logs");
        saveLogSettingsBtn.setBackground(Desktop.BLUE);
        saveLogSettingsBtn.setForeground(Color.WHITE);
        saveLogSettingsBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        saveLogSettingsBtn.addActionListener(e -> saveLogSettings());
        logSettingsStatus.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        logSettingsStatus.setForeground(Desktop.MUTED);
        footer.add(saveLogSettingsBtn);
        footer.add(logSettingsStatus);
        card.add(Box.createVerticalStrut(12));
        card.add(footer);

        page.add(card);
        return page;
    }

    void saveLogSettings() {
        int capKb = ((Number) cacheKbSpinner.getValue()).intValue();
        owner.resizeBuffers(capKb * 1024);
        owner.defaultQuery = defaultFilterField.getText();
        owner.sourceRoot = sourceRootField.getText().trim();
        owner.indexSources();

        int rateIdx = Math.max(0, Math.min(SCROLL_RATES.length - 1, scrollSpeedBox.getSelectedIndex()));
        owner.setScrollSpeed(SCROLL_RATES[rateIdx]);

        owner.historyCompletion = historyCompletionBox.isSelected();
        owner.mruDefault = mruDefaultBox.isSelected();

        owner.ignoredTags.clear();
        for (String v : ignoredTagsArea.getText().split("\\r?\\n")) if (!v.trim().isEmpty()) owner.ignoredTags.add(v.trim());
        owner.ignoredApps.clear();
        for (String v : ignoredAppsArea.getText().split("\\r?\\n")) if (!v.trim().isEmpty()) owner.ignoredApps.add(v.trim());
        owner.foldRules.clear();
        for (String v : foldRulesArea.getText().split("\\r?\\n")) if (!v.isEmpty()) owner.foldRules.add(v);

        if (!owner.qa) {
            owner.prefs.putBoolean("historyCompletion", owner.historyCompletion);
            owner.prefs.putBoolean("mruDefault", owner.mruDefault);
            owner.prefs.putInt("buffer", owner.capacity);
            owner.prefs.put("defaultFilter", owner.defaultQuery);
            owner.prefs.put("sourceRoot", owner.sourceRoot);
        }
        owner.refreshAll();
        owner.saveWorkspace();
        if (owner.workspace != null) owner.workspace.toolActivity.add("settings", "保存日志设置", "完成");
        logSettingsStatus.setText("已保存并应用到全部标签页（缓存 " + capKb + " KB）");
        logSettingsStatus.setForeground(Desktop.BLUE);
    }

    // ==================== Section 3: Colors & Fonts ====================

    private JPanel buildColorsPage() {
        JPanel page = new JPanel();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(4, 4, 24, 10));

        JPanel card = sectionCard("日志颜色、字体与语法规则", "精细微调 V/D/I/W/E/A 日志等级色、埋点字段着色规则与日志正文字体字号。");
        colorSummaryLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        colorSummaryLabel.setAlignmentX(LEFT_ALIGNMENT);
        card.add(Box.createVerticalStrut(8));
        card.add(colorSummaryLabel);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.setAlignmentX(LEFT_ALIGNMENT);
        JButton openColors = new JButton("自定义颜色、字体与语法规则…");
        openColors.addActionListener(e -> { owner.colorSettings(); refresh(); });
        JButton resetPalette = new JButton("恢复当前主题默认日志配色");
        resetPalette.addActionListener(e -> {
            AppTheme.applyLogPalette(owner, AppTheme.current());
            owner.refreshAll();
            owner.saveWorkspace();
            refresh();
            themeFeedback.setText("已恢复「" + AppTheme.current().name + "」默认日志配色");
        });
        actions.add(openColors);
        actions.add(resetPalette);
        card.add(Box.createVerticalStrut(12));
        card.add(actions);
        page.add(card);
        return page;
    }

    // ==================== Section 4: AI & Translation ====================

    private JPanel buildAiPage() {
        JPanel page = new JPanel();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(4, 4, 24, 10));

        JPanel aiCard = sectionCard("AI 日志解析配置", "用于日志详情页一键 AI 诊断以及翻译工具中的 AI 翻译引擎，API Key 使用系统凭据加密保存。");
        aiSummaryLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        aiSummaryLabel.setAlignmentX(LEFT_ALIGNMENT);
        JButton aiBtn = new JButton("配置 AI 接口、模型与 API Key…");
        aiBtn.setAlignmentX(LEFT_ALIGNMENT);
        aiBtn.addActionListener(e -> {
            LogAiPanel.openSettings(owner);
            refresh();
        });
        aiCard.add(Box.createVerticalStrut(8));
        aiCard.add(aiSummaryLabel);
        aiCard.add(Box.createVerticalStrut(10));
        aiCard.add(aiBtn);
        page.add(aiCard);
        page.add(Box.createVerticalStrut(14));

        JPanel trCard = sectionCard("翻译工具与离线 OCR", "内置免 Key 免费翻译、AI 翻译、本地 LibreTranslate、Google Cloud 及 Windows 离线图片 OCR。");
        translateSummaryLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        translateSummaryLabel.setAlignmentX(LEFT_ALIGNMENT);
        JPanel trBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        trBtns.setOpaque(false);
        trBtns.setAlignmentX(LEFT_ALIGNMENT);
        JButton openTr = new JButton("打开翻译工具");
        openTr.addActionListener(e -> owner.workspace.showNetwork("translate"));
        JButton trCfg = new JButton("翻译引擎设置…");
        trCfg.addActionListener(e -> {
            owner.workspace.showNetwork("translate");
            owner.workspace.network.translation.settings();
        });
        trBtns.add(openTr);
        trBtns.add(trCfg);
        trCard.add(Box.createVerticalStrut(8));
        trCard.add(translateSummaryLabel);
        trCard.add(Box.createVerticalStrut(10));
        trCard.add(trBtns);
        page.add(trCard);
        return page;
    }

    // ==================== Section 5: Terminal & Storage ====================

    private JPanel buildStoragePage() {
        JPanel page = new JPanel();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(4, 4, 24, 10));

        JPanel termCard = sectionCard("内置终端外观与缓冲", "支持独立配置终端英文字体、中文字体回退、字号、回滚缓冲行数及复制粘贴行为。");
        terminalSummaryLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        terminalSummaryLabel.setAlignmentX(LEFT_ALIGNMENT);
        JButton termBtn = new JButton("打开终端设置…");
        termBtn.setAlignmentX(LEFT_ALIGNMENT);
        termBtn.addActionListener(e -> {
            owner.workspace.showNetwork("terminal");
            if (owner.workspace.network != null && owner.workspace.network.terminal != null) {
                owner.workspace.network.terminal.openSettings();
            }
        });
        termCard.add(Box.createVerticalStrut(8));
        termCard.add(terminalSummaryLabel);
        termCard.add(Box.createVerticalStrut(10));
        termCard.add(termBtn);
        page.add(termCard);
        page.add(Box.createVerticalStrut(14));

        JPanel mediaCard = sectionCard("设备截图与录屏保存模板", "自定义截图 PNG 与录屏 MP4 的默认文件名模板及保存后自动打开行为。");
        mediaSummaryLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        mediaSummaryLabel.setAlignmentX(LEFT_ALIGNMENT);
        JButton mediaBtn = new JButton("配置截图 / 录屏保存设置…");
        mediaBtn.setAlignmentX(LEFT_ALIGNMENT);
        mediaBtn.addActionListener(e -> { owner.deviceTools.configureSave(); refresh(); });
        mediaCard.add(Box.createVerticalStrut(8));
        mediaCard.add(mediaSummaryLabel);
        mediaCard.add(Box.createVerticalStrut(10));
        mediaCard.add(mediaBtn);
        page.add(mediaCard);
        page.add(Box.createVerticalStrut(14));

        JPanel storeCard = sectionCard("本地数据存储目录", "管理工作区配置、导出日志、截图、录屏、JSON 与抓包数据的本地存储路径。");
        storageSummaryLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        storageSummaryLabel.setAlignmentX(LEFT_ALIGNMENT);
        JButton storeBtn = new JButton("管理数据存储目录…");
        storeBtn.setAlignmentX(LEFT_ALIGNMENT);
        storeBtn.addActionListener(e -> { StoragePaths.show(owner); refresh(); });
        storeCard.add(Box.createVerticalStrut(8));
        storeCard.add(storageSummaryLabel);
        storeCard.add(Box.createVerticalStrut(10));
        storeCard.add(storeBtn);
        page.add(storeCard);
        return page;
    }

    // ==================== Section: Unified Workspace Paths ====================

    private static final String[][] WORKSPACE_DEFS = {
        {"sessions", "当前会话工作区", "日志会话导出文件与离线日志打开的默认目录（默认位于 <根目录>/Exports）", ""},
        {"api", "接口请求工作区", "接口集合、Postman 导入导出与完整响应保存目录（默认位于 <根目录>/NetworkData）", ""},
        {"network", "网络会话工作区", "网络抓包记录、本地/远程映射规则与导出数据目录（默认位于 <根目录>/NetworkData）", ""},
        {"terminal", "终端工作区", "新建本地终端标签页时的默认启动工作目录（即时生效）", ""},
        {"notes", "随手笔记工作区", "notes.json 与 Markdown/文本笔记导入导出目录（切换时自动复制并保留原文件）", "notes.json"},
        {"checklists", "测试清单工作区", "checklists.json 与验收清单 Markdown 报告目录（切换时自动复制并保留原文件）", "checklists.json"},
        {"projects", "项目工作区", "JSON 文档默认保存目录、堆栈源码目录与混淆映射目录（默认位于 <根目录>/Json）", ""},
        {"xmind", "Xmind 用例库与输出工作区", "Xmind 用例库默认浏览/全局检索目录与批处理默认输出目录（默认位于 <根目录>/Exports/Xmind）", ""}
    };

    final class WorkspacePathRow {
        final String id, title, copyFile;
        final JLabel badge = new JLabel("默认");
        final JTextField pathField = new JTextField();
        final JButton changeBtn = new JButton("更改目录…");
        final JButton openBtn = new JButton("打开");
        final JButton resetBtn = new JButton("恢复默认");
        final JPanel card;

        WorkspacePathRow(String id, String title, String desc, String copyFile) {
            this.id = id;
            this.title = title;
            this.copyFile = copyFile;

            card = new JPanel(new BorderLayout(12, 8)) {
                @Override public Dimension getMaximumSize() {
                    Dimension pref = getPreferredSize();
                    return new Dimension(Integer.MAX_VALUE, pref.height);
                }
            };
            card.setName("workspace-row-" + id);
            card.setOpaque(true);
            card.setAlignmentX(LEFT_ALIGNMENT);
            card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
                new EmptyBorder(12, 14, 12, 14)));
            workspaceSubCards.add(card);

            JPanel left = new JPanel();
            left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
            left.setOpaque(false);

            JPanel headRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            headRow.setOpaque(false);
            headRow.setAlignmentX(LEFT_ALIGNMENT);
            JLabel nameLbl = new JLabel(title);
            nameLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 13));
            badge.setOpaque(true);
            badge.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            badge.setBorder(new EmptyBorder(2, 8, 2, 8));
            headRow.add(nameLbl);
            headRow.add(badge);

            JLabel descLbl = new JLabel(desc);
            descLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            descLbl.setForeground(Desktop.MUTED);
            descLbl.setAlignmentX(LEFT_ALIGNMENT);
            descLbl.setBorder(new EmptyBorder(3, 8, 6, 0));
            mutedLabels.add(descLbl);

            pathField.setName("workspace-path-" + id);
            pathField.setEditable(false);
            pathField.setColumns(12);
            pathField.setFont(new Font("Consolas", Font.PLAIN, 12));
            pathField.setAlignmentX(LEFT_ALIGNMENT);
            pathField.setMinimumSize(new Dimension(80, 30));
            pathField.setPreferredSize(new Dimension(180, 30));
            pathField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));

            left.add(headRow);
            left.add(descLbl);
            left.add(pathField);

            JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            actions.setOpaque(false);
            changeBtn.setName("workspace-change-" + id);
            openBtn.setName("workspace-open-" + id);
            resetBtn.setName("workspace-reset-" + id);
            for (JButton b : new JButton[]{changeBtn, openBtn, resetBtn}) {
                b.setFocusable(false);
                b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            }
            changeBtn.addActionListener(e -> chooseDirectory());
            openBtn.addActionListener(e -> openDirectory());
            resetBtn.addActionListener(e -> resetDirectory());
            actions.add(changeBtn);
            actions.add(openBtn);
            actions.add(resetBtn);

            card.add(left, BorderLayout.CENTER);
            card.add(actions, BorderLayout.EAST);
        }

        Path currentPath() {
            return StoragePaths.workspaceDir(id, StoragePaths.defaultWorkspaceDir(id));
        }

        void refreshState() {
            Path cur = currentPath();
            boolean custom = StoragePaths.isCustomWorkspaceDir(id);
            pathField.setText(cur.toString());
            pathField.setCaretPosition(0);
            resetBtn.setEnabled(custom);
            boolean dark = AppTheme.current().dark;
            if (custom) {
                badge.setText("已自定义");
                badge.setBackground(dark ? new Color(0x3D, 0x2F, 0x1D) : new Color(0xFE, 0xF3, 0xC7));
                badge.setForeground(dark ? new Color(0xFD, 0xBA, 0x74) : new Color(0xB4, 0x53, 0x09));
            } else {
                badge.setText("默认");
                badge.setBackground(dark ? new Color(0x1E, 0x3A, 0x2F) : new Color(0xE6, 0xF7, 0xEC));
                badge.setForeground(dark ? new Color(0x6E, 0xE7, 0xB7) : new Color(0x15, 0x80, 0x3D));
            }
            card.setBackground(dark ? AppTheme.blend(Desktop.BG, Desktop.PANEL, 0.5f) : Desktop.BG);
            card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
                new EmptyBorder(12, 14, 12, 14)));
        }

        private void chooseDirectory() {
            JFileChooser fc = new JFileChooser(currentPath().toFile());
            fc.setDialogTitle("选择" + title + "目录");
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(SettingsWorkspace.this) != JFileChooser.APPROVE_OPTION) return;
            File chosen = fc.getSelectedFile();
            if (chosen == null) return;
            applyDirectory(chosen.toPath());
        }

        void applyDirectory(Path target) {
            try {
                StoragePaths.setWorkspaceDir(id, target, copyFile);
                syncLiveModuleAfterWorkspaceChange(id, currentPath());
                workspaceFeedback.setText("已更新「" + title + "」：" + currentPath()
                    + (copyFile.isEmpty() ? "" : "（已有数据已安全复制，原文件保留）"));
                workspaceFeedback.setForeground(Desktop.BLUE);
                refreshState();
            } catch (Exception ex) {
                workspaceFeedback.setText("更新「" + title + "」失败：" + ex.getMessage());
                workspaceFeedback.setForeground(Desktop.RED);
            }
        }

        private void openDirectory() {
            try {
                Path p = currentPath();
                Files.createDirectories(p);
                java.awt.Desktop.getDesktop().open(p.toFile());
            } catch (Exception ex) {
                workspaceFeedback.setText("无法打开目录：" + ex.getMessage());
                workspaceFeedback.setForeground(Desktop.RED);
            }
        }

        void resetDirectory() {
            applyDirectory(null);
            workspaceFeedback.setText("已将「" + title + "」恢复为默认路径：" + currentPath());
            workspaceFeedback.setForeground(Desktop.MUTED);
        }
    }

    private void syncLiveModuleAfterWorkspaceChange(String id, Path path) {
        if ("terminal".equals(id) && owner.workspace != null && owner.workspace.network != null
                && owner.workspace.network.terminal != null) {
            owner.workspace.network.terminal.directory = path.toString();
        } else if ("projects".equals(id) && owner.workspace != null && owner.workspace.network != null
                && owner.workspace.network.jsonEditor != null) {
            owner.workspace.network.jsonEditor.saveFolder = path;
        } else if ("xmind".equals(id) && owner.workspace != null && owner.workspace.network != null
                && owner.workspace.network.xmindPage != null) {
            owner.workspace.network.xmindPage.syncWorkspaceDir(path);
        }
    }

    private static final class TrackWidthPanel extends JPanel implements Scrollable {
        TrackWidthPanel() { setLayout(new BoxLayout(this, BoxLayout.Y_AXIS)); setOpaque(false); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 120; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private JPanel buildWorkspacesPage() {
        JPanel page = new TrackWidthPanel();
        page.setBorder(new EmptyBorder(4, 4, 24, 10));

        JPanel rootCard = sectionCard("总数据根目录（基准路径）",
            "所有子工作区默认位于此根目录下；更换总根目录时会在下次启动安全复制并校验全部文件，原目录始终保留。");
        JPanel rootRow = new JPanel(new BorderLayout(8, 0));
        rootRow.setOpaque(false);
        rootRow.setAlignmentX(LEFT_ALIGNMENT);
        rootRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        workspaceRootField.setEditable(false);
        workspaceRootField.setColumns(12);
        workspaceRootField.setMinimumSize(new Dimension(80, 30));
        workspaceRootField.setPreferredSize(new Dimension(180, 30));
        workspaceRootField.setFont(new Font("Consolas", Font.PLAIN, 12));
        JPanel rootActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rootActions.setOpaque(false);
        JButton openRootBtn = new JButton("打开根目录");
        openRootBtn.setFocusable(false);
        openRootBtn.addActionListener(e -> {
            try { java.awt.Desktop.getDesktop().open(StoragePaths.root().toFile()); }
            catch (Exception ex) { workspaceFeedback.setText("无法打开根目录：" + ex.getMessage()); }
        });
        JButton changeRootBtn = new JButton("更换总目录…");
        changeRootBtn.setFocusable(false);
        changeRootBtn.addActionListener(e -> { StoragePaths.show(owner); refresh(); });
        rootActions.add(openRootBtn);
        rootActions.add(changeRootBtn);
        rootRow.add(workspaceRootField, BorderLayout.CENTER);
        rootRow.add(rootActions, BorderLayout.EAST);
        rootCard.add(Box.createVerticalStrut(10));
        rootCard.add(rootRow);
        page.add(rootCard);
        page.add(Box.createVerticalStrut(14));

        JPanel listCard = sectionCard("各模块工作区目录（统一管理）",
            "可单独指定任意模块的数据或工作目录（如指向坚果云 / OneDrive / Git 目录），随时一键恢复默认。");
        listCard.add(Box.createVerticalStrut(10));
        for (int i = 0; i < WORKSPACE_DEFS.length; i++) {
            String[] def = WORKSPACE_DEFS[i];
            WorkspacePathRow row = new WorkspacePathRow(def[0], def[1], def[2], def[3]);
            workspaceRows.put(def[0], row);
            listCard.add(row.card);
            if (i + 1 < WORKSPACE_DEFS.length) listCard.add(Box.createVerticalStrut(8));
        }
        workspaceFeedback.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        workspaceFeedback.setForeground(Desktop.MUTED);
        workspaceFeedback.setAlignmentX(LEFT_ALIGNMENT);
        workspaceFeedback.setBorder(new EmptyBorder(8, 2, 0, 2));
        listCard.add(workspaceFeedback);
        page.add(listCard);
        return page;
    }

    private JPanel sectionCard(String heading, String desc) {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setAlignmentX(LEFT_ALIGNMENT);
        card.setOpaque(true);
        card.setBackground(Desktop.PANEL);
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
            new EmptyBorder(14, 16, 14, 16)));

        JLabel h = new JLabel(heading);
        h.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 15));
        h.setAlignmentX(LEFT_ALIGNMENT);
        JLabel d = new JLabel(desc);
        d.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        d.setForeground(Desktop.MUTED);
        d.setAlignmentX(LEFT_ALIGNMENT);
        mutedLabels.add(d);
        card.add(h);
        card.add(Box.createVerticalStrut(3));
        card.add(d);
        themedCards.add(card);
        return card;
    }

    private static void addFormRow(JPanel form, GridBagConstraints c, int row, String label, JComponent field) {
        c.gridx = 0; c.gridy = row; c.weightx = 0; c.gridwidth = 1;
        JLabel l = new JLabel(label);
        l.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        form.add(l, c);
        c.gridx = 1; c.weightx = 1.0;
        form.add(field, c);
    }

    void refresh() {
        if (onboardingPanel != null) onboardingPanel.refresh();
        syncNavButtons();
        for (ThemeCard card : themeCards.values()) card.refreshState();
        updateThemePreview();

        // Sync sidebar quick tool limit
        if (owner.workspace != null) {
            syncingToolLimit = true;
            try { commonToolLimitSpinner.setValue(owner.workspace.toolOrder.commonLimit); }
            finally { syncingToolLimit = false; }
        }

        // Sync log form values
        cacheKbSpinner.setValue(Math.max(1, owner.capacity / 1024));
        defaultFilterField.setText(owner.defaultQuery);
        sourceRootField.setText(owner.sourceRoot);
        int rateIdx = 0;
        for (int i = 0; i < SCROLL_RATES.length; i++) if (SCROLL_RATES[i] == owner.autoScrollRate) rateIdx = i;
        scrollSpeedBox.setSelectedIndex(rateIdx);
        historyCompletionBox.setSelected(owner.historyCompletion);
        mruDefaultBox.setSelected(owner.mruDefault);
        ignoredTagsArea.setText(String.join("\n", owner.ignoredTags));
        ignoredAppsArea.setText(String.join("\n", owner.ignoredApps));
        foldRulesArea.setText(String.join("\n", owner.foldRules));

        // Summaries
        String font = owner.active != null ? owner.active.editor.format.fontFamily : "JetBrains Mono";
        int fontSize = owner.active != null ? owner.active.editor.format.fontSize : 14;
        colorSummaryLabel.setText("当前主题：" + AppTheme.current().name + "   ·   字体：" + font + " " + fontSize + "pt   ·   自定义规则：" + owner.logColors.rules.size() + " 条");

        LogAiService.Config aiCfg = owner.logAi.config();
        aiSummaryLabel.setText("模型：" + aiCfg.model + "   ·   API Key：" + (owner.logAi.hasKey() ? "已配置" : "未配置") + "   ·   接口：" + aiCfg.endpoint);
        translateSummaryLabel.setText("支持 5 种翻译引擎（默认免 Key 免费端内翻译）与本机 Windows 离线 OCR");

        String tFont = owner.prefs.get("terminal.fontFamily", "Consolas");
        String tCjk = owner.prefs.get("terminal.cjkFontFamily", "Microsoft YaHei UI");
        int tSize = owner.prefs.getInt("terminal.fontSize", 13);
        int tBuf = owner.prefs.getInt("terminal.bufferLines", 10000);
        terminalSummaryLabel.setText("主字体：" + tFont + " · 中文回退：" + tCjk + " · 字号：" + tSize + "pt · 缓冲：" + tBuf + " 行");
        mediaSummaryLabel.setText("文件名模板：" + owner.prefs.get("mediaTemplate", "{type}-{datetime}-{counter}"));
        storageSummaryLabel.setText("数据根目录：" + StoragePaths.root());
        workspaceRootField.setText(StoragePaths.root().toString());
        for (WorkspacePathRow row : workspaceRows.values()) row.refreshState();
    }

    void applyTheme() {
        setBackground(Desktop.BG);
        navList.setBackground(Desktop.PANEL);
        navList.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
            new EmptyBorder(10, 8, 10, 8)));
        for (JPanel card : themedCards) {
            card.setBackground(Desktop.PANEL);
            card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
                new EmptyBorder(14, 16, 14, 16)));
        }
        for (JScrollPane sp : themedScrolls) {
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.getViewport().setBackground(Desktop.BG);
        }
        for (JLabel ml : mutedLabels) {
            ml.setForeground(Desktop.MUTED);
        }
        syncLogPaletteBox.setOpaque(false);
        historyCompletionBox.setOpaque(false);
        mruDefaultBox.setOpaque(false);
        saveLogSettingsBtn.setBackground(Desktop.BLUE);
        saveLogSettingsBtn.setForeground(Color.WHITE);
        if (onboardingPanel != null) onboardingPanel.applyTheme();
        refresh();
        revalidate();
        repaint();
    }

    // ==================== Individual Theme Preview Card ====================

    final class ThemeCard extends JPanel {
        final AppTheme.Spec spec;
        private final JLabel nameLabel = new JLabel();
        private final JLabel badgeLabel = new JLabel();
        private final JLabel descLabel = new JLabel();
        private boolean hover;

        ThemeCard(AppTheme.Spec spec) {
            super(new BorderLayout(0, 8));
            this.spec = spec;
            setName("theme-card-" + spec.id);
            putClientProperty("loglens.skipRetheme", Boolean.TRUE);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(10, 10, 10, 10));

            JPanel mini = new JPanel() {
                @Override protected void paintComponent(Graphics raw) {
                    Graphics2D g = (Graphics2D) raw.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int w = getWidth(), h = getHeight();
                    Shape clip = new RoundRectangle2D.Float(0, 0, w, h, 8, 8);
                    g.setClip(clip);

                    // Left mini chrome rail + right mini log canvas
                    int railW = Math.max(24, w / 5);
                    g.setColor(spec.chromeBg);
                    g.fillRect(0, 0, railW, h);
                    g.setColor(spec.navSelection);
                    g.fillRoundRect(4, 14, railW - 8, 10, 4, 4);
                    g.setColor(spec.iconTint);
                    g.fillOval(7, 5, 4, 4);
                    g.fillOval(14, 5, 4, 4);

                    g.setColor(spec.bg);
                    g.fillRect(railW, 0, w - railW, h);
                    g.setColor(spec.border);
                    g.drawLine(railW, 0, railW, h);

                    // Mini colored log lines inside preview
                    int x = railW + 8;
                    g.setColor(spec.muted);
                    g.fillRoundRect(x, 10, 26, 5, 3, 3);
                    g.setColor(spec.accent);
                    g.fillRoundRect(x + 30, 10, 34, 5, 3, 3);
                    g.setColor(spec.syntaxEvent);
                    g.fillRoundRect(x + 68, 10, Math.max(16, w - x - 78), 5, 3, 3);

                    g.setColor(spec.rowHighlight);
                    g.fillRect(railW + 1, 21, w - railW - 2, 13);
                    g.setColor(spec.accent);
                    g.fillRect(railW + 1, 21, 2, 13);
                    g.setColor(spec.syntaxKey);
                    g.fillRoundRect(x, 25, 30, 5, 3, 3);
                    g.setColor(spec.syntaxValue);
                    g.fillRoundRect(x + 34, 25, 42, 5, 3, 3);
                    g.setColor(spec.syntaxNumber);
                    g.fillRoundRect(x + 80, 25, 24, 5, 3, 3);

                    g.setColor(spec.levelBadges[4]);
                    g.fillRoundRect(x, 40, 12, 8, 3, 3);
                    g.setColor(spec.red);
                    g.fillRoundRect(x + 16, 41, Math.max(24, w - x - 34), 5, 3, 3);

                    g.setClip(null);
                    g.setColor(spec.border);
                    g.drawRoundRect(0, 0, w - 1, h - 1, 8, 8);
                    g.dispose();
                }
            };
            mini.setPreferredSize(new Dimension(210, 58));
            mini.setOpaque(false);

            JPanel info = new JPanel(new BorderLayout(4, 3));
            info.setOpaque(false);

            JPanel topRow = new JPanel(new BorderLayout(6, 0));
            topRow.setOpaque(false);
            nameLabel.setText(spec.name);
            nameLabel.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 13));
            badgeLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            badgeLabel.setOpaque(true);
            badgeLabel.setBorder(new EmptyBorder(1, 6, 1, 6));
            topRow.add(nameLabel, BorderLayout.WEST);
            topRow.add(badgeLabel, BorderLayout.EAST);

            descLabel.setText(spec.subtitle);
            descLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));

            JPanel swatchRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            swatchRow.setOpaque(false);
            for (Color sw : spec.swatches()) {
                JComponent dot = new JComponent() {
                    @Override public Dimension getPreferredSize() { return new Dimension(12, 12); }
                    @Override protected void paintComponent(Graphics raw) {
                        Graphics2D g = (Graphics2D) raw.create();
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(sw);
                        g.fillOval(1, 1, 10, 10);
                        g.setColor(new Color(128, 128, 128, 110));
                        g.drawOval(1, 1, 10, 10);
                        g.dispose();
                    }
                };
                swatchRow.add(dot);
            }

            info.add(topRow, BorderLayout.NORTH);
            info.add(descLabel, BorderLayout.CENTER);
            info.add(swatchRow, BorderLayout.SOUTH);

            add(mini, BorderLayout.NORTH);
            add(info, BorderLayout.CENTER);

            MouseAdapter click = new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) chooseTheme(spec);
                }
            };
            addMouseListener(click);
            mini.addMouseListener(click);
            info.addMouseListener(click);
            refreshState();
        }

        boolean isActiveTheme() {
            return spec.id.equals(AppTheme.current().id);
        }

        void refreshState() {
            boolean active = isActiveTheme();
            nameLabel.setForeground(Desktop.TEXT);
            descLabel.setForeground(Desktop.MUTED);
            if (active) {
                badgeLabel.setText("当前使用");
                badgeLabel.setBackground(Desktop.BLUE);
                badgeLabel.setForeground(Color.WHITE);
            } else {
                badgeLabel.setText(spec.dark ? "深色" : "浅色");
                badgeLabel.setBackground(AppTheme.current().dark ? AppTheme.blend(Desktop.PANEL, Desktop.BORDER, 0.5f) : Desktop.BORDER);
                badgeLabel.setForeground(Desktop.MUTED);
            }
            repaint();
        }

        @Override protected void paintComponent(Graphics raw) {
            Graphics2D g = (Graphics2D) raw.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean active = isActiveTheme();
            int w = getWidth(), h = getHeight();
            Color fill = active
                ? AppTheme.blend(Desktop.BG, Desktop.BLUE, AppTheme.current().dark ? 0.14f : 0.06f)
                : (hover ? AppTheme.blend(Desktop.BG, Desktop.PANEL, 0.55f) : Desktop.BG);
            g.setColor(fill);
            g.fillRoundRect(1, 1, w - 2, h - 2, 12, 12);
            g.setColor(active ? Desktop.BLUE : (hover ? Desktop.MUTED : Desktop.BORDER));
            g.setStroke(new BasicStroke(active ? 2f : 1f));
            g.drawRoundRect(1, 1, w - 3, h - 3, 12, 12);
            g.dispose();
        }
    }
}
