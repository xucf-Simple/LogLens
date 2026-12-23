package com.loglens.desktop;

import com.loglens.core.Json;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.*;
import java.awt.event.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/**
 * Native LogLens Xmind Toolbox Workspace (26 features + JCEF interactive preview +
 * Statistics & Version Diff + Cross-Folder Test Library Search + Checklist/Notes Synergies).
 */
final class XmindWorkspace extends JPanel {
    private static final String PREF_RECENT = "xmind.recentFiles";
    private static final String PREF_OUTPUT_DIR = "xmind.outputDir";
    private static final String PREF_LIBRARY_DIR = "xmind.libraryDir";
    private static final int MAX_RECENT = 15;

    static final class ToolSpec {
        final String id, title, subtitle, category, badge, colorKey;
        ToolSpec(String id, String title, String subtitle, String category, String badge, String colorKey) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.category = category;
            this.badge = badge;
            this.colorKey = colorKey;
        }
    }

    static final List<ToolSpec> TOOL_CATALOG = Arrays.asList(
        // Category 1: Test Cases & Platform (9)
        new ToolSpec("to_excel", "Xmind 转 Excel", "带配色与自动筛选 .xlsx", "cases", "XLS", "blue"),
        new ToolSpec("to_zentao", "导出禅道 Excel", "识别前置/步骤/预期/缺陷ID", "cases", "禅道", "blue"),
        new ToolSpec("to_csv", "Xmind 转 CSV", "零依赖 UTF-8 BOM 表格", "cases", "CSV", "blue"),
        new ToolSpec("excel_to_xmind", "Excel/CSV 转 Xmind", "表格反向生成脑图", "cases", "反生", "blue"),
        new ToolSpec("exec_report", "测试执行日报", "通过率/未通过/疑问/风险汇总", "cases", "日报", "blue"),
        new ToolSpec("stats", "统计优先级与标签", "P1–P9 / 复选框 / 标签分布", "cases", "统计", "blue"),
        new ToolSpec("filter_priority", "按优先级筛选导出", "快速提取 P1 冒烟用例集", "cases", "筛选", "blue"),
        new ToolSpec("diff", "版本对比 (Diff)", "精准对比两版增删改", "cases", "Diff", "blue"),
        new ToolSpec("extract_images", "提取全部内嵌截图", "按节点路径批量导出图片", "cases", "图集", "blue"),
        // Category 2: Batch Edit & Clean (10)
        new ToolSpec("remove_checkbox", "批量移除复选框", "一键清除全部待办框", "clean", "去框", "teal"),
        new ToolSpec("add_checkbox", "批量添加复选框", "叶子用例统一加待办框", "clean", "加框", "teal"),
        new ToolSpec("set_priority", "批量标注优先级", "按关键词/正则设 P1–P9", "clean", "P1", "teal"),
        new ToolSpec("labels", "批量增删标签", "规则化增删节点标签", "clean", "标签", "teal"),
        new ToolSpec("find_replace", "批量查找替换", "普通文本/正则/含备注", "clean", "替换", "teal"),
        new ToolSpec("strip_prefix", "批量去除前缀", "清理【补充】与开头编号", "clean", "去前缀", "teal"),
        new ToolSpec("fold_expand", "展开所有分支", "一键全展开便于评审", "clean", "展开", "teal"),
        new ToolSpec("fold_collapse", "折叠子分支", "收敛深层结构聚焦主干", "clean", "折叠", "teal"),
        new ToolSpec("merge", "合并多个 Xmind", "多画布或单中心合并", "clean", "合并", "teal"),
        new ToolSpec("extract_notes", "提取备注与外链", "汇总所有备注/URL/标签", "clean", "外链", "teal"),
        // Category 3: Document Export & Encryption (7)
        new ToolSpec("to_word", "导出 Word (.docx)", "结构化需求与用例文档", "export", "W", "purple"),
        new ToolSpec("to_markdown", "导出 Markdown", "标题层级 / 纯列表 .md", "export", "MD", "purple"),
        new ToolSpec("to_opml", "导出 OPML", "标准大纲互通格式", "export", "OPML", "purple"),
        new ToolSpec("to_html", "导出交互 HTML", "内嵌图+灯箱+导图单文件", "export", "HTML", "purple"),
        new ToolSpec("to_pptx", "导出 PPT 大纲", "自动分页 .pptx 演示稿", "export", "PPT", "purple"),
        new ToolSpec("encrypt", "AES-256 加密打包", "标准 WinZip AES-256 加密", "export", "加密", "purple"),
        new ToolSpec("decrypt", "AES-256 解密压缩包", "校验密码并安全还原", "export", "解密", "purple")
    );

    final NetworkWorkspace network;
    final Desktop owner;

    // Active state
    Path activeFile;
    Path lastPreviewHtml;
    Path lastOutputPath;
    Map<String, Object> lastInspect;
    String activeView = "preview";
    boolean batchMode = false;
    boolean fullscreen = false;
    final List<String> recentFiles = new ArrayList<>();
    private boolean syncingFileBox;
    private JFrame popoutFrame;
    private JcefRuntime.BrowserHandle popoutBrowser;

    // Header UI
    final JPanel headerPanel = new JPanel(new BorderLayout(10, 0));
    final JLabel breadcrumbLabel = new JLabel("工作区 / 调试工具");
    final JLabel titleLabel = new JLabel("Xmind 工具箱");
    final JComboBox<String> fileCombo = new JComboBox<>();
    final JButton openFileBtn = new JButton("打开");
    final JPanel segBar = new JPanel(new FlowLayout(FlowLayout.CENTER, 2, 2));
    final Map<String, JButton> viewTabs = new LinkedHashMap<>();
    final JButton importChecklistBtn = new JButton("导入清单");
    final JButton importNotesBtn = new JButton("导入笔记");
    final JButton popoutBtn = new JButton("独立窗口");
    final JButton fullscreenBtn = new JButton("全屏");

    // Razor-thin bar shown ONLY in fullscreen focus mode
    final JPanel fullscreenExitBar = new JPanel(new BorderLayout(10, 0));
    final JLabel fullscreenTitleLabel = new JLabel("Xmind 全屏预览");
    final JButton fsFitBtn = new JButton("适应屏幕");
    final JButton fsPopoutBtn = new JButton("独立窗口");
    final JButton fsExitBtn = new JButton("退出全屏 (Esc)");

    // Main Card Surface
    final JPanel cardSurface = new JPanel(new BorderLayout());
    final CardLayout viewCards = new CardLayout();
    final JPanel viewHost = new JPanel(viewCards);
    final JPanel footerBar = new JPanel(new BorderLayout(10, 0));
    final JLabel footerLeft = new JLabel("支持 .xmind（含旧版 Xmind 8 XML）· 原文件只读保护 · 支持直接拖入文件");
    final JLabel footerRight = new JLabel("内置 26 项功能 · F11 全屏 · Win / Mac 通用");

    // View 1: Interactive Preview (zero duplicate Swing toolbar!)
    final JPanel previewView = new JPanel(new BorderLayout());
    final CardLayout previewBodyCards = new CardLayout();
    final JPanel previewBody = new JPanel(previewBodyCards);
    final JPanel previewEmptyCard = new JPanel(new GridBagLayout());
    final JPanel previewBrowserHost = new JPanel(new BorderLayout());
    final JTextArea previewFallbackArea = new JTextArea();
    private JcefRuntime.BrowserHandle jcefBrowser;
    private boolean jcefMounted;

    // View 2: Batch Toolbox (26)
    final JPanel toolsView = new JPanel(new BorderLayout());
    final JPanel ioBar = new JPanel();
    final JToggleButton singleModeBtn = new JToggleButton("单文件模式", true);
    final JToggleButton batchModeBtn = new JToggleButton("文件夹批处理", false);
    final JTextField targetPathField = new JTextField();
    final JTextField outputDirField = new JTextField();
    final JCheckBox recursiveCheck = new JCheckBox("包含子文件夹", false);
    final JCheckBox autoOpenCheck = new JCheckBox("完成后打开结果", false);
    final JTextField toolFilterField = new JTextField(14);
    final JPanel toolsGridHost = new JPanel();
    final List<JPanel> toolCardPanels = new ArrayList<>();
    final Map<String, JPanel> toolCardsById = new LinkedHashMap<>();
    final JPanel logDrawer = new JPanel(new BorderLayout());
    final JLabel logStatusPill = new JLabel("就绪：选择 .xmind 文件或目录后点击功能卡片");
    final JButton openOutFileBtn = new JButton("打开输出文件");
    final JButton openOutDirBtn = new JButton("打开目录");
    final JButton clearLogBtn = new JButton("清空");
    final JTextArea logArea = new JTextArea(4, 40);

    // View 3: Statistics & Version Diff
    final JPanel statsView = new JPanel(new BorderLayout());
    final JPanel kpiGrid = new JPanel(new GridLayout(2, 4, 8, 8));
    final Map<String, JLabel> kpiValues = new LinkedHashMap<>();
    final JPanel moduleBarsPanel = new JPanel();
    final DefaultListModel<String> linksListModel = new DefaultListModel<>();
    final List<String[]> extractedLinks = new ArrayList<>();
    final JList<String> linksList = new JList<>(linksListModel);
    final JTextArea statsReportArea = new JTextArea();
    final JTextField diffOldField = new JTextField();
    final JTextField diffNewField = new JTextField();
    final JCheckBox diffSaveCheck = new JCheckBox("保存 Diff 报告", true);
    final JLabel diffSummaryLabel = new JLabel("选择旧版与新版 .xmind 后点击「开始对比」");
    final DefaultTableModel diffTableModel = new DefaultTableModel(new Object[]{"变更", "节点路径", "详情"}, 0) {
        @Override public boolean isCellEditable(int row, int col) { return false; }
    };
    final JTable diffTable = new JTable(diffTableModel);

    // View 4: Library & Cross-File Search
    final JPanel libraryView = new JPanel(new BorderLayout());
    final JTextField libraryDirField = new JTextField();
    final JTextField libraryFileFilter = new JTextField(16);
    final JTextField libraryQueryField = new JTextField();
    final JLabel libraryStatusLabel = new JLabel("选择用例库目录（例如 D:\\测试用例）即可浏览并跨文件检索全部 .xmind");
    final DefaultListModel<String> libraryListModel = new DefaultListModel<>();
    final List<Map<String, Object>> libraryAllFiles = new ArrayList<>();
    final List<Map<String, Object>> libraryFilteredFiles = new ArrayList<>();
    final JList<String> libraryFileList = new JList<>(libraryListModel);
    final DefaultTableModel searchHitsModel = new DefaultTableModel(new Object[]{"文件", "节点路径", "优先级", "备注 / 外链"}, 0) {
        @Override public boolean isCellEditable(int row, int col) { return false; }
    };
    final List<Map<String, Object>> searchHitsData = new ArrayList<>();
    final JTable searchHitsTable = new JTable(searchHitsModel);

    XmindWorkspace(NetworkWorkspace network) {
        super(new BorderLayout(0, 10));
        this.network = network;
        this.owner = network.owner;
        setName("tool-page-xmind");
        setOpaque(true);
        setBorder(new EmptyBorder(6, 6, 4, 6));

        loadSavedPrefs();
        buildHeader();
        buildPreviewView();
        buildToolsView();
        buildStatsView();
        buildLibraryView();

        viewHost.setOpaque(false);
        viewHost.add(previewView, "preview");
        viewHost.add(toolsView, "tools");
        viewHost.add(statsView, "stats");
        viewHost.add(libraryView, "library");

        footerBar.setOpaque(true);
        footerBar.setBorder(new EmptyBorder(6, 14, 6, 14));
        footerLeft.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        footerRight.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        footerBar.add(footerLeft, BorderLayout.WEST);
        footerBar.add(footerRight, BorderLayout.EAST);

        cardSurface.setOpaque(true);
        cardSurface.add(fullscreenExitBar, BorderLayout.NORTH);
        cardSurface.add(viewHost, BorderLayout.CENTER);
        cardSurface.add(footerBar, BorderLayout.SOUTH);

        add(headerPanel, BorderLayout.NORTH);
        add(cardSurface, BorderLayout.CENTER);

        // Keyboard shortcuts: F11 toggle fullscreen, Esc exit fullscreen
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F11, 0), "xmind-toggle-fs");
        getActionMap().put("xmind-toggle-fs", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { setFullscreen(!fullscreen); }
        });
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "xmind-exit-fs");
        getActionMap().put("xmind-exit-fs", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if (fullscreen) setFullscreen(false); }
        });

        installDropSupport(this);
        installDropSupport(previewEmptyCard);
        installDropSupport(targetPathField);

        switchView("preview");
        applyTheme();
        appendLog("[就绪] Xmind 工具箱已加载（26 项功能 · 兼容新版 JSON 与旧版 Xmind 8 XML · Win/Mac 跨平台内置引擎）");
    }

    private void loadSavedPrefs() {
        if (owner != null && owner.qa) return;
        try {
            String raw = StoragePaths.preferences().get(PREF_RECENT, "");
            if (!raw.trim().isEmpty()) {
                Object parsed = Json.read(raw);
                if (parsed instanceof List) {
                    for (Object o : (List<?>) parsed) {
                        if (o instanceof String && !((String) o).trim().isEmpty()) {
                            String p = ((String) o).trim();
                            if (!recentFiles.contains(p)) recentFiles.add(p);
                        }
                    }
                }
            }
            String outDir = StoragePaths.preferences().get(PREF_OUTPUT_DIR, "");
            if (!outDir.trim().isEmpty()) outputDirField.setText(outDir.trim());
            String libDir = StoragePaths.preferences().get(PREF_LIBRARY_DIR, "");
            if (!libDir.trim().isEmpty()) {
                libraryDirField.setText(libDir.trim());
            } else {
                libraryDirField.setText(StoragePaths.xmindDir().toString());
            }
        } catch (Exception ignored) {
            libraryDirField.setText(StoragePaths.xmindDir().toString());
        }
        rebuildFileCombo();
    }

    private void saveRecentPrefs() {
        if (owner != null && owner.qa) return;
        try {
            StoragePaths.preferences().put(PREF_RECENT, Json.write(recentFiles));
            StoragePaths.preferences().flush();
        } catch (Exception ignored) {
        }
    }

    void syncWorkspaceDir(Path newDir) {
        if (newDir == null) return;
        if (libraryDirField.getText().trim().isEmpty()) {
            libraryDirField.setText(newDir.toString());
        }
        if (outputDirField.getText().trim().isEmpty()) {
            outputDirField.putClientProperty("JTextField.placeholderText", "默认输出到：" + newDir);
        }
    }

    // ==================== Header ====================

    private void buildHeader() {
        headerPanel.setOpaque(false);
        headerPanel.setBorder(new EmptyBorder(4, 2, 2, 2));

        JPanel leftStack = new JPanel();
        leftStack.setLayout(new BoxLayout(leftStack, BoxLayout.Y_AXIS));
        leftStack.setOpaque(false);
        breadcrumbLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        breadcrumbLabel.setAlignmentX(LEFT_ALIGNMENT);

        JPanel titleRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        titleRow.setOpaque(false);
        titleRow.setAlignmentX(LEFT_ALIGNMENT);
        titleLabel.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 19));

        fileCombo.setName("xmind-file-selector");
        fileCombo.setPreferredSize(new Dimension(148, 28));
        fileCombo.setMaximumSize(new Dimension(170, 28));
        fileCombo.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        fileCombo.setToolTipText("切换最近打开的 .xmind 文件");
        fileCombo.addActionListener(e -> {
            if (syncingFileBox) return;
            int idx = fileCombo.getSelectedIndex();
            if (idx >= 0 && idx < recentFiles.size()) {
                Path p = Paths.get(recentFiles.get(idx));
                if (Files.isRegularFile(p)) openXmindFile(p, false);
            }
        });

        openFileBtn.setName("xmind-open-btn");
        openFileBtn.setFocusable(false);
        openFileBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        openFileBtn.setMargin(new Insets(3, 8, 3, 8));
        openFileBtn.setIcon(new StudioIcon("open"));
        openFileBtn.addActionListener(e -> chooseXmindFile());

        titleRow.add(titleLabel);
        titleRow.add(fileCombo);
        titleRow.add(openFileBtn);
        leftStack.add(breadcrumbLabel);
        leftStack.add(titleRow);

        JPanel rightBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 4));
        rightBar.setOpaque(false);

        segBar.setOpaque(true);
        addViewTab("preview", "交互预览");
        addViewTab("tools", "批处理(26)");
        addViewTab("stats", "统计对比");
        addViewTab("library", "用例库");

        importChecklistBtn.setName("xmind-import-checklist");
        importChecklistBtn.setFocusable(false);
        importChecklistBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        importChecklistBtn.setMargin(new Insets(4, 8, 4, 8));
        importChecklistBtn.setIcon(new StudioIcon("batch"));
        importChecklistBtn.setToolTipText("将当前 .xmind 的叶子用例按模块导入 LogLens「测试清单」");
        importChecklistBtn.addActionListener(e -> importIntoChecklist());

        importNotesBtn.setName("xmind-import-notes");
        importNotesBtn.setFocusable(false);
        importNotesBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        importNotesBtn.setMargin(new Insets(4, 8, 4, 8));
        importNotesBtn.setIcon(new StudioIcon("compose"));
        importNotesBtn.setToolTipText("将当前 .xmind 完整大纲、备注与外链导入 LogLens「随手笔记」");
        importNotesBtn.addActionListener(e -> importIntoNotes());

        popoutBtn.setName("xmind-popout-btn");
        popoutBtn.setFocusable(false);
        popoutBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        popoutBtn.setMargin(new Insets(4, 8, 4, 8));
        popoutBtn.setIcon(new StudioIcon("export"));
        popoutBtn.setToolTipText("在独立可最大化大窗口中打开当前导图（方便双屏对照日志）");
        popoutBtn.addActionListener(e -> openInPopoutWindow());

        fullscreenBtn.setName("xmind-fullscreen-btn");
        fullscreenBtn.setFocusable(false);
        fullscreenBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        fullscreenBtn.setMargin(new Insets(4, 9, 4, 9));
        fullscreenBtn.setIcon(new StudioIcon("split"));
        fullscreenBtn.setToolTipText("端内全屏专注模式（隐藏侧边栏与顶栏，快捷键 F11 / Esc 退出）");
        fullscreenBtn.addActionListener(e -> setFullscreen(!fullscreen));

        rightBar.add(segBar);
        rightBar.add(importChecklistBtn);
        rightBar.add(importNotesBtn);
        rightBar.add(popoutBtn);
        rightBar.add(fullscreenBtn);

        headerPanel.add(leftStack, BorderLayout.CENTER);
        headerPanel.add(rightBar, BorderLayout.EAST);

        // Razor-thin 34px fullscreen bar (visible ONLY when fullscreen == true)
        fullscreenExitBar.setName("xmind-fullscreen-bar");
        fullscreenExitBar.setOpaque(true);
        fullscreenExitBar.setBorder(new EmptyBorder(4, 12, 4, 12));
        fullscreenExitBar.setVisible(false);
        fullscreenTitleLabel.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        JPanel fsRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        fsRight.setOpaque(false);
        for (JButton b : new JButton[]{fsFitBtn, fsPopoutBtn, fsExitBtn}) {
            b.setFocusable(false);
            b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            b.setMargin(new Insets(2, 8, 2, 8));
            fsRight.add(b);
        }
        fsExitBtn.setName("xmind-exit-fullscreen");
        fsExitBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
        fsFitBtn.addActionListener(e -> {
            if (jcefBrowser != null) jcefBrowser.executeJavaScript("if (window.__loglensFitView) window.__loglensFitView();");
        });
        fsPopoutBtn.addActionListener(e -> openInPopoutWindow());
        fsExitBtn.addActionListener(e -> setFullscreen(false));
        fullscreenExitBar.add(fullscreenTitleLabel, BorderLayout.WEST);
        fullscreenExitBar.add(fsRight, BorderLayout.EAST);
    }

    private void addViewTab(String id, String label) {
        JButton btn = new JButton(label);
        btn.setName("xmind-tab-" + id);
        btn.setFocusable(false);
        btn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        btn.setMargin(new Insets(4, 8, 4, 8));
        btn.addActionListener(e -> switchView(id));
        viewTabs.put(id, btn);
        segBar.add(btn);
    }

    void switchView(String id) {
        activeView = id;
        viewCards.show(viewHost, id);
        if (jcefBrowser != null) {
            jcefBrowser.setWindowVisibility("preview".equals(id) && isShowing());
        }
        if ("library".equals(id) && libraryAllFiles.isEmpty()) {
            String dir = libraryDirField.getText().trim();
            if (!dir.isEmpty() && Files.isDirectory(Paths.get(dir))) {
                refreshLibraryAsync(Paths.get(dir));
            }
        }
        styleSegmentedTabs();
        revalidate();
        repaint();
    }

    // ==================== View 1: Interactive Preview ====================

    private void buildPreviewView() {
        previewView.setOpaque(false);

        // Empty drop state
        previewEmptyCard.setOpaque(false);
        JPanel emptyBox = new JPanel();
        emptyBox.setLayout(new BoxLayout(emptyBox, BoxLayout.Y_AXIS));
        emptyBox.setOpaque(false);
        JLabel iconLbl = new JLabel("Xmind", SwingConstants.CENTER);
        iconLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 28));
        iconLbl.setForeground(Desktop.BLUE);
        iconLbl.setAlignmentX(CENTER_ALIGNMENT);
        JLabel mainMsg = new JLabel("拖入 .xmind 文件到此窗口，或点击下方按钮开始");
        mainMsg.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 16));
        mainMsg.setAlignmentX(CENTER_ALIGNMENT);
        JLabel subMsg = new JLabel("向右逻辑图 / 左右思维导图 / 树状目录 / 大纲 4 视图 · 无限画布拖拽缩放 · 内嵌图灯箱 · 兼容旧版 XML");
        subMsg.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        subMsg.setForeground(Desktop.MUTED);
        subMsg.setAlignmentX(CENTER_ALIGNMENT);

        JPanel emptyBtns = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        emptyBtns.setOpaque(false);
        JButton pickBtn = new JButton("选择 .xmind 文件…");
        pickBtn.setFocusable(false);
        pickBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 13));
        pickBtn.addActionListener(e -> chooseXmindFile());
        JButton openLibBtn = new JButton("打开用例库浏览 / 检索");
        openLibBtn.setFocusable(false);
        openLibBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        openLibBtn.addActionListener(e -> switchView("library"));
        JButton goToolsBtn = new JButton("进入 26 项批处理工具箱");
        goToolsBtn.setFocusable(false);
        goToolsBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        goToolsBtn.addActionListener(e -> switchView("tools"));
        emptyBtns.add(pickBtn);
        emptyBtns.add(openLibBtn);
        emptyBtns.add(goToolsBtn);

        emptyBox.add(iconLbl);
        emptyBox.add(Box.createVerticalStrut(10));
        emptyBox.add(mainMsg);
        emptyBox.add(Box.createVerticalStrut(6));
        emptyBox.add(subMsg);
        emptyBox.add(Box.createVerticalStrut(18));
        emptyBox.add(emptyBtns);
        previewEmptyCard.add(emptyBox);

        // Fallback text preview (for headless or non-JCEF runtimes)
        previewFallbackArea.setEditable(false);
        previewFallbackArea.setLineWrap(true);
        previewFallbackArea.setWrapStyleWord(true);
        previewFallbackArea.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        previewFallbackArea.setMargin(new Insets(16, 20, 16, 20));
        JScrollPane fbScroll = new JScrollPane(previewFallbackArea);
        fbScroll.setBorder(BorderFactory.createEmptyBorder());

        previewBrowserHost.setOpaque(false);

        previewBody.setOpaque(false);
        previewBody.add(previewEmptyCard, "empty");
        previewBody.add(previewBrowserHost, "browser");
        previewBody.add(fbScroll, "fallback");
        previewBodyCards.show(previewBody, "empty");

        previewView.add(previewBody, BorderLayout.CENTER);
    }

    void setFullscreen(boolean enable) {
        if (fullscreen == enable) return;
        fullscreen = enable;
        headerPanel.setVisible(!fullscreen);
        footerBar.setVisible(!fullscreen);
        fullscreenExitBar.setVisible(fullscreen);
        setBorder(fullscreen ? BorderFactory.createEmptyBorder() : new EmptyBorder(4, 4, 4, 4));
        cardSurface.setBorder(fullscreen ? BorderFactory.createEmptyBorder() : BorderFactory.createLineBorder(Desktop.BORDER, 1, true));
        if (fullscreen && activeFile != null) {
            fullscreenTitleLabel.setText("全屏专注模式 · " + activeFile.getFileName());
        } else {
            fullscreenTitleLabel.setText("Xmind 全屏专注模式");
        }
        if (network != null) network.refreshXmindChrome();
        revalidate();
        repaint();
        if (jcefBrowser != null) {
            javax.swing.Timer t = new javax.swing.Timer(80, ev -> {
                if (jcefBrowser != null) jcefBrowser.executeJavaScript("if (window.__loglensFitView) window.__loglensFitView();");
            });
            t.setRepeats(false);
            t.start();
        }
    }

    private void openInPopoutWindow() {
        if (lastPreviewHtml == null || !Files.isRegularFile(lastPreviewHtml)) {
            notifyUser("请先打开一个 .xmind 文件");
            return;
        }
        if (GraphicsEnvironment.isHeadless() || !JcefRuntime.isAvailable()) {
            openSystemPath(lastPreviewHtml);
            return;
        }
        String url = lastPreviewHtml.toUri().toString();
        String winTitle = "LogLens · Xmind 导图预览" + (activeFile != null ? " — " + activeFile.getFileName() : "");
        if (popoutFrame != null && popoutFrame.isDisplayable() && popoutBrowser != null) {
            popoutFrame.setTitle(winTitle);
            popoutBrowser.loadURL(url);
            popoutFrame.toFront();
            popoutFrame.requestFocus();
            return;
        }
        JcefRuntime.BrowserHandle handle = JcefRuntime.createBrowser(url, 1100, () -> SwingUtilities.invokeLater(() -> {
            if (popoutBrowser != null) {
                popoutBrowser.executeJavaScript("if (window.__loglensSetTheme) window.__loglensSetTheme(" + AppTheme.current().dark + ");");
            }
        }));
        if (handle == null) {
            openSystemPath(lastPreviewHtml);
            return;
        }
        popoutBrowser = handle;
        JFrame frame = new JFrame(winTitle);
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.setLayout(new BorderLayout());
        frame.add(handle.component(), BorderLayout.CENTER);
        frame.setSize(1360, 880);
        frame.setLocationRelativeTo(owner != null ? owner.frame : null);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                if (popoutBrowser != null) {
                    popoutBrowser.close();
                    popoutBrowser = null;
                }
                popoutFrame = null;
            }
        });
        popoutFrame = frame;
        frame.setVisible(true);
    }

    private void loadHtmlInPreview(Path htmlPath, String fallbackText) {
        lastPreviewHtml = htmlPath;
        previewFallbackArea.setText(fallbackText);
        previewFallbackArea.setCaretPosition(0);

        if (htmlPath == null || !Files.isRegularFile(htmlPath)) {
            previewBodyCards.show(previewBody, "fallback");
            return;
        }
        String url = htmlPath.toUri().toString();
        if (JcefRuntime.isAvailable() && (owner == null || !owner.qa)) {
            if (!jcefMounted || jcefBrowser == null) {
                jcefBrowser = JcefRuntime.createBrowser(url, 960, () -> SwingUtilities.invokeLater(() -> {
                    if (jcefBrowser != null) {
                        boolean dark = AppTheme.current().dark;
                        jcefBrowser.executeJavaScript("if (window.__loglensSetTheme) window.__loglensSetTheme(" + dark + ");");
                    }
                }));
                if (jcefBrowser != null) {
                    previewBrowserHost.removeAll();
                    previewBrowserHost.add(jcefBrowser.component(), BorderLayout.CENTER);
                    jcefMounted = true;
                }
            } else {
                jcefBrowser.loadURL(url);
            }
            if (jcefBrowser != null) {
                previewBodyCards.show(previewBody, "browser");
                jcefBrowser.setWindowVisibility("preview".equals(activeView) && isShowing());
                previewBrowserHost.revalidate();
                previewBrowserHost.repaint();
                return;
            }
        }
        previewBodyCards.show(previewBody, "fallback");
    }

    // ==================== View 2: Batch Toolbox (26 Features) ====================

    private void buildToolsView() {
        toolsView.setOpaque(false);

        // Compact 2-row I/O configuration bar
        ioBar.setLayout(new BoxLayout(ioBar, BoxLayout.Y_AXIS));
        ioBar.setOpaque(true);
        ioBar.setBorder(new EmptyBorder(10, 14, 10, 14));

        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(singleModeBtn);
        modeGroup.add(batchModeBtn);
        singleModeBtn.setFocusable(false);
        batchModeBtn.setFocusable(false);
        singleModeBtn.addActionListener(e -> { batchMode = false; styleModeToggle(); });
        batchModeBtn.addActionListener(e -> { batchMode = true; styleModeToggle(); });

        targetPathField.setName("xmind-target-path");
        targetPathField.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        targetPathField.putClientProperty("JTextField.placeholderText", "选择或直接拖入 .xmind 文件（或批处理文件夹）…");
        JButton pickFileBtn = new JButton("选择文件");
        JButton pickFolderBtn = new JButton("选择文件夹");
        pickFileBtn.setFocusable(false);
        pickFolderBtn.setFocusable(false);
        pickFileBtn.addActionListener(e -> chooseXmindFile());
        pickFolderBtn.addActionListener(e -> chooseBatchFolder());

        JPanel row1 = new JPanel(new BorderLayout(8, 0));
        row1.setOpaque(false);
        row1.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        JPanel modeWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        modeWrap.setOpaque(false);
        modeWrap.add(singleModeBtn);
        modeWrap.add(batchModeBtn);
        JPanel pickWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        pickWrap.setOpaque(false);
        pickWrap.add(pickFileBtn);
        pickWrap.add(pickFolderBtn);
        row1.add(modeWrap, BorderLayout.WEST);
        row1.add(targetPathField, BorderLayout.CENTER);
        row1.add(pickWrap, BorderLayout.EAST);

        JPanel row2 = new JPanel(new BorderLayout(8, 0));
        row2.setOpaque(false);
        row2.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        JLabel outLbl = new JLabel("输出目录");
        outLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        outLbl.setPreferredSize(new Dimension(60, 26));
        outputDirField.setName("xmind-output-dir");
        outputDirField.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        outputDirField.putClientProperty("JTextField.placeholderText", "留空默认输出至与源文件同目录（另存新文件，绝不覆盖原稿）");
        JButton chooseOutBtn = new JButton("更改目录");
        JButton resetOutBtn = new JButton("默认");
        chooseOutBtn.setFocusable(false);
        resetOutBtn.setFocusable(false);
        chooseOutBtn.addActionListener(e -> chooseOutputDir());
        resetOutBtn.addActionListener(e -> {
            outputDirField.setText("");
            saveOutputDirPref("");
        });
        recursiveCheck.setOpaque(false);
        autoOpenCheck.setOpaque(false);
        recursiveCheck.setFocusable(false);
        autoOpenCheck.setFocusable(false);
        toolFilterField.setName("xmind-tool-filter");
        toolFilterField.putClientProperty("JTextField.placeholderText", "筛选 26 项功能…");
        toolFilterField.setPreferredSize(new Dimension(150, 28));
        toolFilterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { rebuildToolsGrid(); }
            @Override public void removeUpdate(DocumentEvent e) { rebuildToolsGrid(); }
            @Override public void changedUpdate(DocumentEvent e) { rebuildToolsGrid(); }
        });

        JPanel row2Right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        row2Right.setOpaque(false);
        row2Right.add(chooseOutBtn);
        row2Right.add(resetOutBtn);
        row2Right.add(recursiveCheck);
        row2Right.add(autoOpenCheck);
        row2Right.add(toolFilterField);
        row2.add(outLbl, BorderLayout.WEST);
        row2.add(outputDirField, BorderLayout.CENTER);
        row2.add(row2Right, BorderLayout.EAST);

        ioBar.add(row1);
        ioBar.add(Box.createVerticalStrut(7));
        ioBar.add(row2);

        // Tools grid container (scrollable)
        toolsGridHost.setLayout(new BoxLayout(toolsGridHost, BoxLayout.Y_AXIS));
        toolsGridHost.setOpaque(false);
        toolsGridHost.setBorder(new EmptyBorder(10, 14, 14, 14));
        rebuildToolsGrid();

        JScrollPane toolsScroll = new JScrollPane(new TrackWidthWrapper(toolsGridHost));
        toolsScroll.setBorder(BorderFactory.createEmptyBorder());
        toolsScroll.setOpaque(false);
        toolsScroll.getViewport().setOpaque(false);
        toolsScroll.getVerticalScrollBar().setUnitIncrement(22);

        // Execution log drawer
        logDrawer.setOpaque(true);
        logDrawer.setPreferredSize(new Dimension(100, 132));
        JPanel logBar = new JPanel(new BorderLayout(8, 0));
        logBar.setOpaque(false);
        logBar.setBorder(new EmptyBorder(6, 14, 5, 14));
        JPanel logLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        logLeft.setOpaque(false);
        JLabel logTitle = new JLabel("执行日志");
        logTitle.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        logStatusPill.setName("xmind-log-status");
        logStatusPill.setOpaque(true);
        logStatusPill.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        logStatusPill.setBorder(new EmptyBorder(2, 9, 2, 9));
        logLeft.add(logTitle);
        logLeft.add(logStatusPill);

        JPanel logRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        logRight.setOpaque(false);
        for (JButton b : new JButton[]{openOutFileBtn, openOutDirBtn, clearLogBtn}) {
            b.setFocusable(false);
            b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            logRight.add(b);
        }
        openOutFileBtn.setEnabled(false);
        openOutDirBtn.setEnabled(false);
        openOutFileBtn.addActionListener(e -> { if (lastOutputPath != null) openSystemPath(lastOutputPath); });
        openOutDirBtn.addActionListener(e -> {
            if (lastOutputPath != null) {
                openSystemPath(Files.isDirectory(lastOutputPath) ? lastOutputPath : lastOutputPath.getParent());
            }
        });
        clearLogBtn.addActionListener(e -> logArea.setText(""));
        logBar.add(logLeft, BorderLayout.WEST);
        logBar.add(logRight, BorderLayout.EAST);

        logArea.setName("xmind-log-area");
        logArea.setEditable(false);
        logArea.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        logArea.setMargin(new Insets(6, 12, 6, 12));
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createEmptyBorder());
        logDrawer.add(logBar, BorderLayout.NORTH);
        logDrawer.add(logScroll, BorderLayout.CENTER);

        toolsView.add(ioBar, BorderLayout.NORTH);
        toolsView.add(toolsScroll, BorderLayout.CENTER);
        toolsView.add(logDrawer, BorderLayout.SOUTH);
    }

    private void rebuildToolsGrid() {
        toolsGridHost.removeAll();
        toolCardPanels.clear();
        toolCardsById.clear();
        String kw = toolFilterField.getText() == null ? "" : toolFilterField.getText().trim().toLowerCase(Locale.ROOT);

        addToolCategory("cases", "测试用例与平台导出", "点击卡片立即执行或配置参数 · 自动兼容单文件与文件夹批处理", new Color(0x25, 0x63, 0xEB), 5, kw);
        addToolCategory("clean", "批量编辑与无损清洗", "无损保留图片、样式与画布结构，自动另存新版本 .xmind", new Color(0x05, 0x96, 0x69), 5, kw);
        addToolCategory("export", "文档导出与安全加密", "纯跨平台内置引擎（含 OOXML Word/PPT 与 WinZip AES-256），Win/Mac 开箱即用", new Color(0x7C, 0x3A, 0xED), 5, kw);

        styleToolCards();
        toolsGridHost.revalidate();
        toolsGridHost.repaint();
    }

    private void addToolCategory(String catKey, String title, String subtitle, Color dotColor, int cols, String filterKw) {
        List<ToolSpec> matched = new ArrayList<>();
        for (ToolSpec t : TOOL_CATALOG) {
            if (!t.category.equals(catKey)) continue;
            if (!filterKw.isEmpty()) {
                String hay = (t.title + " " + t.subtitle + " " + t.id + " " + t.badge).toLowerCase(Locale.ROOT);
                if (!hay.contains(filterKw)) continue;
            }
            matched.add(t);
        }
        if (matched.isEmpty()) return;

        JPanel head = new JPanel(new BorderLayout(8, 0));
        head.setOpaque(false);
        head.setAlignmentX(LEFT_ALIGNMENT);
        head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.setOpaque(false);
        JLabel dot = new JLabel("■");
        dot.setForeground(dotColor);
        dot.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        JLabel titleLbl = new JLabel(title + " (" + matched.size() + ")");
        titleLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 13));
        left.add(dot);
        left.add(titleLbl);
        JLabel descLbl = new JLabel(subtitle);
        descLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        descLbl.setForeground(Desktop.MUTED);
        head.add(left, BorderLayout.WEST);
        head.add(descLbl, BorderLayout.EAST);

        JPanel grid = new JPanel(new GridLayout(0, cols, 8, 8));
        grid.setOpaque(false);
        grid.setAlignmentX(LEFT_ALIGNMENT);

        for (ToolSpec spec : matched) {
            JPanel card = createToolCard(spec, dotColor);
            toolCardPanels.add(card);
            toolCardsById.put(spec.id, card);
            grid.add(card);
        }

        toolsGridHost.add(head);
        toolsGridHost.add(Box.createVerticalStrut(6));
        toolsGridHost.add(grid);
        toolsGridHost.add(Box.createVerticalStrut(12));
    }

    private JPanel createToolCard(ToolSpec spec, Color accentColor) {
        JPanel card = new JPanel(new BorderLayout(4, 3));
        card.setName("xmind-tool-" + spec.id);
        card.setOpaque(true);
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
            new EmptyBorder(9, 10, 9, 10)));
        card.putClientProperty("xmind.accent", accentColor);

        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setOpaque(false);
        JLabel nameLbl = new JLabel(spec.title);
        nameLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        JLabel badgeLbl = new JLabel(spec.badge);
        badgeLbl.setOpaque(true);
        badgeLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 10));
        badgeLbl.setBorder(new EmptyBorder(2, 6, 2, 6));
        badgeLbl.putClientProperty("xmind.badgeAccent", accentColor);
        top.add(nameLbl, BorderLayout.CENTER);
        top.add(badgeLbl, BorderLayout.EAST);

        JLabel subLbl = new JLabel(spec.subtitle);
        subLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        subLbl.setForeground(Desktop.MUTED);

        card.add(top, BorderLayout.NORTH);
        card.add(subLbl, BorderLayout.SOUTH);

        MouseAdapter clicker = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                AppTheme.Spec t = AppTheme.current();
                card.setBackground(t.dark ? AppTheme.blend(t.panel, accentColor, 0.16f) : AppTheme.blend(Color.WHITE, accentColor, 0.06f));
                card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(accentColor, 1, true),
                    new EmptyBorder(9, 10, 9, 10)));
            }
            @Override public void mouseExited(MouseEvent e) {
                styleSingleToolCard(card);
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) runToolById(spec.id);
            }
        };
        card.addMouseListener(clicker);
        for (Component c : new Component[]{top, nameLbl, badgeLbl, subLbl}) c.addMouseListener(clicker);
        return card;
    }

    // ==================== View 3: Statistics & Version Diff ====================

    private void buildStatsView() {
        statsView.setOpaque(false);
        statsView.setBorder(new EmptyBorder(12, 14, 12, 14));

        // Left: KPI cards + module distribution + embedded links + text report
        JPanel leftCol = new JPanel();
        leftCol.setLayout(new BoxLayout(leftCol, BoxLayout.Y_AXIS));
        leftCol.setOpaque(false);

        kpiGrid.setOpaque(false);
        kpiGrid.setAlignmentX(LEFT_ALIGNMENT);
        kpiGrid.setMaximumSize(new Dimension(Integer.MAX_VALUE, 134));
        String[][] kpis = {
            {"total", "总节点数", "#2563EB"},
            {"leaves", "叶子用例", "#059669"},
            {"passed", "已通过 (通过率)", "#16A34A"},
            {"failed", "未通过 / 缺陷", "#DC2626"},
            {"exclam", "重点标记", "#D97706"},
            {"question", "待确认疑问", "#7C3AED"},
            {"images", "内嵌截图", "#0284C7"},
            {"links", "备注与外链", "#475569"}
        };
        for (String[] k : kpis) {
            JPanel box = new JPanel(new BorderLayout(0, 2));
            box.setOpaque(true);
            box.setName("xmind-kpi-" + k[0]);
            box.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
                new EmptyBorder(8, 10, 8, 10)));
            JLabel val = new JLabel("--");
            val.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 17));
            val.setForeground(Color.decode(k[2]));
            JLabel lbl = new JLabel(k[1]);
            lbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            lbl.setForeground(Desktop.MUTED);
            box.add(val, BorderLayout.CENTER);
            box.add(lbl, BorderLayout.SOUTH);
            kpiValues.put(k[0], val);
            kpiGrid.add(box);
        }
        leftCol.add(kpiGrid);
        leftCol.add(Box.createVerticalStrut(12));

        // Module distribution bars
        JLabel modHead = new JLabel("各模块用例分布");
        modHead.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 13));
        modHead.setAlignmentX(LEFT_ALIGNMENT);
        leftCol.add(modHead);
        leftCol.add(Box.createVerticalStrut(6));
        moduleBarsPanel.setLayout(new BoxLayout(moduleBarsPanel, BoxLayout.Y_AXIS));
        moduleBarsPanel.setOpaque(false);
        moduleBarsPanel.setAlignmentX(LEFT_ALIGNMENT);
        leftCol.add(moduleBarsPanel);
        leftCol.add(Box.createVerticalStrut(12));

        // Extracted links (open DingTalk/Feishu/Lanhu directly in Notes WebView!)
        JPanel linkHead = new JPanel(new BorderLayout());
        linkHead.setOpaque(false);
        linkHead.setAlignmentX(LEFT_ALIGNMENT);
        linkHead.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        JLabel linkTitle = new JLabel("导图外链（钉钉 / 飞书 / 蓝湖文档可直达随手笔记）");
        linkTitle.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        JPanel linkBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        linkBtns.setOpaque(false);
        JButton openInNotesBtn = new JButton("在随手笔记打开");
        JButton openInBrowserBtn = new JButton("浏览器打开");
        openInNotesBtn.setFocusable(false);
        openInBrowserBtn.setFocusable(false);
        openInNotesBtn.addActionListener(e -> openSelectedLink(true));
        openInBrowserBtn.addActionListener(e -> openSelectedLink(false));
        linkBtns.add(openInNotesBtn);
        linkBtns.add(openInBrowserBtn);
        linkHead.add(linkTitle, BorderLayout.WEST);
        linkHead.add(linkBtns, BorderLayout.EAST);
        leftCol.add(linkHead);
        leftCol.add(Box.createVerticalStrut(4));

        linksList.setVisibleRowCount(4);
        linksList.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        linksList.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) openSelectedLink(true);
            }
        });
        JScrollPane linksScroll = new JScrollPane(linksList);
        linksScroll.setAlignmentX(LEFT_ALIGNMENT);
        linksScroll.setPreferredSize(new Dimension(300, 92));
        linksScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 110));
        leftCol.add(linksScroll);
        leftCol.add(Box.createVerticalStrut(10));

        // Full stats report + copy
        JPanel repHead = new JPanel(new BorderLayout());
        repHead.setOpaque(false);
        repHead.setAlignmentX(LEFT_ALIGNMENT);
        repHead.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        JLabel repTitle = new JLabel("详细统计报告");
        repTitle.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        JButton copyRepBtn = new JButton("复制报告");
        copyRepBtn.setFocusable(false);
        copyRepBtn.addActionListener(e -> {
            if (!statsReportArea.getText().isEmpty()) {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(statsReportArea.getText()), null);
                notifyUser("已复制统计报告到剪贴板");
            }
        });
        JButton exportExecBtn = new JButton("导出测试执行日报 (.md)");
        exportExecBtn.setFocusable(false);
        exportExecBtn.addActionListener(e -> runToolById("exec_report"));
        JPanel repBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        repBtns.setOpaque(false);
        repBtns.add(exportExecBtn);
        repBtns.add(copyRepBtn);
        repHead.add(repTitle, BorderLayout.WEST);
        repHead.add(repBtns, BorderLayout.EAST);
        leftCol.add(repHead);
        leftCol.add(Box.createVerticalStrut(4));

        statsReportArea.setEditable(false);
        statsReportArea.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        statsReportArea.setRows(8);
        JScrollPane repScroll = new JScrollPane(statsReportArea);
        repScroll.setAlignmentX(LEFT_ALIGNMENT);
        leftCol.add(repScroll);

        JScrollPane leftScroll = new JScrollPane(new TrackWidthWrapper(leftCol));
        leftScroll.setBorder(BorderFactory.createEmptyBorder());
        leftScroll.setOpaque(false);
        leftScroll.getViewport().setOpaque(false);

        // Right: Interactive Version Diff
        JPanel rightCol = new JPanel(new BorderLayout(0, 8));
        rightCol.setOpaque(false);
        rightCol.setBorder(new EmptyBorder(0, 10, 0, 0));

        JPanel diffHeader = new JPanel();
        diffHeader.setLayout(new BoxLayout(diffHeader, BoxLayout.Y_AXIS));
        diffHeader.setOpaque(false);
        JLabel diffTitle = new JLabel("双版本对比 (Diff)");
        diffTitle.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 14));
        diffTitle.setAlignmentX(LEFT_ALIGNMENT);

        JPanel oldRow = new JPanel(new BorderLayout(6, 0));
        oldRow.setOpaque(false);
        oldRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        oldRow.setAlignmentX(LEFT_ALIGNMENT);
        JLabel oldLbl = new JLabel("旧版本");
        oldLbl.setPreferredSize(new Dimension(48, 26));
        diffOldField.putClientProperty("JTextField.placeholderText", "选择旧版 .xmind 文件…");
        JButton pickOldBtn = new JButton("选择");
        pickOldBtn.setFocusable(false);
        pickOldBtn.addActionListener(e -> pickFileInto(diffOldField, "选择旧版 .xmind 文件"));
        oldRow.add(oldLbl, BorderLayout.WEST);
        oldRow.add(diffOldField, BorderLayout.CENTER);
        oldRow.add(pickOldBtn, BorderLayout.EAST);

        JPanel newRow = new JPanel(new BorderLayout(6, 0));
        newRow.setOpaque(false);
        newRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        newRow.setAlignmentX(LEFT_ALIGNMENT);
        JLabel newLbl = new JLabel("新版本");
        newLbl.setPreferredSize(new Dimension(48, 26));
        diffNewField.putClientProperty("JTextField.placeholderText", "默认使用当前已打开的 .xmind…");
        JButton pickNewBtn = new JButton("选择");
        pickNewBtn.setFocusable(false);
        pickNewBtn.addActionListener(e -> pickFileInto(diffNewField, "选择新版 .xmind 文件"));
        newRow.add(newLbl, BorderLayout.WEST);
        newRow.add(diffNewField, BorderLayout.CENTER);
        newRow.add(pickNewBtn, BorderLayout.EAST);

        JPanel diffActionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        diffActionRow.setOpaque(false);
        diffActionRow.setAlignmentX(LEFT_ALIGNMENT);
        JButton runDiffBtn = new JButton("开始对比");
        runDiffBtn.setName("xmind-run-diff");
        runDiffBtn.setFocusable(false);
        runDiffBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        runDiffBtn.addActionListener(e -> executeInteractiveDiff());
        diffSaveCheck.setOpaque(false);
        diffSaveCheck.setFocusable(false);
        diffSummaryLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        diffActionRow.add(runDiffBtn);
        diffActionRow.add(diffSaveCheck);
        diffActionRow.add(diffSummaryLabel);

        diffHeader.add(diffTitle);
        diffHeader.add(Box.createVerticalStrut(6));
        diffHeader.add(oldRow);
        diffHeader.add(Box.createVerticalStrut(6));
        diffHeader.add(newRow);
        diffHeader.add(Box.createVerticalStrut(6));
        diffHeader.add(diffActionRow);

        diffTable.setRowHeight(26);
        diffTable.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        diffTable.getColumnModel().getColumn(0).setPreferredWidth(64);
        diffTable.getColumnModel().getColumn(0).setMaxWidth(80);
        diffTable.getColumnModel().getColumn(1).setPreferredWidth(260);
        diffTable.getColumnModel().getColumn(2).setPreferredWidth(180);
        diffTable.getColumnModel().getColumn(0).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, sel, foc, r, c);
                l.setHorizontalAlignment(SwingConstants.CENTER);
                String s = Objects.toString(v, "");
                if (!sel) {
                    if (s.startsWith("+")) l.setForeground(new Color(0x16, 0xA3, 0x4A));
                    else if (s.startsWith("-")) l.setForeground(new Color(0xDC, 0x26, 0x26));
                    else if (s.startsWith("~")) l.setForeground(new Color(0xD9, 0x77, 0x06));
                }
                return l;
            }
        });

        rightCol.add(diffHeader, BorderLayout.NORTH);
        rightCol.add(new JScrollPane(diffTable), BorderLayout.CENTER);

        JSplitPane split = NetworkWorkspace.split(JSplitPane.HORIZONTAL_SPLIT, leftScroll, rightCol, 0.54);
        split.setBorder(BorderFactory.createEmptyBorder());
        statsView.add(split, BorderLayout.CENTER);
    }

    // ==================== View 4: Library & Cross-File Full-Text Search ====================

    private void buildLibraryView() {
        libraryView.setOpaque(false);
        libraryView.setBorder(new EmptyBorder(10, 14, 10, 14));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);

        JPanel r1 = new JPanel(new BorderLayout(8, 0));
        r1.setOpaque(false);
        r1.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        JLabel dirLbl = new JLabel("用例库目录");
        dirLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        libraryDirField.setName("xmind-library-dir");
        libraryDirField.putClientProperty("JTextField.placeholderText", "例如 D:\\测试用例（递归扫描全部子目录 .xmind）");
        JButton pickLibBtn = new JButton("切换目录…");
        JButton scanLibBtn = new JButton("刷新目录");
        pickLibBtn.setFocusable(false);
        scanLibBtn.setFocusable(false);
        pickLibBtn.addActionListener(e -> chooseLibraryDir());
        scanLibBtn.addActionListener(e -> {
            String d = libraryDirField.getText().trim();
            if (!d.isEmpty()) refreshLibraryAsync(Paths.get(d));
        });
        JPanel r1Btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        r1Btns.setOpaque(false);
        r1Btns.add(pickLibBtn);
        r1Btns.add(scanLibBtn);
        r1.add(dirLbl, BorderLayout.WEST);
        r1.add(libraryDirField, BorderLayout.CENTER);
        r1.add(r1Btns, BorderLayout.EAST);

        JPanel r2 = new JPanel(new BorderLayout(8, 0));
        r2.setOpaque(false);
        r2.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        JLabel qLbl = new JLabel("跨文件检索");
        qLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        libraryQueryField.setName("xmind-library-query");
        libraryQueryField.putClientProperty("JTextField.placeholderText", "输入关键词（空格分隔多词，如 TopOn 插屏、mcds_enable、埋点）按回车全局检索全部 .xmind…");
        libraryQueryField.addActionListener(e -> runLibrarySearch());
        JButton searchBtn = new JButton("全局检索");
        searchBtn.setName("xmind-library-search-btn");
        searchBtn.setFocusable(false);
        searchBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        searchBtn.addActionListener(e -> runLibrarySearch());
        r2.add(qLbl, BorderLayout.WEST);
        r2.add(libraryQueryField, BorderLayout.CENTER);
        r2.add(searchBtn, BorderLayout.EAST);

        libraryStatusLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        libraryStatusLabel.setForeground(Desktop.MUTED);
        libraryStatusLabel.setAlignmentX(LEFT_ALIGNMENT);

        top.add(r1);
        top.add(Box.createVerticalStrut(7));
        top.add(r2);
        top.add(Box.createVerticalStrut(6));
        top.add(libraryStatusLabel);
        top.add(Box.createVerticalStrut(6));

        // Left: library files list
        JPanel leftFiles = new JPanel(new BorderLayout(0, 6));
        leftFiles.setOpaque(false);
        libraryFileFilter.putClientProperty("JTextField.placeholderText", "按文件名快速筛选…");
        libraryFileFilter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { filterLibraryFileList(); }
            @Override public void removeUpdate(DocumentEvent e) { filterLibraryFileList(); }
            @Override public void changedUpdate(DocumentEvent e) { filterLibraryFileList(); }
        });
        libraryFileList.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        libraryFileList.setFixedCellHeight(26);
        libraryFileList.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int idx = libraryFileList.getSelectedIndex();
                    if (idx >= 0 && idx < libraryFilteredFiles.size()) {
                        String p = Objects.toString(libraryFilteredFiles.get(idx).get("path"), "");
                        if (!p.isEmpty()) {
                            openXmindFile(Paths.get(p), false);
                            switchView("preview");
                        }
                    }
                }
            }
        });
        leftFiles.add(libraryFileFilter, BorderLayout.NORTH);
        leftFiles.add(new JScrollPane(libraryFileList), BorderLayout.CENTER);

        // Right: full-text search hits table
        searchHitsTable.setName("xmind-search-hits");
        searchHitsTable.setRowHeight(26);
        searchHitsTable.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        searchHitsTable.getColumnModel().getColumn(0).setPreferredWidth(190);
        searchHitsTable.getColumnModel().getColumn(1).setPreferredWidth(320);
        searchHitsTable.getColumnModel().getColumn(2).setPreferredWidth(60);
        searchHitsTable.getColumnModel().getColumn(2).setMaxWidth(76);
        searchHitsTable.getColumnModel().getColumn(3).setPreferredWidth(180);
        searchHitsTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int row = searchHitsTable.getSelectedRow();
                    if (row >= 0 && row < searchHitsData.size()) {
                        String p = Objects.toString(searchHitsData.get(row).get("file"), "");
                        if (!p.isEmpty()) {
                            openXmindFile(Paths.get(p), false);
                            switchView("preview");
                        }
                    }
                }
            }
        });

        JSplitPane libSplit = NetworkWorkspace.split(JSplitPane.HORIZONTAL_SPLIT, leftFiles, new JScrollPane(searchHitsTable), 0.34);
        libSplit.setBorder(BorderFactory.createEmptyBorder());
        libraryView.add(top, BorderLayout.NORTH);
        libraryView.add(libSplit, BorderLayout.CENTER);
    }

    // ==================== Core File Opening & Inspect ====================

    void openExternalFile(Path file) {
        if (file == null || !Files.isRegularFile(file)) return;
        openXmindFile(file, false);
        switchView("preview");
    }

    void openXmindFile(Path file, boolean forceRefresh) {
        if (file == null) return;
        Path norm = file.toAbsolutePath().normalize();
        if (!Files.isRegularFile(norm)) {
            notifyUser("找不到文件：" + norm);
            return;
        }
        activeFile = norm;
        targetPathField.setText(norm.toString());
        diffNewField.setText(norm.toString());
        batchMode = false;
        singleModeBtn.setSelected(true);
        styleModeToggle();
        addRecentFile(norm.toString());

        footerLeft.setText("正在解析 " + norm.getFileName() + " …");
        setLogStatus("正在解析 " + norm.getFileName() + " …", false);

        Path previewDir = StoragePaths.scratches().resolve("xmind-preview");
        final boolean isDark = AppTheme.current().dark;
        owner.work.submit(() -> {
            try {
                Files.createDirectories(previewDir);
                String safeKey = Integer.toHexString(norm.toString().hashCode());
                Path htmlOut = previewDir.resolve("preview-" + safeKey + ".html");
                Map<String, Object> info = XmindBridge.inspect(norm, htmlOut, isDark);
                SwingUtilities.invokeLater(() -> applyInspectResult(norm, info));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    footerLeft.setText("解析失败：" + ex.getMessage());
                    setLogStatus("解析失败：" + ex.getMessage(), true);
                    appendLog("[错误] 解析 " + norm.getFileName() + " 失败：" + ex.getMessage());
                });
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void applyInspectResult(Path file, Map<String, Object> info) {
        lastInspect = info;
        int total = intVal(info.get("totalNodes"));
        int leaves = intVal(info.get("leafCount"));
        int imgs = intVal(info.get("imagesCount"));
        int sums = intVal(info.get("summariesCount"));
        int exclam = intVal(info.get("exclamCount"));
        int question = intVal(info.get("questionCount"));
        int passed = intVal(info.get("passedCount"));
        int failed = intVal(info.get("failedCount"));
        int notes = intVal(info.get("notesCount"));
        int hrefs = intVal(info.get("hrefsCount"));
        boolean legacy = Boolean.TRUE.equals(info.get("legacyFormat"));
        Object prObj = info.get("passRate");
        String passRateStr = prObj instanceof Number ? (prObj.toString() + "%") : "0%";

        StringBuilder meta = new StringBuilder();
        meta.append("全屏专注模式 · ").append(file.getFileName());
        if (legacy) meta.append(" [旧版 Xmind 8 XML]");
        meta.append(" · ").append(total).append(" 节点 / ").append(leaves).append(" 叶子");
        if (imgs > 0) meta.append(" · ").append(imgs).append(" 图");
        if (sums > 0) meta.append(" · ").append(sums).append(" 概要");
        if (exclam > 0) meta.append(" · ").append(exclam).append(" 重点");
        if (failed > 0) meta.append(" · ").append(failed).append(" 未通过");
        fullscreenTitleLabel.setText(meta.toString());

        // Populate KPI cards
        setKpi("total", String.valueOf(total));
        setKpi("leaves", String.valueOf(leaves));
        setKpi("passed", passed + " (" + passRateStr + ")");
        setKpi("failed", String.valueOf(failed));
        setKpi("exclam", String.valueOf(exclam));
        setKpi("question", String.valueOf(question));
        setKpi("images", String.valueOf(imgs));
        setKpi("links", notes + " 备注 / " + hrefs + " 链");

        // Module distribution bars
        moduleBarsPanel.removeAll();
        Object modsObj = info.get("modules");
        if (modsObj instanceof List) {
            List<?> mods = (List<?>) modsObj;
            int maxCnt = 1;
            for (Object o : mods) {
                if (o instanceof Map) maxCnt = Math.max(maxCnt, intVal(((Map<?, ?>) o).get("count")));
            }
            int limit = Math.min(mods.size(), 10);
            for (int i = 0; i < limit; i++) {
                Object o = mods.get(i);
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                String mName = Objects.toString(m.get("name"), "");
                int cnt = intVal(m.get("count"));
                int pct = leaves > 0 ? Math.round(cnt * 100f / leaves) : 0;
                JPanel row = new JPanel(new BorderLayout(8, 2));
                row.setOpaque(false);
                row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
                row.setAlignmentX(LEFT_ALIGNMENT);
                JLabel lbl = new JLabel(mName);
                lbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
                lbl.setPreferredSize(new Dimension(170, 20));
                JProgressBar bar = new JProgressBar(0, maxCnt);
                bar.setValue(cnt);
                bar.setStringPainted(true);
                bar.setString(cnt + " (" + pct + "%)");
                bar.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
                row.add(lbl, BorderLayout.WEST);
                row.add(bar, BorderLayout.CENTER);
                moduleBarsPanel.add(row);
                moduleBarsPanel.add(Box.createVerticalStrut(4));
            }
        }
        moduleBarsPanel.revalidate();
        moduleBarsPanel.repaint();

        // Links
        linksListModel.clear();
        extractedLinks.clear();
        Object linksObj = info.get("links");
        if (linksObj instanceof List) {
            for (Object o : (List<?>) linksObj) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> lm = (Map<?, ?>) o;
                String lt = Objects.toString(lm.get("title"), "");
                String lu = Objects.toString(lm.get("url"), "");
                if (!lu.isEmpty()) {
                    extractedLinks.add(new String[]{lt, lu});
                    linksListModel.addElement((lt.isEmpty() || lt.equals(lu)) ? lu : (lt + "  —  " + lu));
                }
            }
        }
        if (extractedLinks.isEmpty()) {
            linksListModel.addElement("（当前导图未包含 http/https 外部链接）");
        }

        // Report text
        String reportText = Objects.toString(info.get("statsText"), "");
        statsReportArea.setText(reportText);
        statsReportArea.setCaretPosition(0);

        // Preview HTML
        String htmlPathStr = Objects.toString(info.get("previewHtmlPath"), "");
        Path htmlPath = htmlPathStr.isEmpty() ? null : Paths.get(htmlPathStr);
        loadHtmlInPreview(htmlPath, reportText);

        footerLeft.setText("已加载：" + file.getFileName() + " · " + total + " 节点 · " + imgs + " 张内嵌图" + (legacy ? " · 已自动兼容旧版 XML" : ""));
        setLogStatus("已加载：" + file.getFileName() + "（" + leaves + " 条叶子用例）", false);
        appendLog("[预览] 已解析 " + file.getFileName() + "（" + total + " 节点、" + leaves + " 叶子、" + imgs + " 图、" + sums + " 概要）");
        if (owner != null && owner.workspace != null) {
            owner.workspace.toolActivity.add("xmind", "打开 Xmind · " + file.getFileName(), "完成");
        }
    }

    // ==================== LogLens Synergies (Checklist & Notes) ====================

    private void importIntoChecklist() {
        if (activeFile == null || !Files.isRegularFile(activeFile)) {
            notifyUser("请先打开一个 .xmind 文件");
            return;
        }
        String[] options = {"导入全部叶子用例", "仅导入 P1 冒烟用例", "仅导入 ⚠ 重点标记用例", "取消"};
        int choice = JOptionPane.showOptionDialog(
            this,
            "选择要从「" + activeFile.getFileName() + "」导入到 LogLens 测试清单的范围：",
            "导入到测试清单",
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.QUESTION_MESSAGE,
            null,
            options,
            options[0]
        );
        if (choice < 0 || choice == 3) return;
        List<String> prios = choice == 1 ? Collections.singletonList("P1") : Collections.emptyList();
        boolean onlyExclam = (choice == 2);

        setLogStatus("正在提取用例并导入测试清单…", false);
        owner.work.submit(() -> {
            try {
                Map<String, Object> res = XmindBridge.exportChecklist(activeFile, prios, onlyExclam);
                SwingUtilities.invokeLater(() -> applyChecklistImport(res));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    setLogStatus("导入测试清单失败：" + ex.getMessage(), true);
                    appendLog("[错误] 导入测试清单失败：" + ex.getMessage());
                });
            }
        });
    }

    @SuppressWarnings("unchecked")
    void applyChecklistImport(Map<String, Object> res) {
        Object itemsObj = res.get("items");
        if (!(itemsObj instanceof List) || ((List<?>) itemsObj).isEmpty()) {
            notifyUser("未匹配到可导入的叶子用例（可尝试选择「导入全部叶子用例」）");
            return;
        }
        String name = Objects.toString(res.get("checklistName"), activeFile != null ? activeFile.getFileName().toString() : "Xmind 用例");
        TestChecklistWorkspace cl = network.ensureChecklistPage();
        TestChecklistWorkspace.Checklist list = new TestChecklistWorkspace.Checklist(name);
        for (Object o : (List<?>) itemsObj) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            TestChecklistWorkspace.Item item = new TestChecklistWorkspace.Item(
                Objects.toString(m.get("category"), "默认分组"),
                Objects.toString(m.get("title"), ""),
                Objects.toString(m.get("description"), ""),
                Objects.toString(m.get("query"), "")
            );
            item.done = Boolean.TRUE.equals(m.get("done"));
            item.note = Objects.toString(m.get("note"), "");
            list.items.add(item);
        }
        cl.checklists.add(list);
        cl.activeIndex = cl.checklists.size() - 1;
        cl.activeCategory = "ALL";
        cl.rebuildContent();
        cl.saveState();
        appendLog("[联动] 已导入 " + list.items.size() + " 条用例到测试清单「" + name + "」");
        if (owner != null && owner.workspace != null) {
            owner.workspace.toolActivity.add("xmind", "导入测试清单 · " + name + " (" + list.items.size() + " 条)", "完成");
            owner.workspace.showNetwork("checklist");
        }
        notifyUser("已将 " + list.items.size() + " 条 Xmind 用例导入测试清单「" + name + "」");
    }

    private void importIntoNotes() {
        if (activeFile == null || !Files.isRegularFile(activeFile)) {
            notifyUser("请先打开一个 .xmind 文件");
            return;
        }
        setLogStatus("正在转换大纲并导入随手笔记…", false);
        owner.work.submit(() -> {
            try {
                Map<String, Object> res = XmindBridge.exportNotes(activeFile);
                SwingUtilities.invokeLater(() -> applyNotesImport(res));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    setLogStatus("导入随手笔记失败：" + ex.getMessage(), true);
                    appendLog("[错误] 导入随手笔记失败：" + ex.getMessage());
                });
            }
        });
    }

    void applyNotesImport(Map<String, Object> res) {
        String title = Objects.toString(res.get("title"), "Xmind 大纲笔记");
        String md = Objects.toString(res.get("markdown"), "");
        if (md.trim().isEmpty()) {
            notifyUser("导图内容为空，未生成笔记");
            return;
        }
        RichNotesWorkspace notes = network.ensureNotesPage();
        notes.createNewNote(title, md);
        appendLog("[联动] 已将「" + title + "」完整大纲与备注导入随手笔记");
        if (owner != null && owner.workspace != null) {
            owner.workspace.toolActivity.add("xmind", "导入随手笔记 · " + title, "完成");
            owner.workspace.showNetwork("notes");
        }
        notifyUser("已将 Xmind 大纲导入随手笔记：" + title);
    }

    private void openSelectedLink(boolean inNotes) {
        int idx = linksList.getSelectedIndex();
        if (idx < 0 || idx >= extractedLinks.size()) {
            notifyUser("请先在列表中选中一条外部链接");
            return;
        }
        String title = extractedLinks.get(idx)[0];
        String url = extractedLinks.get(idx)[1];
        if (inNotes) {
            RichNotesWorkspace notes = network.ensureNotesPage();
            notes.openWebDoc(url, title);
            if (owner != null && owner.workspace != null) owner.workspace.showNetwork("notes");
        } else {
            try {
                java.awt.Desktop.getDesktop().browse(new java.net.URI(url));
            } catch (Exception ex) {
                notifyUser("无法在浏览器打开链接：" + ex.getMessage());
            }
        }
    }

    // ==================== Execute All 26 Features ====================

    private void runToolById(String toolId) {
        if ("diff".equals(toolId)) {
            switchView("stats");
            if (activeFile != null && diffNewField.getText().trim().isEmpty()) {
                diffNewField.setText(activeFile.toString());
            }
            return;
        }

        Map<String, Object> params = new LinkedHashMap<>();
        String feature = toolId;
        String target = targetPathField.getText().trim();

        if ("merge".equals(toolId)) {
            JFileChooser fc = new JFileChooser(defaultBrowseDir());
            fc.setDialogTitle("选择要合并的多个 .xmind 文件（按住 Ctrl 多选）");
            fc.setMultiSelectionEnabled(true);
            fc.setFileFilter(new FileNameExtensionFilter("Xmind 文件 (*.xmind)", "xmind"));
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
            File[] selected = fc.getSelectedFiles();
            if (selected == null || selected.length < 2) {
                notifyUser("合并至少需要选择 2 个 .xmind 文件");
                return;
            }
            List<String> paths = new ArrayList<>();
            for (File f : selected) paths.add(f.getAbsolutePath());
            String[] modes = {"各自保留为独立画布（推荐）", "合并到同一中心主题下"};
            int m = JOptionPane.showOptionDialog(this, "选择合并方式（已选 " + paths.size() + " 个文件）：", "合并多个 Xmind",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, modes, modes[0]);
            if (m < 0) return;
            params.put("paths", paths);
            params.put("mode", m == 1 ? "single_root" : "sheets");
            executeFeatureAsync("merge", "", false, params);
            return;
        }

        if ("excel_to_xmind".equals(toolId)) {
            JFileChooser fc = new JFileChooser(defaultBrowseDir());
            fc.setDialogTitle("选择要转为 Xmind 的 Excel / CSV 文件");
            fc.setFileFilter(new FileNameExtensionFilter("Excel / CSV 文件 (*.xlsx, *.csv)", "xlsx", "csv"));
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || fc.getSelectedFile() == null) return;
            int cb = JOptionPane.showConfirmDialog(this, "是否自动为所有叶子用例添加待办复选框？", "Excel/CSV 转 Xmind", JOptionPane.YES_NO_OPTION);
            params.put("addCheckbox", cb == JOptionPane.YES_OPTION);
            executeFeatureAsync("excel_to_xmind", fc.getSelectedFile().getAbsolutePath(), false, params);
            return;
        }

        if ("decrypt".equals(toolId)) {
            JFileChooser fc = new JFileChooser(defaultBrowseDir());
            fc.setDialogTitle("选择 AES-256 加密的 .zip 压缩包");
            fc.setFileFilter(new FileNameExtensionFilter("ZIP 压缩包 (*.zip)", "zip"));
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || fc.getSelectedFile() == null) return;
            String pwd = promptPassword("输入解密密码");
            if (pwd == null) return;
            params.put("password", pwd);
            executeFeatureAsync("decrypt", fc.getSelectedFile().getAbsolutePath(), false, params);
            return;
        }

        if (target.isEmpty()) {
            notifyUser("请先在上方选择目标 .xmind 文件（或批处理文件夹）");
            return;
        }

        // Feature-specific concise parameter dialogs
        switch (toolId) {
            case "filter_priority": {
                String p = JOptionPane.showInputDialog(this, "输入要保留的优先级（逗号分隔，如 P1,P2；留空则按标签筛选）：", "P1");
                if (p == null) return;
                String lb = JOptionPane.showInputDialog(this, "可选：按标签筛选（逗号分隔，留空不限）：", "");
                if (lb == null) return;
                params.put("priorities", splitList(p));
                params.put("labels", splitList(lb));
                break;
            }
            case "add_checkbox": {
                int opt = JOptionPane.showConfirmDialog(this, "是否仅给叶子用例节点添加复选框？（选「否」则所有节点都加）", "批量添加复选框", JOptionPane.YES_NO_CANCEL_OPTION);
                if (opt == JOptionPane.CANCEL_OPTION || opt == JOptionPane.CLOSED_OPTION) return;
                params.put("onlyLeaves", opt == JOptionPane.YES_OPTION);
                params.put("status", "todo");
                break;
            }
            case "set_priority": {
                JTextField targetP = new JTextField("P1");
                JTextField kwField = new JTextField();
                JTextField oldPField = new JTextField();
                JCheckBox regexChk = new JCheckBox("使用正则表达式");
                JCheckBox leavesChk = new JCheckBox("仅作用叶子节点", true);
                JCheckBox unlabChk = new JCheckBox("仅作用未标注优先级的节点", false);
                JPanel form = formPanel(
                    "目标优先级（P1~P9，或填 clear 清除）：", targetP,
                    "标题关键词过滤（留空匹配全部）：", kwField,
                    "可选：仅替换原优先级（如 P2）：", oldPField,
                    regexChk, leavesChk, unlabChk
                );
                if (JOptionPane.showConfirmDialog(this, form, "批量标注/调整优先级", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
                params.put("targetPriority", targetP.getText().trim());
                params.put("keyword", kwField.getText());
                params.put("matchOldPriority", oldPField.getText().trim());
                params.put("useRegex", regexChk.isSelected());
                params.put("onlyLeaves", leavesChk.isSelected());
                params.put("onlyUnlabeled", unlabChk.isSelected());
                break;
            }
            case "labels": {
                JComboBox<String> modeBox = new JComboBox<>(new String[]{"添加标签 (add)", "移除标签 (remove)", "清空全部标签 (clear)"});
                JTextField lbField = new JTextField();
                JTextField kwField = new JTextField();
                JCheckBox leavesChk = new JCheckBox("仅作用叶子节点", false);
                JPanel form = formPanel("操作模式：", modeBox, "标签名称：", lbField, "标题关键词过滤（留空全部）：", kwField, leavesChk);
                if (JOptionPane.showConfirmDialog(this, form, "批量添加/移除标签", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
                String mode = modeBox.getSelectedIndex() == 0 ? "add" : (modeBox.getSelectedIndex() == 1 ? "remove" : "clear");
                params.put("mode", mode);
                params.put("label", lbField.getText().trim());
                params.put("keyword", kwField.getText());
                params.put("onlyLeaves", leavesChk.isSelected());
                break;
            }
            case "find_replace": {
                JTextField findF = new JTextField();
                JTextField replF = new JTextField();
                JCheckBox regexChk = new JCheckBox("使用正则表达式");
                JCheckBox noteChk = new JCheckBox("同时替换节点备注", true);
                JPanel form = formPanel("查找内容：", findF, "替换为：", replF, regexChk, noteChk);
                if (JOptionPane.showConfirmDialog(this, form, "批量查找替换", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
                if (findF.getText().isEmpty()) { notifyUser("查找内容不能为空"); return; }
                params.put("findText", findF.getText());
                params.put("replaceText", replF.getText());
                params.put("useRegex", regexChk.isSelected());
                params.put("includeNotes", noteChk.isSelected());
                break;
            }
            case "strip_prefix": {
                JTextField prefF = new JTextField("【补充】,【新增】,【优化】");
                JCheckBox numChk = new JCheckBox("同时移除开头数字编号（如 1. / 2、）", true);
                JPanel form = formPanel("要移除的前缀（逗号分隔）：", prefF, numChk);
                if (JOptionPane.showConfirmDialog(this, form, "批量去除前缀", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
                params.put("prefixes", splitList(prefF.getText()));
                params.put("stripLeadingNumbers", numChk.isSelected());
                break;
            }
            case "fold_expand":
                feature = "fold";
                params.put("action", "expand");
                break;
            case "fold_collapse":
                feature = "fold";
                params.put("action", "fold");
                params.put("foldMinDepth", 1);
                break;
            case "extract_notes": {
                String[] fmts = {"Markdown (.md)", "CSV (.csv)"};
                int f = JOptionPane.showOptionDialog(this, "选择备注与外链导出格式：", "提取备注与外链",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, fmts, fmts[0]);
                if (f < 0) return;
                params.put("format", f == 1 ? "csv" : "md");
                break;
            }
            case "to_markdown": {
                String[] styles = {"标题层级模式（推荐）", "纯无序列表模式"};
                int s = JOptionPane.showOptionDialog(this, "选择 Markdown 排版风格：", "导出 Markdown",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, styles, styles[0]);
                if (s < 0) return;
                params.put("style", s == 1 ? "list" : "heading");
                break;
            }
            case "encrypt": {
                String pwd = promptPassword("设置 AES-256 加密密码（请牢记，丢失不可找回）");
                if (pwd == null) return;
                params.put("password", pwd);
                break;
            }
            default:
                break;
        }

        executeFeatureAsync(feature, target, batchMode, params);
    }

    private void executeFeatureAsync(String feature, String target, boolean isBatch, Map<String, Object> params) {
        String customOut = outputDirField.getText().trim();
        final String resolvedOut = customOut.isEmpty() && StoragePaths.isCustomWorkspaceDir("xmind")
            ? StoragePaths.xmindDir().toString()
            : customOut;
        final boolean recursive = recursiveCheck.isSelected();
        final boolean autoOpen = autoOpenCheck.isSelected();

        setLogStatus("正在执行 " + feature + " …", false);
        appendLog("[执行] 开始执行：" + feature + (isBatch ? "（文件夹批处理）" : ""));
        long startMs = System.currentTimeMillis();

        owner.work.submit(() -> {
            try {
                Map<String, Object> res = XmindBridge.runFeature(feature, target, resolvedOut, isBatch, recursive, params);
                long cost = System.currentTimeMillis() - startMs;
                SwingUtilities.invokeLater(() -> {
                    String msg = Objects.toString(res.get("message"), "执行完成");
                    String outStr = Objects.toString(res.get("outputPath"), "");
                    if (!outStr.isEmpty()) {
                        lastOutputPath = Paths.get(outStr);
                        openOutFileBtn.setEnabled(true);
                        openOutDirBtn.setEnabled(true);
                    }
                    setLogStatus("已完成：" + msg, false);
                    appendLog("[成功] " + msg + "（耗时 " + String.format(Locale.ROOT, "%.2fs", cost / 1000.0) + "）");
                    if (!outStr.isEmpty()) appendLog("       输出路径 → " + outStr);
                    if (autoOpen && lastOutputPath != null && Files.exists(lastOutputPath)) {
                        openSystemPath(lastOutputPath);
                    }
                    if (owner != null && owner.workspace != null) {
                        owner.workspace.toolActivity.add("xmind", "Xmind 批处理 · " + feature, "完成");
                    }
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    setLogStatus("执行失败：" + ex.getMessage(), true);
                    appendLog("[错误] " + ex.getMessage());
                });
            }
        });
    }

    private void executeInteractiveDiff() {
        String oldStr = diffOldField.getText().trim();
        String newStr = diffNewField.getText().trim();
        if (oldStr.isEmpty() || newStr.isEmpty()) {
            notifyUser("请分别选择旧版本和新版本的 .xmind 文件");
            return;
        }
        String outDir = outputDirField.getText().trim();
        boolean saveReport = diffSaveCheck.isSelected();
        diffSummaryLabel.setText("正在对比两个版本…");

        owner.work.submit(() -> {
            try {
                Map<String, Object> res = XmindBridge.diffData(Paths.get(oldStr), Paths.get(newStr), outDir, saveReport);
                SwingUtilities.invokeLater(() -> applyDiffResult(res));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    diffSummaryLabel.setText("对比失败：" + ex.getMessage());
                    appendLog("[错误] 版本对比失败：" + ex.getMessage());
                });
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void applyDiffResult(Map<String, Object> res) {
        diffTableModel.setRowCount(0);
        if (res.get("added") instanceof List) {
            for (Object o : (List<?>) res.get("added")) {
                diffTableModel.addRow(new Object[]{"+ 新增", Objects.toString(o, ""), "新版新增用例"});
            }
        }
        if (res.get("removed") instanceof List) {
            for (Object o : (List<?>) res.get("removed")) {
                diffTableModel.addRow(new Object[]{"- 删除", Objects.toString(o, ""), "旧版用例已移除"});
            }
        }
        if (res.get("modified") instanceof List) {
            for (Object o : (List<?>) res.get("modified")) {
                if (o instanceof Map) {
                    Map<?, ?> m = (Map<?, ?>) o;
                    diffTableModel.addRow(new Object[]{"~ 变更", Objects.toString(m.get("path"), ""), Objects.toString(m.get("detail"), "")});
                }
            }
        }
        String msg = Objects.toString(res.get("message"), "对比完成");
        diffSummaryLabel.setText(msg);
        String rp = Objects.toString(res.get("reportPath"), "");
        if (!rp.isEmpty()) {
            lastOutputPath = Paths.get(rp);
            openOutFileBtn.setEnabled(true);
            openOutDirBtn.setEnabled(true);
        }
        appendLog("[Diff] " + msg);
    }

    // ==================== Library Browse & Cross-File Search ====================

    void refreshLibraryAsync(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            libraryStatusLabel.setText("目录不存在：" + dir);
            return;
        }
        libraryStatusLabel.setText("正在扫描用例库目录 " + dir + " …");
        owner.work.submit(() -> {
            try {
                Map<String, Object> res = XmindBridge.listLibrary(dir);
                SwingUtilities.invokeLater(() -> applyLibraryList(res));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> libraryStatusLabel.setText("扫描失败：" + ex.getMessage()));
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void applyLibraryList(Map<String, Object> res) {
        libraryAllFiles.clear();
        if (res.get("files") instanceof List) {
            for (Object o : (List<?>) res.get("files")) {
                if (o instanceof Map) libraryAllFiles.add((Map<String, Object>) o);
            }
        }
        filterLibraryFileList();
        libraryStatusLabel.setText("已扫描用例库：共发现 " + libraryAllFiles.size() + " 个 .xmind 文件（双击任意文件直接进入交互预览）");
    }

    private void filterLibraryFileList() {
        String kw = libraryFileFilter.getText() == null ? "" : libraryFileFilter.getText().trim().toLowerCase(Locale.ROOT);
        libraryListModel.clear();
        libraryFilteredFiles.clear();
        for (Map<String, Object> f : libraryAllFiles) {
            String rel = Objects.toString(f.get("relative"), Objects.toString(f.get("name"), ""));
            if (kw.isEmpty() || rel.toLowerCase(Locale.ROOT).contains(kw)) {
                libraryFilteredFiles.add(f);
                libraryListModel.addElement(rel);
            }
        }
    }

    private void runLibrarySearch() {
        String dirStr = libraryDirField.getText().trim();
        String query = libraryQueryField.getText().trim();
        if (dirStr.isEmpty() || !Files.isDirectory(Paths.get(dirStr))) {
            notifyUser("请先选择一个有效的用例库目录");
            return;
        }
        if (query.isEmpty()) {
            notifyUser("请输入要检索的关键词");
            return;
        }
        libraryStatusLabel.setText("正在全库检索「" + query + "」…");
        owner.work.submit(() -> {
            try {
                Map<String, Object> res = XmindBridge.searchLibrary(Paths.get(dirStr), query);
                SwingUtilities.invokeLater(() -> applySearchHits(query, res));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> libraryStatusLabel.setText("检索失败：" + ex.getMessage()));
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void applySearchHits(String query, Map<String, Object> res) {
        searchHitsModel.setRowCount(0);
        searchHitsData.clear();
        if (res.get("hits") instanceof List) {
            for (Object o : (List<?>) res.get("hits")) {
                if (!(o instanceof Map)) continue;
                Map<String, Object> h = (Map<String, Object>) o;
                searchHitsData.add(h);
                String extra = Objects.toString(h.get("note"), "");
                String href = Objects.toString(h.get("href"), "");
                if (!href.isEmpty()) extra = extra.isEmpty() ? href : (extra + " | " + href);
                searchHitsModel.addRow(new Object[]{
                    Objects.toString(h.get("relative"), Objects.toString(h.get("fileName"), "")),
                    Objects.toString(h.get("path"), ""),
                    Objects.toString(h.get("priority"), ""),
                    extra
                });
            }
        }
        int scanned = intVal(res.get("filesScanned"));
        int totalHits = intVal(res.get("totalHits"));
        boolean trunc = Boolean.TRUE.equals(res.get("truncated"));
        libraryStatusLabel.setText("检索「" + query + "」完成：扫描 " + scanned + " 个文件，命中 " + totalHits + " 条"
            + (trunc ? "（仅展示前 200 条）" : "") + " · 双击任意行打开对应脑图预览");
    }

    // ==================== Lifecycle & Theme ====================

    void onPageShown() {
        if (jcefBrowser != null) {
            jcefBrowser.setWindowVisibility("preview".equals(activeView));
        }
    }

    void onPageHidden() {
        if (fullscreen) setFullscreen(false);
        if (jcefBrowser != null) {
            jcefBrowser.setWindowVisibility(false);
        }
    }

    void close() {
        if (jcefBrowser != null) {
            jcefBrowser.close();
            jcefBrowser = null;
            jcefMounted = false;
        }
        if (popoutBrowser != null) {
            popoutBrowser.close();
            popoutBrowser = null;
        }
        if (popoutFrame != null) {
            popoutFrame.dispose();
            popoutFrame = null;
        }
    }

    void applyTheme() {
        AppTheme.Spec theme = AppTheme.current();
        boolean dark = theme.dark;
        setBackground(Desktop.BG);
        breadcrumbLabel.setForeground(Desktop.MUTED);
        titleLabel.setForeground(Desktop.TEXT);

        Color surface = dark ? theme.panel : Color.WHITE;
        Color subbarBg = dark ? AppTheme.blend(theme.panel, theme.bg, 0.35f) : new Color(0xFA, 0xFB, 0xFC);

        cardSurface.setBackground(surface);
        cardSurface.setBorder(fullscreen ? BorderFactory.createEmptyBorder() : BorderFactory.createLineBorder(Desktop.BORDER, 1, true));
        fullscreenExitBar.setBackground(subbarBg);
        fullscreenExitBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            new EmptyBorder(4, 12, 4, 12)));
        fullscreenTitleLabel.setForeground(Desktop.TEXT);
        ioBar.setBackground(subbarBg);
        ioBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            new EmptyBorder(10, 14, 10, 14)));
        logDrawer.setBackground(subbarBg);
        logDrawer.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Desktop.BORDER));
        logArea.setBackground(surface);
        logArea.setForeground(Desktop.TEXT);
        footerBar.setBackground(subbarBg);
        footerBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Desktop.BORDER),
            new EmptyBorder(6, 14, 6, 14)));
        footerLeft.setForeground(Desktop.MUTED);
        footerRight.setForeground(Desktop.MUTED);

        segBar.setBackground(dark ? theme.bg : new Color(0xEE, 0xF0, 0xF4));
        segBar.setBorder(BorderFactory.createLineBorder(Desktop.BORDER, 1, true));
        styleSegmentedTabs();
        styleModeToggle();
        styleToolCards();

        String greenBtn = dark
            ? "arc: 8; background: #14332A; foreground: #34D399; borderColor: #1F5B48; hoverBackground: #1B4236"
            : "arc: 8; background: #ECFDF5; foreground: #047857; borderColor: #A7F3D0; hoverBackground: #D1FAE5";
        importChecklistBtn.putClientProperty("FlatLaf.style", greenBtn);
        String accentSoftBtn = dark
            ? "arc: 8; background: #1E2D4A; foreground: #93C5FD; borderColor: #2F4975; hoverBackground: #263A60"
            : "arc: 8; background: #EFF6FF; foreground: #1D4ED8; borderColor: #BFDBFE; hoverBackground: #DBEAFE";
        fullscreenBtn.putClientProperty("FlatLaf.style", accentSoftBtn);
        fsExitBtn.putClientProperty("FlatLaf.style", accentSoftBtn);
        String neutralBtn = dark
            ? "arc: 8; background: " + AppTheme.hex(theme.panel) + "; foreground: " + AppTheme.hex(theme.text) + "; borderColor: " + AppTheme.hex(theme.border)
            : "arc: 8; background: #FFFFFF; foreground: #334155; borderColor: #DCE3EC; hoverBackground: #F4F7FB";
        for (JButton b : new JButton[]{openFileBtn, importNotesBtn, popoutBtn, fsFitBtn, fsPopoutBtn, openOutFileBtn, openOutDirBtn, clearLogBtn}) {
            b.putClientProperty("FlatLaf.style", neutralBtn);
        }

        // Retheme KPI boxes
        for (Component c : kpiGrid.getComponents()) {
            if (c instanceof JPanel) {
                c.setBackground(subbarBg);
                ((JPanel) c).setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
                    new EmptyBorder(8, 10, 8, 10)));
            }
        }

        // Live-sync embedded JCEF preview theme
        if (jcefBrowser != null) {
            jcefBrowser.executeJavaScript("if (window.__loglensSetTheme) window.__loglensSetTheme(" + dark + ");");
        }
        if (popoutBrowser != null) {
            popoutBrowser.executeJavaScript("if (window.__loglensSetTheme) window.__loglensSetTheme(" + dark + ");");
        }
        revalidate();
        repaint();
    }

    private void styleSegmentedTabs() {
        AppTheme.Spec theme = AppTheme.current();
        for (Map.Entry<String, JButton> e : viewTabs.entrySet()) {
            boolean active = e.getKey().equals(activeView);
            JButton b = e.getValue();
            b.setFont(b.getFont().deriveFont(active ? Font.BOLD : Font.PLAIN));
            if (active) {
                b.putClientProperty("FlatLaf.style",
                    "arc: 6; borderWidth: 0; background: " + AppTheme.hex(theme.dark ? theme.panel : Color.WHITE)
                    + "; foreground: " + AppTheme.hex(theme.dark ? theme.text : new Color(0x18, 0x1C, 0x25)));
            } else {
                b.putClientProperty("FlatLaf.style",
                    "arc: 6; borderWidth: 0; background: null; foreground: " + AppTheme.hex(theme.muted));
            }
        }
    }

    private void styleModeToggle() {
        AppTheme.Spec theme = AppTheme.current();
        String on = "arc: 7; background: " + AppTheme.hex(theme.accent) + "; foreground: #FFFFFF; borderWidth: 0";
        String off = theme.dark
            ? "arc: 7; background: " + AppTheme.hex(theme.panel) + "; foreground: " + AppTheme.hex(theme.muted) + "; borderColor: " + AppTheme.hex(theme.border)
            : "arc: 7; background: #FFFFFF; foreground: #475569; borderColor: #DCE3EC";
        singleModeBtn.putClientProperty("FlatLaf.style", batchMode ? off : on);
        batchModeBtn.putClientProperty("FlatLaf.style", batchMode ? on : off);
    }

    private void styleToolCards() {
        for (JPanel card : toolCardPanels) styleSingleToolCard(card);
    }

    private void styleSingleToolCard(JPanel card) {
        AppTheme.Spec theme = AppTheme.current();
        boolean dark = theme.dark;
        card.setBackground(dark ? AppTheme.blend(theme.panel, theme.bg, 0.25f) : Color.WHITE);
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Desktop.BORDER, 1, true),
            new EmptyBorder(9, 10, 9, 10)));
        for (Component child : card.getComponents()) {
            if (child instanceof JPanel) {
                for (Component sub : ((JPanel) child).getComponents()) {
                    if (sub instanceof JLabel && ((JLabel) sub).getClientProperty("xmind.badgeAccent") instanceof Color) {
                        Color ac = (Color) ((JLabel) sub).getClientProperty("xmind.badgeAccent");
                        sub.setBackground(dark ? AppTheme.blend(theme.panel, ac, 0.22f) : AppTheme.blend(Color.WHITE, ac, 0.10f));
                        sub.setForeground(dark ? AppTheme.blend(ac, Color.WHITE, 0.35f) : ac);
                    }
                }
            }
        }
    }

    // ==================== Utilities & File Choosers ====================

    private void chooseXmindFile() {
        JFileChooser fc = new JFileChooser(defaultBrowseDir());
        fc.setDialogTitle("选择 .xmind 文件");
        fc.setFileFilter(new FileNameExtensionFilter("Xmind 文件 (*.xmind)", "xmind"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && fc.getSelectedFile() != null) {
            openXmindFile(fc.getSelectedFile().toPath(), false);
        }
    }

    private void chooseBatchFolder() {
        JFileChooser fc = new JFileChooser(defaultBrowseDir());
        fc.setDialogTitle("选择包含 .xmind 的批处理文件夹");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && fc.getSelectedFile() != null) {
            targetPathField.setText(fc.getSelectedFile().getAbsolutePath());
            batchMode = true;
            batchModeBtn.setSelected(true);
            styleModeToggle();
        }
    }

    private void chooseOutputDir() {
        JFileChooser fc = new JFileChooser(defaultBrowseDir());
        fc.setDialogTitle("选择默认输出目录");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && fc.getSelectedFile() != null) {
            String dir = fc.getSelectedFile().getAbsolutePath();
            outputDirField.setText(dir);
            saveOutputDirPref(dir);
        }
    }

    private void chooseLibraryDir() {
        JFileChooser fc = new JFileChooser(defaultBrowseDir());
        fc.setDialogTitle("选择测试用例库目录（支持多级子目录）");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && fc.getSelectedFile() != null) {
            Path p = fc.getSelectedFile().toPath();
            libraryDirField.setText(p.toString());
            if (owner == null || !owner.qa) {
                try {
                    StoragePaths.preferences().put(PREF_LIBRARY_DIR, p.toString());
                    StoragePaths.preferences().flush();
                } catch (Exception ignored) {
                }
            }
            refreshLibraryAsync(p);
        }
    }

    private void pickFileInto(JTextField field, String title) {
        JFileChooser fc = new JFileChooser(defaultBrowseDir());
        fc.setDialogTitle(title);
        fc.setFileFilter(new FileNameExtensionFilter("Xmind 文件 (*.xmind)", "xmind"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && fc.getSelectedFile() != null) {
            field.setText(fc.getSelectedFile().getAbsolutePath());
        }
    }

    private File defaultBrowseDir() {
        if (activeFile != null && activeFile.getParent() != null && Files.isDirectory(activeFile.getParent())) {
            return activeFile.getParent().toFile();
        }
        String lib = libraryDirField.getText().trim();
        if (!lib.isEmpty() && Files.isDirectory(Paths.get(lib))) return new File(lib);
        return StoragePaths.xmindDir().toFile();
    }

    private void saveOutputDirPref(String dir) {
        if (owner != null && owner.qa) return;
        try {
            if (dir == null || dir.isEmpty()) StoragePaths.preferences().remove(PREF_OUTPUT_DIR);
            else StoragePaths.preferences().put(PREF_OUTPUT_DIR, dir);
            StoragePaths.preferences().flush();
        } catch (Exception ignored) {
        }
    }

    private void addRecentFile(String path) {
        recentFiles.remove(path);
        recentFiles.add(0, path);
        while (recentFiles.size() > MAX_RECENT) recentFiles.remove(recentFiles.size() - 1);
        rebuildFileCombo();
        saveRecentPrefs();
    }

    private void rebuildFileCombo() {
        syncingFileBox = true;
        try {
            fileCombo.removeAllItems();
            if (recentFiles.isEmpty()) {
                fileCombo.addItem("选择或拖入 .xmind 文件…");
            } else {
                for (String p : recentFiles) {
                    Path fp = Paths.get(p);
                    fileCombo.addItem(fp.getFileName() != null ? fp.getFileName().toString() : p);
                }
                if (activeFile != null) {
                    int idx = recentFiles.indexOf(activeFile.toString());
                    if (idx >= 0) fileCombo.setSelectedIndex(idx);
                }
            }
        } finally {
            syncingFileBox = false;
        }
    }

    private void setKpi(String key, String value) {
        JLabel l = kpiValues.get(key);
        if (l != null) l.setText(value);
    }

    private void setLogStatus(String text, boolean error) {
        logStatusPill.setText(text);
        boolean dark = AppTheme.current().dark;
        if (error) {
            logStatusPill.setBackground(dark ? new Color(0x45, 0x16, 0x16) : new Color(0xFE, 0xE2, 0xE2));
            logStatusPill.setForeground(dark ? new Color(0xFC, 0xA5, 0xA5) : new Color(0xB9, 0x1C, 0x1C));
        } else {
            logStatusPill.setBackground(dark ? new Color(0x14, 0x33, 0x2A) : new Color(0xEC, 0xFD, 0xF5));
            logStatusPill.setForeground(dark ? new Color(0x34, 0xD3, 0x99) : new Color(0x04, 0x78, 0x57));
        }
    }

    private void appendLog(String line) {
        String ts = new SimpleDateFormat("HH:mm:ss").format(new Date());
        logArea.append(ts + "  " + line + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private void notifyUser(String msg) {
        if (owner != null) owner.globalMessage(msg);
    }

    private void openSystemPath(Path path) {
        try {
            if (path != null && Files.exists(path)) java.awt.Desktop.getDesktop().open(path.toFile());
        } catch (Exception ex) {
            notifyUser("无法打开路径：" + ex.getMessage());
        }
    }

    private String promptPassword(String title) {
        JPasswordField pf = new JPasswordField(22);
        JPanel p = formPanel("请输入密码：", pf);
        if (JOptionPane.showConfirmDialog(this, p, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return null;
        }
        String pwd = new String(pf.getPassword());
        if (pwd.isEmpty()) {
            notifyUser("密码不能为空");
            return null;
        }
        return pwd;
    }

    private static JPanel formPanel(Object... items) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        for (Object it : items) {
            if (it instanceof String) {
                JLabel l = new JLabel((String) it);
                l.setAlignmentX(LEFT_ALIGNMENT);
                p.add(l);
                p.add(Box.createVerticalStrut(3));
            } else if (it instanceof JComponent) {
                JComponent jc = (JComponent) it;
                jc.setAlignmentX(LEFT_ALIGNMENT);
                p.add(jc);
                p.add(Box.createVerticalStrut(8));
            }
        }
        return p;
    }

    private static List<String> splitList(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String part : raw.replace('，', ',').split(",")) {
            String t = part.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static int intVal(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    private void installDropSupport(Component comp) {
        if (comp == null || GraphicsEnvironment.isHeadless()) return;
        new DropTarget(comp, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
            @Override public void dragOver(DropTargetDragEvent dtde) {
                if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) dtde.acceptDrag(DnDConstants.ACTION_COPY);
                else dtde.rejectDrag();
            }
            @Override public void drop(DropTargetDropEvent dtde) {
                if (!dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) { dtde.rejectDrop(); return; }
                dtde.acceptDrop(DnDConstants.ACTION_COPY);
                try {
                    Transferable tr = dtde.getTransferable();
                    Object data = tr.getTransferData(DataFlavor.javaFileListFlavor);
                    if (data instanceof List) {
                        for (Object o : (List<?>) data) {
                            if (o instanceof File) {
                                File f = (File) o;
                                if (f.isDirectory()) {
                                    targetPathField.setText(f.getAbsolutePath());
                                    batchMode = true;
                                    batchModeBtn.setSelected(true);
                                    styleModeToggle();
                                    switchView("tools");
                                } else if (f.getName().toLowerCase(Locale.ROOT).endsWith(".xmind")) {
                                    openXmindFile(f.toPath(), false);
                                    switchView("preview");
                                } else if (owner != null) {
                                    ExternalOpen.handle(owner, f.getAbsolutePath());
                                }
                            }
                        }
                    }
                    dtde.dropComplete(true);
                } catch (Exception ex) {
                    dtde.dropComplete(false);
                }
            }
        }, true);
    }

    private static final class TrackWidthWrapper extends JPanel implements Scrollable {
        TrackWidthWrapper(JComponent child) {
            super(new BorderLayout());
            setOpaque(false);
            add(child, BorderLayout.CENTER);
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 120; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
