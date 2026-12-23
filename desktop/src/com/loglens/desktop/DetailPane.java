package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.util.*;
import java.util.List;
import java.util.function.*;

/**
 * Bottom resizable floating detail overlay with full read-only JSON tool parity
 * (Text/Tree/Table views, formatting, folding, find, JSONPath, multi-segment & nested JSON).
 * Original raw log body is always preserved losslessly without truncation or markup parsing.
 */
final class DetailPane extends JPanel {
    static final int SHADOW_HEIGHT = 10;
    private static final int TOP_ARC = 16;
    private static final Color HEADER_BG = new Color(250, 251, 253);
    private static final Color CARD_BORDER = new Color(207, 216, 229);
    private static final Color BLUE_SOFT = new Color(234, 241, 255);
    private static final Color BLUE_TEXT = new Color(43, 102, 212);
    private static final Color GREEN_BG = new Color(230, 247, 240);
    private static final Color GREEN_TEXT = new Color(0, 130, 105);
    private static final Color RED_BG = new Color(254, 236, 239);
    private static final Color WARN_BG = new Color(255, 251, 235);
    private static final Color WARN_BORDER = new Color(245, 230, 179);
    private static final Color WARN_TEXT = new Color(122, 91, 20);
    private static final Color PURPLE_BG = new Color(242, 236, 250);
    private static final Color PURPLE_TEXT = new Color(126, 57, 191);

    final JTextArea metadata = new JTextArea(), body = new JTextArea();
    final JTextArea jsonSource = new JTextArea();
    final ApiJsonEditor jsonEditor;
    final JButton copyBody = new JButton("复制正文"), copyAll = new JButton("复制完整日志"), addToNotes = new JButton("加入随手笔记");
    final JButton copyJson = new JButton("复制 JSON"), openInJsonTool = new JButton("JSON 编辑器打开");
    final JButton toggleMetaButton = new JButton("字段栏"), expandButton, closeButton;
    final JToggleButton modeJson = new JToggleButton("JSON 视图"), modeRaw = new JToggleButton("原始正文");
    final JToggleButton viewText = new JToggleButton("文本"), viewTree = new JToggleButton("树形"), viewTable = new JToggleButton("表格");
    final JButton foldAllBtn = new JButton("全部折叠"), expandAllBtn = new JButton("全部展开"), jsonPathBtn = new JButton("JSONPath"), nestedJsonBtn = new JButton("内层 JSON");
    final JToggleButton darkJsonBtn = new JToggleButton("深色");
    final JComboBox<LogJsonExtractor.Segment> segmentBox = new JComboBox<>();
    final JLabel statusPill = new JLabel("纯文本日志");
    final JLabel dragReadout = new JLabel("");
    final JPanel resizeHandle;
    final JPanel metaColumn = new JPanel(new BorderLayout(0, 8));
    final JPanel extractContextBar = new JPanel(new BorderLayout(8, 0));
    final JLabel extractContextLabel = new JLabel();
    final JPanel malformedBar = new JPanel(new BorderLayout(8, 0));
    final JLabel malformedLabel = new JLabel();
    final JPanel mainCards = new JPanel(new CardLayout());
    final JPanel jsonCards = new JPanel(new CardLayout());
    final JPanel contentHost = new JPanel(new BorderLayout());
    final JPanel rightArea = new JPanel(new BorderLayout());
    JSplitPane aiSplit;
    private double aiSplitRatio = 0.56;
    final JCheckBox rawWrap = new JCheckBox("自动换行", true);
    final LogAiPanel ai;
    private final Desktop owner;
    private final JPanel surface = new JPanel(new BorderLayout());
    private JPanel headerBar, bodySplit, rawPanel, rawBar, emptyJson;
    private JScrollPane metaScroll, bodyScroll;

    private static Color detailHeaderBg() {
        return AppTheme.current().dark ? Desktop.PANEL : HEADER_BG;
    }

    private static Color detailCardBorder() {
        return AppTheme.current().dark ? Desktop.BORDER : CARD_BORDER;
    }

