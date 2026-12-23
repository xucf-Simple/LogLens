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
        AppTheme.Spec theme=AppTheme.current();
        g.setColor(theme.dark?new Color(0,0,0,70):new Color(27,48,36,12));
        g.fillRoundRect(1,3,width-2,height-4,20,20);
        g.setColor(getBackground());
        g.fillRoundRect(3,1,width-6,height-6,16,16);
        g.setColor(theme.dark?Desktop.BORDER:new Color(223,231,220));
        g.drawRoundRect(3,1,width-7,height-7,16,16);
        g.dispose();
    }

    static void styleTrigger(JButton button,boolean strong){
        AppTheme.Spec theme=AppTheme.current();
        if(theme.dark){
            Color bg=strong?theme.navSelection:theme.inputBg;
            Color hover=AppTheme.blend(bg,theme.accent,0.22f);
            Color pressed=AppTheme.blend(bg,theme.accent,0.34f);
            button.setBackground(bg);
            button.setForeground(theme.text);
            button.setIcon(new StudioIcon("chevron",theme.iconTint));
            button.setHorizontalTextPosition(SwingConstants.LEADING);
            button.setIconTextGap(4);
            button.setFont(button.getFont().deriveFont(Font.BOLD,13f));
            button.setMargin(new Insets(3,11,3,10));
            button.putClientProperty(FlatClientProperties.STYLE,"arc: 30; focusWidth: 1; focusColor: "+AppTheme.hex(theme.accent)
                +"; borderColor: "+AppTheme.hex(theme.border)+"; hoverBorderColor: "+AppTheme.hex(theme.accent)
                +"; hoverBackground: "+AppTheme.hex(hover)+"; pressedBackground: "+AppTheme.hex(pressed)+"; focusedBackground: "+AppTheme.hex(bg));
            return;
        }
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
        AppTheme.Spec theme=AppTheme.current();
        popup.setBackground(theme.dark?theme.panel:new Color(253,254,252));
        popup.putClientProperty(FlatClientProperties.POPUP_BORDER_CORNER_RADIUS,14);
        popup.putClientProperty(FlatClientProperties.POPUP_DROP_SHADOW_PAINTED,true);
    }

    void action(JMenuItem item,String icon){
        if(icon!=null)item.putClientProperty("loglens.icon",icon);
        styleItem(item,icon);
        add(item);
    }

    void action(JMenuItem item,String icon,String accelerator){
        if(accelerator!=null&&!accelerator.isEmpty())item.setAccelerator(KeyStroke.getKeyStroke(accelerator));
        action(item,icon);
    }

    void refreshTheme(){
        stylePopup(this);
        for(Component c:getComponents()){
            if(c instanceof JMenuItem){
                JMenuItem mi=(JMenuItem)c;
                Object ic=mi.getClientProperty("loglens.icon");
                styleItem(mi,ic instanceof String?(String)ic:null);
            }else if(c instanceof JSeparator){
                styleSeparator((JSeparator)c);
            }
        }
        revalidate();
        repaint();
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
        separator.setForeground(AppTheme.current().dark?Desktop.BORDER:new Color(230,235,228));
        separator.putClientProperty(FlatClientProperties.STYLE,"height: 9; stripeWidth: 1; stripeIndent: 5");
    }

    private static void styleItem(JMenuItem item,String icon){
        AppTheme.Spec theme=AppTheme.current();
        item.setOpaque(false);
        item.putClientProperty("html.disable",true);
        item.setFont(item.getFont().deriveFont(13f));
        item.setBorder(BorderFactory.createEmptyBorder(5,10,5,10));
        item.setIconTextGap(9);
        boolean destructive=Desktop.RED.equals(item.getForeground())||Boolean.TRUE.equals(item.getClientProperty("loglens.destructive"));
        if(destructive){
            item.putClientProperty("loglens.destructive",Boolean.TRUE);
            item.setForeground(Desktop.RED);
        }else{
            item.setForeground(theme.dark?theme.text:INK);
        }
        if(icon!=null){
            item.putClientProperty("loglens.icon",icon);
            item.setIcon(new StudioIcon(icon,destructive?Desktop.RED:(theme.dark?theme.iconTint:ICON)));
            item.setDisabledIcon(new StudioIcon(icon,theme.dark?new Color(theme.muted.getRed(),theme.muted.getGreen(),theme.muted.getBlue(),140):new Color(141,150,146,150)));
        }
        String selBg=theme.dark?AppTheme.hex(theme.rowHighlight):"#eaf0e3";
        String disFg=theme.dark?AppTheme.hex(theme.muted):"#8d9692";
        String selFg=destructive?AppTheme.hex(Desktop.RED):(theme.dark?AppTheme.hex(theme.text):"#2a302f");
        String accFg=theme.dark?AppTheme.hex(theme.muted):"#7b8682";
        item.putClientProperty(FlatClientProperties.STYLE,
            "minimumWidth: 232; selectionArc: 8; selectionInsets: 1,2,1,2; selectionBackground: "+selBg+"; "
                +"disabledForeground: "+disFg+"; selectionForeground: "+selFg+"; "
                +"acceleratorForeground: "+accFg+"; acceleratorSelectionForeground: "+accFg);
        if(item instanceof JMenu){
            JPopupMenu submenu=((JMenu)item).getPopupMenu();
            stylePopup(submenu);
            submenu.putClientProperty(FlatClientProperties.STYLE,"borderInsets: 6,7,6,7; borderColor: "+(theme.dark?AppTheme.hex(theme.border):"#dfe7dc"));
            for(Component component:submenu.getComponents()){
                if(component instanceof JMenuItem){
                    JMenuItem sub=(JMenuItem)component;
                    Object subIcon=sub.getClientProperty("loglens.icon");
                    styleItem(sub,subIcon instanceof String?(String)subIcon:null);
                }else if(component instanceof JSeparator){
                    styleSeparator((JSeparator)component);
                }
            }
        }
    }

    void showFrom(JButton trigger,boolean alignRight){
        setInvoker(trigger);
        if(trigger.isShowing())show(trigger,alignRight?trigger.getWidth()-getPreferredSize().width:0,trigger.getHeight()+4);
    }

    void showRightOf(JComponent trigger){
        setInvoker(trigger);
        if(trigger.isShowing())show(trigger,trigger.getWidth()+6,-6);
    }
}
