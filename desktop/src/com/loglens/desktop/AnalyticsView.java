package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.event.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.util.*;
import java.util.List;
import static com.loglens.desktop.NetworkWorkspace.*;

/** Native analytics layout; parser, rules and persisted controls remain owned by LabWorkspace. */
final class AnalyticsView extends JPanel implements Scrollable {
    static final Color BACK = new Color(249, 251, 255), LINE = new Color(222, 230, 242);
    static final Color BLUE = new Color(37, 92, 244), GREEN = new Color(0, 123, 103), AMBER = new Color(174, 104, 14);
    final LabWorkspace lab;
    final JLabel summary = label("尚无校验结果", 14, false), round = label("当前缓存", 12, false);
    final JLabel chainNote = label("填写预期顺序，查看本轮事件是否被观察到。", 12, false);
    final JLabel resultNote = label("只检查保留的采集数据；通过不代表后端已入库。", 12, false);
    final JPanel chain = new JPanel(new WrapLayout());
    final JComboBox<String> chainSession = new JComboBox<>();
    final JButton recheck, startRound, finish, export, toggleRules, savePreset, deletePreset;
    final JComboBox<String> presetBox = new JComboBox<>();
    final JTabbedPane detailTabs = new JTabbedPane();
    final javax.swing.table.DefaultTableModel diffModel = new javax.swing.table.DefaultTableModel(new String[]{"规则字段", "期望值", "实际值", "状态"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    final JTable diffTable = new JTable(diffModel);
    final JTextArea jsonSource = new JTextArea();
    final ApiJsonEditor jsonEditor;
    final JScrollPane configScroll;
    final JPanel configCard;
    final JSplitPane columns, resultSplit;
    final JPanel mappings, advanced;
    final JButton mappingToggle, advancedToggle;
    boolean changingSession, updatingPresets, rulesCollapsed;
    boolean finished;
    private int savedDivider = 345;
    private static final String CUSTOM_PRESET = "当前自定义规则";

    AnalyticsView(LabWorkspace lab) {
        super(new BorderLayout(0, 14));
        this.lab = lab;
        setBackground(BACK);
        setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
        JPanel steps = new JPanel(new GridLayout(1, 3, 20, 0));
        steps.setOpaque(false);
        steps.setBorder(BorderFactory.createEmptyBorder(0, 0, 16, 0));
        for (String text : new String[]{"①  选择数据源", "②  配置校验规则", "③  查看本轮结果"}) {
            JLabel step = label(text, 13, false); step.setForeground(BLUE); steps.add(step);
        }
        add(steps, BorderLayout.NORTH);

        propertyTips();
        JPanel fields = column(); fields.setBorder(BorderFactory.createEmptyBorder(14, 16, 10, 16));
        presetBox.setName("analytics-preset-box");
        presetBox.setFont(presetBox.getFont().deriveFont(12f));
        presetBox.setToolTipText("切换已保存的埋点校验方案预设");
        presetBox.addActionListener(e -> {
            if (updatingPresets) return;
            String name = Objects.toString(presetBox.getSelectedItem(), "");
            Map<String, Object> preset = lab.analyticsPresets.get(name);
            if (preset != null) {
                lab.applyEventConfig(preset);
                finished = false;
                lab.scanEvents(false);
                refresh();
            }
        });
        savePreset = action("保存", false, this::saveCurrentPreset);
        savePreset.setMargin(new Insets(3, 8, 3, 8));
        deletePreset = action("删除", false, this::deleteCurrentPreset);
        deletePreset.setMargin(new Insets(3, 8, 3, 8));
        JPanel presetRow = new JPanel(new BorderLayout(6, 0));
        presetRow.setOpaque(false);
        presetRow.add(presetBox, BorderLayout.CENTER);
        JPanel presetBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        presetBtns.setOpaque(false);
        presetBtns.add(savePreset); presetBtns.add(deletePreset);
        presetRow.add(presetBtns, BorderLayout.EAST);
        addField(fields, "埋点方案预设", presetRow, 32);
        addField(fields, "数据源", lab.eventSource, 36);
        addField(fields, "数据格式", lab.eventFormat, 36);
        lab.eventLive.setOpaque(false); lab.eventLive.setFont(lab.eventLive.getFont().deriveFont(13f));
        addBlock(fields, lab.eventLive, 32);
        mappings = column();
        addField(mappings, "事件名路径", lab.eventPath, 34);
        addField(mappings, "属性对象路径", lab.propertyPath, 34);
        addField(mappings, "会话标识路径（未确认时留空）", lab.sessionPath, 34);
        mappingToggle = disclosure("字段映射", mappings, true);
        addBlock(fields, mappingToggle, 32); fields.add(mappings);
        advanced = column();
        addField(advanced, "事件唯一标识路径（可空）", lab.identityPath, 34);
        addField(advanced, "批量事件数组路径（可空）", lab.arrayPath, 34);
        addField(advanced, "重复判定窗口（秒）", lab.duplicateWindow, 34);
        advancedToggle = disclosure("高级字段", advanced, false);
        addBlock(fields, advancedToggle, 34); fields.add(advanced);
        lab.required.setRows(3); lab.order.setRows(6);
        addField(fields, "属性校验：每行字段名或 key=value", inputScroll(lab.required), 96);
        addField(fields, "本轮预期顺序：每行一个事件", inputScroll(lab.order), 144);
        JLabel tip = label("<html>onEvent 自动提取事件名及 info；<br>平铺属性路径填 $。缺少关联 ID 不判定顺序。<br>完整步骤见标题右侧「使用说明」。</html>", 12, false);
        tip.setForeground(Desktop.MUTED); addBlock(fields, tip, 68);
        configScroll = scroll(fields); configScroll.setOpaque(false); configScroll.getViewport().setBackground(Color.WHITE);
        configCard = card("数据源与规则", null, configScroll);
        recheck = action("重新校验", false, () -> { finished = false; lab.scanEvents(false); refresh(); });
        startRound = action("开始新一轮", true, () -> {
            finished = false; lab.analysisSequence++; lab.finishPending = false;
            lab.roundStart = System.currentTimeMillis(); lab.eventLive.setSelected(true);
            lab.eventRows.set(Collections.emptyList()); lab.n.save(); refresh();
        });
        JPanel configButtons = new JPanel(new GridLayout(1, 2, 8, 0));
        configButtons.setOpaque(false); configButtons.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        configButtons.add(recheck); configButtons.add(startRound); configCard.add(configButtons, BorderLayout.SOUTH);
        configCard.setMinimumSize(new Dimension(270, 200));

        JPanel right = new ReadingPanel(); right.setOpaque(false); right.setMinimumSize(new Dimension(280, 240));
        JPanel overview = new JPanel(new BorderLayout(12, 0)); overview.setBackground(Color.WHITE); overview.setBorder(new CardBorder(15));
        toggleRules = action("收起规则", false, this::toggleRulesPane);
        toggleRules.setName("analytics-toggle-rules");
        toggleRules.setMargin(new Insets(3, 10, 3, 10));
        JPanel overviewRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        overviewRight.setOpaque(false);
        overviewRight.add(round); overviewRight.add(toggleRules);
        overview.add(summary); overview.add(overviewRight, BorderLayout.EAST); right.add(overview, BorderLayout.NORTH);
        JPanel detailStack = new JPanel(new BorderLayout(0, 14)); detailStack.setOpaque(false);
        chain.setOpaque(false); chain.setBorder(BorderFactory.createEmptyBorder(8, 8, 6, 8));
        chainSession.setFont(chainSession.getFont().deriveFont(12f)); chainSession.setPreferredSize(new Dimension(215, 28));
        chainSession.setToolTipText("事件链路按会话分别展示，不合并不同广告流程");
        chainSession.addActionListener(e -> { if (!changingSession) refreshChain(); });
        JPanel chainBody = new JPanel(new BorderLayout()); chainBody.setOpaque(false); chainBody.add(chain);
        chainNote.setBorder(BorderFactory.createEmptyBorder(0, 16, 12, 16)); chainNote.setForeground(Desktop.MUTED);
        chainBody.add(chainNote, BorderLayout.SOUTH);
        JPanel chainCard = card("本轮事件链路", chainSession, chainBody);
        detailStack.add(chainCard, BorderLayout.NORTH);
        finish = action("结束并检查漏报", true, () -> { finished = true; lab.eventLive.setSelected(false); lab.scanEvents(true); refresh(); });
        export = action("导出结果", false, () -> lab.export("埋点校验.json", lab.eventRows.values));
        JPanel resultActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0)); resultActions.setOpaque(false);
        resultActions.add(export); resultActions.add(finish);
        styleTable();
        JScrollPane tableScroll = scroll(lab.eventTable); tableScroll.getViewport().setBackground(Color.WHITE);
        JPanel result = card("校验结果", resultActions, tableScroll);
        resultNote.setForeground(Desktop.MUTED); resultNote.setBorder(BorderFactory.createEmptyBorder(9, 14, 9, 14));
        result.add(resultNote, BorderLayout.SOUTH);
        lab.eventDetail.setText("选择一条校验结果，查看解析后的字段与原始记录。");
        lab.eventDetail.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        jsonEditor = new ApiJsonEditor(jsonSource, false, ApiJsonEditor.defaults(), "解析字段 JSON");
        jsonEditor.setName("analytics-json-editor");
        jsonEditor.setWrap(true);
        configureDiffTable();
        detailTabs.setName("analytics-detail-tabs");
        ApiWorkbench.addTab(detailTabs, "字段校验对照", scroll(diffTable));
        ApiWorkbench.addTab(detailTabs, "解析 JSON", jsonEditor);
        ApiWorkbench.addTab(detailTabs, "原始事件", scroll(lab.eventDetail));
        JPanel detail = card("事件原文与解析字段", null, detailTabs);
        resultSplit = split(JSplitPane.VERTICAL_SPLIT, result, detail, .58);
        resultSplit.setBorder(null); resultSplit.setOpaque(false); resultSplit.setDividerSize(14); resultSplit.setResizeWeight(.58);
        result.setMinimumSize(new Dimension(200, 160)); detail.setMinimumSize(new Dimension(200, 150));
        detailStack.add(resultSplit); right.add(detailStack);
        JScrollPane readingScroll = scroll(right); readingScroll.setMinimumSize(new Dimension(280, 240));
        readingScroll.getViewport().setBackground(BACK);
        columns = split(JSplitPane.HORIZONTAL_SPLIT, configCard, readingScroll, .23);
        columns.setBorder(null); columns.setOpaque(false); columns.setDividerSize(18); columns.setResizeWeight(0);
        add(columns);
        lab.eventRows.addTableModelListener(e -> refresh());
        lab.eventTable.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            Map<String, Object> v = LabWorkspace.selected(lab.eventTable, lab.eventRows);
            updateSelectedDetail(v);
        });
        DocumentListener changes = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { refresh(); }
            public void removeUpdate(DocumentEvent e) { refresh(); }
            public void changedUpdate(DocumentEvent e) { refresh(); }
        };
        lab.order.getDocument().addDocumentListener(changes);
        lab.sessionPath.getDocument().addDocumentListener(changes);
        lab.eventLive.addItemListener(e -> { if (lab.eventLive.isSelected()) finished = false; refresh(); });
        refreshPresets();
        refresh();
    }

    private void configureDiffTable() {
        diffTable.setRowHeight(28);
        diffTable.setShowGrid(false);
        diffTable.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        diffTable.setSelectionBackground(new Color(233, 240, 253));
        diffTable.setSelectionForeground(Desktop.TEXT);
        diffTable.getColumnModel().getColumn(0).setPreferredWidth(150);
        diffTable.getColumnModel().getColumn(1).setPreferredWidth(180);
        diffTable.getColumnModel().getColumn(2).setPreferredWidth(220);
        diffTable.getColumnModel().getColumn(3).setPreferredWidth(100);
        diffTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object val, boolean sel, boolean focus, int row, int col) {
                JLabel c = (JLabel) super.getTableCellRendererComponent(t, val, sel, focus, row, col);
                c.putClientProperty("html.disable", Boolean.TRUE);
                c.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
                String state = Objects.toString(diffModel.getValueAt(t.convertRowIndexToModel(row), 3), "");
                boolean ok = "通过".equals(state);
                if (!sel) {
                    c.setBackground(ok ? Color.WHITE : new Color(255, 244, 246));
                    c.setForeground(col == 3 ? (ok ? GREEN : Desktop.RED) : col == 2 && !ok ? Desktop.RED : Desktop.TEXT);
                }
                return c;
            }
        });
        ToolLayout.styleTable(diffTable);
    }

    private void updateSelectedDetail(Map<String, Object> v) {
        if (v == null) {
            lab.eventDetail.setText("选择一条校验结果，查看解析后的字段与原始记录。");
            diffModel.setRowCount(0);
            jsonSource.setText("");
            jsonEditor.setJson(false);
            return;
        }
        String bodyStr = Objects.toString(v.get("body"), "");
        lab.eventDetail.setText(v.get("result") + "\n数据格式：" + Objects.toString(v.get("format"), "本轮检查")
            + "\n\n解析后的字段：\n" + pretty(bodyStr)
            + (v.containsKey("rawBody") ? "\n\n原始记录：\n" + v.get("rawBody") : ""));
        lab.eventDetail.setCaretPosition(0);

        boolean validJson = false;
        Object parsed = null;
        if (!bodyStr.trim().isEmpty()) {
            try { parsed = com.loglens.core.Json.read(bodyStr); validJson = true; } catch (Exception ignored) {}
        }
        jsonSource.setText(bodyStr);
        jsonEditor.setJson(validJson);
        jsonEditor.mode(validJson);

        diffModel.setRowCount(0);
        if (parsed != null) {
            Object props = extractProps(parsed);
            try {
                List<EventFieldRule> rules = EventFieldRule.parse(lab.required.getText());
                for (EventFieldRule rule : rules) {
                    Object actual = LabModel.path(props, rule.key);
                    boolean present = actual != null || EventFieldRule.exists(props, rule.key);
                    String problem = rule.problem(props);
                    String expectedText = rule.compare ? com.loglens.core.Json.write(rule.expected) : "(必须存在)";
                    String actualText = present ? com.loglens.core.Json.write(actual) : "缺失";
                    String statusText = problem.isEmpty() ? "通过" : problem.startsWith("缺字段") ? "缺失" : "值不符";
                    diffModel.addRow(new Object[]{rule.key, expectedText, actualText, statusText});
                }
            } catch (IllegalArgumentException ignored) {}
        }

        String session = Objects.toString(v.get("session"), "");
        if (!session.isEmpty()) chainSession.setSelectedItem(session);
    }

    private Object extractProps(Object parsed) {
        String propPath = lab.propertyPath.getText().trim();
        if (propPath.isEmpty() || "$".equals(propPath)) return parsed;
        Object found = LabModel.path(parsed, propPath);
        if (found == null && "properties".equals(propPath)) found = LabModel.path(parsed, "info");
        return found != null ? found : parsed;
    }

    void toggleRulesPane() {
        rulesCollapsed = !rulesCollapsed;
        if (rulesCollapsed) {
            int cur = columns.getDividerLocation();
            if (cur >= 240) savedDivider = cur;
            configCard.setVisible(false);
            columns.setDividerSize(0);
            toggleRules.setText("展开规则");
        } else {
            configCard.setVisible(true);
            columns.setDividerSize(18);
            columns.setDividerLocation(savedDivider);
            toggleRules.setText("收起规则");
        }
        revalidate();
        repaint();
    }

    void refreshPresets() {
        String selected = Objects.toString(presetBox.getSelectedItem(), CUSTOM_PRESET);
        updatingPresets = true;
        try {
            presetBox.removeAllItems();
            presetBox.addItem(CUSTOM_PRESET);
            for (String name : lab.analyticsPresets.keySet()) presetBox.addItem(name);
            if (lab.analyticsPresets.containsKey(selected)) presetBox.setSelectedItem(selected);
            else presetBox.setSelectedIndex(0);
            deletePreset.setEnabled(lab.analyticsPresets.containsKey(Objects.toString(presetBox.getSelectedItem(), "")));
        } finally {
            updatingPresets = false;
        }
    }

    private void saveCurrentPreset() {
        String current = Objects.toString(presetBox.getSelectedItem(), "");
        String initial = CUSTOM_PRESET.equals(current) ? "" : current;
        String name = JOptionPane.showInputDialog(this, "输入埋点方案名称（如：激励视频广告、短剧支付）", initial);
        if (name == null) return;
        name = name.trim();
        if (name.isEmpty() || CUSTOM_PRESET.equals(name)) return;
        lab.analyticsPresets.put(name, lab.eventConfig());
        refreshPresets();
        updatingPresets = true;
        presetBox.setSelectedItem(name);
        deletePreset.setEnabled(true);
        updatingPresets = false;
        lab.n.save();
        lab.n.message("已保存埋点方案：" + name);
    }

    private void deleteCurrentPreset() {
        String current = Objects.toString(presetBox.getSelectedItem(), "");
        if (!lab.analyticsPresets.containsKey(current)) return;
        lab.analyticsPresets.remove(current);
        refreshPresets();
        lab.n.save();
        lab.n.message("已删除埋点方案：" + current);
    }

    void dispose() {
        jsonEditor.dispose();
    }

    void propertyTips() {
        lab.propertyPath.setToolTipText("onEvent 的 info 自动兼容 properties；也可填 info。平铺字段填 $。");
        lab.sessionPath.setToolTipText("填写同一次广告流程的关联字段；未确认时留空，不自动猜测 lid 或 mid。");
        lab.eventFormat.setToolTipText("自动识别 JSON、平铺 key=value 与 onEvent(): 名称, info={...}");
        lab.required.setToolTipText("每行一项：pid 表示必须存在；source=Mintegral 还校验值，带逗号的字符串加引号。");
    }

    void setResults(List<Map<String, Object>> rows) {
        if (lab.eventRows.values.equals(rows)) return;
        Map<String, Object> selected = LabWorkspace.selected(lab.eventTable, lab.eventRows);
        lab.eventRows.set(rows);
        // A live refresh must not discard the record that the user is reading.
        if (selected != null) for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> candidate = rows.get(i);
            if (Objects.equals(selected.get("time"), candidate.get("time")) && Objects.equals(selected.get("body"), candidate.get("body"))
                && Objects.equals(selected.get("session"), candidate.get("session")) && Objects.equals(selected.get("source"), candidate.get("source"))) {
                int index = lab.eventTable.convertRowIndexToView(i);
                if (index >= 0) lab.eventTable.setRowSelectionInterval(index, index);
                break;
            }
        }
    }

    void refresh() {
        int observed = 0, problems = 0;
        Set<String> sessions = new LinkedHashSet<>();
        for (Map<String, Object> row : lab.eventRows.values) {
            if (!"本轮检查".equals(row.get("source"))) observed++;
            if (!Boolean.TRUE.equals(row.get("passed"))) problems++;
            String session = Objects.toString(row.get("session"), ""); if (!session.isEmpty()) sessions.add(session);
        }
        summary.setText(LabModel.lines(lab.order.getText()).size() + " 预期事件    " + observed + " 条记录    " + problems + " 项提示");
        summary.setToolTipText("预期事件数来自规则；记录数含解析失败项；提示数来自校验结果。链路按独立会话展示。");
        round.setText(finished ? "本轮已结束" : lab.eventLive.isSelected() ? "实时校验中" : "实时校验已暂停");
        round.setForeground(finished ? Desktop.MUTED : lab.eventLive.isSelected() ? GREEN : AMBER);
        resultNote.setText(lab.roundStart > 0 ? "本轮起点 " + new java.text.SimpleDateFormat("HH:mm:ss").format(new Date(lab.roundStart)) + " · 只检查保留的采集数据" : "当前缓存 · 通过不代表后端已入库");
        Object old = chainSession.getSelectedItem();
        changingSession = true;
        chainSession.removeAllItems();
        if (sessions.isEmpty()) chainSession.addItem("未关联会话"); else for (String session : sessions) chainSession.addItem(session);
        if (sessions.contains(old)) chainSession.setSelectedItem(old);
        changingSession = false;
        refreshChain();
    }

    void refreshChain() {
        chain.removeAll();
        List<String> expected = LabModel.lines(lab.order.getText());
        String session = Objects.toString(chainSession.getSelectedItem(), "");
        boolean correlated = !session.equals("未关联会话") && !session.isEmpty();
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> row : lab.eventRows.values) {
            if ("本轮检查".equals(row.get("source")) || Objects.toString(row.get("result"), "").startsWith("解析失败")) continue;
            if ((correlated && session.equals(row.get("session"))) || (!correlated && Objects.toString(row.get("session"), "").isEmpty())) seen.add(Objects.toString(row.get("name"), ""));
        }
        if (expected.isEmpty()) chain.add(label("尚未配置预期顺序；仍可检查属性和重复。", 13, false));
        // Bound visual work even for extremely large rules; validation/export retain all configured rows.
        for (int i = 0; i < Math.min(24, expected.size()); i++) {
            if (i > 0) { JLabel arrow = label("→", 14, false); arrow.setForeground(new Color(160, 178, 202)); chain.add(arrow); }
            String name = expected.get(i); boolean observed = seen.contains(name);
            JLabel chip = label((observed ? "✓ " : "○ ") + abbreviate(name, 27), 12, false);
            chip.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12)); chip.setOpaque(true);
            chip.setBackground(observed ? new Color(230, 246, 240) : new Color(255, 244, 224));
            chip.setForeground(observed ? GREEN : AMBER); chip.setBorder(BorderFactory.createEmptyBorder(7, 9, 7, 9));
            chip.setToolTipText(name + (observed ? "：已观察；是否合规请看结果" : "：当前保留数据中未观察到")); chain.add(chip);
        }
        if (expected.size() > 24) chain.add(label("其余 " + (expected.size() - 24) + " 项请在结果中查看", 12, false));
        chainNote.setText(correlated ? "按所选会话观察；绿色仅表示出现过，顺序与字段问题见下方结果。" : "缺少关联 ID：仅展示是否出现；不判定顺序或确认漏报。");
        chainNote.setToolTipText(chainNote.getText()); chain.revalidate(); chain.repaint();
    }

    void styleTable() {
        JTable table = lab.eventTable;
        table.setRowHeight(38); table.setFont(table.getFont().deriveFont(13f)); table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.getTableHeader().setFont(table.getTableHeader().getFont().deriveFont(12f));
        table.getTableHeader().setBackground(new Color(245, 247, 252));
        table.getTableHeader().setPreferredSize(new Dimension(0, 32));
        int[] widths = {118, 205, 150, 100, 225, 330};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        // Put the result beside the name while retaining format/source and horizontal access to every field.
        table.moveColumn(5, 2);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                JLabel c = (JLabel) super.getTableCellRendererComponent(t, value, selected, focus, row, column);
                c.putClientProperty("html.disable", Boolean.TRUE);
                c.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
                c.setBackground(selected ? new Color(235, 242, 255) : Color.WHITE);
                int modelColumn = t.convertColumnIndexToModel(column);
                c.setForeground(modelColumn == 5 ? (Boolean.TRUE.equals(lab.eventRows.values.get(t.convertRowIndexToModel(row)).get("passed")) ? GREEN : AMBER) : modelColumn == 1 ? BLUE : Desktop.TEXT);
                c.setToolTipText(Objects.toString(value, "")); return c;
            }
        });
    }

    public void doLayout() {
        int orientation = getWidth() < 820 ? JSplitPane.VERTICAL_SPLIT : JSplitPane.HORIZONTAL_SPLIT;
        if (columns.getOrientation() != orientation) {
            columns.setOrientation(orientation);
            if (!rulesCollapsed) columns.setDividerLocation(orientation == JSplitPane.HORIZONTAL_SPLIT ? 345 : 250);
        }
        super.doLayout();
        if (!rulesCollapsed && orientation == JSplitPane.HORIZONTAL_SPLIT && columns.getDividerLocation() < 270) columns.setDividerLocation(345);
    }
    public Dimension getPreferredSize() { return new Dimension(1100, 800); }
    public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
    public boolean getScrollableTracksViewportWidth() { return true; }
    public boolean getScrollableTracksViewportHeight() { return getParent() instanceof JViewport && getParent().getHeight() >= 650; }
    public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 24; }
    public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return Math.max(24, visible.height - 36); }

    static JLabel label(String text, int size, boolean bold) {
        JLabel label = new JLabel(text); label.setFont(label.getFont().deriveFont(bold ? Font.BOLD : Font.PLAIN, (float) size)); label.setForeground(Desktop.TEXT); return label;
    }
    static JButton action(String text, boolean primary, Runnable runnable) {
        JButton b = button(text, runnable); b.setBackground(Color.WHITE);
        if (primary) { b.setBackground(BLUE); b.setForeground(Color.WHITE); }
        return b;
    }
    static JPanel card(String title, JComponent actions, JComponent body) {
        JPanel panel = new JPanel(new BorderLayout()); panel.setBackground(Color.WHITE); panel.setBorder(new CardBorder(1));
        JPanel header = new JPanel(new BorderLayout(10, 0)); header.setOpaque(false); header.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), BorderFactory.createEmptyBorder(12, 16, 12, 16)));
        header.add(label(title, 14, true)); if (actions != null) header.add(actions, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH); panel.add(body); return panel;
    }
    static final class CardBorder extends AbstractBorder {
        final int inset; CardBorder(int inset) { this.inset = inset; }
        public Insets getBorderInsets(Component c) { return new Insets(inset, inset, inset, inset); }
        public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Graphics2D copy = (Graphics2D) g.create(); copy.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            copy.setColor(LINE); copy.drawRoundRect(x, y, w - 1, h - 1, 12, 12); copy.dispose();
        }
    }
    /** Keeps results usable when a narrow/short window leaves less than a full workbench height. */
    static final class ReadingPanel extends JPanel implements Scrollable {
        ReadingPanel() { super(new BorderLayout(0, 14)); }
        public Dimension getPreferredSize() { return new Dimension(0, 620); }
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return getParent() instanceof JViewport && getParent().getHeight() >= 620; }
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 24; }
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return Math.max(24, visible.height - 36); }
    }
    static void addBlock(JPanel parent, JComponent component, int height) {
        component.setPreferredSize(new Dimension(0, height)); component.setMaximumSize(new Dimension(Integer.MAX_VALUE, height)); parent.add(component);
    }
    static void addField(JPanel parent, String text, JComponent component, int height) {
        component.setFont(component.getFont().deriveFont(13f));
        if (!(component instanceof JScrollPane)) component.setBackground(Color.WHITE);
        JPanel field = field(text, component); addBlock(parent, field, height + 29); parent.add(Box.createVerticalStrut(10));
    }
    static JScrollPane inputScroll(JTextArea area) {
        JScrollPane scroll = scroll(area); scroll.setBorder(BorderFactory.createLineBorder(LINE)); return scroll;
    }
    static JButton disclosure(String title, JPanel target, boolean open) {
        JButton b = button((open ? "−  " : "+  ") + title, () -> {}); b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0)); b.setContentAreaFilled(false); b.setFont(b.getFont().deriveFont(Font.BOLD, 13f));
        target.setVisible(open); b.addActionListener(e -> { target.setVisible(!target.isVisible()); b.setText((target.isVisible() ? "−  " : "+  ") + title); target.getParent().revalidate(); }); return b;
    }
    static String abbreviate(String text, int max) { return text.length() <= max ? text : text.substring(0, max - 1) + "…"; }
}
