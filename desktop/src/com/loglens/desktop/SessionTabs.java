package com.loglens.desktop;

import javax.swing.*;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.*;

/** Session navigation belongs to the sidebar, including after a UI refresh. */
final class SessionTabs extends JTabbedPane {
    public void updateUI(){
        setUI(new BasicTabbedPaneUI(){
            public int tabForCoordinate(JTabbedPane pane,int x,int y){return -1;}
            protected int calculateTabAreaHeight(int placement,int runs,int max){return 0;}
            protected int calculateTabAreaWidth(int placement,int runs,int max){return 0;}
            protected void paintTabArea(Graphics g,int placement,int selected){}
            protected void paintContentBorder(Graphics g,int placement,int selected){}
        });
    }
}
