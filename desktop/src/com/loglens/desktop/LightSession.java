package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;

/** New chrome around the original renderer, capture actions, filtering controls and bottom detail overlay. */
final class LightSession extends JPanel {
    static final String PREF_DETAIL_HEIGHT = "detailOverlayHeight";
    static final int DEFAULT_DETAIL_HEIGHT = 360;
    JButton viewMode;
    ActionShelf shelf;
    final Desktop.Session session;
    final DetailPane details;
    final JPanel tools;
    final JLayeredPane stage;
    final JButton toggle, toolButton;
    final JToggleButton quickE, quickW, quickI, quickD, quickJson;
    private boolean syncingQuickFilters;
    JPopupMenu toolPopup;
    boolean showDetails = false;
    int detailHeight = DEFAULT_DETAIL_HEIGHT;
    int savedNormalHeight = DEFAULT_DETAIL_HEIGHT;
    boolean detailExpanded;

    LightSession(Desktop.Session s, JPanel legacy, JButton split) {
        super(null);
        session = s;
        setBackground(Desktop.BG);
        tools = legacy;
        Desktop owner = s.getOwner();
        if (!owner.qa) {
            int saved = owner.prefs.getInt(PREF_DETAIL_HEIGHT, DEFAULT_DETAIL_HEIGHT);
            if (saved >= 160 && saved <= 1200) {
                detailHeight = saved;
                savedNormalHeight = saved;
            }
        }
        stage = new JLayeredPane() {
            @Override
            public void doLayout() {
                layoutStage(getWidth(), getHeight());
            }
        };
        stage.setOpaque(false);
        details = new DetailPane(owner, this::toggleDetails);
        details.currentHeightSupplier = () -> effectiveDetailHeight(Math.max(1, stage.getHeight()));
        details.isExpandedSupplier = () -> detailExpanded;
        details.onResizeTo = height -> {
            detailExpanded = false;
            setDetailHeight(height, false);
        };
        details.onResizeFinish = () -> {
            savedNormalHeight = detailHeight;
            persistDetailHeight();
        };
        details.onToggleExpand = this::toggleDetailExpand;

        toggle = Desktop.icon("split", "展开或收起底部日志详情浮层", this::toggleDetails);
        JPanel actions = (JPanel) s.head.controls;
        actions.removeAll();
        actions.setLayout(new FlowLayout(FlowLayout.LEFT, 4, 0));
        java.util.LinkedHashMap<String, JButton> catalog = new java.util.LinkedHashMap<>();
        // Snapshot before buttons are reparented into the visible strip.
        for (Component component : legacy.getComponents()) {
            if (component instanceof JButton) {
                JButton button = (JButton) component;
                if (button.getIcon() instanceof StudioIcon) {
                    String id = ((StudioIcon) button.getIcon()).kind;
                    catalog.put(id, button);
                }
            }
        }
        JButton find = Desktop.icon("search", "查找日志 · Ctrl+F", () -> s.editor.showSearch(true));
        catalog.put("find", find);
        catalog.put("details", toggle);
        String[][] names = {{"pause", "暂停"}, {"clear", "清空"}, {"find", "查找"}, {"export", "导出"}, {"wrap", "换行"},
            {"screenshot", "截图"}, {"record", "录屏"}, {"split", "分屏"}, {"format", "显示格式"}, {"proguard", "混淆映射"},
            {"import", "导入日志"}, {"restart", "重新连接"}, {"end", "返回最新"}, {"previous", "上一处源码"}, {"next", "下一处源码"},
            {"details", "日志详情"}};
        java.util.LinkedHashMap<String, JButton> ordered = new java.util.LinkedHashMap<>();
        for (String[] item : names) {
            if (catalog.containsKey(item[0])) {
                JButton button = catalog.get(item[0]);
                label(button, item[1]);
                ordered.put(item[0], button);
            }
        }
        String[][] extras = {{"diagnostics", "导出诊断包…"}, {"iosHelp", "iPhone / iPad 连接说明"}, {"syntax", "筛选语法说明"},
            {"settings", "日志设置"}, {"colors", "颜色与字体"}, {"shortcuts", "快捷键"}, {"workspace", "保存工作区"}};
        Runnable[] extraActions = {() -> DiagnosticBundlePanel.show(s), owner::iosHelp, s::queryHelp, owner::settings,
            owner::colorSettings, owner::shortcuts, owner::saveWorkspaceNow};
        for (int i = 0; i < extras.length; i++) {
            JButton button = new JButton(extras[i][1]);
            button.setToolTipText(extras[i][1]);
            final Runnable action = extraActions[i];
            button.addActionListener(e -> action.run());
            label(button, extras[i][1]);
            ordered.put(extras[i][0], button);
        }
        ToolActivity activity = owner.workspace.toolActivity;
        for (JButton action : ordered.values()) {
            if (action != s.screenshotButton && action != s.recordButton) activity.control(action, "logs", action.getText());
        }
        shelf = new ActionShelf(owner, "logActionShelf.v1", ordered, "pause", "clear", "find", "export");
        toolButton = new JButton("工具");
        toolButton.setToolTipText("日志工具及自定义工具栏");
        toolButton.addActionListener(e -> showTools());
        LogActionMenu.styleTrigger(toolButton, false);
        viewMode = Desktop.small("", "显示范围与跟随速度", this::showViewMode);
        viewMode.setIcon(new StudioIcon("chevron"));
        viewMode.setHorizontalTextPosition(SwingConstants.LEADING);
        viewMode.setPreferredSize(new Dimension(220, 30));
        s.range.addPropertyChangeListener("text", e -> syncViewMode());
        s.speed.addPropertyChangeListener("text", e -> syncViewMode());
        quickE = quickChip("E", "仅看 Error 及以上 (level:ERROR)", "#FEF2F2", "#C93448", () -> toggleLevelFilter("ERROR"));
        quickW = quickChip("W", "仅看 Warn 及以上 (level:WARN)", "#FFFBEB", "#B45309", () -> toggleLevelFilter("WARN"));
        quickI = quickChip("I", "仅看 Info 及以上 (level:INFO)", "#EFF6FF", "#2563EB", () -> toggleLevelFilter("INFO"));
        quickD = quickChip("D", "仅看 Debug 及以上 (level:DEBUG)", "#F1F5F9", "#475569", () -> toggleLevelFilter("DEBUG"));
        quickJson = quickChip("JSON", "仅看包含 JSON 的日志 (is:json)", "#ECFDF5", "#047857", this::toggleJsonFilter);
        quickJson.setPreferredSize(new Dimension(50, 26));
        styleQuickChips();
        Desktop.changed(s.queryText, this::syncQuickFilters);
        rebuildActions();

        s.editor.setBorder(BorderFactory.createEmptyBorder(0, 24, 2, 24));
        stage.add(s.editor, JLayeredPane.DEFAULT_LAYER);
        stage.add(details, JLayeredPane.PALETTE_LAYER);
        add(stage);

        // Esc closes the detail overlay when find bars are not open
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"), "close-detail-overlay");
        getActionMap().put("close-detail-overlay", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (details.jsonEditor.findBar.isVisible()) {
                    details.jsonEditor.hideFind();
                } else if (s.editor.searchBar.isVisible()) {
                    s.editor.showSearch(false);
                    s.editor.text.requestFocusInWindow();
                } else if (showDetails && details.isVisible()) {
                    collapseForLatest();
                }
            }
        });

        s.editor.onDetails = () -> openSelectedDetails(true);
        s.editor.onFollowLatest = this::collapseForLatest;
        details.onCopied = this::collapseAfterCopy;
        details.copyFeedback = s::message;
        s.editor.text.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "toggle-details-quick");
        s.editor.text.getActionMap().put("toggle-details-quick", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (showDetails && details.isVisible()) {
                    collapseForLatest();
                } else if (s.editor.selected() != null) {
                    s.editor.stopFollowing();
                    openSelectedDetails(false);
                }
            }
        });
        s.editor.text.addCaretListener(e -> {
            if (!s.editor.rendering && showDetails && details.selected != null) {
                details.select(s.editor.selected(), s.editor.format);
            }
        });
    }

    static void label(JButton button, String text) {
        button.setText(text);
        button.setPreferredSize(new Dimension(text.length() > 2 ? 96 : 68, 30));
        button.setMaximumSize(button.getPreferredSize());
        button.setIconTextGap(6);
    }

    int effectiveDetailHeight(int containerHeight) {
        if (containerHeight <= 0) return detailHeight;
        int minH = Math.min(180, Math.max(110, containerHeight / 3));
        int maxH = Math.max(minH, containerHeight - 64);
        return Math.max(minH, Math.min(maxH, detailHeight));
    }

    void setDetailHeight(int height, boolean persist) {
        int containerHeight = Math.max(getHeight(), stage.getHeight());
        if (containerHeight > 0) {
            int minH = Math.min(180, Math.max(110, containerHeight / 3));
            int maxH = Math.max(minH, containerHeight - 64);
            detailHeight = Math.max(minH, Math.min(maxH, height));
        } else {
            detailHeight = Math.max(160, Math.min(1200, height));
        }
        details.syncExpandTooltip();
        revalidate();
        doLayout();
        repaint();
        if (persist) persistDetailHeight();
    }

    void toggleDetailExpand() {
        int containerHeight = Math.max(getHeight(), stage.getHeight());
        if (containerHeight <= 0) return;
        if (!detailExpanded) {
            savedNormalHeight = detailHeight;
            detailExpanded = true;
            setDetailHeight((int) Math.round(containerHeight * 0.80), false);
        } else {
            detailExpanded = false;
            setDetailHeight(savedNormalHeight, false);
        }
    }

    private void persistDetailHeight() {
        Desktop owner = session.getOwner();
        if (!owner.qa) {
            owner.prefs.putInt(PREF_DETAIL_HEIGHT, detailHeight);
            owner.saveWorkspace();
        }
    }

    void openSelectedDetails(boolean popup) {
        if (session.editor.selected() == null) return;
        showDetails = true;
        details.select(session.editor.selected(), session.editor.format);
        revalidate();
        doLayout();
        repaint();
        // Bottom overlay works at all widths; only fall back to dialog in extremely short vertical splits
        if (popup && getHeight() > 0 && getHeight() < 240) {
            LogDetails.show(session.getOwner(), session.editor.selected(), session.editor.format);
        }
    }

    void collapseForLatest() {
        if (!showDetails) return;
        showDetails = false;
        revalidate();
        doLayout();
        repaint();
    }

    void collapseAfterCopy() {
        if (!showDetails) return;
        LogEditor editor = session.editor;
        LogEditor.ViewAnchor reading = editor.new ViewAnchor(editor.scroll.getViewport().getViewPosition());
        long manual = editor.manualRevision, revision = editor.viewportRevision;
        collapseForLatest();
        Desktop.layout(editor);
        if (reading != null) {
            editor.restoreWrapAnchor(reading);
            SwingUtilities.invokeLater(() -> {
                if (!editor.disposed && !showDetails && !editor.follow && manual == editor.manualRevision && revision == editor.viewportRevision) {
                    editor.restoreWrapAnchor(reading);
                }
            });
        }
    }

    void toggleDetails() {
        if (showDetails && details.isVisible()) {
            showDetails = false;
        } else {
            if (details.selected == null) {
                details.select(session.editor.selected(), session.editor.format);
                if (details.selected == null) return;
            }
            showDetails = true;
        }
        revalidate();
        doLayout();
        repaint();
    }

    private static JToggleButton quickChip(String text, String tip, String activeBg, String activeFg, Runnable onClick) {
        JToggleButton b = new JToggleButton(text);
        b.setName("quick-filter-" + text.toLowerCase(java.util.Locale.ROOT));
        b.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
        b.setMargin(new Insets(1, 4, 1, 4));
        b.setPreferredSize(new Dimension(34, 26));
        b.setFocusable(false);
        b.setToolTipText(tip);
        b.putClientProperty("quickChip.lightActiveBg", activeBg);
        b.putClientProperty("quickChip.lightActiveFg", activeFg);
        b.addActionListener(e -> onClick.run());
        return b;
    }

    private void styleQuickChips() {
        AppTheme.Spec theme = AppTheme.current();
        String baseBg = AppTheme.hex(theme.dark ? theme.inputBg : Color.WHITE);
        String baseFg = AppTheme.hex(theme.muted);
        String border = AppTheme.hex(theme.border);
        JToggleButton[] chips = {quickE, quickW, quickI, quickD, quickJson};
        Color[] darkAccents = {theme.red, theme.levelColors[3], theme.levelColors[2], theme.muted, theme.syntaxValue};
        for (int i = 0; i < chips.length; i++) {
            JToggleButton b = chips[i];
            if (b == null) continue;
            String selBg;
            String selFg;
            if (theme.dark) {
                selBg = AppTheme.hex(AppTheme.blend(theme.bg, darkAccents[i], 0.28f));
                selFg = AppTheme.hex(darkAccents[i]);
            } else {
                selBg = String.valueOf(b.getClientProperty("quickChip.lightActiveBg"));
                selFg = String.valueOf(b.getClientProperty("quickChip.lightActiveFg"));
            }
            b.putClientProperty("FlatLaf.style", "background: " + baseBg + "; foreground: " + baseFg + "; borderColor: " + border + "; arc: 8; selectedBackground: " + selBg + "; selectedForeground: " + selFg);
        }
    }

    private void toggleLevelFilter(String level) {
        if (syncingQuickFilters) return;
        String current = session.queryText.getText();
        String target = "level:" + level;
        boolean hasExact = current.matches("(?i)(?:.*\\s)?level:" + level + "(?:\\s.*|$)");
        String stripped = current.replaceAll("(?i)(?:^|\\s)level:(?:VERBOSE|DEBUG|INFO|WARN|ERROR|ASSERT)(?=\\s|$)", " ").trim().replaceAll("\\s+", " ");
        String next = hasExact ? stripped : (stripped.isEmpty() ? target : stripped + " " + target);
        session.queryText.setText(next);
    }

    private void toggleJsonFilter() {
        if (syncingQuickFilters) return;
        String current = session.queryText.getText();
        boolean has = current.matches("(?i)(?:.*\\s)?is:json(?:\\s.*|$)");
        String stripped = current.replaceAll("(?i)(?:^|\\s)is:json(?=\\s|$)", " ").trim().replaceAll("\\s+", " ");
        String next = has ? stripped : (stripped.isEmpty() ? "is:json" : stripped + " is:json");
        session.queryText.setText(next);
    }

    void syncQuickFilters() {
        if (quickE == null) return;
        syncingQuickFilters = true;
        try {
            String q = session.queryText.getText();
            quickE.setSelected(q.matches("(?i)(?:.*\\s)?level:ERROR(?:\\s.*|$)"));
            quickW.setSelected(q.matches("(?i)(?:.*\\s)?level:WARN(?:\\s.*|$)"));
            quickI.setSelected(q.matches("(?i)(?:.*\\s)?level:INFO(?:\\s.*|$)"));
            quickD.setSelected(q.matches("(?i)(?:.*\\s)?level:DEBUG(?:\\s.*|$)"));
            quickJson.setSelected(q.matches("(?i)(?:.*\\s)?is:json(?:\\s.*|$)"));
        } finally {
            syncingQuickFilters = false;
        }
    }

    void rebuildActions() {
        if (shelf == null) return;
        shelf.reload();
        JPanel actions = (JPanel) session.head.controls;
        actions.removeAll();
        for (String id : shelf.visible()) actions.add(shelf.buttons.get(id));
        actions.add(toolButton);
        syncViewMode();
        actions.add(viewMode);
        actions.add(quickE);
        actions.add(quickW);
        actions.add(quickI);
        actions.add(quickD);
        actions.add(quickJson);
        syncQuickFilters();
        actions.revalidate();
        actions.repaint();
    }

    void syncViewMode() {
        if (viewMode != null) {
            viewMode.setText((session.displayLimit == 0 ? "全部日志" : "最近 " + session.displayLimit + " 行")
                + " · " + (session.getOwner().autoScrollRate == 0 ? "实时跟随" : session.getOwner().autoScrollRate + " 行/秒"));
        }
    }

    void showViewMode() {
        JPopupMenu popup = new JPopupMenu();
        JMenu range = new JMenu("显示范围");
        for (int limit : new int[]{0, 100, 200, 500}) {
            Desktop.check(range.getPopupMenu(), limit == 0 ? "全部日志" : "最近 " + limit + " 行",
                session.displayLimit == limit, () -> session.setDisplayLimit(limit));
        }
        JMenu speed = new JMenu("跟随速度");
        for (int rate : new int[]{0, 1, 2, 5, 10, 20, 40, 80}) {
            Desktop.check(speed.getPopupMenu(), rate == 0 ? "实时跟随" : rate + " 行/秒",
                session.getOwner().autoScrollRate == rate, () -> session.getOwner().setScrollSpeed(rate));
        }
        popup.add(range);
        popup.add(speed);
        popup.show(viewMode, 0, viewMode.getHeight());
    }

    JMenuItem menuAction(String id) {
        JButton button = shelf.buttons.get(id);
        if (id.equals("format")) {
            JMenu menu = new JMenu(button.getToolTipText());
            for (Component c : session.createFormatMenu().getComponents()) menu.add(c);
            return menu;
        }
        if (id.equals("split")) {
            JMenu menu = new JMenu("分屏");
            Desktop.item(menu.getPopupMenu(), "左右分屏", () -> session.getOwner().split(session, JSplitPane.HORIZONTAL_SPLIT));
            Desktop.item(menu.getPopupMenu(), "上下分屏", () -> session.getOwner().split(session, JSplitPane.VERTICAL_SPLIT));
            Desktop.item(menu.getPopupMenu(), "关闭分屏", () -> session.getOwner().closeSplit(session));
            return menu;
        }
        if (id.equals("proguard")) {
            JMenu menu = new JMenu("加载混淆映射，还原堆栈");
            menu.setEnabled(button.isEnabled());
            Desktop.item(menu.getPopupMenu(), "选择本地文件…", session::loadMappingFromFile);
            ((JMenuItem) menu.getItem(0)).setActionCommand("mapping.local");
            Desktop.item(menu.getPopupMenu(), "输入下载链接…", session::downloadMappingDialog);
            ((JMenuItem) menu.getItem(1)).setActionCommand("mapping.download");
            return menu;
        }
        JMenuItem item = new JMenuItem(button.getText(), button.getIcon());
        item.setEnabled(button.isEnabled());
        item.addActionListener(e -> button.doClick());
        return item;
    }

    void showTools() {
        LogActionMenu popup = new LogActionMenu();
        boolean supplementalGroup = false;
        for (String id : shelf.order) {
            if (shelf.pinned.contains(id)) continue;
            String icon = toolIcon(id);
            boolean supplemental = id.equals("diagnostics") || id.equals("iosHelp") || id.equals("syntax")
                || id.equals("settings") || id.equals("colors") || id.equals("shortcuts") || id.equals("workspace");
            if (supplemental && !supplementalGroup) popup.divider();
            popup.action(menuAction(id), icon);
            supplementalGroup |= supplemental;
        }
        popup.divider();
        JMenuItem customize = new JMenuItem("自定义日志工具栏…");
        customize.addActionListener(event -> shelf.edit(session.getOwner().root, "自定义日志工具栏"));
        popup.action(customize, "format");
        toolPopup = popup;
        popup.showFrom(toolButton, false);
    }

    private static String toolIcon(String id) {
        switch (id) {
            case "split": return "split";
            case "format": return "format";
            case "proguard": return "proguard";
            case "diagnostics": return "export";
            case "iosHelp": return "phone";
            case "syntax": return "filter";
            case "settings": return "settings";
            case "colors": return "compose";
            case "shortcuts": return "history";
            case "workspace": return "save";
            default: return null;
        }
    }

    private void layoutStage(int width, int height) {
        session.editor.setBounds(0, 0, Math.max(0, width), Math.max(0, height));
        boolean visible = showDetails && details.selected != null && width >= 220 && height >= 180;
        details.setVisible(visible);
        if (visible) {
            int dh = effectiveDetailHeight(height);
            details.setBounds(0, Math.max(0, height - dh), width, dh);
        }
    }

    @Override
    public void doLayout() {
        int width = getWidth(), height = getHeight();
        stage.setBounds(0, 0, Math.max(0, width), Math.max(0, height));
        layoutStage(width, height);
    }

    void clearDetails() {
        details.clear();
        revalidate();
        doLayout();
        repaint();
    }

    void dispose() {
        details.dispose();
    }

    void applyTheme() {
        setBackground(Desktop.BG);
        LogActionMenu.styleTrigger(toolButton, false);
        styleQuickChips();
        details.applyTheme();
        revalidate();
        repaint();
    }

    void updateTitle() {
        Desktop owner = session.getOwner();
        int index = owner.tabs.getSelectedIndex();
        session.head.title.setText(index < 0 ? "实时日志" : owner.tabs.getTitleAt(index));
        session.head.title.setToolTipText(session.head.title.getText());
        session.head.subtitle.setText(session.file ? "工作区 / 导入日志"
            : session.serial.startsWith("ios:") ? "工作区 / iOS 日志" : "工作区 / Android 调试");
        session.pause.setText(session.paused ? "继续" : "暂停");
    }
}
