package com.loglens.desktop;

import com.formdev.flatlaf.FlatClientProperties;
import javax.swing.*;
import java.awt.*;

/** Styling shared by the two action menus in a log session. */
final class LogActionMenu extends JPopupMenu {
    private static final Color INK=new Color(42,48,47);
    private static final Color PLAIN=new Color(247,249,246);
    private static final Color ICON=new Color(83,104,96);

    LogActionMenu(){
        stylePopup(this);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(9,10,10,10));
        putClientProperty(FlatClientProperties.POPUP_ROUNDED_BORDER_WIDTH,0f);
    }

    @Override protected void paintComponent(Graphics raw){
        Graphics2D g=(Graphics2D)raw.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        int width=getWidth(),height=getHeight();
        g.setColor(new Color(27,48,36,12));
        g.fillRoundRect(1,3,width-2,height-4,20,20);
        g.setColor(getBackground());
        g.fillRoundRect(3,1,width-6,height-6,16,16);
        g.setColor(new Color(223,231,220));
        g.drawRoundRect(3,1,width-7,height-7,16,16);
        g.dispose();
    }

    static void styleTrigger(JButton button,boolean strong){
        button.setBackground(strong?INK:PLAIN);
        button.setForeground(strong?Color.WHITE:INK);
        button.setIcon(new StudioIcon("chevron",strong?Color.WHITE:ICON));
        button.setHorizontalTextPosition(SwingConstants.LEADING);
        button.setIconTextGap(4);
        button.setFont(button.getFont().deriveFont(Font.BOLD,13f));
        button.setMargin(new Insets(3,11,3,10));
        String tones=strong
            ?"borderColor: #2a302f; hoverBorderColor: #414947; hoverBackground: #414947; pressedBackground: #161a19; focusedBackground: #2a302f;"
            :"borderColor: #e0e8dd; hoverBorderColor: #d5e1d3; hoverBackground: #eaf0e3; pressedBackground: #e1eadc; focusedBackground: #f7f9f6;";
        button.putClientProperty(FlatClientProperties.STYLE,"arc: 30; focusWidth: 1; focusColor: #7b9e8e; "+tones);
    }

    private static void stylePopup(JPopupMenu popup){
        popup.setBackground(new Color(253,254,252));
        popup.putClientProperty(FlatClientProperties.POPUP_BORDER_CORNER_RADIUS,14);
        popup.putClientProperty(FlatClientProperties.POPUP_DROP_SHADOW_PAINTED,true);
    }

    void action(JMenuItem item,String icon){
        styleItem(item,icon);
        add(item);
    }

    void note(String text){
        JMenuItem item=new JMenuItem(text);
        item.setEnabled(false);
        styleItem(item,null);
        item.setFont(item.getFont().deriveFont(12f));
        add(item);
    }

    void divider(){if(getComponentCount()>0&&!(getComponent(getComponentCount()-1) instanceof JSeparator))addSeparator();}

    @Override public void addSeparator(){
        JPopupMenu.Separator separator=new JPopupMenu.Separator();
        styleSeparator(separator);
        add(separator);
    }

    private static void styleSeparator(JSeparator separator){
        separator.setForeground(new Color(230,235,228));
        separator.putClientProperty(FlatClientProperties.STYLE,"height: 9; stripeWidth: 1; stripeIndent: 5");
    }

    private static void styleItem(JMenuItem item,String icon){
        item.setOpaque(false);
        item.putClientProperty("html.disable",true);
        item.setFont(item.getFont().deriveFont(13f));
        item.setBorder(BorderFactory.createEmptyBorder(5,9,5,9));
        item.setIconTextGap(8);
        boolean destructive=Desktop.RED.equals(item.getForeground());
        if(!destructive)item.setForeground(INK);
        if(icon!=null)item.setIcon(new StudioIcon(icon,destructive?Desktop.RED:ICON));
        item.putClientProperty(FlatClientProperties.STYLE,
            "minimumWidth: 212; selectionArc: 8; selectionInsets: 1,1,1,1; selectionBackground: #eaf0e3; "
                +"disabledForeground: #7e8983; selectionForeground: "+(destructive?"#cb4256":"#2a302f"));
        if(item instanceof JMenu){
            JPopupMenu submenu=((JMenu)item).getPopupMenu();
            stylePopup(submenu);
            submenu.putClientProperty(FlatClientProperties.STYLE,"borderInsets: 6,7,6,7; borderColor: #dfe7dc");
            for(Component component:submenu.getComponents()){
                if(component instanceof JMenuItem)styleItem((JMenuItem)component,null);
                else if(component instanceof JSeparator)styleSeparator((JSeparator)component);
            }
        }
    }

    void showFrom(JButton trigger,boolean alignRight){
        setInvoker(trigger);
        if(trigger.isShowing())show(trigger,alignRight?trigger.getWidth()-getPreferredSize().width:0,trigger.getHeight()+4);
    }
}
