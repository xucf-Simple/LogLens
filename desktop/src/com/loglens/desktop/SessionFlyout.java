package com.loglens.desktop;

import javax.swing.*;
import javax.swing.event.*;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;

/** Collapsed-rail navigation only. Hover never changes session, query, source or sidebar size. */
final class SessionFlyout {
    final LightWorkspace workspace;final JButton anchor;final JPopupMenu popup=new JPopupMenu();
    final Timer opening,closing;SidebarOverflow<Component> view;JLabel title;String revision="";
    SessionFlyout(LightWorkspace workspace,JButton anchor){
        this.workspace=workspace;this.anchor=anchor;
        opening=new Timer(240,event->show(false));opening.setRepeats(false);closing=new Timer(280,event->{if(!containsPointer())dismiss();});closing.setRepeats(false);
        anchor.addMouseListener(new MouseAdapter(){public void mouseEntered(MouseEvent event){enterAnchor();}public void mouseExited(MouseEvent event){leaveAnchor();}});
        popup.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Desktop.BORDER),BorderFactory.createEmptyBorder(1,1,1,1)));
        popup.addPopupMenuListener(new PopupMenuListener(){public void popupMenuWillBecomeVisible(PopupMenuEvent e){}public void popupMenuWillBecomeInvisible(PopupMenuEvent e){hidden();}public void popupMenuCanceled(PopupMenuEvent e){hidden();}});
        anchor.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"),"close-log-flyout");anchor.getActionMap().put("close-log-flyout",new AbstractAction(){public void actionPerformed(ActionEvent event){dismiss();}});
    }
    boolean eligible(){return !workspace.sidebar.isVisible()&&workspace.getWidth()>0;}
    void enterAnchor(){closing.stop();if(eligible()&&!popup.isVisible())opening.restart();}
    void leaveAnchor(){opening.stop();if(popup.isVisible())closing.restart();}
    void stop(){opening.stop();closing.stop();}
    void hidden(){stop();SwingUtilities.invokeLater(()->{if(!popup.isVisible()){popup.removeAll();view=null;title=null;revision="";}});}
    SidebarOverflow<Component> prepare(){
        List<Component> sessions=workspace.allSessions();
        view=new SidebarOverflow<>(sessions,workspace::sessionName,this::choose,"单击切换 · 保持侧栏收起 · Esc 关闭");view.close=this::dismiss;view.setBackground(Color.WHITE);SearchSurface.styleInput(view.search,"搜索日志会话");
        JPanel heading=new JPanel(new BorderLayout(0,8));heading.setOpaque(false);title=new JLabel("日志会话 · "+sessions.size());title.setFont(title.getFont().deriveFont(Font.BOLD,14f));heading.add(title,BorderLayout.NORTH);heading.add(view.search);view.add(heading,BorderLayout.NORTH);
        view.list.setCellRenderer(new ListCellRenderer<Component>(){public java.awt.Component getListCellRendererComponent(JList<? extends Component> list,Component value,int index,boolean selected,boolean focus){
            JPanel row=new JPanel(new BorderLayout(10,0)){public void paint(Graphics g){doLayout();super.paint(g);}};row.setPreferredSize(new Dimension(260,42));row.setBorder(BorderFactory.createEmptyBorder(8,10,8,10));row.setBackground(selected?new Color(231,239,252):Color.WHITE);JLabel name=new JLabel(workspace.sessionName(value),new StudioIcon("format"),SwingConstants.LEFT);name.putClientProperty("html.disable",true);name.setIconTextGap(9);row.add(name);boolean current=workspace.owner.tabs.getSelectedComponent()==value;if(current){boolean logs=workspace.network==null||!workspace.network.isVisible();JLabel badge=new JLabel(logs?"当前":"上次");badge.setForeground(new Color(48,105,190));badge.setFont(badge.getFont().deriveFont(Font.BOLD,11f));row.add(badge,BorderLayout.EAST);name.setFont(name.getFont().deriveFont(Font.BOLD));}row.setToolTipText(workspace.sessionName(value));return row;
        }});
        Component active=workspace.owner.tabs.getSelectedComponent();view.list.setSelectedValue(active,true);view.setPreferredSize(new Dimension(360,Math.min(520,130+Math.min(9,sessions.size())*42)));installPointerGuard(view);
        for(JComponent target:new JComponent[]{view.search,view.list}){target.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"),"close-log-flyout");target.getActionMap().put("close-log-flyout",new AbstractAction(){public void actionPerformed(ActionEvent e){dismiss();}});}
        view.search.addActionListener(event->{if(view.list.getSelectedValue()!=null)view.select(view.list.getSelectedValue());});view.search.getInputMap().put(KeyStroke.getKeyStroke("DOWN"),"log-flyout-list");view.search.getActionMap().put("log-flyout-list",new AbstractAction(){public void actionPerformed(ActionEvent e){view.list.requestFocusInWindow();}});
        revision=stamp();return view;
    }
    void show(boolean focusSearch){
        opening.stop();closing.stop();if(!eligible()||!anchor.isShowing())return;if(!popup.isVisible()){popup.removeAll();popup.add(prepare());popup.show(anchor,anchor.getWidth(),0);}if(focusSearch&&view!=null)view.search.requestFocusInWindow();
    }
    void choose(Component content){if(workspace.owner.tabs.indexOfComponent(content)<0){refresh();return;}boolean logs=workspace.network==null||!workspace.network.isVisible();Component replacement=logs?workspace.owner.tabs.getSelectedComponent():null;workspace.sessionSlots.promote(content,replacement);dismiss();workspace.openSession(content);}
    void refresh(){if(!popup.isVisible()||view==null)return;String next=stamp();if(next.equals(revision))return;revision=next;Component selected=view.list.getSelectedValue();List<Component> values=new ArrayList<>(workspace.allSessions());view.entries.clear();view.entries.addAll(values);view.filter();if(values.contains(selected))view.list.setSelectedValue(selected,true);title.setText("日志会话 · "+values.size());view.list.repaint();}
    String stamp(){StringBuilder value=new StringBuilder();for(Component session:workspace.allSessions())value.append(System.identityHashCode(session)).append(':').append(workspace.sessionName(session)).append('|');return value.append(System.identityHashCode(workspace.owner.tabs.getSelectedComponent())).append(workspace.network!=null&&workspace.network.isVisible()).toString();}
    void dismiss(){stop();popup.setVisible(false);popup.removeAll();view=null;title=null;revision="";}
    void installPointerGuard(Component component){component.addMouseListener(new MouseAdapter(){public void mouseEntered(MouseEvent e){opening.stop();closing.stop();}public void mouseExited(MouseEvent e){if(popup.isVisible())closing.restart();}});if(component instanceof Container)for(Component child:((Container)component).getComponents())installPointerGuard(child);}
    static boolean within(Point pointer,Rectangle anchor,Rectangle popup){return pointer!=null&&(anchor!=null&&anchor.contains(pointer)||popup!=null&&popup.contains(pointer));}
    boolean containsPointer(){try{PointerInfo info=MouseInfo.getPointerInfo();if(info==null)return false;return within(info.getLocation(),bounds(anchor),bounds(popup));}catch(HeadlessException|IllegalComponentStateException error){return false;}}
    static Rectangle bounds(Component component){return component.isShowing()?new Rectangle(component.getLocationOnScreen(),component.getSize()):null;}
}
