package com.loglens.desktop;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.loglens.desktop.ToolLayout.*;

final class NetworkCaptureView extends JPanel {
    private static final String NO_SELECTION = "选择一条请求以查看详情";
    private static final int ADDRESS = 2;
    final JTabbedPane details;
    final JTextField address = new JTextField();
    final JLabel method = label("",12,true), status = label("",12,true), elapsed = label("",12,false);
    final JSplitPane split;
    private final NetworkWorkspace workspace;
    private final JPanel detailBody = new JPanel(new CardLayout());
    private final JButton copyAddress;
    private final JButton[] actions;
    private final JScrollPane requests;
    private int viewportWidth;
    private boolean tableReady;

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
            ApiWorkbench.ghost("导出","export",workspace::exportFlows)),BorderLayout.EAST);
        add(searchBar,BorderLayout.NORTH);
        Desktop.changed(workspace.proxyFilter,() -> {
            TableRowSorter<?> sorter=(TableRowSorter<?>)workspace.flowTable.getRowSorter();
            if(sorter==null)return;
            String query=workspace.proxyFilter.getText();
            sorter.setRowFilter(query.isEmpty()?null:RowFilter.regexFilter("(?i)"+Pattern.quote(query)));
            workspace.selectFlow();
        });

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

        details=new JTabbedPane();
        details.setName("network-capture-details");
        ApiWorkbench.addTab(details,"概览",scrolling(workspace.flowMeta));
        ApiWorkbench.addTab(details,"请求正文",scrolling(workspace.requestText));
        ApiWorkbench.addTab(details,"响应正文",scrolling(workspace.responseText));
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
            ApiWorkbench.ghost("创建本地映射","folder",() -> workspace.fromFlow(workspace.local)),
            ApiWorkbench.ghost("创建远程映射","network",() -> workspace.fromFlow(workspace.remote)),
            ApiWorkbench.ghost("复制响应","copy",() -> NetworkWorkspace.copy(workspace.responseText.getText()))
        };
        JPanel actionBar=ApiWorkbench.flat(actions);
        actionBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1,0,0,0,LINE),BorderFactory.createEmptyBorder(3,5,3,5)));
        JPanel detail=new JPanel(new BorderLayout());
        detail.setBackground(Desktop.BG);detail.setBorder(new CardBorder());
        detail.add(detailBody);detail.add(actionBar,BorderLayout.SOUTH);
        detail.setMinimumSize(new Dimension(0,160));
        split=vertical(list,detail,.49);
        split.setName("network-capture-split");
        split.setOneTouchExpandable(false);
        split.getAccessibleContext().setAccessibleName("拖动调整请求列表和详情的高度");
        add(split);
        showFlow(null);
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
        tableReady=true;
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
    }

    private static Color statusColor(String code) {
        if(code.startsWith("2"))return new Color(34,112,86);
        if(code.startsWith("4"))return new Color(147,88,21);
        if(code.startsWith("5"))return Desktop.RED;
        return Desktop.MUTED;
    }
}

