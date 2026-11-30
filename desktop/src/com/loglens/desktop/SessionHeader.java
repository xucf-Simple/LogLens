package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;

/** Keep the query usable when a session is split or the window is narrowed. */
final class SessionHeader extends JPanel {
    final JComponent device, query, controls;ApplicationBar applications;
    final JLabel title=new JLabel("实时日志"),subtitle=new JLabel("工作区 / Android 调试");
    SessionHeader(JComponent device,JComponent query,JComponent controls) {
        super(null);this.device=device;this.query=query;this.controls=controls;
        setBackground(Desktop.BG);title.setFont(title.getFont().deriveFont(Font.BOLD,19f));subtitle.setForeground(Desktop.MUTED);subtitle.setFont(subtitle.getFont().deriveFont(12f));add(device);add(query);add(controls);add(title);add(subtitle);subtitle.setVisible(false);
        addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){revalidate();}});
    }
    int actionRows(){int width=Math.max(200,getWidth()-(getWidth()<620?20:48)),x=0,rows=1;for(Component c:controls.getComponents())if(c.isVisible()){int cw=c.getPreferredSize().width+6;if(x+cw>width&&x>0){rows++;x=0;}x+=cw;}return rows;}
    int appY(){return getWidth()<620?86:56;}
    int appHeight(){return applications==null?0:applications.heightFor(Math.max(200,getWidth()-(getWidth()<620?20:48)));}
    int queryY(){return applications==null?(getWidth()<620?100:88):appY()+appHeight()+4;}
    public Dimension getPreferredSize(){return new Dimension(800,queryY()+52+actionRows()*34+6);}
    public Dimension getMinimumSize(){return new Dimension(300,180);}
    public void doLayout(){
        int w=getWidth(),pad=w<620?10:24;subtitle.setBounds(pad,16,Math.max(0,w-2*pad),20);title.setBounds(pad,12,Math.max(0,w-2*pad-(w<620?0:340)),30);if(w<620)device.setBounds(pad,50,Math.max(0,w-2*pad),27);else device.setBounds(Math.max(pad,w-330-pad),12,330,34);if(applications!=null)applications.setBounds(pad,appY(),Math.max(0,w-2*pad),appHeight());query.setBounds(pad,queryY()+4,Math.max(0,w-2*pad),40);controls.setBounds(pad,queryY()+50,Math.max(0,w-2*pad),actionRows()*34);
    }
}
