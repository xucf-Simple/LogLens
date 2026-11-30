package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** One-way conversion preview; export is explicit, never replaces the JSON source. */
final class JsonConvertPanel extends JPanel {
    final Path saveFolder;final ApiJsonEditor input;final JTextArea output=new JTextArea();final JComboBox<String> format=new JComboBox<>(new String[]{"YAML","XML","CSV"});
    final JLabel status=ToolLayout.label("",12,false),hint=ToolLayout.label("",12,false);final JButton generate,copy,save;
    SwingWorker<String,Void> worker;int generation;String readyFormat;boolean closed;
    JsonConvertPanel(String source){this(source,JsonWorkspace.defaultFolder());}
    JsonConvertPanel(String source,Path saveFolder){super(new BorderLayout(0,8));this.saveFolder=saveFolder.toAbsolutePath().normalize();setBackground(Color.WHITE);setBorder(BorderFactory.createEmptyBorder(12,12,12,12));input=JsonComparePanel.editor(source,"JSON 副本");output.setEditable(false);output.setFont(new Font(Font.MONOSPACED,0,13));output.setMargin(new Insets(12,12,12,12));
        generate=ToolLayout.action("生成预览",this::start);copy=ToolLayout.action("复制结果",this::copy);save=ToolLayout.action("导出文件",this::save);JPanel top=new JPanel(new BorderLayout(0,5));top.setOpaque(false);top.add(NetworkWorkspace.row(ToolLayout.label("JSON 转为",12,true),format,generate,copy,save),BorderLayout.NORTH);top.add(hint);add(top,BorderLayout.NORTH);
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,input,new JScrollPane(output));split.setResizeWeight(.5);split.setContinuousLayout(true);split.setBorder(null);input.setMinimumSize(new Dimension(200,200));add(split);add(status,BorderLayout.SOUTH);setPreferredSize(new Dimension(1120,740));
        Desktop.changed(input.source,this::invalidateResult);format.addActionListener(event->{updateHint();invalidateResult();});updateHint();invalidateResult();
    }
    void updateHint(){String kind=(String)format.getSelectedItem();hint.setText(kind.equals("XML")?"XML 使用 json / field / item 节点及 type 属性保留层级、字段名和类型。":kind.equals("CSV")?"CSV 仅接受对象数组；合并各行字段为列，嵌套对象或数组写为 JSON 文本，缺失字段留空。":"YAML 保留 JSON 层级；字段名和字符串加引号，避免被误读为布尔值或数字。");hint.setToolTipText(hint.getText());}
    void invalidateResult(){generation++;readyFormat=null;output.setText("");copy.setEnabled(false);save.setEnabled(false);status.setText("生成结果仅供预览；复制或导出均不会修改原 JSON 文档");}
    void start(){if(worker!=null)worker.cancel(true);final String snapshot=input.source.getText(),kind=(String)format.getSelectedItem();invalidateResult();final int expected=generation;status.setText("正在后台转换为 "+kind+"…");worker=new SwingWorker<String,Void>(){protected String doInBackground(){return JsonDataTools.convert(snapshot,kind);}protected void done(){if(closed||expected!=generation)return;try{output.setText(get());output.setCaretPosition(0);readyFormat=kind;copy.setEnabled(true);save.setEnabled(true);status.setText("已生成 "+kind+" · "+output.getDocument().getLength()+" 字符 · 原 JSON 未修改");}catch(Exception error){status.setText("转换失败："+JsonWorkspace.message(error));}}};worker.execute();}
    void copy(){if(readyFormat==null)return;try{Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(output.getText()),null);status.setText("已复制 "+readyFormat+" 结果");}catch(Exception error){status.setText("复制失败："+JsonWorkspace.message(error));}}
    void save(){if(readyFormat==null)return;JFileChooser chooser;try{chooser=saveChooser();}catch(Exception error){status.setText("导出目录不可用："+JsonWorkspace.message(error));return;}if(chooser.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION)return;Path file=chooser.getSelectedFile().toPath();if(Files.exists(file)&&JOptionPane.showConfirmDialog(this,"文件已存在，是否覆盖？\n"+file,"导出转换结果",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;try{export(file,output.getText());status.setText("已导出："+file);}catch(Exception error){status.setText("导出失败："+JsonWorkspace.message(error));}}
    JFileChooser saveChooser()throws Exception{Files.createDirectories(saveFolder);if(!Files.isWritable(saveFolder))throw new java.io.IOException("目录不可写："+saveFolder);JFileChooser chooser=new JFileChooser(saveFolder.toFile());String extension=readyFormat.equals("YAML")?"yaml":readyFormat.equals("XML")?"xml":"csv";chooser.setSelectedFile(saveFolder.resolve("JSON转换结果."+extension).toFile());return chooser;}
    static void export(Path file,String value)throws Exception{StoragePaths.atomic(file.toAbsolutePath().normalize(),value.getBytes(StandardCharsets.UTF_8));}
    void close(){closed=true;if(worker!=null)worker.cancel(true);input.restyle.stop();input.features.analysis.stop();if(input.features.worker!=null)input.features.worker.cancel(true);}
}
