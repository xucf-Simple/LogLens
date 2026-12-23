package com.loglens.desktop;

import java.awt.*;
import java.util.*;
import javax.swing.*;

/** Fixed status space in the collapsed picker; two-line light rows in its popup. */
final class DeviceRenderer extends DefaultListCellRenderer {
    final Map<String,String> versions=new HashMap<>();
    Desktop.DeviceInfo device;boolean popup,chosen;
    void version(String serial,String description){versions.put(serial,description);}
    String describe(Desktop.DeviceInfo value){String version=versions.get(value.serial);return value.toString()+(version==null?"":" "+version);}
    public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){
        super.getListCellRendererComponent(list,value,index,selected,focus);
        device=value instanceof Desktop.DeviceInfo?(Desktop.DeviceInfo)value:null;popup=index>=0;chosen=selected;
        setIcon(null);setToolTipText(null);setOpaque(false);
        if(value==null){setText("未发现设备 · 连接 USB 或无线调试");return this;}
        if(value instanceof Desktop.DeviceInfo){
            setText(describe(device));
            setIcon(new StudioIcon(device.state.equals("file")?"open":"phone",device.online?Desktop.MUTED:statusColor(device)));
            setIconTextGap(6);setToolTipText(getText());
            getAccessibleContext().setAccessibleName(getText()+" · "+status(device));
        }
        return this;
    }
    static String status(Desktop.DeviceInfo d){if(d.state.equals("file"))return "文件";if(d.online)return "在线";if(d.state.equals("unauthorized")||d.state.equals("authorizing"))return "待授权";return "离线";}
    static Color statusColor(Desktop.DeviceInfo d){
        AppTheme.Spec theme=AppTheme.current();
        if(d.state.equals("file"))return Desktop.MUTED;
        if(d.online)return theme.dark?theme.syntaxValue:new Color(28,119,83);
        if(status(d).equals("待授权"))return theme.dark?theme.levelColors[3]:new Color(145,94,16);
        return theme.dark?theme.red:new Color(190,51,67);
    }
    static Color statusBackground(Desktop.DeviceInfo d){
        AppTheme.Spec theme=AppTheme.current();
        if(theme.dark)return AppTheme.blend(theme.panel,statusColor(d),0.22f);
        return d.state.equals("file")?new Color(239,242,246):d.online?new Color(232,247,239):status(d).equals("待授权")?new Color(255,246,222):new Color(255,235,238);
    }
    Rectangle statusBounds(){FontMetrics fm=getFontMetrics(getFont().deriveFont(Font.BOLD,12f));int width=Math.max(58,fm.stringWidth(status(device))+30);int height=Math.min(24,Math.max(18,getHeight()-2));return new Rectangle(Math.max(0,getWidth()-width-10),popup?9:Math.max(0,(getHeight()-height)/2),width,height);}
    public Dimension getPreferredSize(){return new Dimension(300,popup?64:28);}
    static String fit(FontMetrics fm,String text,int width){if(width<=0)return "";if(fm.stringWidth(text)<=width)return text;String dots="…";if(fm.stringWidth(dots)>width)return "";int end=text.length();while(end>0&&fm.stringWidth(text.substring(0,end)+dots)>width)end=text.offsetByCodePoints(end,-1);return text.substring(0,end)+dots;}
    protected void paintComponent(Graphics raw){
        if(device==null){super.paintComponent(raw);return;}
        Graphics2D g=(Graphics2D)raw.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        AppTheme.Spec theme=AppTheme.current();
        if(popup){g.setColor(theme.dark?theme.panel:Color.WHITE);g.fillRect(0,0,getWidth(),getHeight());if(chosen){g.setColor(theme.dark?theme.rowHighlight:new Color(237,244,255));g.fillRoundRect(4,3,Math.max(0,getWidth()-8),getHeight()-6,10,10);g.setColor(Desktop.BLUE);g.fillRoundRect(4,14,3,getHeight()-28,3,3);}}
        Rectangle pill=statusBounds();g.setFont(getFont().deriveFont(Font.BOLD,12f));g.setColor(statusBackground(device));g.fillRoundRect(pill.x,pill.y,pill.width,pill.height,12,12);g.setColor(statusColor(device));g.fillOval(pill.x+10,pill.y+10,5,5);g.drawString(status(device),pill.x+21,pill.y+16);
        int left=popup?16:3,textX=left+25;getIcon().paintIcon(this,g,left,(getHeight()-16)/2);
        g.setFont(getFont().deriveFont(popup?Font.BOLD:Font.PLAIN,popup?14f:13f));g.setColor(isEnabled()?Desktop.TEXT:Desktop.MUTED);
        String title=(device.state.equals("file")?"":device.ios()?"iOS · ":"Android · ")+device.label;
        g.drawString(fit(g.getFontMetrics(),title,pill.x-textX-10),textX,popup?26:(getHeight()+g.getFontMetrics().getAscent()-g.getFontMetrics().getDescent())/2);
        if(popup){g.setFont(getFont().deriveFont(Font.PLAIN,12f));g.setColor(Desktop.MUTED);String serial=device.ios()?device.serial.substring(4):device.serial;String meta=device.state.equals("file")?"本地日志文件":serial;String version=versions.get(device.serial);if(version!=null)meta+=" · "+version.replace(", "," · ");g.drawString(fit(g.getFontMetrics(),meta,getWidth()-textX-14),textX,46);}
        g.dispose();
    }
}
