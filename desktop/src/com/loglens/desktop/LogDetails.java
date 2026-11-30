package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.function.Consumer;
import java.awt.datatransfer.StringSelection;
import java.util.*;

/** A snapshot of a selected record, independent of incoming logs and display truncation. */
final class LogDetails extends JPanel {
    final JTextArea metadata=new JTextArea(), body=new JTextArea();
    final String fullText;
    LogDetails(Record row,com.loglens.core.LogFormat format){this(null,row,format);}
    LogDetails(Desktop owner,Record row,com.loglens.core.LogFormat format){
        super(new BorderLayout(0,10));setBorder(BorderFactory.createEmptyBorder(12,14,12,14));
        final String rawBody=row.message;
        String level=row.level;String[] names={"详细","调试","信息","警告","错误","严重错误"};int index=Record.severity(level);
        LinkedHashMap<String,String> fields=new LinkedHashMap<>();
        if(row.platform.equals("iOS")){fields.put("平台","iOS");fields.put("子系统",row.subsystem);fields.put("分类",row.category);}fields.put("时间",row.date()+" "+row.clock());fields.put("等级",row.system?"系统提示":index<0?level:names[index]+"（"+level+"）");
        fields.put("包名",row.app);fields.put("进程",row.process);fields.put("标签",row.tag);
        fields.put("进程 / 线程 ID",row.pid+" / "+row.tid);fields.put("来源",row.source);
        StringBuilder value=new StringBuilder();for(Map.Entry<String,String> field:fields.entrySet())value.append(field.getKey()).append("：").append(field.getValue().isEmpty()?"—":field.getValue()).append('\n');
        metadata.setText(value.toString());metadata.setEditable(false);metadata.setLineWrap(true);metadata.setWrapStyleWord(false);metadata.setFont(new Font("Microsoft YaHei UI",0,12));metadata.setBackground(Desktop.PANEL);
        body.setText(rawBody);body.setCaretPosition(0);body.setEditable(false);body.setLineWrap(true);body.setWrapStyleWord(false);body.setFont(LogFonts.readable(new Font(format.fontFamily,0,format.fontSize),rawBody));body.setBackground(Desktop.BG);body.setMargin(new Insets(8,10,8,10));
        fullText=value+"\n"+rawBody;
        JScrollPane metaScroll=new JScrollPane(metadata);metaScroll.setPreferredSize(new Dimension(650,160));
        JPanel log=new JPanel(new BorderLayout(0,8));log.add(new JScrollPane(body));
        if(owner!=null){LogAiPanel ai=new LogAiPanel(owner);ai.select(row);log.add(ai,BorderLayout.SOUTH);}
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,metaScroll,log);split.setResizeWeight(0);split.setDividerLocation(160);split.setBorder(BorderFactory.createEmptyBorder());add(split);
        JPanel actions=Desktop.flow();JCheckBox wrap=new JCheckBox("正文自动换行",true);wrap.addActionListener(e->body.setLineWrap(wrap.isSelected()));actions.add(wrap);
        JButton copyBody=new JButton("复制正文"),copyAll=new JButton("复制完整日志");copyBody.addActionListener(e->copyLog(owner,ToolActivity.COPY_BODY,rawBody));copyAll.addActionListener(e->copyLog(owner,ToolActivity.COPY_FULL,fullText));actions.add(copyBody);actions.add(copyAll);add(actions,BorderLayout.SOUTH);setPreferredSize(new Dimension(820,540));
        bindCopySelection(body,selection->copyLog(owner,ToolActivity.COPY_SELECTION,selection));
        bindCopySelection(metadata,selection->copyLog(owner,ToolActivity.COPY_SELECTION,selection));
    }
    static void bindCopySelection(JTextComponent field,Consumer<String> copySelection){
        String name="copy-log-details-selection";
        field.getInputMap().put(KeyStroke.getKeyStroke("control C"),name);
        field.getInputMap().put(KeyStroke.getKeyStroke("meta C"),name);
        field.getActionMap().put(name,new AbstractAction(){
            @Override public void actionPerformed(ActionEvent e){
                String selection=field.getSelectedText();
                if(selection!=null&&!selection.isEmpty())copySelection.accept(selection);
            }
        });
    }
    static void copyLog(Desktop owner,String action,String value){
        try{copy(value);}
        catch(IllegalStateException|SecurityException e){
            if(owner!=null)owner.globalMessage("复制失败，剪贴板暂不可用");
            return;
        }
        if(owner!=null)owner.workspace.toolActivity.logCopied(action,value);
    }
    static void copy(String value){Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(value),null);}
    static void show(Desktop owner,Record row,com.loglens.core.LogFormat format){
        if(row==null)return;JDialog dialog=new JDialog(owner.frame,"日志详情",false);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);dialog.setContentPane(new LogDetails(owner,row,format));
        dialog.getRootPane().registerKeyboardAction(e->dialog.dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();dialog.setMinimumSize(new Dimension(460,320));dialog.setLocationRelativeTo(owner.frame);dialog.setVisible(true);
    }
}
