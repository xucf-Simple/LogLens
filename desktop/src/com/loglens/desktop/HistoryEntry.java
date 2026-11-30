package com.loglens.desktop;
import javax.swing.*;
import java.awt.*;

/** Bounded menu rows: long expressions never push clear/favorite controls off screen. */
final class HistoryEntry extends JMenuItem {
    final String query;final boolean favorite;int count=-1;
    HistoryEntry(String q,boolean star,int width){super(q);query=q;favorite=star;setToolTipText(q);setActionCommand(q);setPreferredSize(new Dimension(width,54));}
    void count(int value){count=value;repaint();}
    protected void paintComponent(Graphics raw){Graphics2D g=(Graphics2D)raw.create();g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);g.setColor(getModel().isArmed()?new Color(235,242,255):Desktop.BG);g.fillRect(0,0,getWidth(),getHeight());new StudioIcon(favorite?"star":"history",favorite?Desktop.BLUE:Desktop.MUTED).paintIcon(this,g,14,17);g.setFont(getFont().deriveFont(12f));g.setColor(Desktop.MUTED);g.drawString(favorite?"收藏筛选":"历史记录",42,19);String hits=count<0?"统计中…":String.format(java.util.Locale.ROOT,"%,d 命中",count);g.drawString(hits,Math.max(110,getWidth()-g.getFontMetrics().stringWidth(hits)-16),19);g.setFont(new Font("Consolas",0,13));g.setColor(Desktop.TEXT);String value=query;FontMetrics fm=g.getFontMetrics();int width=Math.max(0,getWidth()-60);while(value.length()>0&&fm.stringWidth(value)>width)value=value.substring(0,value.length()-1);if(value.length()<query.length()&&value.length()>2)value=value.substring(0,value.length()-2)+"…";g.drawString(value,42,40);g.dispose();}
}