    void applyTheme() {
        boolean dark = AppTheme.current().dark;
        setBackground(Desktop.BG);
        Color hdrBg = detailHeaderBg();
        if (headerBar != null) {
            headerBar.setBackground(hdrBg);
            headerBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
                BorderFactory.createEmptyBorder(5, 14, 5, 12)));
        }
        if (bodySplit != null) bodySplit.setBackground(Desktop.BG);
        metaColumn.setBackground(hdrBg);
        metaColumn.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 0, 1, Desktop.BORDER),
            BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        metadata.setBackground(hdrBg);
        metadata.setForeground(Desktop.MUTED);
        if (metaScroll != null) metaScroll.getViewport().setBackground(hdrBg);
        rightArea.setBackground(Desktop.BG);
        contentHost.setBackground(Desktop.BG);
        if (emptyJson != null) emptyJson.setBackground(Desktop.BG);
        if (rawPanel != null) rawPanel.setBackground(Desktop.BG);
        if (rawBar != null) {
            rawBar.setBackground(Desktop.BG);
            rawBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
                BorderFactory.createEmptyBorder(4, 12, 4, 12)));
        }
        body.setBackground(Desktop.BG);
        body.setForeground(Desktop.TEXT);
        if (bodyScroll != null) bodyScroll.getViewport().setBackground(Desktop.BG);
        stylePillToggle(modeJson);
        stylePillToggle(modeRaw);
        styleActiveModeButton(modeJson, "json".equals(currentMode));
        styleActiveModeButton(modeRaw, "raw".equals(currentMode));
        darkJsonBtn.setSelected(dark);
        if (jsonEditor != null && jsonEditor.features != null) {
            jsonEditor.features.setDark(dark);
        }
        if (ai != null) ai.applyTheme();
        revalidate();
        repaint();
    }

    Record selected;
    String raw = "", full = "";
    LogJsonExtractor.Result extracted = new LogJsonExtractor.Result(Collections.emptyList(), null, null, 0);
    private String currentMode = "raw";
    private boolean userMetaVisible = true;
    private boolean updatingSegments, dragging, hoverHandle;
    private int dragStartScreenY, dragStartHeight;
    private List<JsonStructure.Node> nestedNodes = Collections.emptyList();

    Consumer<String> copyText = LogDetails::copy, copyFeedback = ignored -> {};
    Runnable onCopied = () -> {};
    IntConsumer onResizeTo = ignored -> {};
    Runnable onResizeFinish = () -> {};
    Runnable onToggleExpand = () -> {};
    IntSupplier currentHeightSupplier = this::getHeight;
    BooleanSupplier isExpandedSupplier = () -> false;

    DetailPane(Runnable close) { this(null, close); }

    DetailPane(Desktop owner, Runnable close) {
        super(new BorderLayout());
        this.owner = owner;
        this.ai = owner == null ? null : new LogAiPanel(owner);
        setName("log-detail-overlay");
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(SHADOW_HEIGHT, 0, 0, 0));

        // Consume pointer and wheel events on the overlay so they never pass through to LogEditor underneath.
        MouseAdapter blocker = new MouseAdapter() {};
        addMouseListener(blocker);
        addMouseMotionListener(blocker);
        addMouseWheelListener(MouseWheelEvent::consume);

        surface.setOpaque(false);
        surface.setBorder(BorderFactory.createEmptyBorder(1, 1, 0, 1));
        add(surface, BorderLayout.CENTER);

        // 1. Top Draggable Resize Handle
        resizeHandle = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics rawG) {
                Graphics2D g = (Graphics2D) rawG.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth(), h = getHeight();
                Color hdr = detailHeaderBg();
                Color top = AppTheme.current().dark ? AppTheme.blend(hdr, Desktop.BORDER, 0.25f) : new Color(244, 246, 250);
                g.setPaint(new GradientPaint(0, 0, top, 0, h, hdr));
                g.fillRoundRect(0, 0, w, h + TOP_ARC, TOP_ARC, TOP_ARC);
                int gripW = (hoverHandle || dragging) ? 58 : 44;
                int gripH = 4;
                g.setColor((hoverHandle || dragging) ? Desktop.BLUE : (AppTheme.current().dark ? Desktop.MUTED : new Color(195, 204, 216)));
                g.fillRoundRect((w - gripW) / 2, (h - gripH) / 2, gripW, gripH, 4, 4);
                g.setColor(AppTheme.current().dark ? Desktop.BORDER : new Color(236, 240, 246));
                g.drawLine(0, h - 1, w, h - 1);
                g.dispose();
            }
        };
        resizeHandle.setName("detail-resize-handle");
        resizeHandle.setOpaque(false);
        resizeHandle.setPreferredSize(new Dimension(100, 14));
        resizeHandle.setCursor(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR));
        resizeHandle.setToolTipText("上下拖动调节日志详情浮层高度");
        dragReadout.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        dragReadout.setForeground(BLUE_TEXT);
        dragReadout.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 14));
        dragReadout.setVisible(false);
        resizeHandle.add(dragReadout, BorderLayout.EAST);
        MouseAdapter drag = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hoverHandle = true; resizeHandle.repaint(); }
            @Override public void mouseExited(MouseEvent e) { hoverHandle = false; resizeHandle.repaint(); }
            @Override public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                dragging = true;
                dragStartScreenY = e.getYOnScreen();
                dragStartHeight = currentHeightSupplier.getAsInt();
                dragReadout.setText(dragStartHeight + " px");
                dragReadout.setVisible(true);
                resizeHandle.repaint();
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (!dragging) return;
                int delta = dragStartScreenY - e.getYOnScreen();
                onResizeTo.accept(dragStartHeight + delta);
                dragReadout.setText(currentHeightSupplier.getAsInt() + " px");
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (!dragging) return;
                dragging = false;
                dragReadout.setVisible(false);
                resizeHandle.repaint();
                onResizeFinish.run();
            }
        };
        resizeHandle.addMouseListener(drag);
        resizeHandle.addMouseMotionListener(drag);

        // 2. Compact Header Bar
        JPanel topChrome = new JPanel(new BorderLayout());
        topChrome.setOpaque(false);
        topChrome.add(resizeHandle, BorderLayout.NORTH);

        headerBar = new JPanel(new BorderLayout(8, 2));
        JPanel header = headerBar;
        header.setBackground(detailHeaderBg());
        header.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            BorderFactory.createEmptyBorder(5, 14, 5, 12)));

        JPanel headerLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 1));
        headerLeft.setOpaque(false);
        JLabel title = new JLabel("日志详情");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 14f));
        headerLeft.add(title);

        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(modeJson);
        modeGroup.add(modeRaw);
        stylePillToggle(modeJson);
        stylePillToggle(modeRaw);
        modeJson.setName("detail-mode-json");
        modeRaw.setName("detail-mode-raw");
        modeJson.addActionListener(e -> setViewMode("json"));
        modeRaw.addActionListener(e -> setViewMode("raw"));
        headerLeft.add(modeJson);
        headerLeft.add(modeRaw);

        statusPill.setName("detail-json-status");
        statusPill.setOpaque(true);
        statusPill.setFont(statusPill.getFont().deriveFont(Font.PLAIN, 11.5f));
        statusPill.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        headerLeft.add(statusPill);

        segmentBox.setName("detail-json-segments");
        segmentBox.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        segmentBox.setVisible(false);
        segmentBox.addActionListener(e -> {
            if (!updatingSegments) showSelectedSegment();
        });
        headerLeft.add(segmentBox);

        styleHeaderButton(toggleMetaButton);
        toggleMetaButton.setName("detail-toggle-meta");
        toggleMetaButton.setToolTipText("展开或收起左侧字段信息与 AI 解析栏");
        toggleMetaButton.addActionListener(e -> {
            userMetaVisible = !userMetaVisible;
            syncMetaColumnVisibility();
        });
        headerLeft.add(toggleMetaButton);

        JPanel headerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 1));
        headerRight.setOpaque(false);
        openInJsonTool.setName("detail-open-json-tool");
        openInJsonTool.putClientProperty("FlatLaf.style", "background: #F2F7FF; foreground: #2B66D4; borderColor: #CFE0FB; hoverBackground: #E4EEFF");
        styleHeaderButton(openInJsonTool);
        openInJsonTool.setMargin(new Insets(3, 10, 3, 10));
        openInJsonTool.setToolTipText("在左侧「JSON 编辑器」中新建标签页打开，支持编辑、对比和格式转换");
        openInJsonTool.addActionListener(e -> openInJsonEditor());

        styleHeaderButton(copyJson);
        copyJson.setName("detail-copy-json");
        copyJson.setToolTipText("复制当前视图显示的 JSON 文本");
        copyJson.addActionListener(e -> copyExtractedJson());

        styleHeaderButton(copyBody);
        styleHeaderButton(copyAll);
        styleHeaderButton(addToNotes);
        addToNotes.setName("detail-add-to-notes");
        addToNotes.setToolTipText("可视化查看目标笔记内容，鼠标点击指定位置直接插入此日志");
        copyBody.addActionListener(e -> copy(false));
        copyAll.addActionListener(e -> copy(true));
        addToNotes.addActionListener(e -> openAddToNotes());

        expandButton = Desktop.icon("split", "切换大屏高度 / 默认高度", () -> {
            onToggleExpand.run();
            syncExpandTooltip();
        });
        expandButton.setName("detail-expand-height");
        closeButton = Desktop.icon("close", "收起日志详情浮层 · Esc", close);
        closeButton.setName("detail-close");

        headerRight.add(openInJsonTool);
        headerRight.add(copyJson);
        headerRight.add(copyBody);
        headerRight.add(copyAll);
        headerRight.add(addToNotes);
        headerRight.add(expandButton);
        headerRight.add(closeButton);

        header.add(headerLeft, BorderLayout.CENTER);
        header.add(headerRight, BorderLayout.EAST);
        topChrome.add(header, BorderLayout.CENTER);
        surface.add(topChrome, BorderLayout.NORTH);

        // 3. Body: Left Metadata + AI Column, Right Full-Width JSON / Raw Viewer
        bodySplit = new JPanel(new BorderLayout());
        bodySplit.setBackground(Desktop.BG);

        metaColumn.setBackground(detailHeaderBg());
        metaColumn.setPreferredSize(new Dimension(238, 220));
        metaColumn.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 0, 1, Desktop.BORDER),
            BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        metadata.setEditable(false);
        metadata.setLineWrap(true);
        metadata.setWrapStyleWord(false);
        metadata.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        metadata.setBackground(detailHeaderBg());
        metadata.setForeground(Desktop.MUTED);
        metadata.setText("选择一条日志，查看完整字段与正文。");
        metaScroll = new JScrollPane(metadata);
        metaScroll.setBorder(null);
        metaScroll.getViewport().setBackground(detailHeaderBg());
        metaColumn.add(metaScroll, BorderLayout.CENTER);
        if (ai != null) {
            JPanel aiWrap = new JPanel(new BorderLayout());
            aiWrap.setOpaque(false);
            aiWrap.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Desktop.BORDER),
                BorderFactory.createEmptyBorder(8, 0, 0, 0)));
            aiWrap.add(ai, BorderLayout.CENTER);
            metaColumn.add(aiWrap, BorderLayout.SOUTH);
        }
        bodySplit.add(metaColumn, BorderLayout.WEST);

        // Right Main Area (switches seamlessly between full-width view and side-by-side Log | AI split)
        rightArea.setBackground(Desktop.BG);
        rightArea.setMinimumSize(new Dimension(260, 120));

        // Context bar for mixed/prefixed logs
        extractContextBar.setBackground(WARN_BG);
        extractContextBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, WARN_BORDER),
            BorderFactory.createEmptyBorder(4, 12, 4, 12)));
        extractContextLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        extractContextLabel.setForeground(WARN_TEXT);
        JButton toRawLink = new JButton("查看原始整行");
        styleLinkButton(toRawLink, WARN_TEXT);
        toRawLink.addActionListener(e -> setViewMode("raw"));
        extractContextBar.add(extractContextLabel, BorderLayout.CENTER);
        extractContextBar.add(toRawLink, BorderLayout.EAST);
        extractContextBar.setVisible(false);

        // Malformed JSON diagnostic bar
        malformedBar.setBackground(RED_BG);
        malformedBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(247, 197, 206)),
            BorderFactory.createEmptyBorder(5, 12, 5, 12)));
        malformedLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        malformedLabel.setForeground(Desktop.RED);
        JButton malformedToRaw = new JButton("切回原始正文");
        styleLinkButton(malformedToRaw, Desktop.RED);
        malformedToRaw.addActionListener(e -> setViewMode("raw"));
        malformedBar.add(malformedLabel, BorderLayout.CENTER);
        malformedBar.add(malformedToRaw, BorderLayout.EAST);
        malformedBar.setVisible(false);

        JPanel banners = new JPanel();
        banners.setLayout(new BoxLayout(banners, BoxLayout.Y_AXIS));
        banners.setOpaque(false);
        banners.add(extractContextBar);
        banners.add(malformedBar);
        rightArea.add(banners, BorderLayout.NORTH);

        // Real ApiJsonEditor (identical to LogLens's built-in JSON tool!)
        jsonEditor = new ApiJsonEditor(jsonSource, false, ApiJsonEditor.defaults(), "日志详情 JSON");
        jsonEditor.setName("detail-json-editor");
        jsonEditor.setWrap(true);
        configureJsonToolbar();

        // Empty state when user clicks JSON view on a non-JSON log
        emptyJson = new JPanel(new GridBagLayout());
        emptyJson.setBackground(Desktop.BG);
        JPanel emptyInner = new JPanel();
        emptyInner.setOpaque(false);
        emptyInner.setLayout(new BoxLayout(emptyInner, BoxLayout.Y_AXIS));
        JLabel emptyIcon = new JLabel("{ }");
        emptyIcon.setFont(new Font(Font.MONOSPACED, Font.BOLD, 20));
        emptyIcon.setForeground(Desktop.MUTED);
        emptyIcon.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel emptyMsg = new JLabel("当前日志正文未包含有效的 JSON 对象或数组");
        emptyMsg.setForeground(Desktop.MUTED);
        emptyMsg.setAlignmentX(Component.CENTER_ALIGNMENT);
        JButton backRaw = new JButton("切回原始正文");
        styleHeaderButton(backRaw);
        backRaw.setAlignmentX(Component.CENTER_ALIGNMENT);
        backRaw.addActionListener(e -> setViewMode("raw"));
        emptyInner.add(emptyIcon);
        emptyInner.add(Box.createVerticalStrut(6));
        emptyInner.add(emptyMsg);
        emptyInner.add(Box.createVerticalStrut(10));
        emptyInner.add(backRaw);
        emptyJson.add(emptyInner);

        jsonCards.add(jsonEditor, "editor");
        jsonCards.add(emptyJson, "empty");

        // Raw Text Panel (preserves original `body` JTextArea losslessly!)
        rawPanel = new JPanel(new BorderLayout());
        rawPanel.setBackground(Desktop.BG);
        rawBar = new JPanel(new BorderLayout());
        rawBar.setBackground(Desktop.BG);
        rawBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            BorderFactory.createEmptyBorder(4, 12, 4, 12)));
        JLabel rawHint = new JLabel("完整原始正文（未经格式化改写，保留原始转义与换行）");
        rawHint.setFont(rawHint.getFont().deriveFont(11.5f));
        rawHint.setForeground(Desktop.MUTED);
        rawWrap.setOpaque(false);
        rawWrap.setFont(rawWrap.getFont().deriveFont(12f));
        rawWrap.addActionListener(e -> {
            body.setLineWrap(rawWrap.isSelected());
            body.revalidate();
        });
        rawBar.add(rawHint, BorderLayout.WEST);
        rawBar.add(rawWrap, BorderLayout.EAST);

        body.setEditable(false);
        body.setLineWrap(true);
        body.setWrapStyleWord(false);
        body.setBackground(Desktop.BG);
        body.setForeground(Desktop.TEXT);
        body.setMargin(new Insets(10, 14, 12, 14));
        bodyScroll = new JScrollPane(body);
        bodyScroll.setBorder(null);
        bodyScroll.getViewport().setBackground(Desktop.BG);
        rawPanel.add(rawBar, BorderLayout.NORTH);
        rawPanel.add(bodyScroll, BorderLayout.CENTER);

        mainCards.add(jsonCards, "json");
        mainCards.add(rawPanel, "raw");
        rightArea.add(mainCards, BorderLayout.CENTER);
        contentHost.setBackground(Desktop.BG);
        contentHost.add(rightArea, BorderLayout.CENTER);
        bodySplit.add(contentHost, BorderLayout.CENTER);
        surface.add(bodySplit, BorderLayout.CENTER);

        if (ai != null) {
            ai.onDrawerVisibilityChanged = this::setAiDrawerVisible;
        }

        // Auto-collapse left metadata column when overlay is narrow (< 740px)
        addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { syncMetaColumnVisibility(); }
        });

        LogDetails.bindCopySelection(body, value -> copyLog(ToolActivity.COPY_SELECTION, value));
        LogDetails.bindCopySelection(metadata, value -> copyLog(ToolActivity.COPY_SELECTION, value));
        LogDetails.bindCopySelection(jsonEditor.text, value -> copyLog(ToolActivity.COPY_SELECTION, value));

        setButtonsEnabled(false);
        setViewMode("raw");
        updateStatusPill("纯文本日志", Desktop.PANEL, Desktop.MUTED);
    }

    private void configureJsonToolbar() {
        ButtonGroup viewGroup = new ButtonGroup();
        viewGroup.add(viewText);
        viewGroup.add(viewTree);
        viewGroup.add(viewTable);
        viewText.setSelected(true);
        for (AbstractButton b : new AbstractButton[]{viewText, viewTree, viewTable, darkJsonBtn}) {
            styleToolControl(b);
        }
        for (JButton b : new JButton[]{foldAllBtn, expandAllBtn, jsonPathBtn, nestedJsonBtn}) {
            styleToolControl(b);
        }
        viewText.setName("detail-json-view-text");
        viewTree.setName("detail-json-view-tree");
        viewTable.setName("detail-json-view-table");
        foldAllBtn.setName("detail-json-fold-all");
        expandAllBtn.setName("detail-json-expand-all");
        jsonPathBtn.setName("detail-json-path");
        nestedJsonBtn.setName("detail-json-nested");
        darkJsonBtn.setName("detail-json-dark");

        nestedJsonBtn.setForeground(PURPLE_TEXT);
        nestedJsonBtn.setBackground(PURPLE_BG);
        nestedJsonBtn.setVisible(false);

        viewText.addActionListener(e -> { jsonEditor.features.view("text"); syncJsonViewButtons(); });
        viewTree.addActionListener(e -> { jsonEditor.features.view("tree"); syncJsonViewButtons(); });
        viewTable.addActionListener(e -> { jsonEditor.features.view("table"); syncJsonViewButtons(); });
        foldAllBtn.addActionListener(e -> { jsonEditor.features.view("text"); jsonEditor.features.foldAll(); syncJsonViewButtons(); });
        expandAllBtn.addActionListener(e -> { jsonEditor.features.collapsed.clear(); jsonEditor.features.refreshFold(); });
        jsonPathBtn.addActionListener(e -> jsonEditor.features.query());
        nestedJsonBtn.addActionListener(e -> openNestedJsonPicker());
        darkJsonBtn.addActionListener(e -> jsonEditor.features.setDark(darkJsonBtn.isSelected()));

        jsonEditor.left.add(viewText);
        jsonEditor.left.add(viewTree);
        jsonEditor.left.add(viewTable);
        jsonEditor.left.add(foldAllBtn);
        jsonEditor.left.add(expandAllBtn);
        jsonEditor.left.add(jsonPathBtn);
        jsonEditor.left.add(nestedJsonBtn);
        jsonEditor.left.add(darkJsonBtn);
    }

    private void syncJsonViewButtons() {
        String mode = jsonEditor.features.mode;
        viewText.setSelected("text".equals(mode));
        viewTree.setSelected("tree".equals(mode));
        viewTable.setSelected("table".equals(mode));
        boolean textMode = "text".equals(mode);
        foldAllBtn.setVisible(textMode);
        expandAllBtn.setVisible(textMode);
    }

    private void syncMetaColumnVisibility() {
        boolean narrow = getWidth() > 0 && getWidth() < 860;
        boolean show = userMetaVisible && !narrow;
        if (metaColumn.isVisible() != show) {
            metaColumn.setVisible(show);
        }
        String nextMeta = show ? "隐藏字段" : "字段栏";
        if (!nextMeta.equals(toggleMetaButton.getText())) toggleMetaButton.setText(nextMeta);
        String nextCopyAll = narrow ? "复制全文" : "复制完整日志";
        if (!nextCopyAll.equals(copyAll.getText())) copyAll.setText(nextCopyAll);
    }

    @Override
    public void doLayout() {
        syncMetaColumnVisibility();
        super.doLayout();
    }

    void syncExpandTooltip() {
        expandButton.setToolTipText(isExpandedSupplier.getAsBoolean() ? "还原默认高度" : "展开更大高度");
    }

    @Override
    protected void paintComponent(Graphics rawG) {
        Graphics2D g = (Graphics2D) rawG.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        // Soft upward shadow so the detail panel reads clearly as a floating overlay
        for (int i = 0; i < SHADOW_HEIGHT; i++) {
            int alpha = (int) Math.round(32.0 * (i + 1) * (i + 1) / (SHADOW_HEIGHT * SHADOW_HEIGHT));
            g.setColor(new Color(24, 39, 75, alpha));
            g.drawLine(0, i, w, i);
        }
        Shape card = new RoundRectangle2D.Float(0, SHADOW_HEIGHT, w, h - SHADOW_HEIGHT + TOP_ARC, TOP_ARC, TOP_ARC);
        g.setColor(Desktop.BG);
        g.fill(card);
        g.setColor(detailCardBorder());
        g.draw(new RoundRectangle2D.Float(0.5f, SHADOW_HEIGHT + 0.5f, w - 1f, h - SHADOW_HEIGHT + TOP_ARC, TOP_ARC, TOP_ARC));
        g.dispose();
    }

    String viewMode() { return currentMode; }

    void setViewMode(String mode) {
        currentMode = "json".equals(mode) ? "json" : "raw";
        modeJson.setSelected("json".equals(currentMode));
        modeRaw.setSelected("raw".equals(currentMode));
        styleActiveModeButton(modeJson, "json".equals(currentMode));
        styleActiveModeButton(modeRaw, "raw".equals(currentMode));
        ((CardLayout) mainCards.getLayout()).show(mainCards, currentMode);
        syncContextBanners();
        revalidate();
        repaint();
    }

    private void syncContextBanners() {
        boolean jsonMode = "json".equals(currentMode);
        LogJsonExtractor.Segment seg = selectedSegment();
        boolean showPrefix = jsonMode && seg != null && !seg.prefix.isEmpty();
        extractContextBar.setVisible(showPrefix);
        if (showPrefix) {
            extractContextLabel.setText("已从混合日志自动提取 JSON（上下文：" + seg.prefix + "）");
            extractContextLabel.setToolTipText(seg.prefix);
        }
        boolean showMalformed = jsonMode && extracted.isMalformed();
        malformedBar.setVisible(showMalformed);
        if (showMalformed) {
            int[] lc = JsonEditorFeatures.lineColumn(extracted.malformedCandidate, extracted.malformedOffset);
            malformedLabel.setText("JSON 语法异常（第 " + lc[0] + " 行，第 " + lc[1] + " 列）：" + extracted.malformedError);
        }
    }

    LogJsonExtractor.Segment selectedSegment() {
        if (!extracted.hasJson()) return null;
        int idx = segmentBox.getSelectedIndex();
        if (idx < 0 || idx >= extracted.segments.size()) idx = 0;
        return extracted.segments.get(idx);
    }

    private void showSelectedSegment() {
        LogJsonExtractor.Segment seg = selectedSegment();
        nestedNodes = Collections.emptyList();
        nestedJsonBtn.setVisible(false);
        if (seg != null) {
            ((CardLayout) jsonCards.getLayout()).show(jsonCards, "editor");
            jsonEditor.setJson(true);
            jsonEditor.features.view("text");
            jsonEditor.prettyMode = true;
            jsonEditor.formatted.setSelected(true);
            jsonEditor.original.setSelected(false);
            jsonSource.setText(seg.raw);
            syncJsonViewButtons();
            updateStatusPill("JSON 有效 · " + seg.nodeCount + " 节点", GREEN_BG, GREEN_TEXT);
            try {
                JsonStructure parsed = new JsonStructure(seg.raw);
                nestedNodes = LogJsonExtractor.nestedJsonNodes(parsed, 12);
                if (!nestedNodes.isEmpty()) {
                    nestedJsonBtn.setText(nestedNodes.size() == 1 ? "内层 JSON" : "内层 JSON (" + nestedNodes.size() + ")");
                    nestedJsonBtn.setToolTipText("检测到字符串字段内含转义 JSON，点击解析查看");
                    nestedJsonBtn.setVisible(true);
                }
            } catch (Exception ignored) {}
        } else if (extracted.isMalformed()) {
            ((CardLayout) jsonCards.getLayout()).show(jsonCards, "editor");
            jsonEditor.setJson(true);
            jsonEditor.features.view("text");
            jsonEditor.prettyMode = false;
            jsonEditor.formatted.setSelected(false);
            jsonEditor.original.setSelected(true);
            jsonSource.setText(extracted.malformedCandidate);
            syncJsonViewButtons();
            updateStatusPill("JSON 语法异常", RED_BG, Desktop.RED);
        } else {
            ((CardLayout) jsonCards.getLayout()).show(jsonCards, "empty");
            jsonSource.setText("");
            updateStatusPill("纯文本日志", Desktop.PANEL, Desktop.MUTED);
        }
        copyJson.setEnabled(seg != null);
        openInJsonTool.setEnabled(seg != null && owner != null);
        syncContextBanners();
        revalidate();
        repaint();
    }

    private void openNestedJsonPicker() {
        if (!jsonEditor.features.ensure()) return;
        List<JsonStructure.Node> nodes = LogJsonExtractor.nestedJsonNodes(jsonEditor.features.model, 20);
        if (nodes.isEmpty()) return;
        if (nodes.size() == 1) {
            jsonEditor.features.inspectNode(nodes.get(0));
            return;
        }
        String[] labels = new String[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) {
            JsonStructure.Node n = nodes.get(i);
            labels[i] = n.path() + " = " + JsonStructure.brief(n.string);
        }
        Object chosen = JOptionPane.showInputDialog(this, "选择要解析查看的内层转义 JSON 字段",
            "内层转义 JSON", JOptionPane.PLAIN_MESSAGE, null, labels, labels[0]);
        if (chosen != null) {
            for (int i = 0; i < labels.length; i++) {
                if (labels[i].equals(chosen)) {
                    jsonEditor.features.inspectNode(nodes.get(i));
                    break;
                }
            }
        }
    }

    void openInJsonEditor() {
        LogJsonExtractor.Segment seg = selectedSegment();
        if (seg == null || owner == null || owner.workspace == null) return;
        String text = jsonEditor.text.getText();
        if (text == null || text.trim().isEmpty()) text = seg.raw;
        owner.workspace.showNetwork("jsoneditor");
        JsonWorkspace jw = owner.workspace.network.jsonEditor;
        JsonWorkspace.Document blank = jw.current();
        jw.newDocument(text, null);
        if (blank != null && blank.file == null && !blank.dirty() && blank.source.getText().isEmpty() && jw.documents.size() == 2) {
            jw.close(blank, false);
        }
        owner.workspace.toolActivity.add("jsoneditor", "从日志详情打开 JSON", "完成");
    }

    private void copyExtractedJson() {
        LogJsonExtractor.Segment seg = selectedSegment();
        if (seg == null) return;
        String value = jsonEditor.text.getText();
        if (value == null || value.isEmpty()) value = seg.raw;
        if (!copyLog(ToolActivity.COPY_BODY, value)) return;
        copyFeedback.accept(jsonEditor.prettyMode ? "格式化 JSON 已复制" : "原始 JSON 已复制");
    }

    void copy(boolean complete) {
        if (!copyLog(complete ? ToolActivity.COPY_FULL : ToolActivity.COPY_BODY, complete ? full : raw)) return;
        onCopied.run();
        copyFeedback.accept(complete ? "完整日志已复制" : "正文已复制");
    }

    private boolean copyLog(String action, String value) {
        try { copyText.accept(value); }
        catch (IllegalStateException | SecurityException error) {
            copyFeedback.accept("复制失败：" + Objects.toString(error.getMessage(), "剪贴板暂不可用，请重试"));
            return false;
        }
        if (owner != null) owner.workspace.toolActivity.logCopied(action, value);
        return true;
    }

    void openAddToNotes() {
        if (selected == null || owner == null || owner.workspace == null || owner.workspace.network == null) return;
        String singleLineFull = (selected.clock() + " " + selected.level + "/" + (selected.tag.isEmpty() ? "-" : selected.tag) + ": " + raw).trim();
        owner.workspace.network.ensureNotesPage().showInsertLogDialog(this, singleLineFull, raw, selected);
    }

    private void setButtonsEnabled(boolean hasRecord) {
        copyBody.setEnabled(hasRecord);
        copyAll.setEnabled(hasRecord);
        addToNotes.setEnabled(hasRecord && owner != null && owner.workspace != null && owner.workspace.network != null);
        if (!hasRecord) {
            copyJson.setEnabled(false);
            openInJsonTool.setEnabled(false);
        }
    }

    private void updateStatusPill(String text, Color bg, Color fg) {
        statusPill.setText(text);
        statusPill.setBackground(bg);
        statusPill.setForeground(fg);
    }

    void clear() {
        if (ai != null) ai.select(null);
        selected = null;
        raw = "";
        full = "";
        extracted = new LogJsonExtractor.Result(Collections.emptyList(), null, null, 0);
        nestedNodes = Collections.emptyList();
        nestedJsonBtn.setVisible(false);
        updatingSegments = true;
        segmentBox.removeAllItems();
        segmentBox.setVisible(false);
        updatingSegments = false;
        metadata.setText("选择一条日志，查看完整字段与正文。");
        body.setText("");
        jsonSource.setText("");
        ((CardLayout) jsonCards.getLayout()).show(jsonCards, "empty");
        setButtonsEnabled(false);
        updateStatusPill("纯文本日志", Desktop.PANEL, Desktop.MUTED);
        setViewMode("raw");
    }

    void dispose() {
        jsonEditor.dispose();
    }

    void setAiDrawerVisible(boolean open) {
        if (ai == null) return;
        contentHost.removeAll();
        if (open) {
            if (aiSplit == null) {
                aiSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
                aiSplit.setBorder(null);
                aiSplit.setOpaque(false);
                aiSplit.setContinuousLayout(true);
                aiSplit.setDividerSize(6);
                aiSplit.setResizeWeight(aiSplitRatio);
                aiSplit.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> {
                    int w = aiSplit.getWidth();
                    if (w > 400) {
                        int loc = aiSplit.getDividerLocation();
                        if (loc > 180 && loc < w - 180) {
                            aiSplitRatio = Math.max(0.32, Math.min(0.74, (double) loc / w));
                        }
                    }
                });
            }
            aiSplit.setLeftComponent(rightArea);
            aiSplit.setRightComponent(ai.drawer);
            aiSplit.setResizeWeight(aiSplitRatio);
            contentHost.add(aiSplit, BorderLayout.CENTER);
            int width = contentHost.getWidth();
            if (width > 300) {
                aiSplit.setDividerLocation((int) Math.round(width * aiSplitRatio));
            } else {
                SwingUtilities.invokeLater(() -> {
                    if (aiSplit != null && aiSplit.getParent() == contentHost && contentHost.getWidth() > 300) {
                        aiSplit.setDividerLocation((int) Math.round(contentHost.getWidth() * aiSplitRatio));
                    }
                });
            }
        } else {
            if (aiSplit != null) {
                aiSplit.setLeftComponent(null);
                aiSplit.setRightComponent(null);
            }
            contentHost.add(rightArea, BorderLayout.CENTER);
        }
        contentHost.revalidate();
        contentHost.repaint();
    }

    void select(Record row, com.loglens.core.LogFormat format) {
        if (row == null || row == selected) return;
        selected = row;
        if (ai != null) ai.select(row);
        String[] levels = {"详细", "调试", "信息", "警告", "错误", "严重错误"};
        int severity = Record.severity(row.level);
        raw = row.message;
        String levelText = row.system ? "系统提示" : severity < 0 ? row.level : levels[severity] + " (" + row.level + ")";
        StringBuilder fb = new StringBuilder();
        if (row.platform.equals("iOS")) fb.append("平台：iOS\n");
        fb.append("时间：").append(row.date()).append(' ').append(row.clock()).append('\n');
        fb.append("等级：").append(levelText).append('\n');
        fb.append(row.platform.equals("iOS") ? "Bundle ID：" : "应用包名：")
            .append(row.app.isEmpty() ? (row.platform.equals("iOS") ? "未提供" : "—") : row.app).append('\n');
        fb.append("Tag：").append(row.tag.isEmpty() ? "—" : row.tag).append('\n');
        fb.append("进程/线程：").append(row.pid).append(" / ").append(row.tid);
        if (!row.process.isEmpty() && !row.process.equals(row.app)) fb.append(" (").append(row.process).append(')');
        if (row.platform.equals("iOS")) {
            fb.append("\n子系统：").append(row.subsystem.isEmpty() ? "—" : row.subsystem);
            fb.append("\n分类：").append(row.category.isEmpty() ? "—" : row.category);
        }
        String fields = fb.toString();
        full = fields + "\n\n" + raw;
        metadata.setText(fields);
        metadata.setCaretPosition(0);
        body.setFont(LogFonts.readable(new Font(format.fontFamily, Font.PLAIN, 13), raw));
        body.setText(raw);
        body.setCaretPosition(0);
        setButtonsEnabled(true);

        extracted = LogJsonExtractor.extract(raw);
        updatingSegments = true;
        segmentBox.removeAllItems();
        for (LogJsonExtractor.Segment seg : extracted.segments) segmentBox.addItem(seg);
        segmentBox.setVisible(extracted.segments.size() > 1);
        if (!extracted.segments.isEmpty()) segmentBox.setSelectedIndex(0);
        updatingSegments = false;

        showSelectedSegment();
        setViewMode(extracted.hasJson() || extracted.isMalformed() ? "json" : "raw");
    }

    private static void styleHeaderButton(JButton b) {
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        b.setMargin(new Insets(3, 8, 3, 8));
        b.setFocusable(false);
    }

    private static void styleToolControl(AbstractButton b) {
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        b.setMargin(new Insets(3, 7, 3, 7));
        b.setFocusable(false);
    }

    private static void stylePillToggle(JToggleButton b) {
        b.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        b.setMargin(new Insets(3, 10, 3, 10));
        b.setFocusable(false);
        AppTheme.Spec t = AppTheme.current();
        if (t.dark) {
            b.putClientProperty("FlatLaf.style",
                "background: " + AppTheme.hex(t.bg) + "; foreground: " + AppTheme.hex(t.muted)
                + "; selectedBackground: " + AppTheme.hex(t.rowHighlight) + "; selectedForeground: " + AppTheme.hex(t.accent)
                + "; borderColor: " + AppTheme.hex(t.border));
        } else {
            b.putClientProperty("FlatLaf.style",
                "background: #FFFFFF; foreground: #556173; selectedBackground: #EAF1FF; selectedForeground: #2B66D4; borderColor: #DCE3EC");
        }
    }

    private static void styleActiveModeButton(JToggleButton b, boolean active) {
        b.setForeground(active ? (AppTheme.current().dark ? Desktop.BLUE : BLUE_TEXT) : Desktop.MUTED);
    }

    private static void styleLinkButton(JButton b, Color fg) {
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        b.setForeground(fg);
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setMargin(new Insets(0, 4, 0, 4));
    }
}
