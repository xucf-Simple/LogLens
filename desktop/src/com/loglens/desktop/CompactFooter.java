package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;

/** A fixed-height reading/status bar. Transient messages never resize the log viewport. */
final class CompactFooter extends JPanel {
    static final int HEIGHT=28;
    final Desktop.Session session;
    final JButton event=new JButton();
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
        add(session.displayMode);add(session.latest);add(event);add(stats);
        expiry=new Timer(8000,e->{if(session.closed){dispose();return;}notice="";applicationRecent=false;refresh();});
        expiry.setRepeats(false);refresh();
    }
    public Dimension getPreferredSize(){return new Dimension(350,HEIGHT);}
    public Dimension getMinimumSize(){return new Dimension(0,HEIGHT);}
    void notify(String text){notice=text==null?"":text;expiry.restart();refresh();}
    void applicationChanged(){notice="";applicationRecent=true;expiry.restart();refresh();}
    void hidePopup(){if(popup!=null)popup.setVisible(false);}
    void dispose(){expiry.stop();hidePopup();}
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
        stats.setToolTipText(session.count.getText());
        doLayout();repaint();
    }
    public void doLayout(){
        int w=getWidth(),pad=w<500?8:24,gap=8;
        String summary=session.editor.records.size()+" / "+session.matchedCount+" 条";
        if(w>=850)summary+=" · 缓存 "+amount(session.buffer.size())+(session.buffer.dropped==0?"":" · 淘汰 "+amount(session.buffer.dropped));
        stats.setText(summary);
        int sw=Math.min(stats.getPreferredSize().width,Math.max(0,w/2-12));
        stats.setBounds(Math.max(pad,w-pad-sw),3,sw,22);
        int latest=session.latest.isVisible()?(w<600?48:68):0;
        session.latest.setText(w<600?"最新":"返回最新");
        int eventMin=event.isVisible()?(w<600?28:78):0;
        int remaining=Math.max(0,w-2*pad-sw-gap-latest-(latest>0?gap:0)-eventMin-(eventMin>0?gap:0));
        int dw=Math.min(session.displayMode.getPreferredSize().width,remaining);
        session.displayMode.setBounds(pad,3,dw,22);
        int x=pad+dw;
        if(latest>0){x+=gap;session.latest.setBounds(x,3,latest,22);x+=latest;}
        int ew=Math.max(0,w-pad-sw-gap-x-gap);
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
