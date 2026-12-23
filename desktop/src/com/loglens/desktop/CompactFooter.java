package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;

/** A fixed-height reading/status bar. Transient messages never resize the log viewport. */
final class CompactFooter extends JPanel {
    static final int HEIGHT=28;
    final Desktop.Session session;
    final JButton event=new JButton();
    final JButton metricPill=new JButton();
    final JLabel stats=new JLabel();
    final Timer expiry;
    String notice="";
    boolean applicationRecent;
    JPopupMenu popup;

    CompactFooter(Desktop.Session session){
        super(null);this.session=session;
        setBackground(Desktop.PANEL);
        setBorder(BorderFactory.createMatteBorder(1,0,0,0,Desktop.BORDER));
        Font font=session.displayMode.getFont().deriveFont(12f);
        session.displayMode.setFont(font);stats.setFont(font);stats.setForeground(Desktop.MUTED);
        event.setFont(font);event.setHorizontalAlignment(SwingConstants.LEFT);
        event.setBorderPainted(false);event.setContentAreaFilled(false);
        event.setMargin(new Insets(0,4,0,4));event.setForeground(Desktop.BLUE);
        event.setIcon(new StudioIcon("chevron"));event.setHorizontalTextPosition(SwingConstants.LEADING);
        event.addActionListener(e->showDetails());
        session.latest.setMargin(new Insets(1,8,1,8));
        metricPill.setName("footer-metrics-pill");
        metricPill.setFont(font.deriveFont(Font.BOLD,11.5f));
        metricPill.setMargin(new Insets(1,8,1,8));
        metricPill.setFocusable(false);
        metricPill.setForeground(new Color(0x0F6E65));
        metricPill.putClientProperty("FlatLaf.style","background: #E8F6F3; borderColor: #BEE5DC; hoverBackground: #D8F0EA; arc: 10");
        metricPill.addActionListener(e->handleMetricClick());
        metricPill.setVisible(false);
        add(session.displayMode);add(session.latest);add(event);add(metricPill);add(stats);
        expiry=new Timer(8000,e->{if(session.closed){dispose();return;}notice="";applicationRecent=false;refresh();});
        expiry.setRepeats(false);refresh();
    }
    public Dimension getPreferredSize(){return new Dimension(350,HEIGHT);}
    public Dimension getMinimumSize(){return new Dimension(0,HEIGHT);}
    void notify(String text){notice=text==null?"":text;expiry.restart();refresh();}
    void applicationChanged(){notice="";applicationRecent=true;expiry.restart();refresh();}
    void hidePopup(){if(popup!=null)popup.setVisible(false);}
    void dispose(){expiry.stop();hidePopup();}
    void applyTheme(){
        setBackground(Desktop.PANEL);
        setBorder(BorderFactory.createMatteBorder(1,0,0,0,Desktop.BORDER));
        session.displayMode.setForeground(Desktop.MUTED);
        stats.setForeground(Desktop.MUTED);
        if(AppTheme.current().dark){
            metricPill.setForeground(new Color(0x6EE7B7));
            metricPill.putClientProperty("FlatLaf.style","background: #16332D; borderColor: #245247; hoverBackground: #1E443C; arc: 10");
        }else{
            metricPill.setForeground(new Color(0x0F6E65));
            metricPill.putClientProperty("FlatLaf.style","background: #E8F6F3; borderColor: #BEE5DC; hoverBackground: #D8F0EA; arc: 10");
        }
        refresh();
        repaint();
    }
    static String amount(long value){return value<10000?Long.toString(value):String.format(Locale.ROOT,"%.1f万",value/10000.0);}
    String operationSummary(){
        String first=session.applications.result.getText();
        // The complete device/package/output remains in the popup and tooltip.
        String[] parts=first.split(" · ");
        if(parts.length>1&&parts[0].matches("\\d{2}:\\d{2}:\\d{2}"))return parts[1]+" · "+parts[parts.length-1];
        return parts[0];
    }
    void refresh(){
        if(session.closed)return;
        boolean app=!session.applications.resultText.isEmpty();
        boolean failure=app&&(session.applications.retryAction!=null||session.applications.result.getText().contains("失败"));
        boolean running=app&&!session.applications.result.getText().matches("\\d{2}:\\d{2}:\\d{2}.*");
        String text=!notice.isEmpty()?notice:app?(applicationRecent||failure||running?operationSummary():"操作详情"):"";
        event.setText(text);event.setVisible(!text.isEmpty());
        event.setForeground((!notice.isEmpty()?notice.contains("失败"):failure)?Desktop.RED:Desktop.BLUE);
        event.setToolTipText(!notice.isEmpty()?notice:app?session.applications.resultText:null);
        session.latest.setVisible(!session.editor.follow);
        String timing=session.editor.timingSummary();
        int marks=session.editor.bookmarkCount();
        StringBuilder pill=new StringBuilder();
        if(marks>0)pill.append("★ ").append(marks);
        if(!timing.isEmpty()){
            if(pill.length()>0)pill.append(" · ");
            pill.append(timing);
        }
        String pillText=pill.toString();
        metricPill.setText(pillText);
        metricPill.setVisible(!pillText.isEmpty());
        metricPill.setToolTipText(timing.isEmpty()?"点击跳转到下一处书签 · F2":timing+" · 点击复制耗时差");
        stats.setToolTipText(session.count.getText());
        doLayout();repaint();
    }
    private void handleMetricClick(){
        String timing=session.editor.timingSummary();
        if(!timing.isEmpty()){
            LogDetails.copyLog(session.getOwner(),ToolActivity.COPY_SELECTION,timing);
            notify("已复制耗时："+timing);
        }else if(session.editor.bookmarkCount()>0){
            session.editor.nextBookmark(1);
        }
    }
    public void doLayout(){
        int w=getWidth(),pad=w<500?8:24,gap=8;
        String summary=session.editor.records.size()+" / "+session.matchedCount+" 条";
        if(w>=850)summary+=" · 缓存 "+amount(session.buffer.size())+(session.buffer.dropped==0?"":" · 淘汰 "+amount(session.buffer.dropped));
        stats.setText(summary);
        int sw=Math.min(stats.getPreferredSize().width,Math.max(0,w/2-12));
        int statsX=Math.max(pad,w-pad-sw);
        stats.setBounds(statsX,3,sw,22);
        int pillW=0;
        if(metricPill.isVisible()&&w>=640){
            pillW=Math.min(metricPill.getPreferredSize().width,Math.max(0,w/3));
            metricPill.setBounds(Math.max(pad,statsX-gap-pillW),3,pillW,22);
        }else{
            metricPill.setBounds(0,0,0,0);
        }
        int rightEdge=pillW>0?Math.max(pad,statsX-gap-pillW):statsX;
        int unread=(!session.editor.follow&&session.editor.unreadWhilePaused>0)?session.editor.unreadWhilePaused:0;
        String baseLatest=w<600?"最新":"返回最新";
        session.latest.setText(unread>0?baseLatest+" (+"+unread+")":baseLatest);
        int latest=session.latest.isVisible()?Math.max(w<600?52:82,session.latest.getPreferredSize().width):0;
        int eventMin=event.isVisible()?(w<600?28:78):0;
        int remaining=Math.max(0,rightEdge-pad-gap-latest-(latest>0?gap:0)-eventMin-(eventMin>0?gap:0));
        int dw=Math.min(session.displayMode.getPreferredSize().width,remaining);
        session.displayMode.setBounds(pad,3,dw,22);
        int x=pad+dw;
        if(latest>0){x+=gap;session.latest.setBounds(x,3,latest,22);x+=latest;}
        int ew=Math.max(0,rightEdge-gap-x-gap);
        event.setBounds(x+gap,3,ew,22);
        // At split-pane widths retain a clickable entry and expose full information on hover.
    }
    JPopupMenu detailsMenu(){
        JPopupMenu menu=new JPopupMenu();menu.setLayout(new BorderLayout());
        if(!notice.isEmpty()){
            JPanel panel=new JPanel(new BorderLayout(8,8));panel.setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
            JTextArea body=new JTextArea(notice,4,48);body.setEditable(false);body.setLineWrap(true);body.setWrapStyleWord(true);body.setCaretPosition(0);
            panel.add(new JScrollPane(body));JPanel actions=Desktop.flow();
            JButton close=new JButton("收起提示");close.addActionListener(e->{notice="";menu.setVisible(false);refresh();});actions.add(close);
            if(!session.applications.resultText.isEmpty()){
                JButton operation=new JButton("应用操作详情");operation.addActionListener(e->{notice="";menu.setVisible(false);showDetails();});actions.add(operation);
            }
            panel.add(actions,BorderLayout.SOUTH);panel.setPreferredSize(new Dimension(540,160));menu.add(panel);
        }else menu.add(session.applications.feedback);
        return menu;
    }
    void showDetails(){
        if(popup!=null&&popup.isVisible()){popup.setVisible(false);return;}
        popup=detailsMenu();
        if(event.isShowing())popup.show(event,0,-popup.getPreferredSize().height);
    }
}
