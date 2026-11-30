package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.util.Objects;

/** Read-only stable snapshot: no truncation, markup interpretation, or live scroll reset. */
final class DetailPane extends JPanel {
    final JTextArea metadata=new JTextArea(),body=new JTextArea();
    final JButton copyBody=new JButton("复制正文"),copyAll=new JButton("复制完整日志");
    final LogAiPanel ai;
    private final Desktop owner;
    Record selected;String raw="",full="";
    java.util.function.Consumer<String> copyText=LogDetails::copy,copyFeedback=ignored->{};Runnable onCopied=()->{};
    DetailPane(Runnable close){this(null,close);}
    DetailPane(Desktop owner,Runnable close){
        super(new BorderLayout(0,10));this.owner=owner;ai=owner==null?null:new LogAiPanel(owner);setBackground(Desktop.BG);setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,1,0,0,Desktop.BORDER),BorderFactory.createEmptyBorder(20,20,18,20)));setPreferredSize(new Dimension(320,500));
        JPanel heading=Desktop.flow();heading.setLayout(new BorderLayout());JLabel title=new JLabel("日志详情");title.setFont(title.getFont().deriveFont(Font.BOLD,16f));heading.add(title);heading.add(Desktop.icon("split","收起日志详情",close),BorderLayout.EAST);add(heading,BorderLayout.NORTH);
        JPanel content=new JPanel(new BorderLayout(0,20));content.setOpaque(false);metadata.setEditable(false);metadata.setLineWrap(true);metadata.setWrapStyleWord(false);metadata.setFont(new Font("Microsoft YaHei UI",0,13));metadata.setBackground(Desktop.BG);metadata.setForeground(Desktop.MUTED);metadata.setText("选择一条日志，查看完整字段与正文。");
        JScrollPane meta=new JScrollPane(metadata);meta.setBorder(null);meta.setPreferredSize(new Dimension(278,180));content.add(meta,BorderLayout.NORTH);
        JPanel message=new JPanel(new BorderLayout(0,12));message.setOpaque(false);message.add(new JLabel("完整正文"),BorderLayout.NORTH);body.setEditable(false);body.setLineWrap(true);body.setWrapStyleWord(false);body.setBackground(Desktop.BG);JScrollPane scroll=new JScrollPane(body);scroll.setBorder(null);message.add(scroll);if(ai!=null)message.add(ai,BorderLayout.SOUTH);content.add(message);add(content);
        JPanel actions=new JPanel(new GridLayout(1,2,8,0));actions.setOpaque(false);actions.add(copyBody);actions.add(copyAll);copyBody.setMargin(new Insets(6,4,6,4));copyAll.setMargin(new Insets(6,4,6,4));copyBody.setFont(copyBody.getFont().deriveFont(12f));copyAll.setFont(copyAll.getFont().deriveFont(12f));copyBody.addActionListener(e->copy(false));copyAll.addActionListener(e->copy(true));add(actions,BorderLayout.SOUTH);copyBody.setEnabled(false);copyAll.setEnabled(false);
        LogDetails.bindCopySelection(body,value->copyLog(ToolActivity.COPY_SELECTION,value));
        LogDetails.bindCopySelection(metadata,value->copyLog(ToolActivity.COPY_SELECTION,value));
    }
    void copy(boolean complete){
        if(!copyLog(complete?ToolActivity.COPY_FULL:ToolActivity.COPY_BODY,complete?full:raw))return;
        onCopied.run();
        copyFeedback.accept(complete?"完整日志已复制":"正文已复制");
    }
    private boolean copyLog(String action,String value){
        try{copyText.accept(value);}
        catch(IllegalStateException|SecurityException error){
            copyFeedback.accept("复制失败："+Objects.toString(error.getMessage(),"剪贴板暂不可用，请重试"));
            return false;
        }
        if(owner!=null)owner.workspace.toolActivity.logCopied(action,value);
        return true;
    }
    void clear(){if(ai!=null)ai.select(null);selected=null;raw="";full="";metadata.setText("选择一条日志，查看完整字段与正文。");body.setText("");copyBody.setEnabled(false);copyAll.setEnabled(false);}
    void select(Record row,com.loglens.core.LogFormat format){if(row==null||row==selected)return;selected=row;if(ai!=null)ai.select(row);String[] levels={"详细","调试","信息","警告","错误","严重错误"};int severity=Record.severity(row.level);raw=row.message;String fields="时间\n"+row.date()+" "+row.clock()+"\n\n等级\n"+(row.system?"系统提示":severity<0?row.level:levels[severity]+"（"+row.level+"）")+"\n\n应用包名\n"+row.app+"\n\nTag\n"+row.tag+"\n\n进程 / 线程\n"+row.pid+" / "+row.tid+"\n"+row.process;if(row.platform.equals("iOS"))fields="平台\niOS\n\n"+fields.replace("应用包名\n\n", "Bundle ID\n未提供\n\n")+"\n\n子系统\n"+row.subsystem+"\n\n分类\n"+row.category;full=fields+"\n\n"+raw;metadata.setText(fields);metadata.setCaretPosition(0);body.setFont(LogFonts.readable(new Font(format.fontFamily,0,14),raw));body.setText(raw);body.setCaretPosition(0);copyBody.setEnabled(true);copyAll.setEnabled(true);}
}
