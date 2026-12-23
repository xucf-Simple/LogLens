package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;

/** Keep the query usable when a session is split or the window is narrowed. */
final class SessionHeader extends JPanel {
    final JComponent device, query, controls;ApplicationBar applications;
    final JLabel title=new JLabel("实时日志"),subtitle=new JLabel("工作区 / Android 调试");
    final JButton appBarToggle=new JButton("收起应用栏");
    boolean applicationsCollapsed;
    SessionHeader(JComponent device,JComponent query,JComponent controls) {
        super(null);this.device=device;this.query=query;this.controls=controls;
        setBackground(Desktop.BG);title.setFont(title.getFont().deriveFont(Font.BOLD,19f));subtitle.setForeground(Desktop.MUTED);subtitle.setFont(subtitle.getFont().deriveFont(12f));
        appBarToggle.setName("session-appbar-toggle");
        appBarToggle.setFont(appBarToggle.getFont().deriveFont(11.5f));
        appBarToggle.setForeground(Desktop.MUTED);
        appBarToggle.setMargin(new Insets(2,6,2,6));
        appBarToggle.setFocusable(false);
        appBarToggle.setContentAreaFilled(false);
        appBarToggle.setBorderPainted(false);
        appBarToggle.setIcon(new StudioIcon("chevron"));
        appBarToggle.setHorizontalTextPosition(SwingConstants.LEADING);
        appBarToggle.setToolTipText("收起或展开应用控制栏，腾出更多日志阅读空间");
        appBarToggle.addActionListener(e->setApplicationsCollapsed(!applicationsCollapsed));
        add(device);add(appBarToggle);add(query);add(controls);add(title);add(subtitle);subtitle.setVisible(false);
        addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){revalidate();}});
    }
    void setApplicationsCollapsed(boolean collapsed){
        applicationsCollapsed=collapsed;
        if(applications!=null)applications.setVisible(!collapsed);
        appBarToggle.setText(collapsed?"展开应用栏":"收起应用栏");
        revalidate();
        if(getParent()!=null)getParent().revalidate();
        repaint();
    }
    void applyTheme(){
        setBackground(Desktop.BG);
        title.setForeground(Desktop.TEXT);
        subtitle.setForeground(Desktop.MUTED);
        appBarToggle.setForeground(Desktop.MUTED);
        if(applications!=null){
            applications.setBorder(BorderFactory.createMatteBorder(0,0,1,0,Desktop.BORDER));
            applications.appName.setForeground(Desktop.TEXT);
            applications.appId.setForeground(Desktop.MUTED);
            applications.version.setForeground(Desktop.MUTED);
            applications.feedback.setBackground(Desktop.PANEL);
            applications.install.setForeground(Desktop.BLUE);
            applications.uninstall.setForeground(Desktop.RED);
            LogActionMenu.styleTrigger(applications.more,true);
        }
        repaint();
    }
    int actionRows(){int width=Math.max(200,getWidth()-(getWidth()<620?20:48)),x=0,rows=1;for(Component c:controls.getComponents())if(c.isVisible()){int cw=c.getPreferredSize().width+6;if(x+cw>width&&x>0){rows++;x=0;}x+=cw;}return rows;}
    int appY(){return getWidth()<620?86:56;}
    int appHeight(){return applications==null||applicationsCollapsed?0:applications.heightFor(Math.max(200,getWidth()-(getWidth()<620?20:48)));}
    int queryY(){return applications==null||applicationsCollapsed?(getWidth()<620?84:54):appY()+appHeight()+4;}
    public Dimension getPreferredSize(){return new Dimension(800,queryY()+52+actionRows()*34+6);}
    public Dimension getMinimumSize(){return new Dimension(300,140);}
    public void doLayout(){
        int w=getWidth(),pad=w<620?10:24;
        boolean hasApp=applications!=null;
        appBarToggle.setVisible(hasApp&&w>=620);
        int toggleW=appBarToggle.isVisible()?Math.max(78,appBarToggle.getPreferredSize().width):0;
        subtitle.setBounds(pad,16,Math.max(0,w-2*pad),20);
        title.setBounds(pad,12,Math.max(0,w-2*pad-(w<620?0:340+toggleW)),30);
        if(w<620){
            device.setBounds(pad,50,Math.max(0,w-2*pad),27);
        }else{
            int deviceX=Math.max(pad,w-330-pad);
            device.setBounds(deviceX,12,330,34);
            if(appBarToggle.isVisible())appBarToggle.setBounds(Math.max(pad,deviceX-toggleW-6),16,toggleW,26);
        }
        if(applications!=null){
            applications.setVisible(!applicationsCollapsed);
            applications.setBounds(pad,appY(),Math.max(0,w-2*pad),appHeight());
        }
        query.setBounds(pad,queryY()+4,Math.max(0,w-2*pad),40);
        controls.setBounds(pad,queryY()+50,Math.max(0,w-2*pad),actionRows()*34);
    }
}
