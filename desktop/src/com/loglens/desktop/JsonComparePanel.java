package com.loglens.desktop;

import javax.swing.*;
import javax.swing.table.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.nio.file.*;
import java.util.*;

/** Disposable comparison copies: original JSON documents and API drafts are never changed. */
final class JsonComparePanel extends JPanel {
    final JsonWorkspace workspace;
    final ApiJsonEditor left,right;
    final JLabel status=ToolLayout.label("左侧为原始 JSON，右侧为待比较 JSON；可以粘贴、加载文件或选择已打开文档。",12,false);
    final JButton compare,copy;
    final DefaultTableModel rows=new DefaultTableModel(new Object[]{"变化","字段路径","左侧值","右侧值"},0){public boolean isCellEditable(int r,int c){return false;}};
    final JTable table=new JTable(rows);
    JsonDataTools.Comparison result;SwingWorker<JsonDataTools.Comparison,Void> worker;int generation;boolean closed;Object leftHighlight,rightHighlight;
    JsonComparePanel(JsonWorkspace workspace){
        super(new BorderLayout(0,8));this.workspace=workspace;setBackground(Color.WHITE);setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
        JsonWorkspace.Document current=workspace.current();left=editor(current==null?"":current.source.getText(),"左侧 / 原始");right=editor("","右侧 / 修改后");
        JPanel top=new JPanel(new BorderLayout(0,4));top.setOpaque(false);top.add(ToolLayout.note("按字段比较 · 忽略对象字段顺序和空白 · 数字按数值比较 · 数组按索引比较"),BorderLayout.NORTH);
        compare=ToolLayout.action("开始对比",this::start);copy=ToolLayout.action("复制差异报告",this::copy);copy.setEnabled(false);top.add(NetworkWorkspace.row(compare,ToolLayout.action("交换左右",()->{String a=left.source.getText();left.source.setText(right.source.getText());right.source.setText(a);}),copy));add(top,BorderLayout.NORTH);
        JSplitPane editors=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,side(left,"左侧 / 原始"),side(right,"右侧 / 修改后"));editors.setResizeWeight(.5);editors.setContinuousLayout(true);editors.setBorder(null);
        table.setRowHeight(29);table.setAutoCreateRowSorter(true);table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);table.setFillsViewportHeight(true);table.getColumnModel().getColumn(0).setPreferredWidth(80);table.getColumnModel().getColumn(1).setPreferredWidth(300);
        table.setDefaultRenderer(Object.class,new DefaultTableCellRenderer(){public Component getTableCellRendererComponent(JTable t,Object value,boolean selected,boolean focus,int row,int col){super.getTableCellRendererComponent(t,value,selected,focus,row,col);setToolTipText(Objects.toString(value,""));if(!selected){String kind=Objects.toString(t.getValueAt(row,0),"");setForeground(kind.equals("新增")?new Color(0,127,83):kind.equals("删除")?new Color(190,51,66):new Color(165,95,13));}return this;}});
        table.getSelectionModel().addListSelectionListener(event->{if(!event.getValueIsAdjusting())locate();});
        JPanel differences=new JPanel(new BorderLayout(0,4));differences.setOpaque(false);differences.add(ToolLayout.note("差异列表 · 点击一行，左侧红色、右侧绿色定位字段；仅出现在一侧的字段只定位该侧。"),BorderLayout.NORTH);JScrollPane tableScroll=new JScrollPane(table);tableScroll.setColumnHeaderView(table.getTableHeader());differences.add(tableScroll);
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,editors,differences);split.setResizeWeight(.72);split.setContinuousLayout(true);split.setBorder(null);add(split);status.setForeground(ToolLayout.MUTED);add(status,BorderLayout.SOUTH);
        listen(left);listen(right);setPreferredSize(new Dimension(1180,780));
    }
    static ApiJsonEditor editor(String value,String label){return new ApiJsonEditor(new JTextArea(value),true,ApiJsonEditor.defaults(),label);}
    JPanel side(ApiJsonEditor editor,String label){JPanel panel=new JPanel(new BorderLayout(0,5));panel.setOpaque(false);JComboBox<String> docs=new JComboBox<>();docs.addItem("选择已打开文档…");final java.util.List<JsonWorkspace.Document> available=new ArrayList<>(workspace.documents);for(JsonWorkspace.Document doc:available)docs.addItem(doc.title.getText());docs.setMaximumRowCount(12);docs.addActionListener(event->{int i=docs.getSelectedIndex()-1;if(i>=0&&i<available.size()){editor.source.setText(available.get(i).source.getText());docs.setSelectedIndex(0);}});panel.add(NetworkWorkspace.row(ToolLayout.label(label,12,true),docs,ToolLayout.action("加载文件",()->load(editor))),BorderLayout.NORTH);panel.add(editor);panel.setMinimumSize(new Dimension(200,200));return panel;}
    void listen(ApiJsonEditor editor){editor.text.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){public void insertUpdate(javax.swing.event.DocumentEvent e){invalidateResult();}public void removeUpdate(javax.swing.event.DocumentEvent e){invalidateResult();}public void changedUpdate(javax.swing.event.DocumentEvent e){}});}
    void invalidateResult(){generation++;result=null;rows.setRowCount(0);clearHighlights();copy.setEnabled(false);status.setText("内容已变化，点击“开始对比”查看最新差异");}
    void load(ApiJsonEditor editor){JFileChooser chooser=workspace.openChooser();if(chooser.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;Path file=chooser.getSelectedFile().toPath();String before=editor.text.getText();new SwingWorker<String,Void>(){protected String doInBackground()throws Exception{return JsonWorkspace.read(file);}protected void done(){if(closed)return;try{if(!editor.text.getText().equals(before)){status.setText("读取期间内容已变化，未覆盖，请重新加载文件");return;}editor.source.setText(get());}catch(Exception error){status.setText("读取失败："+JsonWorkspace.message(error));}}}.execute();}
    void start(){if(worker!=null)worker.cancel(true);final String a=left.text.getText(),b=right.text.getText();final int expected=++generation;result=null;rows.setRowCount(0);clearHighlights();copy.setEnabled(false);status.setText("正在后台比较…");worker=new SwingWorker<JsonDataTools.Comparison,Void>(){protected JsonDataTools.Comparison doInBackground(){return new JsonDataTools.Comparison(a,b);}protected void done(){if(closed||expected!=generation)return;try{apply(get());}catch(Exception error){status.setText("对比失败："+JsonWorkspace.message(error));}}};worker.execute();}
    void apply(JsonDataTools.Comparison value){result=value;rows.setRowCount(0);int added=0,removed=0,changed=0;for(JsonDataTools.Difference d:value.differences){rows.addRow(new Object[]{d.kind,d.path,JsonStructure.brief(d.before),JsonStructure.brief(d.after)});if(d.kind.equals("新增"))added++;else if(d.kind.equals("删除"))removed++;else changed++;}copy.setEnabled(true);status.setText(value.differences.isEmpty()?"两份 JSON 内容一致（忽略字段顺序、格式空白及等值数字写法）":(value.truncated?"结果已截断：仅展示前 "+JsonDataTools.MAX_DIFFS+" 处 · ":"")+"新增 "+added+" · 删除 "+removed+" · 变化 "+changed+" · 点击差异可定位");if(!value.differences.isEmpty())table.setRowSelectionInterval(0,0);}
    void clearHighlights(){if(leftHighlight!=null)left.text.getHighlighter().removeHighlight(leftHighlight);if(rightHighlight!=null)right.text.getHighlighter().removeHighlight(rightHighlight);leftHighlight=null;rightHighlight=null;}
    void locate(){int row=table.getSelectedRow();if(result==null||row<0)return;clearHighlights();JsonDataTools.Difference diff=result.differences.get(table.convertRowIndexToModel(row));leftHighlight=locate(left,diff.left,new Color(255,220,224));rightHighlight=locate(right,diff.right,new Color(204,243,220));}
    static Object locate(ApiJsonEditor editor,JsonStructure.Node node,Color color){if(node==null){editor.text.select(0,0);return null;}editor.features.view("text");editor.features.reveal(node.start);int start=node.keyStart>=0?node.keyStart:node.start;editor.text.select(start,node.end);try{Object highlight=editor.text.getHighlighter().addHighlight(start,node.end,new DefaultHighlighter.DefaultHighlightPainter(color));Rectangle r=editor.text.modelToView(start);if(r!=null)editor.text.scrollRectToVisible(r);return highlight;}catch(BadLocationException ignored){return null;}}
    void copy(){if(result==null)return;try{Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(result.report()),null);status.setText("已复制差异报告"+(result.truncated?"（仅前 "+JsonDataTools.MAX_DIFFS+" 处）":""));}catch(Exception error){status.setText("复制失败："+JsonWorkspace.message(error));}}
    void close(){closed=true;if(worker!=null)worker.cancel(true);for(ApiJsonEditor editor:new ApiJsonEditor[]{left,right}){editor.restyle.stop();editor.features.analysis.stop();if(editor.features.worker!=null)editor.features.worker.cancel(true);}}
}
