package com.loglens.desktop;

import com.loglens.core.Query;
import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.regex.Pattern;

import static com.loglens.desktop.ToolLayout.*;

final class NetworkCaptureView extends JPanel {
    private static final String NO_SELECTION = "选择一条请求以查看详情";
    private static final String ALL_DOMAINS = "全部域名";
    private static final int ADDRESS = 2;
    final JTabbedPane details;
    final JTextField address = new JTextField();
    final JLabel method = label("",12,true), status = label("",12,true), elapsed = label("",12,false);
    final JSplitPane split;
    final ApiJsonEditor requestJsonEditor, responseJsonEditor;
    final JToggleButton filterAll, filterErrors, filterSlow, filterJson;
    final JToggleButton sortOrderChip;
    final JComboBox<String> domainBox = new JComboBox<>(new String[]{ALL_DOMAINS});
    final JTabbedPane overviewTabs = new JTabbedPane();
    private final DefaultTableModel metaModel = readOnlyModel("字段", "值");
    private final DefaultTableModel reqHeaderModel = readOnlyModel("请求头", "值");
    private final DefaultTableModel resHeaderModel = readOnlyModel("响应头", "值");
    private final NetworkWorkspace workspace;
    private final JPanel detailBody = new JPanel(new CardLayout());
    private final JButton copyAddress;
    private final JButton[] actions;
    private final JScrollPane requests;
    private int viewportWidth;
    private boolean tableReady, updatingDomains, syncingSortChip;
    private String activeFilter = "all";

