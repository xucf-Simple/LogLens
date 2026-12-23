package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;

/** Navigation for the existing session model; hiding chrome never detaches a session. */
final class LightWorkspace extends JPanel {
    static Color CHROME_BACKGROUND=new Color(0xF7FCEE);
    static Color NAV_SELECTION=new Color(0xEAF0E3);
    private static final int WORKSPACE_CORNER_DIAMETER=24;
    final Desktop owner;
    final JPanel rail=new JPanel(new BorderLayout()), sidebar=new JPanel(new BorderLayout());
    final JPanel lists=new JPanel();
    final JScrollPane listScroll=new JScrollPane(lists);
    final JButton navigation,networkNav,requestNav,logNav,settingsNav;
    final SessionFlyout sessionFlyout;
    final SessionLibrary library=new SessionLibrary(this);
    final ToolActivity toolActivity=new ToolActivity(this);
    final JButton platformButton=new JButton(),activityButton,searchButton;
    final Timer platformSave;
    String platform="Android";
    WorkspaceSearch searchPanel,activityPanel;
    final JPanel sidebarBody=new JPanel(new CardLayout()), sidebarHeader=new JPanel();
    ApiCollectionSidebar apiCollections;
    final JLabel sidebarNote=new JLabel("会话配置保存在本机");
    static final String[][] TOOLS={{"capture","网络会话","network"},{"api","接口请求","send"},{"exceptions","异常中心","search"},{"analytics","埋点校验","filter"},{"scenarios","故障场景","scenario"},{"websocket","WebSocket 调试","websocket"},{"qrcode","二维码生成","qr"},{"deeplink","Deep Link 调试","link"},{"jsoneditor","JSON 编辑器","json"},{"translate","翻译工具","translate"},{"terminal","终端","terminal"},{"testtools","测试快捷工具","search"},{"checklist","测试清单","batch"},{"notes","随手笔记","compose"},{"webview","WebView 调试","browser"},{"xmind","Xmind 工具箱","xmind"}};
    final ToolOrder toolOrder=new ToolOrder(TOOLS);
    final ToolDragSupport.ToolRows toolRows=new ToolDragSupport.ToolRows();
    final ToolDragSupport toolDrag;
    final JPanel commonTools=new JPanel();
    final java.util.Map<String,JButton> commonNav=new java.util.LinkedHashMap<>();
    String commonSignature="";
    NetworkWorkspace network;
    boolean expanded=true;
    private Rectangle surfaceBounds=new Rectangle();
    private Dimension maskSize=new Dimension();
    private Shape surfaceMask,childrenMask;
    String signature="";
    java.util.function.Predicate<Component> deleteConfirmation=this::confirmSessionDelete;
    java.util.function.BooleanSupplier clearAllSessionsConfirmation=this::confirmClearAllSessions;
    final SidebarSlots<Component> sessionSlots=new SidebarSlots<>(5);
    LightWorkspace(Desktop desktop){
        super(null);owner=desktop;toolDrag=new ToolDragSupport(this);setBackground(Desktop.PANEL);
        platformSave=new Timer(350,e->owner.saveWorkspace());
        platformSave.setRepeats(false);
        JPanel icons=new RailItems();icons.setOpaque(false);icons.setLayout(new BoxLayout(icons,BoxLayout.Y_AXIS));
        navigation=nav("split","展开或收起会话列表",()->{if(activityPanel!=null){closeActivity();return;}expanded=!expanded;revalidate();doLayout();repaint();});
        icons.add(Box.createVerticalStrut(16));icons.add(navigation);
        logNav=nav("format","实时日志",this::activateLogs);logNav.setName("rail-live-logs");sessionFlyout=new SessionFlyout(this,logNav);icons.add(logNav);
        icons.add(nav("activity","查看活动 · 会话与工具操作",()->showSearch(true,null)));icons.add(nav("search","全局搜索",()->showSearch(false,null)));
        networkNav=nav("network","网络会话",()->showNetwork("capture"));commonNav.put("capture",networkNav);
        requestNav=nav("send","接口请求",()->showNetwork("api"));commonNav.put("api",requestNav);
        commonTools.setOpaque(false);commonTools.setLayout(new BoxLayout(commonTools,BoxLayout.Y_AXIS));icons.add(commonTools);refreshCommonTools();
        icons.add(nav("terminal","终端",()->showNetwork("terminal")));
        icons.add(nav("import","导入日志文件",()->{showLogs();owner.openFile();}));
        icons.add(nav("star","收藏筛选",()->{showLogs();if(owner.active!=null)owner.active.showHistory(owner.active.historyButton);}));
        JScrollPane railScroll=new JScrollPane(icons);railScroll.setBorder(BorderFactory.createEmptyBorder());railScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);railScroll.setOpaque(false);railScroll.getViewport().setOpaque(false);railScroll.getVerticalScrollBar().setUnitIncrement(40);rail.add(railScroll);settingsNav=nav("settings","设置 · Ctrl+,",()->showNetwork("settings"));settingsNav.setName("rail-settings");rail.add(settingsNav,BorderLayout.SOUTH);
        setBackground(CHROME_BACKGROUND);rail.setBackground(getBackground());
        sidebar.setBackground(CHROME_BACKGROUND);
        JPanel top=sidebarHeader;top.setOpaque(false);top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));top.setBorder(BorderFactory.createEmptyBorder(12,12,10,10));
        JPanel heading=new JPanel(new BorderLayout());heading.setOpaque(false);heading.setMaximumSize(new Dimension(Integer.MAX_VALUE,38));
        platformButton.setName("sidebar-platform");platformButton.setText(platform);platformButton.setHorizontalAlignment(SwingConstants.LEFT);platformButton.setFont(platformButton.getFont().deriveFont(Font.BOLD,17f));platformButton.setBorder(BorderFactory.createEmptyBorder(5,6,5,2));platformButton.setContentAreaFilled(false);platformButton.setIcon(new StudioIcon("chevron"));platformButton.setHorizontalTextPosition(SwingConstants.LEFT);platformButton.addActionListener(e->{JPopupMenu menu=platformMenu();menu.show(platformButton,0,platformButton.getHeight()+4);});heading.add(platformButton);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,1,2));actions.setOpaque(false);
        activityButton=Desktop.icon("activity","查看活动 · 会话与工具操作",()->showSearch(true,null));activityButton.setName("sidebar-activity");searchButton=Desktop.icon("search","全局搜索 · Ctrl+Shift+F / Ctrl+K",()->showSearch(false,null));searchButton.setName("sidebar-global-search");actions.add(activityButton);actions.add(searchButton);heading.add(actions,BorderLayout.EAST);top.add(heading);top.add(Box.createVerticalStrut(8));
        sidebar.add(top,BorderLayout.NORTH);
        owner.bind("control shift F","workspace-search",()->showSearch(false,null));
        owner.bind("meta shift F","workspace-search-mac",()->showSearch(false,null));
        lists.setOpaque(false);lists.setLayout(new BoxLayout(lists,BoxLayout.Y_AXIS));lists.setBorder(BorderFactory.createEmptyBorder(0,10,12,10));
        listScroll.setBorder(BorderFactory.createEmptyBorder());listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);listScroll.getViewport().setOpaque(false);listScroll.setOpaque(false);listScroll.getVerticalScrollBar().setUnitIncrement(20);sidebarBody.setOpaque(false);sidebarBody.add(listScroll,"navigation");sidebar.add(sidebarBody);
        sidebarNote.setForeground(Desktop.MUTED);sidebarNote.setFont(sidebarNote.getFont().deriveFont(12f));sidebarNote.setBorder(BorderFactory.createEmptyBorder(16,20,20,10));sidebar.add(sidebarNote,BorderLayout.SOUTH);
        add(rail);add(sidebar);add(owner.tabs);
        new Timer(800,e->refresh()).start();refresh();
    }
    static final class RailItems extends JPanel implements Scrollable {
        public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){return false;}
        public int getScrollableUnitIncrement(Rectangle r,int orientation,int direction){return 48;}
        public int getScrollableBlockIncrement(Rectangle r,int orientation,int direction){return Math.max(48,r.height-48);}
    }
    JButton nav(String icon,String tip,Runnable run){JButton b=Desktop.icon(icon,tip,run);b.setPreferredSize(new Dimension(50,48));b.setMaximumSize(new Dimension(Integer.MAX_VALUE,48));return b;}
    void activateLogs(){closeActivity();showLogs();if(!sidebar.isVisible())sessionFlyout.show(true);else if(owner.active!=null)owner.active.queryText.requestFocusInWindow();}
    boolean jsonEditorVisible(){return network!=null&&network.isVisible()&&"jsoneditor".equals(network.page);}
    boolean apiVisible(){return network!=null&&network.isVisible()&&"api".equals(network.page);}
    void applyTheme(){applyTheme(true);}
    void applyTheme(boolean includeHidden){
        setBackground(CHROME_BACKGROUND);
        rail.setBackground(CHROME_BACKGROUND);
        sidebar.setBackground(CHROME_BACKGROUND);
        platformButton.setForeground(Desktop.TEXT);
        sidebarNote.setForeground(Desktop.MUTED);
        if(activityPanel!=null){
            activityPanel.setBackground(CHROME_BACKGROUND);
            activityPanel.results.setBackground(CHROME_BACKGROUND);
            AppTheme.rethemeTree(activityPanel,AppTheme.current());
        }
        if(searchPanel!=null){
            searchPanel.setBackground(SearchSurface.BACKGROUND);
            AppTheme.rethemeTree(searchPanel,AppTheme.current());
        }
        signature="";
        refresh();
        if(network!=null)network.applyTheme(includeHidden);
        revalidate();
        repaint();
    }
    void syncSidebar(){
        if(apiVisible()&&network.api!=null){
            if(apiCollections==null)apiCollections=new ApiCollectionSidebar(network);
            network.api.mountCollections(apiCollections);
        }
        ((CardLayout)sidebarBody.getLayout()).show(sidebarBody,
            activityPanel!=null?"activity":"navigation");
        sidebarHeader.setVisible(true);
        sidebarNote.setVisible(activityPanel==null);
    }
    void prepareJsonWorkspace(){closeActivity();}
    void showNetwork(String page){if("jsoneditor".equals(page))prepareJsonWorkspace();if(network==null){network=new NetworkWorkspace(owner);add(network);}network.setVisible(true);network.showPage(page);refresh();revalidate();doLayout();repaint();}
    void showTestTool(int tab,String selection){showNetwork("testtools");network.testTools.open(tab,selection);}
    void showLogs(){if(network!=null){if(network.webviewPage!=null)network.webviewPage.onPageHidden();if(network.notesPage!=null)network.notesPage.onPageHidden();if(network.xmindPage!=null)network.xmindPage.onPageHidden();JcefRuntime.blurAll();if(network.settingsPage!=null&&network.settingsPage.onboardingPanel.firstLaunchMode)network.settingsPage.onboardingPanel.markOnboardingSeen();network.setVisible(false);}if(owner.active!=null&&(owner.active.themeStamp!=AppTheme.themeGeneration||owner.active.themeDirty))owner.syncSessionTheme(owner.active);syncSidebar();refresh();revalidate();doLayout();repaint();if(owner.pendingFirstTour&&!owner.qa&&owner.activeTour==null){owner.pendingFirstTour=false;SwingUtilities.invokeLater(()->owner.startFeatureTour(null));}}
    void closeNetwork(){closeActivity();if(searchPanel!=null)searchPanel.close();sessionFlyout.dismiss();if(network!=null)network.close();}
    boolean isImmersiveOnboarding(){
        return network!=null&&network.isVisible()&&"settings".equals(network.page)
            &&network.settingsPage!=null&&"onboarding".equals(network.settingsPage.activeSection)
            &&network.settingsPage.onboardingPanel.firstLaunchMode;
    }
    boolean isImmersiveTool(){
        return network!=null&&network.isVisible()&&"xmind".equals(network.page)&&network.xmindPage!=null&&network.xmindPage.fullscreen;
    }
    public void doLayout(){
        int width=getWidth(),height=getHeight(),railWidth=width<900?42:52;
        boolean net=network!=null&&network.isVisible();
        if(isImmersiveOnboarding()||isImmersiveTool()){
            rail.setVisible(false);
            sidebar.setVisible(false);
            owner.tabs.setVisible(false);
            if(sessionFlyout!=null)sessionFlyout.dismiss();
            Rectangle content=new Rectangle(0,0,width,height);
            network.setBounds(content);
            surfaceBounds=content;
            maskSize.setSize(width,height);
            surfaceMask=null;
            childrenMask=null;
            return;
        }
        int sidebarWidth=activityPanel!=null?Math.min(248,Math.max(160,width-railWidth-355)):
            expanded&&width>=1100?248:0;
        rail.setVisible(true);
        sidebar.setVisible(sidebarWidth>0);
        if(sidebarWidth>0&&sessionFlyout!=null)sessionFlyout.dismiss();
        commonTools.setVisible(sidebarWidth==0);
        for(java.util.Map.Entry<String,JButton> entry:commonNav.entrySet()){
            entry.getValue().setVisible(sidebarWidth==0&&toolOrder.common().contains(entry.getKey()));
        }
        int contentHeight=Math.max(0,height-14);
        rail.setBounds(0,0,railWidth,height);
        sidebar.setBounds(railWidth,7,sidebarWidth,contentHeight);
        int contentX=railWidth+sidebarWidth;
        Rectangle content=new Rectangle(contentX,7,Math.max(0,width-contentX-5),contentHeight);
        owner.tabs.setVisible(!net);
        owner.tabs.setBounds(content);
        if(net)network.setBounds(content);
        updateWorkspaceMask(content,width,height);
    }
    private void updateWorkspaceMask(Rectangle bounds,int width,int height){
        if(surfaceBounds.equals(bounds)&&maskSize.width==width&&maskSize.height==height)return;
        surfaceBounds=bounds;
        maskSize.setSize(width,height);
        surfaceMask=new RoundRectangle2D.Double(bounds.x,bounds.y,bounds.width,bounds.height,
            WORKSPACE_CORNER_DIAMETER,WORKSPACE_CORNER_DIAMETER);
        Area corners=new Area(bounds);
        corners.subtract(new Area(surfaceMask));
        Area clip=new Area(new Rectangle(0,0,width,height));
        clip.subtract(corners);
        childrenMask=clip;
    }
    // Partial child repaints must pass through the same clip as a full workspace repaint.
    @Override protected boolean isPaintingOrigin(){return true;}
    @Override protected void paintComponent(Graphics raw){
        super.paintComponent(raw);
        if(surfaceMask==null)return;
        Graphics2D g=(Graphics2D)raw.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fill(surfaceMask);
        g.dispose();
    }
    @Override protected void paintChildren(Graphics raw){
        Graphics2D g=(Graphics2D)raw.create();
        if(childrenMask!=null)g.clip(childrenMask);
        super.paintChildren(g);
        if(sidebar.isVisible()){
            g.setColor(new Color(0xE1E6DB));
            g.drawLine(rail.getWidth()-1,sidebar.getY()+5,rail.getWidth()-1,sidebar.getY()+sidebar.getHeight()-5);
        }
        g.dispose();
    }

    void sidebarSectionsChanged(){signature="";refresh();owner.saveWorkspace();}
    void section(String text){JLabel label=new JLabel(text);label.setForeground(Desktop.MUTED);label.setFont(label.getFont().deriveFont(12f));label.setBorder(BorderFactory.createEmptyBorder(22,8,12,0));label.setAlignmentX(0);lists.add(label);}
    JButton row(String text,String icon,boolean selected,Runnable run){JButton b=new JButton(text,new StudioIcon(icon)){protected void paintComponent(Graphics raw){super.paintComponent(raw);Object value=getClientProperty("project.expanded");if(value instanceof Boolean){Graphics2D g=(Graphics2D)raw.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setColor(Desktop.MUTED);int x=getWidth()-16,y=getHeight()/2;g.setStroke(new BasicStroke(1.1f));if(Boolean.TRUE.equals(value)){g.drawLine(x-3,y-2,x,y+1);g.drawLine(x,y+1,x+3,y-2);}else{g.drawLine(x-2,y-3,x+1,y);g.drawLine(x+1,y,x-2,y+3);}g.dispose();}}};b.putClientProperty("html.disable",true);b.setHorizontalAlignment(SwingConstants.LEFT);b.setIconTextGap(12);b.setToolTipText(text);b.setAlignmentX(0);b.setMaximumSize(new Dimension(Integer.MAX_VALUE,38));b.setPreferredSize(new Dimension(220,38));b.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));b.setBackground(selected?NAV_SELECTION:sidebar.getBackground());b.setContentAreaFilled(selected);b.setFont(b.getFont().deriveFont(selected?Font.BOLD:Font.PLAIN,14f));b.addActionListener(e->run.run());lists.add(b);lists.add(Box.createVerticalStrut(3));return b;}
    java.util.List<Component> allSessions(){java.util.List<Component> values=new java.util.ArrayList<>();for(int i=0;i<owner.tabs.getTabCount();i++)values.add(owner.tabs.getComponentAt(i));return values;}
    String sessionName(Component content){int at=owner.tabs.indexOfComponent(content);return at<0?"已关闭会话":owner.tabs.getTitleAt(at);}
    void openSession(Component content){if(owner.tabs.indexOfComponent(content)<0){refresh();return;}owner.tabs.setSelectedComponent(content);showLogs();}
    static final int[] SESSION_LIMIT_OPTIONS={3,5,7,10,15,0};
    static final int[] COMMON_TOOL_LIMIT_OPTIONS={3,5,7,10,0};
    SidebarOverflow<Component> sessionOverflow(){boolean logs=network==null||!network.isVisible();Component replacement=logs?owner.tabs.getSelectedComponent():null;int slotCount=Math.max(1,sessionSlots.visible.size());return new SidebarOverflow<>(sessionSlots.remaining(allSessions()),this::sessionName,content->{if(owner.tabs.indexOfComponent(content)<0){refresh();return;}sessionSlots.promote(content,replacement);openSession(content);},logs?"单击切换；替换当前会话所在的展示位，原会话保留在其他列表。":"单击切换；替换第 "+slotCount+" 个展示位，原会话保留在其他列表。");}
    FavoriteFilters favoriteFilters(){return new FavoriteFilters(this);}
    String sessionLimitLabel(){return sessionSlots.capacity<=0?"全部":sessionSlots.capacity+" 个";}
    String commonToolLimitLabel(){return toolOrder.commonLimit>=toolOrder.catalog.size()?"全部（"+toolOrder.catalog.size()+" 个）":"前 "+toolOrder.commonLimit+" 个";}
    static int normalizeSessionLimit(int value){if(value<=0)return 0;return Math.min(50,Math.max(1,value));}
    void setSessionSlotLimit(int limit){
        int normalized=normalizeSessionLimit(limit);
        if(sessionSlots.capacity==normalized)return;
        sessionSlots.setCapacity(normalized);
        sessionSlots.sync(allSessions(),owner.tabs.getSelectedComponent());
        signature="";
        refresh();
        owner.saveWorkspace();
    }
    void setCommonToolLimit(int limit){
        if(!toolOrder.setCommonLimit(limit))return;
        signature="";commonSignature="";
        refreshCommonTools();
        refresh();
        revalidate();doLayout();repaint();
        owner.saveWorkspace();
        if(network!=null&&network.settingsPage!=null)network.settingsPage.refresh();
    }
    void resetToolOrder(){
        toolOrder.resetOrder();
        signature="";commonSignature="";
        refreshCommonTools();
        refresh();
        revalidate();doLayout();repaint();
        owner.saveWorkspace();
    }
    void promptCustomCommonToolLimit(){
        int max=toolOrder.catalog.size();
        String input=(String)JOptionPane.showInputDialog(owner.root,"设置收起左侧栏后展示的调试工具图标数量（1–"+max+"）：","自定义快捷工具数量",JOptionPane.PLAIN_MESSAGE,null,null,String.valueOf(toolOrder.commonLimit));
        if(input==null)return;
        try{
            int val=Integer.parseInt(input.trim());
            if(val<1||val>max)throw new NumberFormatException();
            setCommonToolLimit(val);
        }catch(NumberFormatException ex){
            JOptionPane.showMessageDialog(owner.root,"请输入 1 到 "+max+" 之间的整数。","输入无效",JOptionPane.WARNING_MESSAGE);
        }
    }
    java.util.Map<String,Object> sidebarState(){java.util.List<Object> indices=new java.util.ArrayList<>();for(Component c:sessionSlots.visible){int at=owner.tabs.indexOfComponent(c);if(at>=0)indices.add(at);}return WorkspaceState.map("sessions",indices,"sessionLimit",sessionSlots.capacity,"toolOrder",new java.util.ArrayList<>(toolOrder.ids),"commonToolLimit",toolOrder.commonLimit,"platform",platform,"library",library.data());}
    void restoreSidebar(java.util.Map<?,?> data){Object limit=data.get("sessionLimit");sessionSlots.setCapacity(limit instanceof Number?normalizeSessionLimit(((Number)limit).intValue()):5);java.util.List<Component> values=new java.util.ArrayList<>();Object items=data.get("sessions");if(items instanceof java.util.List)for(Object value:(java.util.List<?>)items)if(value instanceof Number){int at=((Number)value).intValue();if(at>=0&&at<owner.tabs.getTabCount())values.add(owner.tabs.getComponentAt(at));}sessionSlots.restore(values);toolOrder.restore(data.get("toolOrder"));Object toolLimit=data.get("commonToolLimit");toolOrder.setCommonLimit(toolLimit instanceof Number?((Number)toolLimit).intValue():ToolOrder.COMMON_LIMIT);setPlatform("iPhone/iPad".equals(data.get("platform"))?"iPhone/iPad":"Android");library.restore(data.get("library"));if(data.containsKey("toolActivity"))toolActivity.restore(data.get("toolActivity"));commonSignature="";refreshCommonTools();signature="";}
    void refresh(){
        if(toolDrag.holding())return;refreshCommonTools();
        library.sync();
        boolean net=network!=null&&network.isVisible();String selectedTool=net?network.selectedTool():"",query=owner.active==null?"":owner.active.queryText.getText();
        sessionSlots.sync(allSessions(),owner.tabs.getSelectedComponent());
        StringBuilder key=new StringBuilder().append(library.revision).append('|').append(sessionSlots.capacity).append('|').append(toolOrder.commonLimit).append('|').append(selectedTool).append('|').append(owner.tabs.getSelectedIndex()).append('|').append(owner.favorites.size()).append('|').append(owner.recentSessions.size()).append('|').append(query).append(toolOrder.ids);
        for(int i=0;i<owner.tabs.getTabCount();i++)key.append('|').append(owner.tabs.getTitleAt(i)).append(System.identityHashCode(owner.tabs.getComponentAt(i)));
        for(Component c:sessionSlots.visible)key.append('|').append(System.identityHashCode(c));
        if(key.toString().equals(signature))return;signature=key.toString();Point view=listScroll.getViewport().getViewPosition();lists.removeAll();
        projectRows();
        currentSessionsHeading();for(Component content:new java.util.ArrayList<>(sessionSlots.visible)){JButton b=row(sessionName(content),"format",!net&&owner.tabs.getSelectedComponent()==content,()->openSession(content));b.setName("sidebar-session");b.setComponentPopupMenu(sessionMenu(content));}
        toolsHeading();toolRows.removeAll();toolRows.setToolTipText("拖动调整上下顺序；前 "+toolOrder.commonLimit+" 项为收起侧栏后的常用工具");
        for(String[] tool:orderedTools()){JButton b=toolRow(tool,tool[0].equals(selectedTool));toolRows.add(b);toolRows.add(Box.createVerticalStrut(3));}lists.add(toolRows);
        lists.add(Box.createVerticalGlue());lists.revalidate();lists.repaint();listScroll.getViewport().setViewPosition(view);sessionFlyout.refresh();
    }
    JPopupMenu sessionMenu(Component content){
        JPopupMenu menu=new JPopupMenu();
        Desktop.item(menu,"重命名",()->{int at=owner.tabs.indexOfComponent(content);if(at<0)return;String name=JOptionPane.showInputDialog(owner.root,"会话名称",owner.tabs.getTitleAt(at));if(name!=null&&!name.trim().isEmpty()){owner.tabs.setTitleAt(at,name.trim());owner.installTabHeader(at);owner.saveWorkspace();refresh();}});
        Desktop.item(menu,"关闭会话",()->owner.closeTab(content));((JMenuItem)menu.getComponent(menu.getComponentCount()-1)).setToolTipText("关闭后可从历史会话恢复筛选配置");
        menu.add(projectMenu(library.entry(content)));
        Desktop.item(menu,"向上移动",()->owner.moveTab(content,-1));Desktop.item(menu,"向下移动",()->owner.moveTab(content,1));menu.addSeparator();
        JMenuItem delete=new JMenuItem("删除会话",new StudioIcon("clear",Desktop.RED));delete.setName("sidebar-delete-session");delete.setForeground(Desktop.RED);delete.setToolTipText("停止该会话的采集并移除缓存日志，不加入历史会话");delete.addActionListener(e->requestSessionDelete(content));menu.add(delete);return menu;
    }
    void requestSessionDelete(Component content){if(owner.tabs.indexOfComponent(content)<0)return;if(deleteConfirmation.test(content))owner.deleteTab(content);}
    boolean confirmSessionDelete(Component content){
        String title=sessionName(content);if(title.codePointCount(0,title.length())>80)title=title.substring(0,title.offsetByCodePoints(0,80))+"…";
        JTextArea message=new JTextArea("删除会话："+title+"\n\n停止该会话的日志采集并移除缓存日志，不加入历史会话。\n收藏筛选和已导出的日志文件会保留。",8,40);message.setEditable(false);message.setOpaque(false);message.setLineWrap(true);message.setWrapStyleWord(true);
        return JOptionPane.showOptionDialog(owner.root,message,"删除会话",JOptionPane.OK_CANCEL_OPTION,JOptionPane.WARNING_MESSAGE,null,new Object[]{"删除会话","取消"},"取消")==0;
    }
    void requestClearAllSessions(){if(clearAllSessionsConfirmation.getAsBoolean())owner.clearAllSessions();}
    boolean confirmClearAllSessions(){
        int openCount=owner.tabs.getTabCount(),recentCount=owner.recentSessions.size();
        JTextArea message=new JTextArea("将停止并清除全部 "+openCount+" 个当前会话及 "+recentCount+" 条历史会话记录，并创建一个新的空白默认会话。\n\n收藏的筛选词、项目分组名称与已导出的日志文件将会保留。",7,42);
        message.setEditable(false);message.setOpaque(false);message.setLineWrap(true);message.setWrapStyleWord(true);
        return JOptionPane.showOptionDialog(owner.root,message,"清除全部会话记录",JOptionPane.OK_CANCEL_OPTION,JOptionPane.WARNING_MESSAGE,null,new Object[]{"清除全部","取消"},"取消")==0;
    }
    java.util.List<String[]> orderedTools(){return toolOrder.entries();}
    void refreshCommonTools(){
        String key=toolOrder.commonLimit+":"+toolOrder.common().toString();if(key.equals(commonSignature))return;commonSignature=key;commonTools.removeAll();
        for(String id:toolOrder.common()){String[] tool=toolOrder.catalog.get(id);JButton b=commonNav.get(id);if(b==null){b=nav(tool[2],tool[1],()->showNetwork(id));commonNav.put(id,b);}b.setToolTipText(tool[1]+" · 常用工具（按调试工具排序前 "+toolOrder.commonLimit+" 项）");b.setName("common-tool-"+id);commonTools.add(b);}
        commonTools.revalidate();commonTools.repaint();
    }
    boolean reorderTool(String id,int before){
        if(!toolOrder.moveBefore(id,before))return false;
        signature="";refreshCommonTools();refresh();revalidate();doLayout();owner.saveWorkspace();return true;
    }
    JPopupMenu toolMenu(String id){
        JPopupMenu menu=new JPopupMenu();int at=toolOrder.ids.indexOf(id);
        Desktop.item(menu,"移到顶部",()->reorderTool(id,0));menu.getComponent(0).setEnabled(at>0);
        Desktop.item(menu,"向上移动",()->reorderTool(id,toolOrder.ids.indexOf(id)-1));menu.getComponent(1).setEnabled(at>0);
        Desktop.item(menu,"向下移动",()->reorderTool(id,toolOrder.ids.indexOf(id)+2));menu.getComponent(2).setEnabled(at>=0&&at<toolOrder.ids.size()-1);
        menu.addSeparator();
        JMenu limitSub=new JMenu("收起栏快捷数量（"+commonToolLimitLabel()+"）");
        populateCommonToolLimitItems(limitSub);
        menu.add(limitSub);
        Desktop.item(menu,"恢复默认排序",this::resetToolOrder);
        return menu;
    }
    void populateCommonToolLimitItems(JMenu menu){
        ButtonGroup group=new ButtonGroup();
        int max=toolOrder.catalog.size();
        for(int opt:COMMON_TOOL_LIMIT_OPTIONS){
            int target=opt<=0?max:opt;
            String label=opt<=0?"全部显示（"+max+" 个）":"显示前 "+opt+" 个"+(opt==ToolOrder.COMMON_LIMIT?"（默认）":"");
            JRadioButtonMenuItem item=new JRadioButtonMenuItem(label,toolOrder.commonLimit==target);
            item.setName("sidebar-tool-limit-"+(opt<=0?"all":opt));
            item.addActionListener(e->setCommonToolLimit(target));
            group.add(item);
            menu.add(item);
        }
        menu.addSeparator();
        Desktop.item(menu.getPopupMenu(),"自定义数量…",this::promptCustomCommonToolLimit);
    }
    LogActionMenu toolsMoreMenu(){
        LogActionMenu menu=new LogActionMenu();
        JMenu limitMenu=new JMenu("收起栏快捷数量（"+commonToolLimitLabel()+"）");
        limitMenu.setName("sidebar-tools-limit-menu");
        populateCommonToolLimitItems(limitMenu);
        menu.action(limitMenu,"format");
        menu.divider();
        JMenuItem reset=new JMenuItem("恢复默认工具排序");
        reset.setName("sidebar-tools-reset-order");
        reset.addActionListener(e->resetToolOrder());
        menu.action(reset,"history");
        return menu;
    }
    void toolsHeading(){
        // Keep a direct JLabel("调试工具") child in lists for accessibility & test discovery while hosting the right ⋮ button.
        JLabel heading=new JLabel("调试工具");
        heading.setName("sidebar-tools-heading");
        heading.setForeground(Desktop.MUTED);
        heading.setFont(heading.getFont().deriveFont(12f));
        heading.setBorder(BorderFactory.createEmptyBorder(16,8,6,0));
        heading.setAlignmentX(0);
        heading.setLayout(new BorderLayout());
        heading.setPreferredSize(new Dimension(220,44));
        heading.setMinimumSize(new Dimension(0,44));
        heading.setMaximumSize(new Dimension(Integer.MAX_VALUE,44));
        JButton more=Desktop.icon("more","设置收起栏快捷工具数量 / 恢复默认排序",()->{});
        more.setName("sidebar-tools-more");
        more.setFocusable(true);
        more.addActionListener(e->toolsMoreMenu().showRightOf(more));
        heading.add(more,BorderLayout.EAST);
        lists.add(heading);
    }
    JButton toolRow(String[] tool,boolean selected){
        JButton b=new JButton(tool[1],new StudioIcon(tool[2])){
            protected void paintComponent(Graphics raw){super.paintComponent(raw);Graphics2D g=(Graphics2D)raw.create();g.setColor(Desktop.MUTED);for(int x:new int[]{getWidth()-15,getWidth()-11})for(int y:new int[]{getHeight()/2-4,getHeight()/2,getHeight()/2+4})g.fillOval(x,y,2,2);g.dispose();}
        };
        b.putClientProperty("html.disable",true);b.setName("sidebar-tool-"+tool[0]);b.setHorizontalAlignment(SwingConstants.LEFT);b.setIconTextGap(12);b.setAlignmentX(0);b.setMaximumSize(new Dimension(Integer.MAX_VALUE,38));b.setPreferredSize(new Dimension(220,38));b.setBorder(BorderFactory.createEmptyBorder(8,8,8,24));b.setBackground(selected?NAV_SELECTION:sidebar.getBackground());b.setContentAreaFilled(selected);b.setFont(b.getFont().deriveFont(selected?Font.BOLD:Font.PLAIN,14f));b.setToolTipText(tool[1]+" · 拖动调整顺序；前 "+toolOrder.commonLimit+" 项为常用工具");
        b.addActionListener(e->{if(!toolDrag.dragged)showNetwork(tool[0]);});toolDrag.attach(b,tool[0]);b.setComponentPopupMenu(toolMenu(tool[0]));return b;
    }
    JPopupMenu platformMenu(){return new PlatformMenu(this);}
    void selectPlatform(String value){
        if(value.equals(platform)||(!value.equals("Android")&&!value.equals("iPhone/iPad")))return;
        setPlatform(value);
        if(!owner.qa)platformSave.restart();
    }
    private void setPlatform(String value){
        platform=value;
        platformButton.setText(value);
    }
    void showSearch(boolean activity,String project){
        if(!activity&&searchPanel!=null&&searchPanel.dialog!=null&&searchPanel.dialog.isShowing()){
            searchPanel.dialog.toFront();
            searchPanel.query.requestFocusInWindow();
            searchPanel.query.selectAll();
            return;
        }
        if(searchPanel!=null)searchPanel.close();
        if(activity){
            boolean toggle=activityPanel!=null&&java.util.Objects.equals(activityPanel.project,project);
            closeActivity();
            if(toggle)return;
            activityPanel=new WorkspaceSearch(this,true,project);
            sidebarBody.add(activityPanel,"activity");
            syncSidebar();
            activityButton.setToolTipText("返回会话导航");
            revalidate();doLayout();repaint();
            activityPanel.search();activityPanel.results.requestFocusInWindow();
            return;
        }
        searchPanel=new WorkspaceSearch(this,false,null);searchPanel.showDialog();
    }
    void closeActivity(){
        if(activityPanel==null)return;
        WorkspaceSearch old=activityPanel;activityPanel=null;
        old.close();sidebarBody.remove(old);
        syncSidebar();
        activityButton.setToolTipText("查看活动 · 会话与工具操作");
        revalidate();doLayout();repaint();
    }
    void newSession(String project){showLogs();owner.newTab();Desktop.Session session=owner.active;session.platformPreference=platform;session.updating=true;session.device.removeAllItems();for(Desktop.DeviceInfo target:owner.available)if(target.ios()==platform.equals("iPhone/iPad"))session.device.addItem(target);session.updating=false;SessionLibrary.Entry entry=library.entry(owner.tabs.getSelectedComponent());entry.platform=platform;if(!project.isEmpty())library.assign(entry,project);owner.saveWorkspace();refresh();}
    LogActionMenu currentSessionsMoreMenu(JComponent anchor){
        LogActionMenu menu=new LogActionMenu();
        int hidden=Math.max(0,owner.tabs.getTabCount()-sessionSlots.visible.size());
        JMenuItem recent=new JMenuItem("历史会话（"+(hidden+owner.recentSessions.size())+"）");
        recent.setName("sidebar-session-history");
        recent.setToolTipText("其他已打开会话 "+hidden+" 个 · 最近关闭会话 "+owner.recentSessions.size()+" 个");
        recent.addActionListener(e->SwingUtilities.invokeLater(()->sessionHistory().show(anchor)));
        menu.action(recent,"history");
        JMenuItem favorites=new JMenuItem("收藏筛选（"+owner.favorites.size()+"）");
        favorites.setName("sidebar-favorites-history");
        favorites.setToolTipText("查看和搜索全部收藏筛选");
        favorites.addActionListener(e->SwingUtilities.invokeLater(()->favoriteFilters().show(anchor)));
        menu.action(favorites,"star");
        menu.divider();
        JMenu limitMenu=new JMenu("展示数量（"+sessionLimitLabel()+"）");
        limitMenu.setName("sidebar-session-limit-menu");
        ButtonGroup group=new ButtonGroup();
        for(int opt:SESSION_LIMIT_OPTIONS){
            JRadioButtonMenuItem item=new JRadioButtonMenuItem(opt==0?"全部显示":"最多显示 "+opt+" 个",sessionSlots.capacity==opt);
            item.setName("sidebar-session-limit-"+opt);
            item.addActionListener(e->setSessionSlotLimit(opt));
            group.add(item);
            limitMenu.add(item);
        }
        menu.action(limitMenu,"format");
        menu.divider();
        JMenuItem clearAll=new JMenuItem("清除全部会话记录",new StudioIcon("clear",Desktop.RED));
        clearAll.setName("sidebar-clear-all-sessions");
        clearAll.setForeground(Desktop.RED);
        clearAll.setToolTipText("清除所有当前会话与历史会话记录（保留收藏筛选与已导出文件）");
        clearAll.addActionListener(e->requestClearAllSessions());
        menu.action(clearAll,"clear");
        return menu;
    }
    void currentSessionsHeading(){
        JPanel heading=new JPanel(new BorderLayout());heading.setName("sidebar-current-heading");heading.setOpaque(false);heading.setAlignmentX(0);heading.setPreferredSize(new Dimension(220,46));heading.setMinimumSize(new Dimension(0,46));heading.setMaximumSize(new Dimension(Integer.MAX_VALUE,46));heading.setBorder(BorderFactory.createEmptyBorder(14,8,5,0));JLabel label=new JLabel("当前会话");label.setFont(label.getFont().deriveFont(12f));label.setForeground(Desktop.MUTED);heading.add(label);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,2,0));actions.setOpaque(false);
        JButton add=Desktop.icon("add","新建会话 · Ctrl+T",()->newSession(""));add.setName("sidebar-current-add");add.setFocusable(true);add.setVisible(false);
        JButton more=Desktop.icon("more","更多 · 历史会话 / 收藏筛选 / 展示数量",()->{});more.setName("sidebar-current-more");more.setFocusable(true);
        more.addActionListener(e->currentSessionsMoreMenu(more).showRightOf(more));
        actions.add(add);actions.add(more);heading.add(actions,BorderLayout.EAST);
        java.awt.event.MouseAdapter hover=new java.awt.event.MouseAdapter(){public void mouseEntered(java.awt.event.MouseEvent e){add.setVisible(true);heading.revalidate();}public void mouseExited(java.awt.event.MouseEvent e){Point point=SwingUtilities.convertPoint(e.getComponent(),e.getPoint(),heading);if(!heading.contains(point)&&!add.isFocusOwner()){add.setVisible(false);heading.revalidate();}}};heading.addMouseListener(hover);label.addMouseListener(hover);actions.addMouseListener(hover);add.addMouseListener(hover);more.addMouseListener(hover);
        add.addFocusListener(new java.awt.event.FocusAdapter(){public void focusGained(java.awt.event.FocusEvent e){add.setVisible(true);}public void focusLost(java.awt.event.FocusEvent e){add.setVisible(false);}});lists.add(heading);
    }
    void createProject(){String name=JOptionPane.showInputDialog(owner.root,"项目名称","新建项目",JOptionPane.PLAIN_MESSAGE);if(name==null)return;try{library.create(name);signature="";refresh();owner.saveWorkspace();}catch(IllegalArgumentException error){JOptionPane.showMessageDialog(owner.root,error.getMessage(),"新建项目",JOptionPane.INFORMATION_MESSAGE);}}
    JMenu projectMenu(SessionLibrary.Entry entry){JMenu menu=new JMenu("添加至项目");if(entry==null)return menu;for(SessionLibrary.Project project:library.projects.values()){JRadioButtonMenuItem choice=new JRadioButtonMenuItem(project.name,entry.project.equals(project.id));choice.addActionListener(e->library.assign(entry,project.id));menu.add(choice);}if(!entry.project.isEmpty()){menu.addSeparator();Desktop.item(menu.getPopupMenu(),"从项目中移出",()->library.assign(entry,""));}menu.addSeparator();Desktop.item(menu.getPopupMenu(),"新建项目并添加…",()->{String name=JOptionPane.showInputDialog(owner.root,"项目名称");if(name==null)return;try{library.assign(entry,library.create(name).id);}catch(IllegalArgumentException error){owner.globalMessage(error.getMessage());}});return menu;}
    void projectRows(){
        JPanel heading=new JPanel(new BorderLayout());heading.setOpaque(false);heading.setAlignmentX(0);heading.setMaximumSize(new Dimension(Integer.MAX_VALUE,42));heading.setBorder(BorderFactory.createEmptyBorder(12,8,3,0));JLabel label=new JLabel("项目");label.setForeground(Desktop.MUTED);label.setFont(label.getFont().deriveFont(12f));heading.add(label);JButton add=Desktop.icon("add","新建项目",this::createProject);add.setName("sidebar-new-project");heading.add(add,BorderLayout.EAST);lists.add(heading);
        if(library.projects.isEmpty()){JButton empty=row("新建项目","open",false,this::createProject);empty.setName("sidebar-empty-projects");}
        for(SessionLibrary.Project project:library.projects.values()){
            java.util.List<SessionLibrary.Entry> entries=new java.util.ArrayList<>();for(SessionLibrary.Entry entry:library.sorted())if(entry.project.equals(project.id))entries.add(entry);
            JButton folder=row(project.name,"folder",false,()->{project.expanded=!project.expanded;library.revision++;signature="";refresh();owner.saveWorkspace();});folder.setName("sidebar-project");folder.setToolTipText(project.name+" · "+entries.size()+" 个会话 · 点击"+(project.expanded?"收起":"展开"));folder.putClientProperty("project.expanded",project.expanded);folder.setBorder(BorderFactory.createEmptyBorder(8,8,8,26));
            JPopupMenu menu=new JPopupMenu();Desktop.item(menu,"新建项目会话",()->newSession(project.id));Desktop.item(menu,"查看全部会话",()->showSearch(true,project.id));Desktop.item(menu,"重命名项目…",()->{String name=JOptionPane.showInputDialog(owner.root,"项目名称",project.name);if(name!=null)try{library.rename(project.id,name);signature="";refresh();owner.saveWorkspace();}catch(IllegalArgumentException error){owner.globalMessage(error.getMessage());}});Desktop.item(menu,"移除项目分组",()->{library.removeProject(project.id);signature="";refresh();owner.saveWorkspace();});folder.setComponentPopupMenu(menu);
            if(project.expanded){int count=0;for(SessionLibrary.Entry entry:entries){if(count++>=5)break;Component opened=library.open(entry.id);JButton child=row("    "+entry.title,opened==null?"history":"format",opened!=null&&owner.tabs.getSelectedComponent()==opened,()->library.activate(entry));child.setName("sidebar-project-session");JPopupMenu childMenu=opened==null?new JPopupMenu():sessionMenu(opened);if(opened==null)childMenu.add(projectMenu(entry));child.setComponentPopupMenu(childMenu);}if(entries.isEmpty()){JButton create=row("    新建会话","add",false,()->newSession(project.id));create.setName("sidebar-project-create");}if(entries.size()>5)row("    查看全部（"+entries.size()+"）","more",false,()->showSearch(true,project.id));}
        }
    }
    SessionHistory sessionHistory(){return new SessionHistory(this);}

}
