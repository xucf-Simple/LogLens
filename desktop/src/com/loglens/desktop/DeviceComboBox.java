package com.loglens.desktop;

import java.awt.*;import java.awt.event.MouseEvent;
import javax.swing.*;import javax.swing.plaf.basic.ComboPopup;
import com.formdev.flatlaf.ui.FlatComboBoxUI;

/** Retains the existing combo model/actions/key bindings while bounding and aligning the popup. */
final class DeviceComboBox extends JComboBox<Desktop.DeviceInfo> {
    DeviceComboBox(){setMaximumRowCount(6);putClientProperty("JComponent.minimumWidth",160);applyTheme();}
    void applyTheme(){
        AppTheme.Spec theme=AppTheme.current();
        Color bg=theme.dark?theme.inputBg:Color.WHITE;
        Color popBg=theme.dark?theme.panel:Color.WHITE;
        String bgHex=AppTheme.hex(bg),popHex=AppTheme.hex(popBg),borderHex=AppTheme.hex(theme.border);
        setBackground(bg);
        setForeground(Desktop.TEXT);
        putClientProperty("FlatLaf.style","background: "+bgHex+"; foreground: "+AppTheme.hex(Desktop.TEXT)+"; borderColor: "+borderHex+"; buttonBackground: "+bgHex+"; buttonStyle: none; popupBackground: "+popHex);
    }
    public void updateUI(){setUI(new DeviceComboUI());applyTheme();}
    public String getToolTipText(MouseEvent event){Object selected=getSelectedItem();return selected instanceof Desktop.DeviceInfo&&getRenderer() instanceof DeviceRenderer?((DeviceRenderer)getRenderer()).describe((Desktop.DeviceInfo)selected):super.getToolTipText(event);}
    static final class DeviceComboUI extends FlatComboBoxUI {
        protected ComboPopup createPopup(){return new DevicePopup(comboBox);}
        final class DevicePopup extends FlatComboPopup {
            DevicePopup(JComboBox<?> owner){super(owner);}
            protected void configurePopup(){super.configurePopup();AppTheme.Spec theme=AppTheme.current();Color popBg=theme.dark?theme.panel:Color.WHITE;setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Desktop.BORDER),BorderFactory.createEmptyBorder(5,3,5,3)));setBackground(popBg);list.setBackground(popBg);list.setSelectionBackground(theme.dark?theme.rowHighlight:new Color(237,244,255));list.setSelectionForeground(Desktop.TEXT);list.setFixedCellHeight(64);}
            protected Rectangle computePopupBounds(int x,int y,int width,int height){int desired=Math.max(comboBox.getWidth(),420);return super.computePopupBounds(comboBox.getWidth()-desired,y,desired,height);}
        }
    }
}