    NetworkCaptureView(NetworkWorkspace workspace) {
        super(new BorderLayout(0,8));
        this.workspace = workspace;
        setName("tool-page-capture");
        setOpaque(false);
        address.setName("network-selected-url");
        address.setEditable(false);
        address.setOpaque(false);
        address.setFont(new Font(Font.MONOSPACED,Font.PLAIN,13));
        address.setForeground(Desktop.TEXT);
        address.setBorder(BorderFactory.createEmptyBorder(3,0,3,0));
        address.getAccessibleContext().setAccessibleName("当前请求的完整 URL");
        copyAddress = SearchSurface.button("copy","复制完整 URL",() -> NetworkWorkspace.copy(address.getText()));
        copyAddress.setFocusable(true);

        JPanel searchBar = new JPanel(new BorderLayout(8,0));
        searchBar.setOpaque(false);
        searchBar.add(SearchSurface.filter(workspace.proxyFilter,"筛选客户端、域名、路径、状态或命中规则"));
        searchBar.add(ApiWorkbench.flat(
            ApiWorkbench.ghost("清空","clear",workspace::clearFlows),
            ApiWorkbench.ghost("导出","export",workspace::exportFlows),
            ApiWorkbench.ghost("导出 HAR","save",workspace::exportHar)),BorderLayout.EAST);

        filterAll = quickChip("全部", "all");
        filterErrors = quickChip("4xx/5xx", "errors");
        filterSlow = quickChip("慢请求 ≥1s", "slow");
        filterJson = quickChip("仅 JSON", "json");
        ButtonGroup group = new ButtonGroup();
        for (JToggleButton chip : new JToggleButton[]{filterAll, filterErrors, filterSlow, filterJson}) group.add(chip);
        filterAll.setSelected(true);
        domainBox.setName("capture-domain-filter");
        domainBox.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        domainBox.setPreferredSize(new Dimension(190, 26));
        domainBox.setToolTipText("按域名快速筛选抓包记录");
        domainBox.addActionListener(e -> { if (!updatingDomains) applyFilter(); });

        JPanel filterRow = new JPanel(new BorderLayout(8, 0));
        filterRow.setOpaque(false);
        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        chips.setOpaque(false);
        chips.add(filterAll); chips.add(filterErrors); chips.add(filterSlow); chips.add(filterJson);
        sortOrderChip = new JToggleButton("最新置顶 ↓", true);
        sortOrderChip.setName("capture-sort-order");
        sortOrderChip.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        sortOrderChip.setMargin(new Insets(4, 10, 4, 10));
        sortOrderChip.setFocusable(false);
        sortOrderChip.setToolTipText("切换时间排序：默认最新请求置顶（倒序），点击可切回时间正序");
        styleQuickChip(sortOrderChip, AppTheme.current());
        sortOrderChip.addActionListener(e -> {
            if (!syncingSortChip) applyTimeSort(sortOrderChip.isSelected());
        });
        domainBox.putClientProperty("FlatLaf.style", "arc: 8; borderColor: " + hex(Desktop.BORDER));
        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rightControls.setOpaque(false);
        rightControls.add(sortOrderChip);
        rightControls.add(domainBox);
        filterRow.add(chips, BorderLayout.CENTER);
        filterRow.add(rightControls, BorderLayout.EAST);

        JPanel topBars = new JPanel(new BorderLayout(0, 6));
        topBars.setOpaque(false);
        topBars.add(searchBar, BorderLayout.NORTH);
        topBars.add(filterRow, BorderLayout.SOUTH);
        add(topBars, BorderLayout.NORTH);
        Desktop.changed(workspace.proxyFilter, this::applyFilter);

        requests=new JScrollPane(workspace.flowTable){
            @Override public void doLayout(){
                super.doLayout();
                fitAddressColumn();
            }
        };
        requests.setBorder(BorderFactory.createEmptyBorder());
        requests.setColumnHeaderView(workspace.flowTable.getTableHeader());
        requests.getViewport().setBackground(Desktop.BG);
        requests.getVerticalScrollBar().setUnitIncrement(29);
        requests.getHorizontalScrollBar().setUnitIncrement(40);
        JPanel list=new JPanel(new BorderLayout());
        list.setBackground(Desktop.BG);list.setBorder(new CardBorder());
        workspace.captureConnection.setForeground(Desktop.MUTED);
        workspace.captureConnection.setFont(workspace.captureConnection.getFont().deriveFont(12f));
        workspace.captureConnection.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1,0,0,0,LINE),BorderFactory.createEmptyBorder(5,10,5,10)));
        list.add(requests);list.add(workspace.captureConnection,BorderLayout.SOUTH);
        list.setMinimumSize(new Dimension(0,82));

        JPanel summary=new JPanel(new BorderLayout(6,2));
        summary.setOpaque(false);summary.setBorder(BorderFactory.createEmptyBorder(6,12,4,9));
        JPanel metrics=new JPanel(new FlowLayout(FlowLayout.LEFT,9,2));
        metrics.setOpaque(false);
        metrics.add(method);metrics.add(status);metrics.add(elapsed);
        elapsed.setForeground(Desktop.MUTED);
        summary.add(metrics,BorderLayout.NORTH);
        JPanel addressLine=new JPanel(new BorderLayout(5,0));
        addressLine.setOpaque(false);
        addressLine.add(address);addressLine.add(copyAddress,BorderLayout.EAST);
        summary.add(addressLine);

        JTable metaTable = kvTable(metaModel);
        JTable reqHeaderTable = kvTable(reqHeaderModel);
        JTable resHeaderTable = kvTable(resHeaderModel);
        overviewTabs.setName("capture-overview-tabs");
        ApiWorkbench.addTab(overviewTabs, "基本信息", scrolling(metaTable));
        ApiWorkbench.addTab(overviewTabs, "请求头", scrolling(reqHeaderTable));
        ApiWorkbench.addTab(overviewTabs, "响应头", scrolling(resHeaderTable));
        ApiWorkbench.addTab(overviewTabs, "纯文本概览", scrolling(workspace.flowMeta));

        requestJsonEditor = new ApiJsonEditor(workspace.requestText, false, ApiJsonEditor.defaults(), "请求正文");
        requestJsonEditor.setName("capture-request-json-editor");
        requestJsonEditor.setWrap(true);
        responseJsonEditor = new ApiJsonEditor(workspace.responseText, false, ApiJsonEditor.defaults(), "响应正文");
        responseJsonEditor.setName("capture-response-json-editor");
        responseJsonEditor.setWrap(true);

        details=new JTabbedPane();
        details.setName("network-capture-details");
        ApiWorkbench.addTab(details,"概览",overviewTabs);
        ApiWorkbench.addTab(details,"请求正文",requestJsonEditor);
        ApiWorkbench.addTab(details,"响应正文",responseJsonEditor);
        ApiWorkbench.addTab(details,"关联日志",scrolling(workspace.relatedText));
        JPanel selected=new JPanel(new BorderLayout());
        selected.setOpaque(false);selected.add(summary,BorderLayout.NORTH);selected.add(details);
        JLabel placeholder=label(NO_SELECTION,13,false);
        placeholder.setForeground(Desktop.MUTED);placeholder.setHorizontalAlignment(SwingConstants.CENTER);
        detailBody.setOpaque(false);
        detailBody.add(placeholder,"empty");
        detailBody.add(selected,"selected");

        actions=new JButton[]{
            ApiWorkbench.ghost("编辑并重发","compose",workspace::replay),
            ApiWorkbench.ghost("复制 cURL","copy",workspace::copyFlowCurl),
            ApiWorkbench.ghost("创建本地映射","folder",() -> workspace.fromFlow(workspace.local)),
            ApiWorkbench.ghost("创建远程映射","network",() -> workspace.fromFlow(workspace.remote)),
            ApiWorkbench.ghost("复制响应","copy",() -> NetworkWorkspace.copy(workspace.responseText.getText())),
            ApiWorkbench.ghost("AI 诊断","search",workspace::diagnoseFlow)
        };
        JPanel actionBar=ApiWorkbench.flat(actions);
        actionBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1,0,0,0,LINE),BorderFactory.createEmptyBorder(6,10,6,10)));
        JPanel detail=new JPanel(new BorderLayout());
        detail.setBackground(Desktop.BG);detail.setBorder(new CardBorder());
        detail.add(detailBody);detail.add(actionBar,BorderLayout.SOUTH);
        detail.setMinimumSize(new Dimension(0,160));
        split=vertical(list,detail,.46);
        split.setName("network-capture-split");
        split.setOneTouchExpandable(false);
        split.getAccessibleContext().setAccessibleName("拖动调整请求列表和详情的高度");
        add(split);
        showFlow(null);
    }

    private JToggleButton quickChip(String labelText, String key) {
        JToggleButton b = new JToggleButton(labelText);
        b.setName("capture-filter-" + key);
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        b.setMargin(new Insets(4, 12, 4, 12));
        b.setFocusable(false);
        styleQuickChip(b, AppTheme.current());
        b.addActionListener(e -> { activeFilter = key; applyFilter(); });
        return b;
    }

    private static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static void styleQuickChip(JToggleButton b, AppTheme.Spec spec) {
        if (!spec.dark && AppTheme.DEFAULT_ID.equals(spec.id)) {
            b.putClientProperty("FlatLaf.style", "background: #FFFFFF; foreground: #475569; borderColor: #DCE3EC; arc: 999; selectedBackground: #EAF1FF; selectedForeground: #255CF4");
        } else {
            b.putClientProperty("FlatLaf.style",
                "background: " + hex(spec.panel) +
                "; foreground: " + hex(spec.muted) +
                "; borderColor: " + hex(spec.border) +
                "; arc: 12; selectedBackground: " + hex(spec.rowHighlight) +
                "; selectedForeground: " + hex(spec.accent));
        }
        b.putClientProperty("loglens.skipRetheme", Boolean.TRUE);
    }

    void applyTheme() {
        AppTheme.Spec spec = AppTheme.current();
        for (JToggleButton chip : new JToggleButton[]{filterAll, filterErrors, filterSlow, filterJson, sortOrderChip}) {
            styleQuickChip(chip, spec);
        }
        address.setForeground(Desktop.TEXT);
        elapsed.setForeground(Desktop.MUTED);
        workspace.captureConnection.setForeground(Desktop.MUTED);
        requests.getViewport().setBackground(Desktop.BG);
        revalidate();
        repaint();
    }

    private static DefaultTableModel readOnlyModel(String col1, String col2) {
        return new DefaultTableModel(new String[]{col1, col2}, 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
    }

    private static JTable kvTable(DefaultTableModel model) {
        JTable t = new JTable(model);
        t.setRowHeight(26);
        t.setShowGrid(false);
        t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        t.setSelectionBackground(new Color(233, 240, 253));
        t.setSelectionForeground(Desktop.TEXT);
        t.getColumnModel().getColumn(0).setPreferredWidth(180);
        t.getColumnModel().getColumn(0).setMaxWidth(300);
        t.getColumnModel().getColumn(1).setPreferredWidth(540);
        styleTable(t);
        return t;
    }

    void applyFilter() {
        @SuppressWarnings("unchecked")
        TableRowSorter<NetworkWorkspace.FlowModel> sorter = (TableRowSorter<NetworkWorkspace.FlowModel>) workspace.flowTable.getRowSorter();
        if (sorter == null) return;
        String query = workspace.proxyFilter.getText();
        String domain = Objects.toString(domainBox.getSelectedItem(), ALL_DOMAINS);
        boolean filterDomain = !ALL_DOMAINS.equals(domain) && !domain.isEmpty();
        boolean filterMode = !"all".equals(activeFilter);
        if (query.isEmpty() && !filterDomain && !filterMode) {
            sorter.setRowFilter(null);
            workspace.selectFlow();
            return;
        }
        Pattern textPattern = query.isEmpty() ? null : Pattern.compile(Pattern.quote(query), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        sorter.setRowFilter(new RowFilter<NetworkWorkspace.FlowModel, Integer>() {
            @Override public boolean include(Entry<? extends NetworkWorkspace.FlowModel, ? extends Integer> entry) {
                int idx = entry.getIdentifier();
                if (idx < 0 || idx >= workspace.flows.size()) return false;
                Map<String, Object> f = workspace.flows.get(idx);
                if (textPattern != null) {
                    boolean matched = false;
                    for (int c = 0; c < entry.getValueCount(); c++) {
                        if (textPattern.matcher(entry.getStringValue(c)).find()) { matched = true; break; }
                    }
                    if (!matched) return false;
                }
                if (filterDomain && !domain.equalsIgnoreCase(CurlHarExport.hostOf(Objects.toString(f.get("url"), "")))) {
                    return false;
                }
                if ("errors".equals(activeFilter)) {
                    int code = f.get("status") instanceof Number ? ((Number) f.get("status")).intValue() : 0;
                    String err = Objects.toString(f.get("error"), "");
                    return code >= 400 || !err.isEmpty();
                }
                if ("slow".equals(activeFilter)) {
                    return NetworkWorkspace.num(f.get("elapsedMs")) >= 1000.0;
                }
                if ("json".equals(activeFilter)) {
                    return isJsonFlow(f);
                }
                return true;
            }
        });
        workspace.selectFlow();
    }

    private static boolean isJsonFlow(Map<String, Object> flow) {
        for (List<String> pair : CurlHarExport.normalizeHeaders(flow.get("responseHeaders"))) {
            if ("content-type".equalsIgnoreCase(pair.get(0)) && pair.get(1).toLowerCase(Locale.ROOT).contains("json")) return true;
        }
        return Query.looksLikeJson(Objects.toString(flow.get("responseBody"), ""))
            || Query.looksLikeJson(Objects.toString(flow.get("requestBody"), ""));
    }

    void refreshDomains() {
        Set<String> hosts = new LinkedHashSet<>();
        for (Map<String, Object> f : workspace.flows) {
            String host = CurlHarExport.hostOf(Objects.toString(f.get("url"), ""));
            if (!host.isEmpty()) hosts.add(host);
        }
        String current = Objects.toString(domainBox.getSelectedItem(), ALL_DOMAINS);
        updatingDomains = true;
        try {
            domainBox.removeAllItems();
            domainBox.addItem(ALL_DOMAINS);
            for (String host : hosts) domainBox.addItem(host);
            if (hosts.contains(current)) domainBox.setSelectedItem(current);
            else domainBox.setSelectedIndex(0);
        } finally {
            updatingDomains = false;
        }
    }

    void configureTable() {
        JTable table=workspace.flowTable;
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] widths={112,68,400,64,76,140,130};
        for(int i=0;i<widths.length;i++){
            TableColumn column=table.getColumnModel().getColumn(i);
            column.setPreferredWidth(widths[i]);column.setWidth(widths[i]);
        }
        table.moveColumn(3,0);
        table.moveColumn(2,1);
        table.moveColumn(table.convertColumnIndexToView(ADDRESS),2);
        table.setDefaultRenderer(Object.class,new DefaultTableCellRenderer(){
            @Override public Component getTableCellRendererComponent(JTable table,Object value,boolean selected,boolean focused,int row,int col){
                super.getTableCellRendererComponent(table,value,selected,focused,row,col);
                int model=table.convertColumnIndexToModel(col);
                String text=Objects.toString(value,"");
                putClientProperty("html.disable",true);
                setHorizontalAlignment(model==3||model==4?SwingConstants.CENTER:SwingConstants.LEFT);
                if(!selected)setForeground(model==1?BLUE:model==3?statusColor(text):Desktop.TEXT);
                setToolTipText(text.startsWith("<html>")?" "+text:text);
                setBorder(BorderFactory.createEmptyBorder(0,8,0,8));
                return this;
            }
        });
        styleTable(table);
        table.setRowHeight(29);
        if (table.getRowSorter() instanceof TableRowSorter) {
            @SuppressWarnings("unchecked")
            TableRowSorter<NetworkWorkspace.FlowModel> sorter = (TableRowSorter<NetworkWorkspace.FlowModel>) table.getRowSorter();
            sorter.setSortsOnUpdates(true);
            sorter.setComparator(0, (a, b) -> {
                if (a instanceof NetworkWorkspace.TimeCell && b instanceof NetworkWorkspace.TimeCell) {
                    return ((NetworkWorkspace.TimeCell) a).compareTo((NetworkWorkspace.TimeCell) b);
                }
                return Objects.toString(a, "").compareTo(Objects.toString(b, ""));
            });
            sorter.setComparator(3, (a, b) -> Double.compare(parseLeadingNumber(a), parseLeadingNumber(b)));
            sorter.setComparator(4, (a, b) -> Double.compare(parseLeadingNumber(a), parseLeadingNumber(b)));
            sorter.addRowSorterListener(e -> syncSortChipFromSorter(sorter));
            applyTimeSort(true);
        }
        tableReady=true;
    }

    void applyTimeSort(boolean descending) {
        if (!(workspace.flowTable.getRowSorter() instanceof TableRowSorter)) return;
        Map<String, Object> prev = workspace.selectedFlow();
        Object prevId = prev == null ? null : prev.get("id");
        @SuppressWarnings("unchecked")
        TableRowSorter<NetworkWorkspace.FlowModel> sorter = (TableRowSorter<NetworkWorkspace.FlowModel>) workspace.flowTable.getRowSorter();
        sorter.setSortKeys(Collections.singletonList(new RowSorter.SortKey(0, descending ? SortOrder.DESCENDING : SortOrder.ASCENDING)));
        syncSortChip(descending);
        if (prevId != null) {
            for (int i = 0; i < workspace.flows.size(); i++) {
                if (Objects.equals(prevId, workspace.flows.get(i).get("id"))) {
                    int view = workspace.flowTable.convertRowIndexToView(i);
                    if (view >= 0) workspace.flowTable.setRowSelectionInterval(view, view);
                    break;
                }
            }
        }
    }

    private void syncSortChipFromSorter(TableRowSorter<NetworkWorkspace.FlowModel> sorter) {
        List<? extends RowSorter.SortKey> keys = sorter.getSortKeys();
        if (keys == null || keys.isEmpty()) return;
        RowSorter.SortKey primary = keys.get(0);
        if (primary.getColumn() == 0) {
            syncSortChip(primary.getSortOrder() == SortOrder.DESCENDING);
        }
    }

    private void syncSortChip(boolean descending) {
        syncingSortChip = true;
        try {
            sortOrderChip.setSelected(descending);
            sortOrderChip.setText(descending ? "最新置顶 ↓" : "时间正序 ↑");
        } finally {
            syncingSortChip = false;
        }
    }

    private static double parseLeadingNumber(Object val) {
        if (val instanceof Number) return ((Number) val).doubleValue();
        String s = Objects.toString(val, "").trim();
        int end = 0;
        while (end < s.length() && (Character.isDigit(s.charAt(end)) || s.charAt(end) == '.' || (end == 0 && s.charAt(end) == '-'))) end++;
        if (end == 0) return -1;
        try { return Double.parseDouble(s.substring(0, end)); }
        catch (NumberFormatException ignored) { return -1; }
    }

    private void fitAddressColumn() {
        int width=requests.getViewport().getExtentSize().width;
        if(!tableReady||width<=0||width==viewportWidth)return;
        JTable table=workspace.flowTable;
        TableColumn url=table.getColumnModel().getColumn(table.convertColumnIndexToView(ADDRESS));
        int remaining=width-(table.getColumnModel().getTotalColumnWidth()-url.getWidth());
        int urlWidth=Math.max(230,remaining);
        viewportWidth=width;
        url.setPreferredWidth(urlWidth);
        url.setWidth(urlWidth);
    }

    void showFlow(Map<String,Object> selected) {
        boolean visible=selected!=null;
        ((CardLayout)detailBody.getLayout()).show(detailBody,visible?"selected":"empty");
        for(JButton action:actions)action.setEnabled(visible);
        if(!visible){
            address.setText("");address.setToolTipText(null);copyAddress.setEnabled(false);
            method.setText("");status.setText("");elapsed.setText("");
            metaModel.setRowCount(0);reqHeaderModel.setRowCount(0);resHeaderModel.setRowCount(0);
            overviewTabs.setTitleAt(1, "请求头");
            overviewTabs.setTitleAt(2, "响应头");
            return;
        }
        String verb=Objects.toString(selected.get("method"),"—");
        String code=Objects.toString(selected.get("status"),"—");
        method.setText(verb);method.setForeground(BLUE);
        status.setText(code);status.setForeground(statusColor(code));
        Object duration=selected.get("elapsedMs");
        elapsed.setText(duration==null?"—":duration+" ms");
        String url=Objects.toString(selected.get("url"),"");
        if(!address.getText().equals(url)){
            address.setText(url);address.setCaretPosition(0);
        }
        address.setToolTipText(url);copyAddress.setEnabled(!url.isEmpty());

        metaModel.setRowCount(0);
        addMeta("协议（客户端 / 上游）", val(selected.get("protocol")) + " / " + val(selected.get("upstreamProtocol")));
        addMeta("客户端", val(selected.get("client")));
        addMeta("原始地址", val(selected.get("originalURL") != null ? selected.get("originalURL") : selected.get("url")));
        addMeta("实际目标", val(selected.get("target")));
        addMeta("上传 / 下载", val(selected.get("uploadBytes")) + " / " + val(selected.get("downloadBytes")) + " 字节");
        addMeta("命中规则", val(selected.get("rule")) + " (版本 " + val(selected.get("ruleVersion")) + ")");
        addMeta("故障 / 断点", Objects.toString(selected.get("scenario"), "无") + " / " + (Boolean.TRUE.equals(selected.get("breakpointEdited")) ? "已修改" : "否"));
        addMeta("请求标识", val(selected.get("requestId")));
        String err = Objects.toString(selected.get("error"), "");
        if (!err.isEmpty()) addMeta("错误", err);
        String note = Objects.toString(selected.get("note"), "");
        if (!note.isEmpty()) addMeta("说明", note);

        reqHeaderModel.setRowCount(0);
        List<List<String>> reqH = CurlHarExport.normalizeHeaders(selected.get("requestHeaders"));
        for (List<String> pair : reqH) reqHeaderModel.addRow(new Object[]{pair.get(0), pair.get(1)});
        overviewTabs.setTitleAt(1, "请求头 (" + reqH.size() + ")");

        resHeaderModel.setRowCount(0);
        List<List<String>> resH = CurlHarExport.normalizeHeaders(selected.get("responseHeaders"));
        for (List<String> pair : resH) resHeaderModel.addRow(new Object[]{pair.get(0), pair.get(1)});
        overviewTabs.setTitleAt(2, "响应头 (" + resH.size() + ")");
    }

    void refreshBodyEditors() {
        syncBodyEditor(requestJsonEditor, workspace.requestText.getText());
        syncBodyEditor(responseJsonEditor, workspace.responseText.getText());
    }

    private static void syncBodyEditor(ApiJsonEditor editor, String text) {
        String trimmed = text == null ? "" : text.trim();
        boolean json = false;
        if (!trimmed.isEmpty() && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
            try { new JsonStructure(trimmed); json = true; } catch (Exception ignored) {}
        }
        editor.setJson(json);
        if (json) editor.mode(true);
        else editor.mode(false);
    }

    void dispose() {
        requestJsonEditor.dispose();
        responseJsonEditor.dispose();
    }

    private void addMeta(String key, String value) { metaModel.addRow(new Object[]{key, value}); }

    private static String val(Object obj) {
        String text = Objects.toString(obj, "");
        return text.isEmpty() ? "—" : text;
    }

    private static Color statusColor(String code) {
        if(code.startsWith("2"))return new Color(34,112,86);
        if(code.startsWith("4"))return new Color(147,88,21);
        if(code.startsWith("5"))return Desktop.RED;
        return Desktop.MUTED;
    }
}
