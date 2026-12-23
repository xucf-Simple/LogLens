package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.event.*;
import javax.swing.table.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/**
 * Disposable comparison workbench: original JSON documents and API drafts are never changed.
 * Maximizes JSON viewport area, paints all semantic diffs inline with an overview rail,
 * supports lossless key-sorted alignment, synchronized scrolling, collapsible diff drawer,
 * F7/Shift+F7 navigation, and full Light/Dark theme adaptation.
 */
final class JsonComparePanel extends JPanel {
    final JsonWorkspace workspace;
    final ApiJsonEditor left, right;
    final JLabel status = ToolLayout.label("左侧为原始 JSON，右侧为待比较 JSON；支持粘贴、加载文件或选择已打开文档。", 11, false);
    final JLabel focusInfo = ToolLayout.label("", 11, false);
    final JButton compare, copy, prevBtn, nextBtn, alignBtn, swapBtn;
    final JToggleButton syncScrollToggle, drawerToggle;
    final JToggleButton filterAll, filterChanged, filterAdded, filterRemoved;
    final JLabel navCounter = ToolLayout.label("0 / 0", 12, true);
    final JTextField diffFilterField = new JTextField(18);
    final JLabel drawerTitle = ToolLayout.label("差异明细", 12, true);
    final JLabel drawerHint = ToolLayout.label("双击行复制 JSONPath · F7 / Shift+F7 逐项跳转", 11, false);
    final JButton drawerCollapseBtn;

