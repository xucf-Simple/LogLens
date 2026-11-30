package com.loglens.desktop;

import java.awt.*;import java.awt.event.MouseEvent;
import javax.swing.*;import javax.swing.plaf.basic.ComboPopup;
import com.formdev.flatlaf.ui.FlatComboBoxUI;

/** Retains the existing combo model/actions/key bindings while bounding and aligning the popup. */
final class DeviceComboBox extends JComboBox<Desktop.DeviceInfo> {
    DeviceComboBox(){setMaximumRowCount(6);setBackground(Color.WHITE);putClientProperty("JComponent.minimumWidth",160);putClientProperty("FlatLaf.style","background: #ffffff; buttonBackground: #ffffff; buttonStyle: none; popupBackground: #ffffff");}
    public void updateUI(){setUI(new DeviceComboUI());}
    public String getToolTipText(MouseEvent event){Object selected=getSelectedItem();return selected instanceof Desktop.DeviceInfo&&getRenderer() instanceof DeviceRenderer?((DeviceRenderer)getRenderer()).describe((Desktop.DeviceInfo)selected):super.getToolTipText(event);}
    static final class DeviceComboUI extends FlatComboBoxUI {
        protected ComboPopup createPopup(){return new DevicePopup(comboBox);}
        final class DevicePopup extends FlatComboPopup {
            DevicePopup(JComboBox<?> owner){super(owner);}
            protected void configurePopup(){super.configurePopup();setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Desktop.BORDER),BorderFactory.createEmptyBorder(5,3,5,3)));setBackground(Color.WHITE);list.setBackground(Color.WHITE);list.setSelectionBackground(new Color(237,244,255));list.setSelectionForeground(Desktop.TEXT);list.setFixedCellHeight(64);}
            protected Rectangle computePopupBounds(int x,int y,int width,int height){int desired=Math.max(comboBox.getWidth(),420);return super.computePopupBounds(comboBox.getWidth()-desired,y,desired,height);}
        }
    }
}
