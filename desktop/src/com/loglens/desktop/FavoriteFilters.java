package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;

/** All saved filters, presented from one sidebar entry without altering the active session. */
final class FavoriteFilters extends JPanel {
    final LightWorkspace workspace;
    final List<String> entries;
    final JTextField search=new JTextField();
    final DefaultListModel<String> model=new DefaultListModel<>();
    final JList<String> list=new JList<>(model);
    final JLabel status=new JLabel();
    Runnable close=()->{};
    FavoriteFilters(LightWorkspace workspace){
        super(new BorderLayout(0,10));this.workspace=workspace;entries=new ArrayList<>(workspace.owner.favorites);
        setBackground(Color.WHITE);setBorder(BorderFactory.createEmptyBorder(16,16,12,16));
        JPanel top=new JPanel(new BorderLayout(0,10));top.setOpaque(false);
        JLabel title=new JLabel("收藏筛选");title.setFont(title.getFont().deriveFont(Font.BOLD,16f));top.add(title,BorderLayout.NORTH);
        top.add(SearchSurface.filter(search,"搜索收藏筛选"));add(top,BorderLayout.NORTH);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setFixedCellHeight(40);
        list.setCellRenderer((values,query,index,selected,focus)->{
            JPanel row=new JPanel(new BorderLayout(12,0)){public void paint(Graphics g){doLayout();super.paint(g);}};
            row.setPreferredSize(new Dimension(380,40));row.setBackground(selected?new Color(231,239,252):Color.WHITE);row.setBorder(BorderFactory.createEmptyBorder(8,10,8,10));
            JLabel name=new JLabel(query,new StudioIcon("star"),SwingConstants.LEFT);name.putClientProperty("html.disable",true);name.setIconTextGap(9);row.add(name);
            JLabel action=new JLabel("打开");action.setForeground(Desktop.MUTED);action.setFont(action.getFont().deriveFont(12f));row.add(action,BorderLayout.EAST);row.setToolTipText(query);return row;
        });
        JScrollPane scroll=new JScrollPane(list);scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);scroll.setBorder(BorderFactory.createLineBorder(Desktop.BORDER));add(scroll);
        status.setFont(status.getFont().deriveFont(12f));status.setForeground(Desktop.MUTED);add(status,BorderLayout.SOUTH);
        Desktop.changed(search,this::filter);
        list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){int at=list.locationToIndex(e.getPoint());if(SwingUtilities.isLeftMouseButton(e)&&at>=0&&list.getCellBounds(at,at).contains(e.getPoint()))select(model.get(at));}});
        list.getInputMap().put(KeyStroke.getKeyStroke("ENTER"),"choose-favorite");list.getActionMap().put("choose-favorite",new AbstractAction(){public void actionPerformed(ActionEvent e){select(list.getSelectedValue());}});
        search.addActionListener(e->select(list.getSelectedValue()));
        search.getInputMap().put(KeyStroke.getKeyStroke("DOWN"),"focus-favorites");search.getActionMap().put("focus-favorites",new AbstractAction(){public void actionPerformed(ActionEvent e){list.requestFocusInWindow();}});
        for(JComponent target:new JComponent[]{this,search,list}){target.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"),"close-favorites");target.getActionMap().put("close-favorites",new AbstractAction(){public void actionPerformed(ActionEvent e){close.run();}});}
        filter();setPreferredSize(new Dimension(540,Math.min(520,160+model.size()*40)));
    }
    void filter(){
        String needle=search.getText().trim().toLowerCase(Locale.ROOT);model.clear();
        for(String query:entries)if(workspace.owner.favorites.contains(query)&&query.toLowerCase(Locale.ROOT).contains(needle))model.addElement(query);
        status.setText(entries.isEmpty()?"暂无收藏 · 点击日志筛选框右侧 ☆ 添加":model.isEmpty()?"没有匹配的收藏筛选":"共 "+model.size()+" 个收藏 · 单击打开 · Esc 关闭");
        if(!model.isEmpty())list.setSelectedIndex(0);
    }
    void select(String query){
        if(query==null||!entries.contains(query))return;
        if(!workspace.owner.favorites.contains(query)){filter();return;}
        workspace.showLogs();workspace.owner.openFavorite(query);workspace.refresh();close.run();
    }
    void show(JComponent anchor){
        if(!anchor.isShowing())return;
        JPopupMenu popup=new JPopupMenu();popup.setBorder(BorderFactory.createLineBorder(Desktop.BORDER));popup.add(this);close=()->popup.setVisible(false);
        Window window=SwingUtilities.getWindowAncestor(anchor);if(window!=null)setPreferredSize(new Dimension(Math.min(540,Math.max(300,window.getWidth()-60)),Math.min(getPreferredSize().height,Math.max(220,window.getHeight()-100))));
        popup.show(anchor,anchor.getWidth()+8,0);SwingUtilities.invokeLater(search::requestFocusInWindow);
    }
}