    final DefaultTableModel rows = new DefaultTableModel(new Object[]{"变化", "字段路径", "左侧值", "右侧值"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    final JTable table = new JTable(rows);
    final TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(rows);

    final JPanel topBar = new JPanel(new BorderLayout(10, 0));
    final JPanel editorsCard = new JPanel(new BorderLayout());
    final JPanel leftPaneCard = new JPanel(new BorderLayout());
    final JPanel rightPaneCard = new JPanel(new BorderLayout());
    final JPanel leftHeader = new JPanel(new BorderLayout(6, 0));
    final JPanel rightHeader = new JPanel(new BorderLayout(6, 0));
    final JLabel leftMeta = ToolLayout.label("", 11, false);
    final JLabel rightMeta = ToolLayout.label("", 11, false);
    final JPanel drawerPanel = new JPanel(new BorderLayout());
    final JPanel drawerHeader = new JPanel(new BorderLayout(8, 0));
    final JScrollPane tableScroll = new JScrollPane(table);
    final JPanel footerBar = new JPanel(new BorderLayout(10, 0));
    final JSplitPane verticalSplit;
    final OverviewTrack overviewTrack = new OverviewTrack();

    JsonDataTools.Comparison result;
    SwingWorker<JsonDataTools.Comparison, Void> worker;
    int generation;
    boolean closed;
    boolean syncingScroll;
    boolean drawerExpanded = true;
    int savedDividerLocation = -1;
    String activeKindFilter = "ALL"; // ALL | CHANGED | ADDED | REMOVED
    int focusedDiffModelIndex = -1;
    Object leftHighlight, rightHighlight;

    JsonComparePanel(JsonWorkspace workspace) {
        super(new BorderLayout(0, 0));
        this.workspace = workspace;

        JsonWorkspace.Document current = workspace.current();
        left = editor(current == null ? "" : current.source.getText(), "左侧 / 原始");
        right = editor("", "右侧 / 修改后");

        // Primary global toolbar (single compact 46px row)
        topBar.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        compare = compactBtn("开始对比", true, this::start);
        compare.setToolTipText("按字段语义比较左右 JSON（Ctrl+Enter）");

        prevBtn = iconStepBtn("▲", "上一处差异（Shift+F7）", () -> stepDiff(-1));
        nextBtn = iconStepBtn("▼", "下一处差异（F7）", () -> stepDiff(1));
        prevBtn.setEnabled(false);
        nextBtn.setEnabled(false);
        navCounter.setHorizontalAlignment(SwingConstants.CENTER);
        navCounter.setPreferredSize(new Dimension(54, 26));

        JPanel stepper = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        stepper.setOpaque(false);
        stepper.add(prevBtn);
        stepper.add(navCounter);
        stepper.add(nextBtn);

        filterAll = pillToggle("全部 0", true, () -> setKindFilter("ALL"));
        filterChanged = pillToggle("~ 变化 0", false, () -> setKindFilter("CHANGED"));
        filterAdded = pillToggle("+ 新增 0", false, () -> setKindFilter("ADDED"));
        filterRemoved = pillToggle("- 删除 0", false, () -> setKindFilter("REMOVED"));
        ButtonGroup filterGroup = new ButtonGroup();
        filterGroup.add(filterAll);
        filterGroup.add(filterChanged);
        filterGroup.add(filterAdded);
        filterGroup.add(filterRemoved);

        JPanel topLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        topLeft.setOpaque(false);
        topLeft.add(compare);
        topLeft.add(stepper);
        topLeft.add(filterAll);
        topLeft.add(filterChanged);
        topLeft.add(filterAdded);
        topLeft.add(filterRemoved);

        alignBtn = compactBtn("按键排序对齐", false, this::alignAndCompare);
        alignBtn.setToolTipText("格式化并按对象字段名排序左右副本（不改原文档），让同类字段行行对齐");
        swapBtn = compactBtn("交换左右", false, this::swapSides);
        syncScrollToggle = compactToggle("同步滚动", true, null);
        syncScrollToggle.setToolTipText("开启后左右编辑区纵向同步滚动");
        drawerToggle = compactToggle("差异面板", true, null);
        drawerToggle.addActionListener(e -> setDrawerExpanded(drawerToggle.isSelected()));
        drawerToggle.setToolTipText("展开或收起底部差异列表；收起后代码区占比可达 88%");
        copy = compactBtn("复制报告", false, this::copy);
        copy.setEnabled(false);

        JPanel topRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        topRight.setOpaque(false);
        topRight.add(alignBtn);
        topRight.add(swapBtn);
        topRight.add(syncScrollToggle);
        topRight.add(drawerToggle);
        topRight.add(copy);

        topBar.add(topLeft, BorderLayout.WEST);
        topBar.add(topRight, BorderLayout.EAST);
        add(topBar, BorderLayout.NORTH);

        // Side-by-side compact editor panes + center Diff Overview Track
        buildSidePane(leftPaneCard, leftHeader, left, leftMeta, "原始", true);
        buildSidePane(rightPaneCard, rightHeader, right, rightMeta, "修改后", false);

        installDiffPainters(left, true);
        installDiffPainters(right, false);
        installSyncScroll();

        JPanel sideGrid = new JPanel(new LayoutManager() {
            @Override public void addLayoutComponent(String name, Component comp) {}
            @Override public void removeLayoutComponent(Component comp) {}
            @Override public Dimension preferredLayoutSize(Container parent) { return new Dimension(1100, 560); }
            @Override public Dimension minimumLayoutSize(Container parent) { return new Dimension(480, 220); }
            @Override public void layoutContainer(Container parent) {
                Insets in = parent.getInsets();
                int w = Math.max(0, parent.getWidth() - in.left - in.right);
                int h = Math.max(0, parent.getHeight() - in.top - in.bottom);
                int trackW = 16;
                int half = Math.max(120, (w - trackW) / 2);
                int rightW = Math.max(120, w - trackW - half);
                leftPaneCard.setBounds(in.left, in.top, half, h);
                overviewTrack.setBounds(in.left + half, in.top, trackW, h);
                rightPaneCard.setBounds(in.left + half + trackW, in.top, rightW, h);
            }
        });
        sideGrid.setOpaque(false);
        sideGrid.setBorder(BorderFactory.createEmptyBorder(8, 12, 4, 12));
        sideGrid.add(leftPaneCard);
        sideGrid.add(overviewTrack);
        sideGrid.add(rightPaneCard);
        editorsCard.setOpaque(false);
        editorsCard.add(sideGrid, BorderLayout.CENTER);

        // Collapsible Bottom Diff Drawer
        table.setRowHeight(30);
        table.setRowSorter(sorter);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setShowHorizontalLines(true);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.getColumnModel().getColumn(0).setPreferredWidth(92);
        table.getColumnModel().getColumn(0).setMaxWidth(116);
        table.getColumnModel().getColumn(1).setPreferredWidth(360);
        table.getColumnModel().getColumn(2).setPreferredWidth(260);
        table.getColumnModel().getColumn(3).setPreferredWidth(260);
        table.setDefaultRenderer(Object.class, new DiffCellRenderer());
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) locate();
        });
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) copySelectedPath();
            }
        });

        diffFilterField.putClientProperty("JTextField.placeholderText", "筛选路径或字段值…");
        diffFilterField.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        diffFilterField.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        diffFilterField.setPreferredSize(new Dimension(210, 24));
        Desktop.changed(diffFilterField, this::applyTableFilter);

        drawerCollapseBtn = compactBtn("收起", false, () -> setDrawerExpanded(false));
        drawerCollapseBtn.setMargin(new Insets(2, 8, 2, 8));

        JPanel drawerLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        drawerLeft.setOpaque(false);
        drawerLeft.add(drawerTitle);
        drawerLeft.add(diffFilterField);

        JPanel drawerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        drawerRight.setOpaque(false);
        drawerRight.add(drawerHint);
        drawerRight.add(drawerCollapseBtn);

        drawerHeader.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        drawerHeader.add(drawerLeft, BorderLayout.WEST);
        drawerHeader.add(drawerRight, BorderLayout.EAST);

        tableScroll.setBorder(null);
        tableScroll.setColumnHeaderView(table.getTableHeader());

        JPanel drawerCard = new JPanel(new BorderLayout());
        drawerCard.add(drawerHeader, BorderLayout.NORTH);
        drawerCard.add(tableScroll, BorderLayout.CENTER);
        drawerPanel.setOpaque(false);
        drawerPanel.setBorder(BorderFactory.createEmptyBorder(4, 12, 8, 12));
        drawerPanel.add(drawerCard, BorderLayout.CENTER);
        drawerPanel.setMinimumSize(new Dimension(200, 96));

        verticalSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, editorsCard, drawerPanel) {
            boolean sized;
            @Override public void doLayout() {
                if (!sized && getHeight() > 260 && drawerExpanded) {
                    sized = true;
                    setDividerLocation((int) (getHeight() * 0.76));
                }
                super.doLayout();
            }
        };
        verticalSplit.setResizeWeight(0.76);
        verticalSplit.setContinuousLayout(true);
        verticalSplit.setBorder(null);
        verticalSplit.setDividerSize(6);
        add(verticalSplit, BorderLayout.CENTER);

        // Ultra-slim status footer
        footerBar.setBorder(BorderFactory.createEmptyBorder(4, 12, 5, 12));
        footerBar.add(status, BorderLayout.WEST);
        footerBar.add(focusInfo, BorderLayout.EAST);
        add(footerBar, BorderLayout.SOUTH);

        listen(left, leftMeta);
        listen(right, rightMeta);
        syncEditorMeta(left, leftMeta);
        syncEditorMeta(right, rightMeta);

        // Keyboard shortcuts: F7 / Shift+F7 for diff navigation, Ctrl+Enter to compare
        bindKey("F7", "next-diff", () -> stepDiff(1));
        bindKey("shift F7", "prev-diff", () -> stepDiff(-1));
        bindKey("control ENTER", "run-compare", this::start);

        setPreferredSize(new Dimension(1320, 840));
        applyTheme();
    }

    static ApiJsonEditor editor(String value, String label) {
        return new ApiJsonEditor(new JTextArea(value), true, ApiJsonEditor.defaults(), label);
    }

    private void buildSidePane(JPanel card, JPanel header, ApiJsonEditor editor, JLabel meta, String title, boolean isLeft) {
        // Hide redundant default toolbar and bottom bar to maximize code viewport height
        editor.tools.setVisible(false);
        editor.features.bottom.setVisible(false);
        editor.features.onStructureChanged = () -> syncEditorMeta(editor, meta);

        JComponent dot = new JComponent() {
            @Override public Dimension getPreferredSize() { return new Dimension(10, 10); }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(isLeft ? new Color(0xE1, 0x1D, 0x48) : new Color(0x10, 0xB9, 0x81));
                g2.fillOval(1, 1, 8, 8);
                g2.dispose();
            }
        };

        JComboBox<String> docs = new JComboBox<>();
        docs.addItem("选择文档…");
        final List<JsonWorkspace.Document> available = new ArrayList<>(workspace.documents);
        for (JsonWorkspace.Document doc : available) docs.addItem(doc.title.getText());
        docs.setMaximumRowCount(12);
        docs.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        docs.setPreferredSize(new Dimension(132, 24));
        docs.addActionListener(event -> {
            int i = docs.getSelectedIndex() - 1;
            if (i >= 0 && i < available.size()) {
                editor.source.setText(available.get(i).source.getText());
                docs.setSelectedIndex(0);
            }
        });

        JButton openBtn = miniBtn("打开", "从本地文件加载 JSON", () -> load(editor));
        JButton pasteBtn = miniBtn("粘贴", "从剪贴板粘贴 JSON", () -> pasteInto(editor));

        JPanel leftGroup = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        leftGroup.setOpaque(false);
        leftGroup.add(dot);
        leftGroup.add(ToolLayout.label(title, 12, true));
        leftGroup.add(docs);
        leftGroup.add(openBtn);
        leftGroup.add(pasteBtn);

        JButton fmtBtn = miniBtn("格式化", "美化当前侧 JSON", () -> editor.features.transform(true));
        JToggleButton wrapBtn = miniToggle("换行", editor.wrap, () -> editor.setWrap(!editor.wrap));
        JButton findBtn = miniBtn("查找", "在本侧查找（Ctrl+F）", editor::showFind);

        JPanel rightGroup = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        rightGroup.setOpaque(false);
        rightGroup.add(meta);
        rightGroup.add(fmtBtn);
        rightGroup.add(wrapBtn);
        rightGroup.add(findBtn);

        header.setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
        header.add(leftGroup, BorderLayout.WEST);
        header.add(rightGroup, BorderLayout.EAST);

        card.add(header, BorderLayout.NORTH);
        card.add(editor, BorderLayout.CENTER);
        card.setMinimumSize(new Dimension(220, 200));
    }

    private void syncEditorMeta(ApiJsonEditor editor, JLabel meta) {
        int lines = Math.max(1, editor.text.getDocument().getDefaultRootElement().getElementCount());
        String s = editor.features.status.getText();
        String compact;
        if (s != null && s.contains("JSON 有效")) {
            compact = lines + " 行 · JSON 有效";
            meta.setForeground(AppTheme.current().dark ? new Color(0x6E, 0xE7, 0xB7) : new Color(0x0F, 0x76, 0x6E));
        } else if (s != null && s.startsWith("✕")) {
            compact = lines + " 行 · 语法有误";
            meta.setForeground(Desktop.RED);
        } else {
            compact = lines + " 行";
            meta.setForeground(ToolLayout.MUTED);
        }
        meta.setText(compact);
        meta.setToolTipText(s == null || s.isEmpty() ? compact : s);
    }

    private void installDiffPainters(ApiJsonEditor editor, boolean isLeft) {
        editor.features.diffBackgroundPainter = g -> paintAllDiffBands(g, editor, isLeft);
        editor.features.diffOverlayPainter = g -> paintFocusedDiffOutline(g, editor, isLeft);
    }

    private void paintAllDiffBands(Graphics2D g, ApiJsonEditor editor, boolean isLeft) {
        JsonDataTools.Comparison cmp = result;
        if (cmp == null || cmp.differences.isEmpty()) return;
        Rectangle clip = g.getClipBounds();
        if (clip == null) return;
        int docLen = editor.text.getDocument().getLength();
        int width = editor.text.getWidth();
        boolean dark = AppTheme.current().dark;

        Color delBg = dark ? new Color(0x45, 0x1E, 0x26) : new Color(0xFF, 0xED, 0xEF);
        Color delBar = dark ? new Color(0xFB, 0x71, 0x85) : new Color(0xE1, 0x1D, 0x48);
        Color addBg = dark ? new Color(0x18, 0x38, 0x2C) : new Color(0xEC, 0xFD, 0xF5);
        Color addBar = dark ? new Color(0x34, 0xD3, 0x99) : new Color(0x10, 0xB9, 0x81);
        Color chgBg = dark ? new Color(0x3B, 0x2E, 0x18) : new Color(0xFF, 0xFB, 0xEB);
        Color chgBar = dark ? new Color(0xFB, 0xBF, 0x24) : new Color(0xD9, 0x77, 0x06);
        Color valAccent = dark ? new Color(0x63, 0x45, 0x16, 175) : new Color(0xFE, 0xF0, 0x8A, 175);

        int visFrom = Math.max(0, editor.text.viewToModel(new Point(0, Math.max(0, clip.y - 40))));
        int visTo = Math.min(docLen, editor.text.viewToModel(new Point(width, clip.y + clip.height + 40)) + 2);

        for (JsonDataTools.Difference d : cmp.differences) {
            if (!matchesKindFilter(d.kind)) continue;
            JsonStructure.Node node = isLeft ? d.left : d.right;
            if (node == null) continue;
            int start = Math.max(0, Math.min(docLen, node.keyStart >= 0 ? node.keyStart : node.start));
            int end = Math.max(start, Math.min(docLen, node.end));
            if (end < visFrom || start > visTo) continue;
            try {
                Rectangle rStart = editor.text.modelToView(start);
                Rectangle rEnd = editor.text.modelToView(Math.max(start, end - 1));
                if (rStart == null || rEnd == null) continue;
                int y = rStart.y;
                int h = Math.max(rStart.height, (rEnd.y + rEnd.height) - rStart.y);
                boolean isAdd = "新增".equals(d.kind);
                boolean isDel = "删除".equals(d.kind);
                g.setColor(isAdd ? addBg : isDel ? delBg : chgBg);
                g.fillRect(0, y, width, h);
                g.setColor(isAdd ? addBar : isDel ? delBar : chgBar);
                g.fillRect(0, y, 3, h);

                // Value-span accent for changed scalar fields on a single line
                if (!isAdd && !isDel && node.start >= 0 && node.end <= docLen && rStart.y == rEnd.y) {
                    Rectangle rv1 = editor.text.modelToView(node.start);
                    Rectangle rv2 = editor.text.modelToView(node.end);
                    if (rv1 != null && rv2 != null && rv2.x > rv1.x) {
                        g.setColor(valAccent);
                        g.fillRoundRect(rv1.x - 2, rv1.y + 1, (rv2.x - rv1.x) + 4, Math.max(12, rv1.height - 2), 4, 4);
                    }
                }
            } catch (BadLocationException ignored) {
            }
        }
    }

    private void paintFocusedDiffOutline(Graphics2D g, ApiJsonEditor editor, boolean isLeft) {
        JsonDataTools.Comparison cmp = result;
        if (cmp == null || focusedDiffModelIndex < 0 || focusedDiffModelIndex >= cmp.differences.size()) return;
        JsonDataTools.Difference d = cmp.differences.get(focusedDiffModelIndex);
        JsonStructure.Node node = isLeft ? d.left : d.right;
        if (node == null) return;
        int docLen = editor.text.getDocument().getLength();
        int start = Math.max(0, Math.min(docLen, node.keyStart >= 0 ? node.keyStart : node.start));
        int end = Math.max(start, Math.min(docLen, node.end));
        try {
            Rectangle rStart = editor.text.modelToView(start);
            Rectangle rEnd = editor.text.modelToView(Math.max(start, end - 1));
            if (rStart == null || rEnd == null) return;
            int y = rStart.y;
            int h = Math.max(rStart.height, (rEnd.y + rEnd.height) - rStart.y);
            Color accent = AppTheme.current().accent;
            g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 190));
            g.setStroke(new BasicStroke(1.4f));
            g.drawRect(1, y, Math.max(10, editor.text.getWidth() - 3), Math.max(10, h - 1));
        } catch (BadLocationException ignored) {
        }
    }

    private void installSyncScroll() {
        JScrollBar lb = left.scroll.getVerticalScrollBar();
        JScrollBar rb = right.scroll.getVerticalScrollBar();
        AdjustmentListener syncL = e -> syncBar(lb, rb);
        AdjustmentListener syncR = e -> syncBar(rb, lb);
        lb.addAdjustmentListener(syncL);
        rb.addAdjustmentListener(syncR);
    }

    private void syncBar(JScrollBar source, JScrollBar target) {
        if (syncingScroll || !syncScrollToggle.isSelected()) return;
        int srcMax = Math.max(1, source.getMaximum() - source.getVisibleAmount());
        int dstMax = Math.max(0, target.getMaximum() - target.getVisibleAmount());
        if (dstMax <= 0) return;
        syncingScroll = true;
        try {
            double ratio = Math.min(1.0, Math.max(0.0, source.getValue() / (double) srcMax));
            target.setValue((int) Math.round(ratio * dstMax));
        } finally {
            syncingScroll = false;
        }
    }

    private void listen(ApiJsonEditor editor, JLabel meta) {
        editor.text.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { invalidateResult(); syncEditorMeta(editor, meta); }
            @Override public void removeUpdate(DocumentEvent e) { invalidateResult(); syncEditorMeta(editor, meta); }
            @Override public void changedUpdate(DocumentEvent e) {}
        });
    }

    void invalidateResult() {
        generation++;
        result = null;
        focusedDiffModelIndex = -1;
        rows.setRowCount(0);
        clearHighlights();
        copy.setEnabled(false);
        updateSummaryControls(0, 0, 0, 0);
        focusInfo.setText("");
        status.setText("内容已变化，点击「开始对比」或按 Ctrl+Enter 查看最新差异");
        left.text.repaint();
        right.text.repaint();
        overviewTrack.repaint();
    }

    void load(ApiJsonEditor editor) {
        JFileChooser chooser = workspace.openChooser();
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path file = chooser.getSelectedFile().toPath();
        String before = editor.text.getText();
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception { return JsonWorkspace.read(file); }
            @Override protected void done() {
                if (closed) return;
                try {
                    if (!editor.text.getText().equals(before)) {
                        status.setText("读取期间内容已变化，未覆盖，请重新加载文件");
                        return;
                    }
                    editor.source.setText(get());
                } catch (Exception error) {
                    status.setText("读取失败：" + JsonWorkspace.message(error));
                }
            }
        }.execute();
    }

    private void pasteInto(ApiJsonEditor editor) {
        try {
            Object data = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (data instanceof String) {
                editor.source.setText((String) data);
                status.setText("已从剪贴板载入内容");
            }
        } catch (Exception ex) {
            status.setText("剪贴板暂无可用文本");
        }
    }

    private void swapSides() {
        String a = left.source.getText();
        String b = right.source.getText();
        left.source.setText(b);
        right.source.setText(a);
        if (!a.trim().isEmpty() && !b.trim().isEmpty()) start();
    }

    /** Formats and recursively sorts object keys on both disposable copies for line-by-line visual alignment. */
    void alignAndCompare() {
        String a = left.text.getText().trim();
        String b = right.text.getText().trim();
        if (a.isEmpty() && b.isEmpty()) {
            status.setText("请先在左侧和右侧填入 JSON 内容");
            return;
        }
        try {
            String sortedA = a.isEmpty() ? "" : JsonDataTools.sortKeysPretty(left.text.getText(), "左侧");
            String sortedB = b.isEmpty() ? "" : JsonDataTools.sortKeysPretty(right.text.getText(), "右侧");
            if (!sortedA.isEmpty()) left.source.setText(sortedA);
            if (!sortedB.isEmpty()) right.source.setText(sortedB);
            if (!sortedA.isEmpty() && !sortedB.isEmpty()) {
                start();
                status.setText("已完成按键排序对齐，正在重新对比…");
            } else {
                status.setText("已按对象字段名排序并美化当前内容");
            }
        } catch (Exception ex) {
            status.setText("对齐失败：" + JsonWorkspace.message(ex));
        }
    }

    void start() {
        if (worker != null) worker.cancel(true);
        final String a = left.text.getText(), b = right.text.getText();
        final int expected = ++generation;
        result = null;
        focusedDiffModelIndex = -1;
        rows.setRowCount(0);
        clearHighlights();
        copy.setEnabled(false);
        status.setText("正在后台比较…");
        worker = new SwingWorker<JsonDataTools.Comparison, Void>() {
            @Override protected JsonDataTools.Comparison doInBackground() {
                return new JsonDataTools.Comparison(a, b);
            }
            @Override protected void done() {
                if (closed || expected != generation) return;
                try {
                    apply(get());
                } catch (Exception error) {
                    status.setText("对比失败：" + JsonWorkspace.message(error));
                }
            }
        };
        worker.execute();
    }

    void apply(JsonDataTools.Comparison value) {
        result = value;
        rows.setRowCount(0);
        int added = 0, removed = 0, changed = 0;
        for (JsonDataTools.Difference d : value.differences) {
            rows.addRow(new Object[]{d.kind, d.path, JsonStructure.brief(d.before), JsonStructure.brief(d.after)});
            if ("新增".equals(d.kind)) added++;
            else if ("删除".equals(d.kind)) removed++;
            else changed++;
        }
        copy.setEnabled(true);
        activeKindFilter = "ALL";
        filterAll.setSelected(true);
        updateSummaryControls(value.differences.size(), changed, added, removed);
        applyTableFilter();

        status.setText(value.differences.isEmpty()
            ? "两份 JSON 内容一致（忽略字段顺序、格式空白及等值数字写法）"
            : (value.truncated ? "结果已截断：仅展示前 " + JsonDataTools.MAX_DIFFS + " 处 · " : "")
                + "新增 " + added + " · 删除 " + removed + " · 变化 " + changed + " · F7 / Shift+F7 逐项跳转");

        if (table.getRowCount() > 0) {
            table.setRowSelectionInterval(0, 0);
        } else {
            focusedDiffModelIndex = -1;
            focusInfo.setText("");
        }
        left.text.repaint();
        right.text.repaint();
        overviewTrack.repaint();
    }

    private void updateSummaryControls(int total, int changed, int added, int removed) {
        filterAll.setText("全部 " + total);
        filterChanged.setText("~ 变化 " + changed);
        filterAdded.setText("+ 新增 " + added);
        filterRemoved.setText("- 删除 " + removed);
        drawerTitle.setText("差异明细（" + total + " 处）");
        updateStepperLabel();
    }

    private void updateStepperLabel() {
        int visible = table.getRowCount();
        int sel = table.getSelectedRow();
        navCounter.setText(visible <= 0 ? "0 / 0" : (Math.max(0, sel) + 1) + " / " + visible);
        prevBtn.setEnabled(visible > 0);
        nextBtn.setEnabled(visible > 0);
    }

    private void setKindFilter(String kind) {
        activeKindFilter = kind;
        applyTableFilter();
        left.text.repaint();
        right.text.repaint();
        overviewTrack.repaint();
    }

    private boolean matchesKindFilter(String kind) {
        if ("ALL".equals(activeKindFilter)) return true;
        if ("ADDED".equals(activeKindFilter)) return "新增".equals(kind);
        if ("REMOVED".equals(activeKindFilter)) return "删除".equals(kind);
        return !"新增".equals(kind) && !"删除".equals(kind);
    }

    private void applyTableFilter() {
        final String kw = diffFilterField.getText() == null ? "" : diffFilterField.getText().trim().toLowerCase(Locale.ROOT);
        if ("ALL".equals(activeKindFilter) && kw.isEmpty()) {
            sorter.setRowFilter(null);
        } else {
            sorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
                @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                    String kind = Objects.toString(entry.getValue(0), "");
                    if (!matchesKindFilter(kind)) return false;
                    if (kw.isEmpty()) return true;
                    for (int i = 0; i < 4; i++) {
                        if (Objects.toString(entry.getValue(i), "").toLowerCase(Locale.ROOT).contains(kw)) return true;
                    }
                    return false;
                }
            });
        }
        if (table.getRowCount() > 0 && table.getSelectedRow() < 0) {
            table.setRowSelectionInterval(0, 0);
        }
        updateStepperLabel();
    }

    void stepDiff(int delta) {
        int count = table.getRowCount();
        if (count <= 0) return;
        int cur = table.getSelectedRow();
        int next = cur < 0 ? 0 : Math.floorMod(cur + delta, count);
        table.setRowSelectionInterval(next, next);
        Rectangle cell = table.getCellRect(next, 0, true);
        table.scrollRectToVisible(cell);
    }

    void setDrawerExpanded(boolean expanded) {
        if (drawerExpanded == expanded) return;
        drawerExpanded = expanded;
        drawerToggle.setSelected(expanded);
        if (!expanded) {
            savedDividerLocation = verticalSplit.getDividerLocation();
            drawerPanel.setVisible(false);
            verticalSplit.setDividerSize(0);
        } else {
            drawerPanel.setVisible(true);
            verticalSplit.setDividerSize(6);
            int target = savedDividerLocation > 160 ? savedDividerLocation : (int) (Math.max(400, verticalSplit.getHeight()) * 0.76);
            SwingUtilities.invokeLater(() -> verticalSplit.setDividerLocation(target));
        }
        verticalSplit.revalidate();
        verticalSplit.repaint();
    }

    void clearHighlights() {
        if (leftHighlight != null) left.text.getHighlighter().removeHighlight(leftHighlight);
        if (rightHighlight != null) right.text.getHighlighter().removeHighlight(rightHighlight);
        leftHighlight = null;
        rightHighlight = null;
    }

    void locate() {
        int row = table.getSelectedRow();
        updateStepperLabel();
        if (result == null || row < 0) {
            focusedDiffModelIndex = -1;
            focusInfo.setText("");
            return;
        }
        clearHighlights();
        int modelRow = table.convertRowIndexToModel(row);
        focusedDiffModelIndex = modelRow;
        JsonDataTools.Difference diff = result.differences.get(modelRow);
        boolean dark = AppTheme.current().dark;
        Color leftSel = dark ? new Color(0x7F, 0x29, 0x3A) : new Color(0xFF, 0xD6, 0xDC);
        Color rightSel = dark ? new Color(0x1C, 0x5A, 0x43) : new Color(0xC6, 0xF3, 0xDC);
        boolean prevSync = syncingScroll;
        syncingScroll = true;
        try {
            leftHighlight = locate(left, diff.left, leftSel);
            rightHighlight = locate(right, diff.right, rightSel);
        } finally {
            syncingScroll = prevSync;
        }
        String lLine = diff.left == null ? "—" : ("第 " + lineOf(left, diff.left.start) + " 行");
        String rLine = diff.right == null ? "—" : ("第 " + lineOf(right, diff.right.start) + " 行");
        focusInfo.setText("焦点：" + diff.path + "（左 " + lLine + " / 右 " + rLine + "）");
        left.text.repaint();
        right.text.repaint();
        overviewTrack.repaint();
    }

    private static int lineOf(ApiJsonEditor editor, int offset) {
        int clamped = Math.max(0, Math.min(offset, editor.text.getDocument().getLength()));
        return editor.text.getDocument().getDefaultRootElement().getElementIndex(clamped) + 1;
    }

    static Object locate(ApiJsonEditor editor, JsonStructure.Node node, Color color) {
        if (node == null) {
            editor.text.select(0, 0);
            return null;
        }
        editor.features.view("text");
        editor.features.reveal(node.start);
        int start = node.keyStart >= 0 ? node.keyStart : node.start;
        editor.text.select(start, node.end);
        try {
            Object highlight = editor.text.getHighlighter().addHighlight(start, node.end, new DefaultHighlighter.DefaultHighlightPainter(color));
            Rectangle r = editor.text.modelToView(start);
            if (r != null) {
                Rectangle padded = new Rectangle(Math.max(0, r.x - 16), Math.max(0, r.y - 72), r.width + 32, r.height + 144);
                editor.text.scrollRectToVisible(padded);
            }
            return highlight;
        } catch (BadLocationException ignored) {
            return null;
        }
    }

    private void copySelectedPath() {
        int row = table.getSelectedRow();
        if (result == null || row < 0) return;
        JsonDataTools.Difference diff = result.differences.get(table.convertRowIndexToModel(row));
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(diff.path), null);
            status.setText("已复制字段路径：" + diff.path);
        } catch (Exception ex) {
            status.setText("复制路径失败：" + JsonWorkspace.message(ex));
        }
    }

    void copy() {
        if (result == null) return;
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(result.report()), null);
            status.setText("已复制差异报告" + (result.truncated ? "（仅前 " + JsonDataTools.MAX_DIFFS + " 处）" : ""));
        } catch (Exception error) {
            status.setText("复制失败：" + JsonWorkspace.message(error));
        }
    }

    void close() {
        closed = true;
        if (worker != null) worker.cancel(true);
        for (ApiJsonEditor editor : new ApiJsonEditor[]{left, right}) {
            editor.restyle.stop();
            editor.features.analysis.stop();
            if (editor.features.worker != null) editor.features.worker.cancel(true);
        }
    }

    void applyTheme() {
        AppTheme.Spec t = AppTheme.current();
        boolean dark = t.dark;
        Color winBg = dark ? t.bg : new Color(0xF6, 0xF8, 0xFA);
        Color chromeBg = dark ? t.panel : Color.WHITE;
        Color headerBg = dark ? new Color(0x23, 0x27, 0x31) : new Color(0xF8, 0xFA, 0xFC);
        Color cardBorder = t.border;

        setBackground(winBg);
        topBar.setBackground(chromeBg);
        topBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, cardBorder),
            BorderFactory.createEmptyBorder(8, 12, 8, 12)));

        Border cardLine = BorderFactory.createLineBorder(cardBorder, 1);
        leftPaneCard.setBackground(t.bg);
        leftPaneCard.setBorder(cardLine);
        rightPaneCard.setBackground(t.bg);
        rightPaneCard.setBorder(cardLine);

        Border headerBorder = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, cardBorder),
            BorderFactory.createEmptyBorder(5, 8, 5, 8));
        leftHeader.setBackground(headerBg);
        leftHeader.setBorder(headerBorder);
        rightHeader.setBackground(headerBg);
        rightHeader.setBorder(headerBorder);

        drawerHeader.setBackground(headerBg);
        drawerHeader.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, cardBorder),
            BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        if (drawerPanel.getComponentCount() > 0 && drawerPanel.getComponent(0) instanceof JComponent) {
            ((JComponent) drawerPanel.getComponent(0)).setBorder(cardLine);
            ((JComponent) drawerPanel.getComponent(0)).setBackground(chromeBg);
        }

        table.setBackground(chromeBg);
        table.setForeground(t.text);
        table.setGridColor(dark ? new Color(0x2A, 0x30, 0x3E) : new Color(0xED, 0xF2, 0xF7));
        table.setSelectionBackground(dark ? new Color(0x1E, 0x33, 0x52) : new Color(0xEF, 0xF6, 0xFF));
        table.setSelectionForeground(t.text);
        tableScroll.getViewport().setBackground(chromeBg);
        table.getTableHeader().setBackground(headerBg);
        table.getTableHeader().setForeground(t.muted);

        footerBar.setBackground(chromeBg);
        footerBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, cardBorder),
            BorderFactory.createEmptyBorder(4, 12, 5, 12)));
        status.setForeground(t.muted);
        focusInfo.setForeground(t.muted);
        drawerTitle.setForeground(t.text);
        drawerHint.setForeground(t.muted);
        navCounter.setForeground(t.text);

        compare.putClientProperty("FlatLaf.style", "arc: 8; background: " + AppTheme.hex(t.accent) + "; foreground: #FFFFFF; borderWidth: 0; font: bold");
        String secondaryStyle = "arc: 8; borderColor: " + AppTheme.hex(cardBorder);
        for (JButton b : new JButton[]{alignBtn, swapBtn, copy, drawerCollapseBtn, prevBtn, nextBtn}) {
            b.putClientProperty("FlatLaf.style", secondaryStyle);
        }
        String toggleStyle = "arc: 8; borderColor: " + AppTheme.hex(cardBorder)
            + "; selectedBackground: " + AppTheme.hex(t.rowHighlight)
            + "; selectedForeground: " + AppTheme.hex(t.accent);
        syncScrollToggle.putClientProperty("FlatLaf.style", toggleStyle);
        drawerToggle.putClientProperty("FlatLaf.style", toggleStyle);

        stylePill(filterAll, t.accent, t.rowHighlight, cardBorder);
        stylePill(filterChanged, dark ? new Color(0xFC, 0xD3, 0x4D) : new Color(0xB4, 0x53, 0x09),
            dark ? new Color(0x3B, 0x2E, 0x18) : new Color(0xFF, 0xFB, 0xEB), cardBorder);
        stylePill(filterAdded, dark ? new Color(0x6E, 0xE7, 0xB7) : new Color(0x04, 0x78, 0x57),
            dark ? new Color(0x18, 0x38, 0x2C) : new Color(0xEC, 0xFD, 0xF5), cardBorder);
        stylePill(filterRemoved, dark ? new Color(0xFD, 0xA4, 0xAF) : new Color(0xBE, 0x12, 0x3C),
            dark ? new Color(0x45, 0x1E, 0x26) : new Color(0xFF, 0xED, 0xEF), cardBorder);

        left.features.setDark(dark);
        right.features.setDark(dark);
        syncEditorMeta(left, leftMeta);
        syncEditorMeta(right, rightMeta);
        overviewTrack.repaint();
        repaint();
    }

    private static void stylePill(JToggleButton btn, Color fg, Color selectedBg, Color border) {
        btn.putClientProperty("FlatLaf.style",
            "arc: 999; borderColor: " + AppTheme.hex(border)
                + "; foreground: " + AppTheme.hex(fg)
                + "; selectedBackground: " + AppTheme.hex(selectedBg)
                + "; selectedForeground: " + AppTheme.hex(fg));
    }

    private void bindKey(String stroke, String name, Runnable action) {
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(stroke), name);
        getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { action.run(); }
        });
    }

    private static JButton compactBtn(String text, boolean primary, Runnable action) {
        JButton b = ToolLayout.action(text, action);
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI", primary ? Font.BOLD : Font.PLAIN, 12));
        b.setMargin(new Insets(4, 11, 4, 11));
        return b;
    }

    private static JButton iconStepBtn(String text, String tip, Runnable action) {
        JButton b = ToolLayout.action(text, action);
        b.setFocusable(false);
        b.setToolTipText(tip);
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 10));
        b.setMargin(new Insets(4, 7, 4, 7));
        return b;
    }

    private static JToggleButton compactToggle(String text, boolean selected, Runnable action) {
        JToggleButton b = new JToggleButton(text, selected);
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        b.setMargin(new Insets(4, 10, 4, 10));
        if (action != null) b.addActionListener(e -> action.run());
        return b;
    }

    private static JToggleButton pillToggle(String text, boolean selected, Runnable action) {
        JToggleButton b = new JToggleButton(text, selected);
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
        b.setMargin(new Insets(3, 9, 3, 9));
        b.addActionListener(e -> action.run());
        return b;
    }

    private static JButton miniBtn(String text, String tip, Runnable action) {
        JButton b = ToolLayout.action(text, action);
        b.setFocusable(false);
        b.setToolTipText(tip);
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        b.setMargin(new Insets(2, 7, 2, 7));
        return b;
    }

    private static JToggleButton miniToggle(String text, boolean selected, Runnable action) {
        JToggleButton b = new JToggleButton(text, selected);
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        b.setMargin(new Insets(2, 7, 2, 7));
        b.addActionListener(e -> action.run());
        return b;
    }

    /** Vertical center overview rail showing proportional positions of all differences; click to jump. */
    private final class OverviewTrack extends JComponent {
        OverviewTrack() {
            setToolTipText("差异分布概览 · 点击色块跳转到对应差异");
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) { jumpToRatio(e.getY()); }
            });
        }

        private void jumpToRatio(int clickY) {
            JsonDataTools.Comparison cmp = result;
            if (cmp == null || cmp.differences.isEmpty() || getHeight() <= 40) return;
            int topPad = 42, usable = Math.max(20, getHeight() - topPad - 8);
            double target = Math.max(0.0, Math.min(1.0, (clickY - topPad) / (double) usable));
            int bestViewRow = -1;
            double bestDist = Double.MAX_VALUE;
            int maxLen = Math.max(1, Math.max(left.text.getDocument().getLength(), right.text.getDocument().getLength()));
            for (int vr = 0; vr < table.getRowCount(); vr++) {
                int mr = table.convertRowIndexToModel(vr);
                JsonDataTools.Difference d = cmp.differences.get(mr);
                int off = d.left != null ? d.left.start : (d.right != null ? d.right.start : 0);
                double pos = off / (double) maxLen;
                double dist = Math.abs(pos - target);
                if (dist < bestDist) {
                    bestDist = dist;
                    bestViewRow = vr;
                }
            }
            if (bestViewRow >= 0) {
                table.setRowSelectionInterval(bestViewRow, bestViewRow);
                table.scrollRectToVisible(table.getCellRect(bestViewRow, 0, true));
            }
        }

        @Override protected void paintComponent(Graphics raw) {
            Graphics2D g = (Graphics2D) raw.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            AppTheme.Spec t = AppTheme.current();
            int topPad = 40, h = Math.max(16, getHeight() - topPad - 4);
            int x = 3, w = Math.max(6, getWidth() - 6);
            g.setColor(t.dark ? new Color(0x23, 0x27, 0x31) : new Color(0xF1, 0xF5, 0xF9));
            g.fillRoundRect(x, topPad, w, h, 5, 5);

            JsonDataTools.Comparison cmp = result;
            if (cmp != null && !cmp.differences.isEmpty()) {
                int maxLen = Math.max(1, Math.max(left.text.getDocument().getLength(), right.text.getDocument().getLength()));
                Color addC = t.dark ? new Color(0x34, 0xD3, 0x99) : new Color(0x10, 0xB9, 0x81);
                Color delC = t.dark ? new Color(0xFB, 0x71, 0x85) : new Color(0xE1, 0x1D, 0x48);
                Color chgC = t.dark ? new Color(0xFB, 0xBF, 0x24) : new Color(0xD9, 0x77, 0x06);
                for (int i = 0; i < cmp.differences.size(); i++) {
                    JsonDataTools.Difference d = cmp.differences.get(i);
                    if (!matchesKindFilter(d.kind)) continue;
                    int off = d.left != null ? d.left.start : (d.right != null ? d.right.start : 0);
                    int my = topPad + 3 + (int) Math.round((off / (double) maxLen) * Math.max(1, h - 10));
                    boolean focused = i == focusedDiffModelIndex;
                    g.setColor("新增".equals(d.kind) ? addC : "删除".equals(d.kind) ? delC : chgC);
                    g.fillRoundRect(x + 1, my, Math.max(4, w - 2), focused ? 7 : 4, 2, 2);
                    if (focused) {
                        g.setColor(t.accent);
                        g.drawRoundRect(x, my - 1, Math.max(5, w - 1), 8, 2, 2);
                    }
                }
            }
            g.dispose();
        }
    }

    /** Crisp themed diff table renderer with semantic badges and monospace JSONPath/values. */
    private static final class DiffCellRenderer extends DefaultTableCellRenderer {
        private static final Font MONO = ApiJsonEditor.codeFont(12f);
        private static final Font BADGE_FONT = new Font("Microsoft YaHei UI", Font.BOLD, 11);

        @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int col) {
            super.getTableCellRendererComponent(t, value, selected, focus, row, col);
            String txt = Objects.toString(value, "");
            setToolTipText(txt);
            setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
            String kind = Objects.toString(t.getValueAt(row, 0), "");
            boolean dark = AppTheme.current().dark;
            Color addFg = dark ? new Color(0x6E, 0xE7, 0xB7) : new Color(0x04, 0x78, 0x57);
            Color delFg = dark ? new Color(0xFD, 0xA4, 0xAF) : new Color(0xBE, 0x12, 0x3C);
            Color chgFg = dark ? new Color(0xFC, 0xD3, 0x4D) : new Color(0xB4, 0x53, 0x09);

            if (col == 0) {
                setFont(BADGE_FONT);
                String prefix = "新增".equals(kind) ? "+ " : "删除".equals(kind) ? "- " : "~ ";
                setText(prefix + txt);
                setForeground("新增".equals(kind) ? addFg : "删除".equals(kind) ? delFg : chgFg);
            } else {
                setFont(MONO);
                if (col == 1) {
                    setForeground(AppTheme.current().text);
                } else if (col == 2) {
                    setText(txt.isEmpty() ? "—" : txt);
                    setForeground(txt.isEmpty() ? ToolLayout.MUTED : delFg);
                } else {
                    setText(txt.isEmpty() ? "—" : txt);
                    setForeground(txt.isEmpty() ? ToolLayout.MUTED : addFg);
                }
            }
            return this;
        }
    }
}
