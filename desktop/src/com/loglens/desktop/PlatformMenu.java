package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** Compact neutral platform chooser; keeps Swing's native menu keyboard/dismiss behavior. */
final class PlatformMenu extends JPopupMenu {
    static final Color INK=new Color(43,45,48),HOVER=new Color(242,243,244),LINE=new Color(224,226,229);
    PlatformMenu(LightWorkspace workspace){
        setName("platform-popover");setOpaque(false);setBackground(Color.WHITE);
        setBorder(new EmptyBorder(10,10,10,10));
        for(String value:new String[]{"Android","iPhone/iPad"}){
            Choice item=new Choice(value,workspace.platform.equals(value));
            item.addActionListener(event->workspace.selectPlatform(value));add(item);
        }
    }
    protected void paintComponent(Graphics raw){
        Graphics2D g=(Graphics2D)raw.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        for(int i=4;i>=1;i--){g.setColor(new Color(0,0,0,4));g.fillRoundRect(4-i,5-i,getWidth()-8+2*i,getHeight()-9+2*i,18+2*i,18+2*i);}
        g.setColor(Color.WHITE);g.fillRoundRect(4,4,getWidth()-8,getHeight()-8,16,16);
        g.setColor(LINE);g.setStroke(new BasicStroke(1f));g.drawRoundRect(4,4,getWidth()-9,getHeight()-9,16,16);g.dispose();
    }
    static final class Choice extends JRadioButtonMenuItem {
        Choice(String value,boolean selected){
            super(value,selected);setName(value.equals("Android")?"platform-android":"platform-ios");
            putClientProperty("html.disable",true);setOpaque(false);setBorderPainted(false);setBorder(new EmptyBorder(0,0,0,0));setFont(getFont().deriveFont(Font.PLAIN,14f));setForeground(INK);setRolloverEnabled(true);
            setPreferredSize(new Dimension(224,40));setMinimumSize(new Dimension(160,40));getAccessibleContext().setAccessibleDescription(selected?"当前平台":"切换平台");
        }
        protected void paintComponent(Graphics raw){
            Graphics2D g=(Graphics2D)raw.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            if(getModel().isArmed()||getModel().isRollover()){g.setColor(HOVER);g.fillRoundRect(0,0,getWidth(),getHeight(),9,9);}
            g.setColor(INK);g.setStroke(new BasicStroke(1.2f));int cy=getHeight()/2;
            if(getText().equals("Android")){g.drawRoundRect(12,cy-9,12,18,3,3);g.drawLine(16,cy+6,20,cy+6);}
            else{g.drawRoundRect(10,cy-8,11,17,2,2);g.drawRoundRect(18,cy-6,8,15,2,2);g.drawLine(21,cy+6,23,cy+6);}
            g.setFont(getFont());FontMetrics metrics=g.getFontMetrics();g.drawString(getText(),37,cy+(metrics.getAscent()-metrics.getDescent())/2);
            if(isSelected()){int x=getWidth()-22;g.setStroke(new BasicStroke(1.65f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.drawLine(x-3,cy,x,cy+3);g.drawLine(x,cy+3,x+6,cy-4);}
            g.dispose();
        }
    }
}
