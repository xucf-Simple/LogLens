package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;

/** A persistent sidebar disclosure; only its list contents are hidden. */
final class SidebarSection extends JToggleButton {
    SidebarSection(String title,String name,Runnable changed){
        super(title,true);setName(name);putClientProperty("html.disable",true);
        setHorizontalAlignment(SwingConstants.LEFT);setHorizontalTextPosition(SwingConstants.LEFT);setIconTextGap(8);
        setIcon(new Icon(){
            final StudioIcon arrow=new StudioIcon("chevron");
            public int getIconWidth(){return 16;}public int getIconHeight(){return 16;}
            public void paintIcon(Component c,Graphics raw,int x,int y){Graphics2D g=(Graphics2D)raw.create();g.translate(x,y);g.rotate(-Math.PI/2,8,8);arrow.paintIcon(c,g,0,0);g.dispose();}
        });
        setSelectedIcon(new StudioIcon("chevron"));setForeground(Desktop.MUTED);setFont(getFont().deriveFont(Font.PLAIN,12f));
        setBorder(BorderFactory.createEmptyBorder(22,8,12,8));setAlignmentX(0);setMaximumSize(new Dimension(Integer.MAX_VALUE,50));setPreferredSize(new Dimension(220,50));
        setContentAreaFilled(false);setFocusPainted(false);setRolloverEnabled(true);setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("pressed ENTER"),"pressed");getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("released ENTER"),"released");
        addActionListener(e->{describe();changed.run();requestFocusInWindow();});describe();
    }
    void restore(Object value){setSelected(!Boolean.FALSE.equals(value));describe();}
    void describe(){String action=isSelected()?"收起":"展开";setToolTipText("点击"+action+getText());getAccessibleContext().setAccessibleDescription((isSelected()?"已展开":"已收起")+"，点击"+action);}
    protected void paintComponent(Graphics raw){
        if(getModel().isRollover()||hasFocus()){
            Graphics2D g=(Graphics2D)raw.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(233,237,243));g.fillRoundRect(2,18,getWidth()-4,26,6,6);
            if(hasFocus()){g.setColor(Desktop.BLUE);g.drawRoundRect(2,18,getWidth()-5,25,6,6);}g.dispose();
        }
        super.paintComponent(raw);
    }
}
