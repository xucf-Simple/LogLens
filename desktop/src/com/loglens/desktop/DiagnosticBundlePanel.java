package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Snapshot first, prepare off-EDT, preview exact sanitized files, then explicit local export. */
final class DiagnosticBundlePanel extends JPanel {
    final Desktop.Session session;DiagnosticBundle.Snapshot snapshot;DiagnosticBundle.Prepared prepared;
    final JCheckBox environment=new JCheckBox("运行环境",true),state=new JCheckBox("日志运行状态",true),proxy=new JCheckBox("代理诊断",true),operations=new JCheckBox("近期操作",true),logs=new JCheckBox("当前会话日志",true),screen=new JCheckBox("设备截图",false);
    final JComboBox<String> files=new JComboBox<>();final JTextArea preview=new JTextArea();
    final JLabel status=new JLabel("正在准备…"),page=new JLabel();final JButton previous=new JButton("上一段"),next=new JButton("下一段"),refresh=new JButton("刷新快照"),export=new JButton("导出 ZIP…");
    int revision,offset;String content="";boolean closed,writing;static final int PAGE=100000;
    DiagnosticBundlePanel(Desktop.Session session){
        super(new BorderLayout(8,8));this.session=session;setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
        JPanel top=new JPanel(new BorderLayout(0,6));top.setOpaque(false);top.add(new JLabel("选择内容并检查脱敏预览，再导出到本机。设备标识使用摘要，局域网 IP 保留供排查。"),BorderLayout.NORTH);
        top.add(ToolLayout.row(environment,state,proxy,operations,logs,screen,refresh));
        JTextArea note=new JTextArea("日志最多最近 5000 条 / 正文 2Mi 字符；关键词脱敏不能识别所有业务隐私。截图导出时采集、无法自动脱敏。",2,30);note.setEditable(false);note.setOpaque(false);note.setLineWrap(true);note.setWrapStyleWord(true);note.setFont(new JLabel().getFont());top.add(note,BorderLayout.SOUTH);add(top,BorderLayout.NORTH);
        preview.setEditable(false);preview.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));preview.setLineWrap(true);preview.setWrapStyleWord(false);preview.setName("diagnostic-bundle-preview");
        JPanel body=new JPanel(new BorderLayout(8,8));body.add(ToolLayout.row(new JLabel("预览文件"),files,previous,next,page),BorderLayout.NORTH);body.add(new JScrollPane(preview));add(body);
        JPanel footer=new JPanel(new BorderLayout(8,0));footer.add(status);footer.add(export,BorderLayout.EAST);add(footer,BorderLayout.SOUTH);
        for(JCheckBox box:new JCheckBox[]{environment,state,proxy,operations,logs,screen})box.addActionListener(e->prepare());
        files.addActionListener(e->{offset=0;select();});previous.addActionListener(e->{offset=Math.max(0,offset-PAGE);showPart();});next.addActionListener(e->{offset+=PAGE;showPart();});refresh.addActionListener(e->capture());export.addActionListener(e->chooseExport());capture();
    }
    void capture(){if(writing||closed)return;if(session.closed&&snapshot!=null){status.setText("会话已关闭，保留此前快照。");return;}snapshot=DiagnosticBundle.capture(session);screen.setEnabled(snapshot.target!=null&&!snapshot.target.device.ios());if(!screen.isEnabled())screen.setSelected(false);screen.setToolTipText(snapshot.target==null?"未连接 Android 设备，可导出其余诊断资料":snapshot.target.description());prepare();}
    DiagnosticBundle.Options options(){return new DiagnosticBundle.Options(environment.isSelected(),state.isSelected(),proxy.isSelected(),operations.isSelected(),logs.isSelected(),screen.isSelected());}
    void prepare(){if(closed||writing)return;int current=++revision;prepared=null;export.setEnabled(false);status.setText("正在生成固定快照的脱敏预览…");DiagnosticBundle.Snapshot s=snapshot;DiagnosticBundle.Options o=options();
        session.getOwner().work.submit(()->{try{DiagnosticBundle.Prepared value=DiagnosticBundle.prepare(s,o);SwingUtilities.invokeLater(()->{if(closed||revision!=current)return;prepared=value;files.removeAllItems();for(String name:value.files.keySet())files.addItem(name);status.setText("已准备 · 日志 "+(o.logs?s.archive.records.size():0)+" / 缓存 "+s.total+" 条"+(o.logs&&s.clipped?" · 已截断，详见清单":"")+(o.screenshot?" · 含导出时的设备截图":""));export.setEnabled(true);});}catch(Exception error){SwingUtilities.invokeLater(()->{if(!closed&&revision==current)status.setText("预览失败："+DiagnosticRedactor.text(error.getMessage()));});}});
    }
    void select(){if(prepared==null||files.getSelectedItem()==null)return;byte[] bytes=prepared.files.get(files.getSelectedItem().toString());content=bytes==null?"":new String(bytes,StandardCharsets.UTF_8);showPart();}
    void showPart(){offset=Math.min(offset,Math.max(0,content.length()-1));int end=Math.min(content.length(),offset+PAGE);preview.setText(content.substring(offset,end));preview.setCaretPosition(0);page.setText((offset+1)+"–"+end+" / "+content.length()+" 字符");previous.setEnabled(offset>0);next.setEnabled(end<content.length());}
    void chooseExport(){if(prepared==null||writing)return;JFileChooser chooser=new JFileChooser(StoragePaths.exports().toFile());chooser.setSelectedFile(new java.io.File("LogLens-diagnostics-"+DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now())+".zip"));if(chooser.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION)return;Path output=chooser.getSelectedFile().toPath();if(Files.exists(output)&&JOptionPane.showConfirmDialog(this,"覆盖已有文件？\n"+output,"确认覆盖",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;write(output);}
    void write(Path output){if(prepared==null||writing||closed)return;DiagnosticBundle.Prepared value=prepared;ApplicationService service=session.getOwner().applications;boolean locked=value.options.screenshot;
        if(locked&&!service.acquire(value.snapshot.target)){status.setText("该设备有操作正在执行，请稍后再导出截图。");return;}writing=true;setControls(false);status.setText("正在写入诊断包…");
        session.getOwner().work.submit(()->{String result;try{value.write(output,service);result="已保存："+output;}catch(Exception error){result="导出失败："+DiagnosticRedactor.text(error.getMessage());}finally{if(locked)service.release(value.snapshot.target);}String text=result;SwingUtilities.invokeLater(()->{writing=false;if(closed)return;setControls(true);screen.setEnabled(snapshot.target!=null&&!snapshot.target.device.ios());status.setText(text);status.setToolTipText(text);session.message(text);});});
    }
    void setControls(boolean enabled){for(JComponent c:new JComponent[]{environment,state,proxy,operations,logs,screen,refresh,export})c.setEnabled(enabled);}
    void close(){closed=true;revision++;}
    static void show(Desktop.Session s){DiagnosticBundlePanel panel=new DiagnosticBundlePanel(s);JDialog dialog=new JDialog(s.getOwner().frame,"导出诊断包 · 内容选择与脱敏预览",true);dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);dialog.addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent e){if(panel.writing){panel.status.setText("正在写入，请等待完成。");return;}panel.close();dialog.dispose();}});dialog.setContentPane(panel);dialog.setSize(960,700);dialog.setMinimumSize(new Dimension(700,480));dialog.setLocationRelativeTo(s.getOwner().frame);dialog.setVisible(true);}
}
