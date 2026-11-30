package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;

/** Reorders only the debug-tool group; a drag never activates its tool. */
final class ToolDragSupport extends MouseAdapter {
    final LightWorkspace workspace;
    final Timer autoscroll;
    JButton pressed;
    String tool;
    Point origin,pointer;
    boolean dragged;
    int insertion=-1;
    ToolDragSupport(LightWorkspace workspace){this.workspace=workspace;autoscroll=new Timer(45,e->scroll());}
    boolean holding(){return pressed!=null;}
    void attach(JButton button,String id){
        button.putClientProperty("debug-tool-id",id);button.addMouseListener(this);button.addMouseMotionListener(this);
        button.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),"cancel-tool-drag");
        button.getActionMap().put("cancel-tool-drag",new AbstractAction(){public void actionPerformed(ActionEvent e){cancel();}});
        button.addFocusListener(new FocusAdapter(){public void focusLost(FocusEvent e){if(pressed==button)cancel();}});
    }
    public void mousePressed(MouseEvent e){
        if(!SwingUtilities.isLeftMouseButton(e)||e.isPopupTrigger())return;
        pressed=(JButton)e.getComponent();tool=(String)pressed.getClientProperty("debug-tool-id");
        origin=SwingUtilities.convertPoint(pressed,e.getPoint(),workspace.listScroll.getViewport());pointer=origin;dragged=false;insertion=-1;
    }
    public void mouseDragged(MouseEvent e){
        if(pressed==null)return;
        pointer=SwingUtilities.convertPoint(e.getComponent(),e.getPoint(),workspace.listScroll.getViewport());
        if(!dragged&&origin.distance(pointer)<6)return;
        if(!dragged){dragged=true;pressed.getModel().setArmed(false);pressed.getModel().setPressed(false);pressed.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));autoscroll.start();}
        updateTarget();
    }
    public void mouseReleased(MouseEvent e){
        if(pressed==null||!SwingUtilities.isLeftMouseButton(e))return;
        if(dragged){pointer=SwingUtilities.convertPoint(e.getComponent(),e.getPoint(),workspace.listScroll.getViewport());updateTarget();}
        finish(dragged&&insertion>=0);
    }
    void updateTarget(){
        ToolRows rows=workspace.toolRows;JViewport viewport=workspace.listScroll.getViewport();
        Point point=SwingUtilities.convertPoint(viewport,pointer,rows);
        insertion=-1;rows.indicator=-1;
        if(pointer.x>=0&&pointer.x<viewport.getWidth()&&pointer.y>=0&&pointer.y<viewport.getHeight()&&point.y>=0&&point.y<=rows.getHeight()){
            List<JButton> buttons=rows.buttons();insertion=buttons.size();int y=Math.max(1,rows.getHeight()-2);
            for(int i=0;i<buttons.size();i++){JButton b=buttons.get(i);if(point.y<b.getY()+b.getHeight()/2){insertion=i;y=Math.max(1,b.getY()-2);break;}}
            rows.indicator=y;
        }
        rows.repaint();
    }
    void scroll(){
        if(pressed==null||!dragged||pointer==null){autoscroll.stop();return;}
        JViewport viewport=workspace.listScroll.getViewport();int delta=pointer.y<24?-16:pointer.y>viewport.getHeight()-24?16:0;
        if(delta==0)return;Point current=viewport.getViewPosition();int max=Math.max(0,workspace.lists.getHeight()-viewport.getHeight());int y=Math.max(0,Math.min(max,current.y+delta));
        if(y!=current.y){viewport.setViewPosition(new Point(current.x,y));updateTarget();}
    }
    void cancel(){if(pressed!=null){pressed.getModel().setArmed(false);pressed.getModel().setPressed(false);finish(false);}}
    void finish(boolean apply){
        JButton source=pressed;String id=tool;int before=insertion;boolean wasDragged=dragged;
        autoscroll.stop();if(source!=null){source.setCursor(Cursor.getDefaultCursor());if(wasDragged){source.getModel().setArmed(false);source.getModel().setPressed(false);}}
        pressed=null;tool=null;origin=null;pointer=null;insertion=-1;workspace.toolRows.indicator=-1;workspace.toolRows.repaint();
        if(apply)workspace.reorderTool(id,before);
        // Button UI may process mouseReleased before or after this listener.
        SwingUtilities.invokeLater(()->{dragged=false;workspace.refresh();});
    }
    static final class ToolRows extends JPanel {
        int indicator=-1;
        ToolRows(){setOpaque(false);setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));setAlignmentX(0);}
        List<JButton> buttons(){List<JButton> result=new ArrayList<>();for(Component c:getComponents())if(c instanceof JButton)result.add((JButton)c);return result;}
        protected void paintChildren(Graphics raw){super.paintChildren(raw);if(indicator>=0){Graphics2D g=(Graphics2D)raw.create();g.setColor(new Color(47,105,219));g.fillRect(4,indicator,Math.max(0,getWidth()-8),2);g.fillOval(1,indicator-2,5,5);g.dispose();}}
    }
}
