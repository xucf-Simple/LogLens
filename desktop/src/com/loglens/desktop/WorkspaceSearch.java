package com.loglens.desktop;

import javax.swing.*;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import java.awt.*;
import java.awt.event.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/** Local activity/search surface; discovery never activates or restarts a session. */
final class WorkspaceSearch extends SearchSurface {
    final LightWorkspace workspace;final boolean activity;final String project;
    final JTextField query=new JTextField();
    final JComboBox<String> category=new JComboBox<>(new String[]{"全部","操作","会话","日志","JSON","网络","工具","工具活动","项目","收藏"});
    static final class Hits extends AbstractListModel<WorkspaceIndex.Hit> {
        final List<WorkspaceIndex.Hit> values=new ArrayList<>();
        public int getSize(){return values.size();}public WorkspaceIndex.Hit getElementAt(int at){return values.get(at);}
        int size(){return values.size();}WorkspaceIndex.Hit get(int at){return values.get(at);}
        void replace(List<WorkspaceIndex.Hit> hits){int old=values.size();values.clear();values.addAll(hits);if(old>0)fireIntervalRemoved(this,0,old-1);if(!values.isEmpty())fireIntervalAdded(this,0,values.size()-1);}
        void clear(){replace(Collections.emptyList());}void addElement(WorkspaceIndex.Hit hit){int at=values.size();values.add(hit);fireIntervalAdded(this,at,at);}
    }
    final Hits model=new Hits();
    final JList<WorkspaceIndex.Hit> results=new JList<WorkspaceIndex.Hit>(model){
        @Override public String getToolTipText(MouseEvent event){
            int index=locationToIndex(event.getPoint());
            if(index<0||!getCellBounds(index,index).contains(event.getPoint()))return null;
            WorkspaceIndex.Hit hit=model.get(index);return hit.title+" · "+hit.context;
        }
    };
    final JLabel status=new JLabel(" ");
    private static final DateTimeFormatter MONTH_DAY=DateTimeFormatter.ofPattern("M月d日");
    private static final DateTimeFormatter YEAR_MONTH_DAY=DateTimeFormatter.ofPattern("yyyy年M月d日");
    private static final DateTimeFormatter SESSION_TIME=DateTimeFormatter.ofPattern("MM-dd HH:mm");
    final ZoneId activityZone=ZoneId.systemDefault();
    LocalDate activityToday=LocalDate.now(activityZone);
    private final JButton activityFilter;
    private final SearchSurface activityKeyword;
    final javax.swing.Timer debounce;SwingWorker<List<WorkspaceIndex.Hit>,Void> worker;JDialog dialog;boolean closed;long generation;javax.swing.Timer activityUpdates;long activityRevision;
    WorkspaceSearch(LightWorkspace workspace,boolean activity,String project){
        super(new BorderLayout(),!activity);this.workspace=workspace;this.activity=activity;this.project=project;
        setBackground(activity?workspace.sidebar.getBackground():BACKGROUND);
        if(activity)setBorder(BorderFactory.createEmptyBorder(6,8,8,8));
        JPanel heading=new JPanel(new BorderLayout(6,6));heading.setOpaque(false);
        SearchSurface.styleInput(query,activity?"筛选活动":"搜索 LogLens");
        if(activity){
            SessionLibrary.Project p=workspace.library.projects.get(project);
            JLabel title=plain(p==null?"活动":p.name+" · 会话");
            title.setFont(title.getFont().deriveFont(Font.BOLD,15f));
            JButton back=Desktop.icon("chevronLeft","返回会话导航",workspace::closeActivity);
            back.setFocusable(true);back.getAccessibleContext().setAccessibleName("返回会话导航");
            activityFilter=Desktop.icon("filter","筛选活动",()->showActivityFilters());
            activityFilter.setName("activity-filter");activityFilter.setFocusable(true);
            activityFilter.getAccessibleContext().setAccessibleName("筛选活动");
            JPanel titleLine=new JPanel(new BorderLayout(6,0));titleLine.setOpaque(false);
            titleLine.add(back,BorderLayout.WEST);titleLine.add(title);titleLine.add(activityFilter,BorderLayout.EAST);
            heading.add(titleLine,BorderLayout.NORTH);
            JButton clear=SearchSurface.button("close","清除关键词并收起筛选",this::hideActivityKeyword);
            clear.setFocusable(true);
            activityKeyword=SearchSurface.inline(query,clear);activityKeyword.setVisible(false);heading.add(activityKeyword);
            category.setModel(new DefaultComboBoxModel<>(project==null?new String[]{"全部","会话","工具活动"}:new String[]{"会话"}));
            updateActivityFilter();
        }else{
            activityFilter=null;activityKeyword=null;
            query.setPreferredSize(new Dimension(200,31));
            JButton closeButton=SearchSurface.button("close","关闭搜索 · Esc",this::close);
            closeButton.setFocusable(true);
            heading.add(SearchSurface.queryRow(query,closeButton));
        }
        add(heading,BorderLayout.NORTH);
        ToolTipManager.sharedInstance().registerComponent(results);
        results.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);results.setFixedCellWidth(1);
        results.setCellRenderer(activity?new ActivityRenderer():new HitRenderer());
        results.setBackground(getBackground());
        JScrollPane scroll=new JScrollPane(results);
        scroll.setBorder(activity?BorderFactory.createEmptyBorder():BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1,0,1,0,DIVIDER),BorderFactory.createEmptyBorder(5,5,5,5)));
        if(!activity){scroll.setOpaque(false);scroll.getViewport().setOpaque(false);results.setOpaque(false);}
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        status.setForeground(Desktop.MUTED);status.setFont(status.getFont().deriveFont(11f));
        if(activity){
            JPanel body=new JPanel(new CardLayout());body.setOpaque(false);
            JPanel empty=new JPanel(new BorderLayout());empty.setOpaque(false);
            status.setBorder(BorderFactory.createEmptyBorder(10,6,0,6));empty.add(status,BorderLayout.NORTH);
            body.add(empty,"status");body.add(scroll,"items");add(body);
            model.addListDataListener(new ListDataListener(){
                public void intervalAdded(ListDataEvent e){update();}
                public void intervalRemoved(ListDataEvent e){update();}
                public void contentsChanged(ListDataEvent e){update();}
                void update(){((CardLayout)body.getLayout()).show(body,model.size()==0?"status":"items");}
            });
        }else{
            add(scroll);
            JPanel footer=new JPanel(new BorderLayout(4,0));footer.setOpaque(false);
            status.setBorder(BorderFactory.createEmptyBorder(0,14,8,14));
            footer.add(status,BorderLayout.SOUTH);footer.add(categoryBar(),BorderLayout.CENTER);
            add(footer,BorderLayout.SOUTH);
        }
        debounce=new javax.swing.Timer(180,e->search());debounce.setRepeats(false);Desktop.changed(query,()->{cancel();if(!activity){results.clearSelection();model.clear();}debounce.restart();});category.addActionListener(e->{updateActivityFilter();search();});results.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(e.getClickCount()==1&&SwingUtilities.isLeftMouseButton(e)){int at=results.locationToIndex(e.getPoint());if(at>=0&&results.getCellBounds(at,at).contains(e.getPoint()))openSelected();}}public void mousePressed(MouseEvent e){popup(e);}public void mouseReleased(MouseEvent e){popup(e);}void popup(MouseEvent e){if(!e.isPopupTrigger())return;int at=results.locationToIndex(e.getPoint());if(at<0||!results.getCellBounds(at,at).contains(e.getPoint()))return;results.setSelectedIndex(at);WorkspaceIndex.Hit hit=model.get(at);JPopupMenu menu=resultMenu(hit);if(menu.getComponentCount()>0)menu.show(results,e.getX(),e.getY());}});
        query.addActionListener(e->openSelected());results.getInputMap().put(KeyStroke.getKeyStroke("ENTER"),"open-result");results.getActionMap().put("open-result",new AbstractAction(){public void actionPerformed(ActionEvent e){openSelected();}});
        SearchSurface.bind(query,WHEN_FOCUSED,"DOWN","next-result",()->moveSelection(1));
        SearchSurface.bind(query,WHEN_FOCUSED,"UP","previous-result",()->moveSelection(-1));
        setPreferredSize(new Dimension(activity?230:720,activity?420:460));if(activity){getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"),"back-to-navigation");getActionMap().put("back-to-navigation",new AbstractAction(){public void actionPerformed(ActionEvent e){workspace.closeActivity();}});activityRevision=activityVersion();activityUpdates=new javax.swing.Timer(1000,e->{if(!closed&&(activityRevision!=activityVersion()||!activityToday.equals(LocalDate.now(activityZone)))){activityRevision=activityVersion();search();}});activityUpdates.start();}
    }
    private void hideActivityKeyword(){
        query.setText("");activityKeyword.setVisible(false);results.requestFocusInWindow();
    }
    long activityVersion(){return workspace.toolActivity.revision+workspace.library.revision;}
    void showActivityFilters(){activityFilterMenu().show(activityFilter,0,activityFilter.getHeight()+3);}
    JPopupMenu activityFilterMenu(){
        JPopupMenu menu=new JPopupMenu();
        if(category.getItemCount()>1){
            ButtonGroup group=new ButtonGroup();
            for(int i=0;i<category.getItemCount();i++){
                String label=category.getItemAt(i);
                JRadioButtonMenuItem option=new JRadioButtonMenuItem(label,label.equals(category.getSelectedItem()));
                group.add(option);menu.add(option);option.addActionListener(e->category.setSelectedItem(label));
            }
            menu.addSeparator();
        }
        Desktop.item(menu,"按关键词筛选…",()->{activityKeyword.setVisible(true);query.requestFocusInWindow();});
        return menu;
    }
    void updateActivityFilter(){
        if(activityFilter==null)return;
        String choice=Objects.toString(category.getSelectedItem(),"全部");
        activityFilter.setIcon(new StudioIcon("filter",choice.equals("全部")||project!=null?Desktop.MUTED:Desktop.BLUE));
        activityFilter.setToolTipText("筛选活动 · "+choice);
    }

    private void moveSelection(int delta){
        if(model.size()==0)return;
        int at=results.getSelectedIndex();
        int next=at<0?0:Math.max(0,Math.min(model.size()-1,at+delta));
        results.setSelectedIndex(next);
        results.ensureIndexIsVisible(next);
    }

    JPanel categoryBar(){
        int horizontalGap=5,verticalGap=4;
        JPanel bar=new JPanel(new FlowLayout(FlowLayout.LEFT,horizontalGap,verticalGap)){
            @Override public Dimension getPreferredSize(){
                int outerWidth=WorkspaceSearch.this.getWidth();
                Insets outer=WorkspaceSearch.this.getInsets();
                int available=Math.max(1,(outerWidth>0?outerWidth:680)-outer.left-outer.right-horizontalGap*2);
                int rowWidth=0,rowHeight=0,height=verticalGap*2;
                for(Component component:getComponents()){
                    Dimension size=component.getPreferredSize();
                    if(rowWidth>0&&rowWidth+horizontalGap+size.width>available){
                        height+=rowHeight+verticalGap;rowWidth=0;rowHeight=0;
                    }
                    rowWidth+=(rowWidth==0?0:horizontalGap)+size.width;
                    rowHeight=Math.max(rowHeight,size.height);
                }
                return new Dimension(available,height+rowHeight);
            }
        };
        bar.setOpaque(false);
        ButtonGroup group=new ButtonGroup();
        for(int i=0;i<category.getItemCount();i++){
            String label=category.getItemAt(i);
            JToggleButton chip=new JToggleButton(label){
                @Override protected void paintComponent(Graphics raw){
                    if(isSelected()||getModel().isRollover()){
                        Graphics2D g=(Graphics2D)raw.create();
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(isSelected()?LightWorkspace.NAV_SELECTION:(AppTheme.current().dark?AppTheme.current().rowHighlight:new Color(238,243,248)));
                        g.fillRoundRect(0,1,getWidth(),getHeight()-2,12,12);
                        g.dispose();
                    }
                    super.paintComponent(raw);
                }
            };
            chip.setContentAreaFilled(false);chip.setRolloverEnabled(true);
            chip.setBorder(BorderFactory.createEmptyBorder(4,7,4,7));
            chip.setFont(chip.getFont().deriveFont(12f));chip.setForeground(Desktop.MUTED);
            chip.setSelected(i==0);if(i==0)chip.setForeground(Desktop.TEXT);group.add(chip);bar.add(chip);
            chip.addActionListener(e->category.setSelectedItem(label));
            category.addActionListener(e->{
                boolean selected=label.equals(category.getSelectedItem());
                chip.setSelected(selected);chip.setForeground(selected?Desktop.TEXT:Desktop.MUTED);
            });
        }
        return bar;
    }

    final class HitRenderer extends JPanel implements ListCellRenderer<WorkspaceIndex.Hit> {
        final JLabel icon=new JLabel(),title=plain(""),detail=plain(""),group=plain(""),shortcut=plain("");
        final JPanel lines=new JPanel(new BorderLayout(0,1));
        boolean selected;
        final JPanel item=new JPanel(new BorderLayout(9,0)){
            @Override protected void paintComponent(Graphics raw){
                if(!selected)return;
                Graphics2D g=(Graphics2D)raw.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(LightWorkspace.NAV_SELECTION);g.fillRoundRect(0,1,getWidth(),getHeight()-2,12,12);
                g.dispose();
            }
        };
        HitRenderer(){
            super(new BorderLayout());setOpaque(false);
            item.setOpaque(false);item.setBorder(BorderFactory.createEmptyBorder(5,9,5,9));
            item.add(icon,BorderLayout.WEST);lines.setOpaque(false);item.add(lines);item.add(shortcut,BorderLayout.EAST);
            group.setForeground(Desktop.MUTED);group.setFont(group.getFont().deriveFont(11f));
            group.setBorder(BorderFactory.createEmptyBorder(8,10,4,10));
            title.setFont(title.getFont().deriveFont(13f));detail.setForeground(Desktop.MUTED);detail.setFont(detail.getFont().deriveFont(11f));
            shortcut.setForeground(Desktop.MUTED);shortcut.setFont(shortcut.getFont().deriveFont(11f));
            lines.add(title);lines.add(detail,BorderLayout.SOUTH);add(group,BorderLayout.NORTH);add(item);
        }
        public Component getListCellRendererComponent(JList<? extends WorkspaceIndex.Hit> list,WorkspaceIndex.Hit hit,int index,boolean selected,boolean focused){
            this.selected=selected;
            String kind=hit.kind;
            icon.setIcon(new StudioIcon(hit.session!=null?"format":kind.equals("JSON")?"json":kind.equals("网络")?"network":
                kind.equals("工具活动")?"activity":kind.equals("操作")?"compose":kind.equals("项目")?"folder":kind.equals("收藏")?"star":"search"));
            title.setForeground(Desktop.TEXT);
            detail.setForeground(Desktop.MUTED);
            group.setForeground(Desktop.MUTED);
            shortcut.setForeground(Desktop.MUTED);
            title.setText(hit.title);
            String context=hit.context;
            if(hit.session!=null)context=(workspace.library.open(hit.session.id)!=null?"已打开":"已关闭")+" · "+
                Instant.ofEpochMilli(hit.time).atZone(activityZone).format(SESSION_TIME);
            boolean keyHint=kind.equals("操作")&&context.startsWith("Ctrl+");
            shortcut.setText(keyHint?context:"");shortcut.setVisible(keyHint);
            detail.setText(hit.preview.isEmpty()?context:hit.preview);
            detail.setVisible(!keyHint&&!detail.getText().isEmpty());
            boolean groupStart=index<=0||!list.getModel().getElementAt(index-1).kind.equals(kind);
            group.setText(kind.equals("操作")?"快捷操作":kind);group.setVisible(groupStart);
            setPreferredSize(new Dimension(1,(groupStart?26:0)+(detail.isVisible()?45:34)));
            return this;
        }
        @Override public void paint(Graphics graphics){doLayout();item.doLayout();lines.doLayout();super.paint(graphics);}
    }
    String activityDate(long time){
        if(time<=0)return "较早";
        LocalDate date=Instant.ofEpochMilli(time).atZone(activityZone).toLocalDate();
        if(date.equals(activityToday))return "今天";
        if(date.equals(activityToday.minusDays(1)))return "昨天";
        return date.format(date.getYear()==activityToday.getYear()?MONTH_DAY:YEAR_MONTH_DAY);
    }

    final class ActivityRenderer extends JPanel implements ListCellRenderer<WorkspaceIndex.Hit> {
        final JLabel day=plain(""),title=plain(""),summary=plain("");
        final JPanel card=new JPanel(new GridLayout(2,1)){
            protected void paintComponent(Graphics raw){
                if(selected){
                    Graphics2D g=(Graphics2D)raw.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(LightWorkspace.NAV_SELECTION);g.fillRoundRect(0,1,getWidth(),getHeight()-2,13,13);
                    g.dispose();
                }
            }
        };
        boolean selected;
        ActivityRenderer(){
            super(new BorderLayout());setOpaque(false);card.setOpaque(false);
            card.setBorder(BorderFactory.createEmptyBorder(5,9,5,9));
            day.setBorder(BorderFactory.createEmptyBorder(9,9,4,9));
            day.setForeground(Desktop.MUTED);day.setFont(day.getFont().deriveFont(Font.BOLD,12f));
            title.setFont(title.getFont().deriveFont(13f));summary.setFont(summary.getFont().deriveFont(11f));summary.setForeground(Desktop.MUTED);
            card.add(title);card.add(summary);add(day,BorderLayout.NORTH);add(card);
        }
        public Component getListCellRendererComponent(JList<? extends WorkspaceIndex.Hit> list,WorkspaceIndex.Hit hit,int index,boolean selected,boolean focused){
            this.selected=selected;title.setForeground(Desktop.TEXT);summary.setForeground(Desktop.MUTED);day.setForeground(Desktop.MUTED);title.setText(hit.title);summary.setText(hit.preview.isEmpty()?hit.context:hit.preview);
            String date=activityDate(hit.time);day.setText(date);
            day.setVisible(index<=0||!date.equals(activityDate(list.getModel().getElementAt(index-1).time)));
            return this;
        }
        public void paint(Graphics graphics){doLayout();card.doLayout();super.paint(graphics);}
    }
    List<WorkspaceIndex.Hit> organize(List<WorkspaceIndex.Hit> hits){
        if(activity)return hits;
        Map<String,List<WorkspaceIndex.Hit>> groups=new LinkedHashMap<>();
        for(WorkspaceIndex.Hit hit:hits)groups.computeIfAbsent(hit.kind,k->new ArrayList<>()).add(hit);
        List<WorkspaceIndex.Hit> ordered=new ArrayList<>(hits.size());for(List<WorkspaceIndex.Hit> group:groups.values())ordered.addAll(group);return ordered;
    }
    static JLabel plain(String value){JLabel label=new JLabel(value);label.putClientProperty("html.disable",true);label.setToolTipText(value);return label;}
    void cancel(){generation++;if(worker!=null){worker.cancel(true);worker=null;}}
    void search(){
        if(closed)return;debounce.stop();cancel();if(activity)activityToday=LocalDate.now(activityZone);if(!activity){results.clearSelection();model.clear();}final long token=generation;final String needle=query.getText(),type=Objects.toString(category.getSelectedItem(),"全部");
        final List<WorkspaceIndex.Hit> shortcuts=new ArrayList<>();
        if(!activity&&(type.equals("全部")||type.equals("操作"))){
            quickAction(shortcuts,needle,"新建会话","Ctrl+T",()->workspace.newSession(""));
            quickAction(shortcuts,needle,"导入日志文件","打开本地日志",()->{workspace.showLogs();workspace.owner.openFile();});
            quickAction(shortcuts,needle,"查看活动","会话与工具操作",()->workspace.showSearch(true,null));
        }
        final WorkspaceIndex snapshot=new WorkspaceIndex(workspace,activity||needle.trim().isEmpty());status.setText(activity?"正在加载活动…":"正在搜索…");
        worker=new SwingWorker<List<WorkspaceIndex.Hit>,Void>(){
            protected List<WorkspaceIndex.Hit> doInBackground(){List<WorkspaceIndex.Hit> hits=new ArrayList<>(shortcuts);if(!type.equals("操作"))hits.addAll(snapshot.find(needle,type,activity,project,this::isCancelled));return hits.subList(0,Math.min(hits.size(),WorkspaceIndex.MAX_RESULTS));}
            protected void done(){if(closed||token!=generation||isCancelled())return;try{List<WorkspaceIndex.Hit> hits=get();results.clearSelection();model.replace(organize(hits));status.setText(hits.isEmpty()?"没有匹配的结果":hits.size()>=WorkspaceIndex.MAX_RESULTS?"显示前 500 条结果，请缩小搜索范围":"找到 "+hits.size()+" 条记录");if(model.size()>0)results.setSelectedIndex(0);}catch(Exception error){status.setText("搜索失败："+error.getMessage());}finally{if(token==generation)worker=null;}}
        };worker.execute();
    }
    void quickAction(List<WorkspaceIndex.Hit> hits,String needle,String label,String context,Runnable action){
        if(WorkspaceIndex.matches(needle.trim().toLowerCase(Locale.ROOT),label,context))hits.add(new WorkspaceIndex.Hit("操作",label,context,"",action,null));
    }
    JPopupMenu resultMenu(WorkspaceIndex.Hit hit){
        JPopupMenu menu=new JPopupMenu();
        if(hit.session!=null)menu.add(workspace.projectMenu(hit.session));
        if(hit.operation!=null){
            ToolActivity activity=workspace.toolActivity;
            String operationDetails=ToolActivity.operationDetails(hit.operation);
            if(!operationDetails.isEmpty()){
                Desktop.item(menu,"查看结果快照",()->ActivitySnapshotDialog.show(workspace,hit.operation));
                Desktop.item(menu,ToolActivity.isBundleActivity(hit.operation)?"复制 Bundle 清单":"复制结果详情",()->activity.copyOperationDetails(hit.operation));
            }
            if(!ToolActivity.copiedLog(hit.operation).isEmpty()){
                String label=ToolActivity.copyExcerpt(hit.operation)?"复制日志节选":"再次复制日志";
                Desktop.item(menu,label,hit.action);
            }
            if(activity.canReinstall(hit.operation))Desktop.item(menu,"重新安装测试包…",hit.action);
            if(!activity.packageId(hit.operation).isEmpty())
                Desktop.item(menu,"复制包名",()->activity.copyRecordedPackage(hit.operation));
        }
        return menu;
    }
    void openSelected(){WorkspaceIndex.Hit hit=results.getSelectedValue();if(hit==null)return;if(!activity)close();hit.action.run();}
    void showDialog(){
        if(activity)throw new IllegalStateException("活动应显示在侧栏");
        if(GraphicsEnvironment.isHeadless()){search();return;}
        JFrame owner=workspace.owner.frame;
        dialog=new JDialog(owner,"搜索 LogLens",false);
        dialog.setUndecorated(true);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setContentPane(this);
        GraphicsConfiguration configuration=dialog.getGraphicsConfiguration();
        GraphicsDevice device=configuration.getDevice();
        if(device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT))
            dialog.setBackground(new Color(0,0,0,0));
        else dialog.setBackground(BACKGROUND);
        Rectangle screen=configuration.getBounds();
        Insets insets=Toolkit.getDefaultToolkit().getScreenInsets(configuration);
        screen=new Rectangle(screen.x+insets.left,screen.y+insets.top,
            screen.width-insets.left-insets.right,screen.height-insets.top-insets.bottom);
        Rectangle available=owner!=null&&owner.isShowing()?owner.getBounds().intersection(screen):screen;
        if(available.width<320||available.height<260)available=screen;
        dialog.setSize(Math.min(680,Math.max(300,available.width-40)),Math.min(465,Math.max(230,available.height-54)));
        int maxTop=Math.max(0,available.height-dialog.getHeight());
        int preferredTop=Math.round(maxTop*0.42f);
        dialog.setLocation(available.x+(available.width-dialog.getWidth())/2,
            available.y+Math.max(0,Math.min(maxTop,preferredTop)));
        if(device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT))
            dialog.setShape(new java.awt.geom.RoundRectangle2D.Float(0,0,dialog.getWidth(),dialog.getHeight(),20,20));
        dialog.getRootPane().registerKeyboardAction(e->close(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){close();}});
        dialog.setVisible(true);query.requestFocusInWindow();search();
    }
    void close(){if(closed)return;closed=true;ToolTipManager.sharedInstance().unregisterComponent(results);if(activityUpdates!=null)activityUpdates.stop();debounce.stop();cancel();model.clear();if(dialog!=null){dialog.dispose();dialog=null;}if(workspace.searchPanel==this)workspace.searchPanel=null;}
}
