package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;

/** One searchable entry point for hidden open sessions and recently closed configurations. */
final class SessionHistory extends JPanel {
    static final class Entry {
        final Component content;final Map<String,String> saved;final String title;
        Entry(Component content,Map<String,String> saved,String title){this.content=content;this.saved=saved;this.title=title;}
        boolean heading(){return content==null&&saved==null;}
    }
    final LightWorkspace workspace;
    final SidebarOverflow<Component> open;
    final List<Map<String,String>> closed;
    final JTextField search=new JTextField();
    final DefaultListModel<Entry> model=new DefaultListModel<>();
    final JList<Entry> list=new JList<>(model);
    final JLabel status=new JLabel();
    Runnable close=()->{};
    SessionHistory(LightWorkspace workspace){
        super(new BorderLayout(0,10));this.workspace=workspace;open=workspace.sessionOverflow();closed=new ArrayList<>(workspace.owner.recentSessions);
        setBackground(Color.WHITE);setBorder(BorderFactory.createEmptyBorder(16,16,12,16));
        JPanel top=new JPanel(new BorderLayout(0,10));top.setOpaque(false);
        JLabel title=new JLabel("历史会话");title.setFont(title.getFont().deriveFont(Font.BOLD,16f));top.add(title,BorderLayout.NORTH);
        top.add(SearchSurface.filter(search,"搜索会话名称或筛选条件"));add(top,BorderLayout.NORTH);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setFixedCellHeight(40);
        list.setSelectionModel(new DefaultListSelectionModel(){
            public void setSelectionInterval(int first,int last){
                if(last>=0&&last<model.size()&&model.get(last).heading()){
                    int step=last<getLeadSelectionIndex()?-1:1;int next=last+step;
                    if(next<0||next>=model.size())return;super.setSelectionInterval(next,next);
                }else super.setSelectionInterval(first,last);
            }
        });
        list.setCellRenderer((values,entry,index,selected,focus)->{
            if(entry.heading()){
                JLabel label=new JLabel(entry.title);label.setOpaque(true);label.setBackground(Desktop.PANEL);label.setForeground(Desktop.MUTED);label.setBorder(BorderFactory.createEmptyBorder(8,10,8,10));label.setFont(label.getFont().deriveFont(Font.BOLD,12f));return label;
            }
            JPanel row=new JPanel(new BorderLayout(12,0)){public void paint(Graphics g){doLayout();super.paint(g);}};
            row.setPreferredSize(new Dimension(380,40));row.setBackground(selected?new Color(231,239,252):Color.WHITE);row.setBorder(BorderFactory.createEmptyBorder(8,10,8,10));
            JLabel name=new JLabel(entry.title,new StudioIcon(entry.content!=null?"format":"history"),SwingConstants.LEFT);name.putClientProperty("html.disable",true);name.setIconTextGap(9);row.add(name);
            JLabel action=new JLabel(entry.content!=null?"切换":"恢复");action.setForeground(Desktop.MUTED);action.setFont(action.getFont().deriveFont(12f));row.add(action,BorderLayout.EAST);
            row.setToolTipText(entry.title);return row;
        });
        JScrollPane scroll=new JScrollPane(list);scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);scroll.setBorder(BorderFactory.createLineBorder(Desktop.BORDER));add(scroll);
        status.setFont(status.getFont().deriveFont(12f));status.setForeground(Desktop.MUTED);add(status,BorderLayout.SOUTH);
        Desktop.changed(search,this::filter);
        list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){int at=list.locationToIndex(e.getPoint());if(SwingUtilities.isLeftMouseButton(e)&&at>=0&&list.getCellBounds(at,at).contains(e.getPoint()))select(model.get(at));}});
        list.getInputMap().put(KeyStroke.getKeyStroke("ENTER"),"choose-session");list.getActionMap().put("choose-session",new AbstractAction(){public void actionPerformed(ActionEvent e){if(list.getSelectedValue()!=null)select(list.getSelectedValue());}});
        search.addActionListener(e->{if(list.getSelectedValue()!=null)select(list.getSelectedValue());});
        search.getInputMap().put(KeyStroke.getKeyStroke("DOWN"),"focus-sessions");search.getActionMap().put("focus-sessions",new AbstractAction(){public void actionPerformed(ActionEvent e){list.requestFocusInWindow();}});
        for(JComponent target:new JComponent[]{this,search,list}){target.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"),"close-history");target.getActionMap().put("close-history",new AbstractAction(){public void actionPerformed(ActionEvent e){close.run();}});}
        filter();setPreferredSize(new Dimension(540,Math.min(520,160+model.size()*40)));
    }
    void filter(){
        String query=search.getText().trim().toLowerCase(Locale.ROOT);model.clear();int opened=0,recent=0;
        for(Component content:open.entries){
            if(workspace.owner.tabs.indexOfComponent(content)<0)continue;
            String title=workspace.sessionName(content);Desktop.Session session=workspace.owner.first(content);
            if(!matches(title,session==null?"":session.queryText.getText(),query))continue;
            if(opened++==0)model.addElement(new Entry(null,null,"其他已打开会话"));model.addElement(new Entry(content,null,title));
        }
        for(Map<String,String> saved:closed){
            if(!workspace.owner.recentSessions.contains(saved)||!matches(saved.get("title"),saved.get("query"),query))continue;
            if(recent++==0)model.addElement(new Entry(null,null,"最近关闭会话"));model.addElement(new Entry(null,saved,Objects.toString(saved.get("title"),"未命名会话")));
        }
        status.setText(opened+recent==0?"没有匹配的会话":"已打开 "+opened+" 个 · 最近关闭 "+recent+" 个 · 单击切换或恢复 · Esc 关闭");
        if(model.size()>1)list.setSelectedIndex(1);
    }
    static boolean matches(String title,String query,String needle){return (Objects.toString(title,"")+"\n"+Objects.toString(query,"")).toLowerCase(Locale.ROOT).contains(needle);}
    void select(Entry entry){
        if(entry==null||entry.heading()||!model.contains(entry))return;
        if(entry.content!=null){if(workspace.owner.tabs.indexOfComponent(entry.content)<0){filter();return;}open.select(entry.content);}
        else {if(!workspace.owner.recentSessions.contains(entry.saved)){filter();return;}workspace.showLogs();workspace.owner.reopen(entry.saved);workspace.refresh();}
        close.run();
    }
    void show(JComponent anchor){
        if(!anchor.isShowing())return;
        JPopupMenu popup=new JPopupMenu();popup.setBorder(BorderFactory.createLineBorder(Desktop.BORDER));popup.add(this);close=()->popup.setVisible(false);
        Window window=SwingUtilities.getWindowAncestor(anchor);if(window!=null)setPreferredSize(new Dimension(Math.min(540,Math.max(300,window.getWidth()-60)),Math.min(getPreferredSize().height,Math.max(220,window.getHeight()-100))));
        popup.show(anchor,anchor.getWidth()+8,0);SwingUtilities.invokeLater(search::requestFocusInWindow);
    }
}
