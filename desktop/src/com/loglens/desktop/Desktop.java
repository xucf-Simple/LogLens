package com.loglens.desktop;

import com.loglens.core.*;import com.loglens.core.Record;
import javax.swing.*;import javax.swing.event.*;import javax.swing.border.*;
import java.awt.*;import java.awt.event.*;import java.awt.image.BufferedImage;import javax.imageio.ImageIO;
import java.io.*;import java.net.URI;import java.nio.charset.StandardCharsets;import java.nio.file.*;
import java.util.*;import java.util.List;import java.util.concurrent.*;import java.util.prefs.Preferences;

public final class Desktop {
    static final String WINDOW_TITLE="";
    static Color BG=new Color(255,255,255),PANEL=new Color(246,247,249),TEXT=new Color(37,43,53),MUTED=new Color(112,125,144),BORDER=new Color(229,233,239),BLUE=new Color(57,119,232),RED=new Color(203,66,86);
    String themeId=AppTheme.DEFAULT_ID;
    LightWorkspace workspace;
    public final JPanel root=new JPanel(new BorderLayout());
    final SharedLogStore sharedLogs=new SharedLogStore();
    final DeviceCaptureHub deviceHub=new DeviceCaptureHub(this);
    long idleDomCompactMs=90_000L;
    final FormatViews formatViews=new FormatViews();final DeviceTools deviceTools=new DeviceTools(this);final ApplicationService applications=new ApplicationService(this);final Set<String> ignoredTags=new HashSet<>(),ignoredApps=new HashSet<>(),foldRules=new LinkedHashSet<>();
    final LogColors logColors=new LogColors();
    final Color[] levelColors={new Color(110,123,143),new Color(112,128,154),new Color(62,101,126),new Color(166,105,22),new Color(201,67,85),new Color(177,42,65)};
    int autoScrollRate;boolean historyCompletion,mruDefault;final JTabbedPane tabs=new SessionTabs();final List<Session> sessions=new ArrayList<>();
    final ExecutorService work=Executors.newCachedThreadPool(r->{Thread t=new Thread(r,"loglens-worker");t.setDaemon(true);return t;});
    final ExecutorService logFilterWork=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"loglens-filter");t.setDaemon(true);return t;});
    final javax.swing.Timer refreshTimer;
    final ScheduledExecutorService monitor=Executors.newScheduledThreadPool(2,r->{Thread t=new Thread(r,"loglens-monitor");t.setDaemon(true);return t;});
    final LogAiService logAi=new LogAiService();
    final IosBridge ios=new IosBridge();final Adb adb;final Preferences prefs=StoragePaths.preferences();
    final Set<String> clearingDevices=new HashSet<>();final List<Map<String,String>> recentSessions=new ArrayList<>();final List<String> history=new ArrayList<>();final Set<String> favorites=new LinkedHashSet<>();
    volatile List<DeviceInfo> available=new ArrayList<>(),androidDevices=new ArrayList<>(),iosDevices=new ArrayList<>();Session active;JFrame frame;int tabCount;final boolean qa;
    FeatureTourOverlay activeTour;
    boolean pendingFirstTour;
    static final int DEFAULT_CAPACITY=16*1024*1024,MAX_RECENT_SESSIONS=20;int capacity=DEFAULT_CAPACITY;String defaultQuery="";String sourceRoot="";final JLabel status=new JLabel("未连接设备");

    Desktop(boolean qa){this(qa,new Adb(Adb.bundled()));}
    Desktop(boolean qa,Adb adb){this.qa=qa;this.adb=adb;if(!qa){themeId=AppTheme.byId(prefs.get(AppTheme.PREF_KEY,AppTheme.DEFAULT_ID)).id;if(!themeId.equals(AppTheme.current().id))AppTheme.installLaf(AppTheme.byId(themeId));capacity=prefs.getInt("buffer",DEFAULT_CAPACITY);if(!prefs.getBoolean("historyBufferMigrated",false)){if(capacity==1048576){capacity=DEFAULT_CAPACITY;prefs.putInt("buffer",capacity);}prefs.putBoolean("historyBufferMigrated",true);}defaultQuery=prefs.get("defaultFilter","");sourceRoot=prefs.get("sourceRoot","");loadHistory();autoScrollRate=prefs.getInt("autoScrollRate",0);historyCompletion=prefs.getBoolean("historyCompletion",false);mruDefault=prefs.getBoolean("mruDefault",false);}
        tabs.setBackground(BG);tabs.setBorder(BorderFactory.createEmptyBorder());tabs.putClientProperty("JTabbedPane.showContentSeparator",false);root.setBackground(BG);root.setBorder(BorderFactory.createEmptyBorder());
        workspace=new LightWorkspace(this);root.add(workspace);
        status.setBorder(BorderFactory.createEmptyBorder(4,9,4,9));status.setForeground(MUTED);status.setVisible(false);
        tabs.addChangeListener(e->{Component c=tabs.getSelectedComponent();Session s=first(c);if(s!=null)activate(s);updateTabBorders();});
        tabs.addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){if(e.isPopupTrigger())tabMenu(e);}public void mouseReleased(MouseEvent e){if(e.isPopupTrigger())tabMenu(e);}});
        bind("control L","focus-filter",()->{if(active!=null)active.queryText.requestFocusInWindow();});bind("control F","find-log",()->{JsonWorkspace json=activeJsonWorkspace();if(json!=null)json.find();else if(active!=null)active.editor.showSearch(true);});bind("control T","new-tab",()->{JsonWorkspace json=activeJsonWorkspace();if(json!=null)json.newDocument("",null);else workspace.newSession("");});bind("control W","close-tab",()->{JsonWorkspace json=activeJsonWorkspace();if(json!=null){JsonWorkspace.Document doc=json.current();if(doc!=null)json.close(doc,true);}else closeTab(tabs.getSelectedComponent());});bind("control COMMA","open-settings",()->openSettings("appearance"));
        if(qa||!WorkspaceState.load(this))newTab();refreshTimer=new javax.swing.Timer(125,e->{for(Session s:new ArrayList<>(sessions))s.refresh();});refreshTimer.start();
        if(!qa){indexSources();work.submit(this::refreshDevices);work.submit(this::refreshIosDevices);monitor.scheduleWithFixedDelay(this::refreshDevices,3,3,TimeUnit.SECONDS);monitor.scheduleWithFixedDelay(this::refreshIosDevices,7,7,TimeUnit.SECONDS);monitor.scheduleWithFixedDelay(sharedLogs::maintain,30,30,TimeUnit.SECONDS);}
    }
    JsonWorkspace activeJsonWorkspace(){return workspace!=null&&workspace.network!=null&&workspace.network.isVisible()&&workspace.network.page.equals("jsoneditor")?workspace.network.jsonEditor:null;}
    static JPanel flow(){JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,2,1));p.setOpaque(false);return p;}
    static JButton icon(String kind,String tip,Runnable action){JButton b=new JButton(new StudioIcon(kind));b.setPreferredSize(new Dimension(24,24));b.setMaximumSize(new Dimension(26,26));b.setMinimumSize(new Dimension(24,24));b.setAlignmentX(.5f);b.setToolTipText(tip);b.setFocusable(false);b.setMargin(new Insets(2,2,2,2));b.setBorderPainted(false);b.setContentAreaFilled(false);b.addActionListener(e->action.run());b.addMouseListener(new MouseAdapter(){public void mouseEntered(MouseEvent e){b.setContentAreaFilled(true);}public void mouseExited(MouseEvent e){b.setContentAreaFilled(false);}});return b;}
    static JButton small(String label,String tip,Runnable action){JButton b=new JButton(label);b.setBorderPainted(false);b.setContentAreaFilled(false);b.setPreferredSize(new Dimension(30,28));b.setToolTipText(tip);b.setFocusable(false);b.setMargin(new Insets(1,3,1,3));b.addActionListener(e->action.run());return b;}
    static void changed(javax.swing.text.JTextComponent field,Runnable action){field.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){action.run();}public void removeUpdate(DocumentEvent e){action.run();}public void changedUpdate(DocumentEvent e){action.run();}});}
    static void item(JPopupMenu p,String label,Runnable action){JMenuItem i=new JMenuItem(label);i.addActionListener(e->action.run());p.add(i);}
    static void check(JPopupMenu p,String label,boolean selected,Runnable action){JCheckBoxMenuItem i=new JCheckBoxMenuItem(label,selected);i.addActionListener(e->action.run());p.add(i);}
    String pendingNotice="";
    void activate(Session s){active=s;if(s!=null){s.lastVisibleAt=System.currentTimeMillis();s.updateFavorite();if(s.themeStamp!=AppTheme.themeGeneration||s.themeDirty)syncSessionTheme(s);if(s.footer!=null&&!pendingNotice.isEmpty()){s.footer.notify(pendingNotice);pendingNotice="";}if(!s.closed&&s.editor.domHibernated){if(s.warmRows==null&&!s.filteredRows.isEmpty()){s.warmRows=new ArrayList<>(s.filteredRows);s.warmQuery=s.query;}else if(s.warmRows==null){s.dirty=true;}}if(!s.closed&&s.isShowing()&&(s.warmRows!=null||s.editor.pending!=null||s.editor.domHibernated))s.refresh(true);}if(workspace!=null)workspace.refresh();if(s!=null&&s.chrome!=null)s.chrome.updateTitle();}
    final javax.swing.Timer messageTimer=new javax.swing.Timer(12000,e->{status.setVisible(false);pendingNotice="";});
    void globalMessage(String text){status.setText(text);status.setToolTipText(text);status.setVisible(true);messageTimer.setRepeats(false);messageTimer.restart();if(workspace.network!=null&&workspace.network.isVisible()){workspace.network.status.setText(text);workspace.network.status.setToolTipText(text);}else if(active!=null&&sessions.contains(active)&&active.footer!=null)active.footer.notify(text);else pendingNotice=text;}
    Session first(Component c){if(c instanceof Session)return (Session)c;if(c instanceof Container)for(Component child:((Container)c).getComponents()){Session s=first(child);if(s!=null)return s;}return null;}
    void newTab(){Session s=new Session();sessions.add(s);tabs.addTab(tabCount++==0?"日志":"日志 "+tabCount,s);tabs.setSelectedComponent(s);activate(s);installTabHeader(tabs.getSelectedIndex());}
    void openFavorite(String value){
        if(value==null||value.trim().isEmpty())return;Session source=active;
        for(Session candidate:sessions){boolean sameSource=source==null||candidate.file==source.file&&(source.file?candidate.filePath.equals(source.filePath):candidate.serial.equals(source.serial));
            if(candidate.closed||!sameSource||!candidate.queryText.getText().equals(value))continue;
            for(int i=0;i<tabs.getTabCount();i++){Component content=tabs.getComponentAt(i);if(content==candidate||content instanceof Container&&SwingUtilities.isDescendingFrom(candidate,(Container)content)){tabs.setSelectedIndex(i);activate(candidate);candidate.queryText.requestFocusInWindow();remember(value);saveWorkspace();return;}}
        }
        newTab();Session next=active;
        if(source!=null){
            next.updating=true;DeviceInfo selected=(DeviceInfo)source.device.getSelectedItem();next.device.removeAllItems();for(DeviceInfo device:available)next.device.addItem(device);if(selected!=null){if(!available.contains(selected))next.device.addItem(selected);next.device.setSelectedItem(selected);}next.updating=false;
            next.serial=source.serial;next.cacheDevice=source.cacheDevice;next.captureStarted=source.captureStarted;next.file=source.file;next.filePath=source.filePath;next.fileName=source.fileName;next.sourceDevice=new LinkedHashMap<>(source.sourceDevice);next.mine=new HashSet<>(source.mine);next.names=new HashMap<>(source.names);next.packages=new HashSet<>(source.packages);next.api=source.api;next.recordSupported=source.recordSupported;next.protoDisabled=source.protoDisabled;
            next.editor.format.restore(source.editor.format.data());next.editor.setWrap(source.editor.wrap);next.chrome.showDetails=source.chrome.showDetails;next.mapping=source.mapping;if(next.mapping!=null)next.editor.rewrite=next.mapping::rewrite;
            next.applications.selected=source.applications.selected;next.applications.selectedDevice=source.applications.selectedDevice;
            for(Record row:source.buffer.snapshot()){sharedLogs.retain(row,next.sharingOwner);next.buffer.add(row);}next.wanted=!source.file&&source.wanted;next.paused=source.paused;if(next.paused){next.pause.setIcon(new StudioIcon("play"));next.pause.setToolTipText("继续采集");}
        }
        next.queryText.setText(value);next.queryText.discardUndo();next.filter();tabs.setTitleAt(tabs.getSelectedIndex(),value);installTabHeader(tabs.getSelectedIndex());if(source!=null)next.setDisplayLimit(source.displayLimit);
        DeviceInfo selected=(DeviceInfo)next.device.getSelectedItem();if(!qa&&!next.file&&!next.paused&&selected!=null&&selected.online)next.begin(false);
        remember(value);saveWorkspace();workspace.refresh();
    }
    void installTabHeader(int index){tabs.setTabComponentAt(index,null);if(workspace!=null)workspace.refresh();Session s=first(tabs.getComponentAt(index));if(s!=null&&s.chrome!=null)s.chrome.updateTitle();}
    void updateTabBorders(){for(int i=0;i<tabs.getTabCount();i++)if(tabs.getTabComponentAt(i)!=null)tabs.setTabComponentAt(i,null);}
    void optionsMenu(Component anchor){JPopupMenu menu=new JPopupMenu();item(menu,"快捷键",this::shortcuts);item(menu,"自动滚动速度",()->scrollSpeedMenu(anchor));item(menu,"日志设置",this::settings);item(menu,"数据存储",()->StoragePaths.show(this));item(menu,"颜色与字体",this::colorSettings);item(menu,"无线连接设备",this::wireless);item(menu,"导入日志",this::openFile);item(menu,"保存工作区",this::saveWorkspace);item(menu,"编辑折叠规则",()->{JTextArea text=new JTextArea(String.join("\n",foldRules),8,50);if(JOptionPane.showConfirmDialog(frame,new JScrollPane(text),"日志折叠规则",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){foldRules.clear();for(String rule:text.getText().split("\n"))if(!rule.isEmpty())foldRules.add(rule);refreshAll();saveWorkspace();}});menu.show(anchor,0,anchor.getHeight());}
    void closeTab(Component content){if(removeTab(content,true)){workspace.refresh();saveWorkspace();}}
    void deleteTab(Component content){if(removeTab(content,false)){workspace.refresh();saveWorkspace();}}
    void clearAllSessions(){
        List<Component> all=new ArrayList<>();
        for(int i=0;i<tabs.getTabCount();i++)all.add(tabs.getComponentAt(i));
        for(Component c:all){
            workspace.library.closing(c,false);
            for(Session s:new ArrayList<>(sessions))if(s==c||SwingUtilities.isDescendingFrom(s,(Container)c)){
                s.closed=true;s.queryDebounce.stop();sharedLogs.release(s.sharingOwner);
                if(s.footer!=null)s.footer.dispose();if(s.chrome!=null)s.chrome.dispose();
                s.editor.disposeQueue();s.halt(false);sessions.remove(s);
            }
        }
        tabs.removeAll();
        recentSessions.clear();
        workspace.sessionSlots.visible.clear();
        workspace.library.entries.clear();
        workspace.library.revision++;
        tabCount=0;
        newTab();
        workspace.signature="";
        workspace.refresh();
        saveWorkspace();
    }
    boolean removeTab(Component content,boolean rememberClosed){int index=tabs.indexOfComponent(content);if(index<0)return false;Session closing=first(content);workspace.library.closing(content,rememberClosed);if(rememberClosed&&closing!=null){Map<String,String> saved=new LinkedHashMap<>();saved.put("title",tabs.getTitleAt(index));saved.put("query",closing.queryText.getText());saved.put("file",closing.filePath);saved.put("sessionId",workspace.library.id(content));recentSessions.remove(saved);recentSessions.add(0,saved);while(recentSessions.size()>MAX_RECENT_SESSIONS)recentSessions.remove(recentSessions.size()-1);}for(Session s:new ArrayList<>(sessions))if(s==content||SwingUtilities.isDescendingFrom(s,(Container)content)){s.closed=true;s.queryDebounce.stop();sharedLogs.release(s.sharingOwner);if(s.footer!=null)s.footer.dispose();if(s.chrome!=null)s.chrome.dispose();s.editor.disposeQueue();s.halt(false);sessions.remove(s);}tabs.remove(index);if(tabs.getTabCount()==0)newTab();return true;}
    void reopen(Map<String,String> saved){SessionLibrary.Entry known=workspace.library.entries.get(saved.get("sessionId"));if(known!=null){workspace.library.activate(known);return;}newTab();tabs.setTitleAt(tabs.getSelectedIndex(),saved.get("title"));installTabHeader(tabs.getSelectedIndex());active.queryText.setText(saved.get("query"));active.queryText.discardUndo();String path=saved.get("file");if(path!=null&&!path.isEmpty())active.loadFile(Paths.get(path),false);saveWorkspace();workspace.refresh();}
    void tabMenu(MouseEvent e){int i=tabs.indexAtLocation(e.getX(),e.getY());if(i<0)return;Component content=tabs.getComponentAt(i);JPopupMenu menu=new JPopupMenu();item(menu,"新建标签页",this::newTab);item(menu,"重命名",()->{String name=JOptionPane.showInputDialog(frame,"标签页名称",tabs.getTitleAt(i));if(name!=null&&!name.trim().isEmpty()){tabs.setTitleAt(i,name);installTabHeader(i);}});item(menu,"向左移动",()->moveTab(content,-1));item(menu,"向右移动",()->moveTab(content,1));item(menu,"关闭",()->closeTab(content));menu.show(tabs,e.getX(),e.getY());}
    void moveTab(Component content,int delta){int old=tabs.indexOfComponent(content),index=old+delta;if(index<0||index>=tabs.getTabCount())return;String title=tabs.getTitleAt(old);workspace.sessionSlots.visible.clear();tabs.remove(old);tabs.insertTab(title,null,content,null,index);workspace.sessionSlots.visible.clear();installTabHeader(index);tabs.setSelectedComponent(content);}
    void split(Session session,int orientation){Session next=new Session();next.platformPreference=session.platformPreference;sessions.add(next);next.queryText.setText(session.queryText.getText());next.queryText.discardUndo();next.mine=new HashSet<>(session.mine);next.setDisplayLimit(session.displayLimit);next.filter();DeviceInfo selected=(DeviceInfo)session.device.getSelectedItem();if(selected!=null)next.device.setSelectedItem(selected);
        Container parent=session.getParent();int index=tabs.indexOfComponent(session);JSplitPane split=new JSplitPane(orientation);split.setBorder(BorderFactory.createEmptyBorder());split.setDividerSize(5);split.setResizeWeight(.5);split.setContinuousLayout(true);
        if(index>=0){String title=tabs.getTitleAt(index);workspace.library.transfer(session,split);tabs.setComponentAt(index,split);tabs.setTitleAt(index,title);installTabHeader(index);}else if(parent instanceof JSplitPane){JSplitPane p=(JSplitPane)parent;if(p.getLeftComponent()==session)p.setLeftComponent(split);else p.setRightComponent(split);}
        else throw new IllegalStateException("无法识别分屏容器");
        split.setLeftComponent(session);session.setVisible(true);split.setRightComponent(next);next.setVisible(true);SwingUtilities.invokeLater(()->split.setDividerLocation(.5));activate(next);if(selected!=null&&selected.online&&!qa)next.begin(false);
    }
    void closeSplit(Session session){Container parent=session.getParent();if(!(parent instanceof JSplitPane)){closeTab(session);return;}JSplitPane split=(JSplitPane)parent;Component sibling=split.getLeftComponent()==session?split.getRightComponent():split.getLeftComponent();Container grand=split.getParent();int index=tabs.indexOfComponent(split);split.setLeftComponent(null);split.setRightComponent(null);if(index>=0){workspace.library.transfer(split,sibling);tabs.setComponentAt(index,sibling);installTabHeader(index);}else if(grand instanceof JSplitPane){JSplitPane p=(JSplitPane)grand;if(p.getLeftComponent()==split)p.setLeftComponent(sibling);else p.setRightComponent(sibling);}session.closed=true;session.queryDebounce.stop();sharedLogs.release(session.sharingOwner);if(session.footer!=null)session.footer.dispose();if(session.chrome!=null)session.chrome.dispose();session.editor.disposeQueue();session.halt(false);sessions.remove(session);activate(first(sibling));}
    void shortcuts(){JTextArea text=new JTextArea("Ctrl+,    打开设置中心（外观主题与日志设置）\nCtrl+F    查找当前日志\nCtrl+L    聚焦筛选条件\nCtrl+Z    撤销筛选编辑\nCtrl+Y / Ctrl+Shift+Z    重做筛选编辑\nShift+滚轮    缓动横向查看日志\nCtrl+End  返回最新日志并继续跟随\nCtrl+T    新建标签页\nCtrl+W    关闭当前标签页\nF3 / Shift+F3    下一个 / 上一个匹配\nAlt+Enter / Space    展开或收起当前日志详情\nEnter    在日志末尾插入空白分隔行\nEsc    关闭查找或详情\n\n滚轮向上：固定阅读位置，日志继续采集。\n双击日志：打开底部日志详情（展开后单击或 ↑/↓ 联动切换）。");text.setEditable(false);text.setOpaque(false);JOptionPane.showMessageDialog(frame,text,"快捷键与操作",JOptionPane.PLAIN_MESSAGE);}
    void bind(String key,String name,Runnable action){
        KeyStroke stroke=KeyStroke.getKeyStroke(key);
        root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(stroke,name);
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke,name);
        root.getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){action.run();}});
    }
    private KeyEventDispatcher globalKeyDispatcher;
    void installGlobalShortcuts(){
        if(qa||globalKeyDispatcher!=null)return;
        globalKeyDispatcher=e->{
            if(e.getID()!=KeyEvent.KEY_PRESSED||e.isConsumed()||e.isAltDown())return false;
            Window activeWindow=KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
            boolean inMainFrame=frame!=null&&activeWindow==frame;
            boolean inSearchDialog=workspace!=null&&workspace.searchPanel!=null&&workspace.searchPanel.dialog!=null&&activeWindow==workspace.searchPanel.dialog;
            if(!inMainFrame&&!inSearchDialog)return false;
            boolean primary=Platform.windows()?(e.isControlDown()&&!e.isMetaDown()):(e.isMetaDown()&&!e.isControlDown());
            if(!primary)return false;
            int code=e.getKeyCode();
            boolean isGlobalSearchF=e.isShiftDown()&&code==KeyEvent.VK_F;
            boolean isGlobalSearchK=!e.isShiftDown()&&code==KeyEvent.VK_K;
            if(!isGlobalSearchF&&!isGlobalSearchK)return false;
            Component focus=KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if(focus!=null&&SwingUtilities.getAncestorOfClass(TerminalWorkspace.class,focus)!=null)return false;
            if(isGlobalSearchK&&focus!=null&&SwingUtilities.getAncestorOfClass(RichNotesWorkspace.class,focus)!=null)return false;
            if(workspace!=null){
                workspace.showSearch(false,null);
                return true;
            }
            return false;
        };
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(globalKeyDispatcher);
    }
    void uninstallGlobalShortcuts(){
        if(globalKeyDispatcher!=null){
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(globalKeyDispatcher);
            globalKeyDispatcher=null;
        }
    }
    void remember(String value){if(value.trim().isEmpty())return;history.remove(value);history.add(0,value);int ordinary=0;Iterator<String> items=history.iterator();while(items.hasNext()){String q=items.next();if(!favorites.contains(q)&&!q.contains("name:")&&++ordinary>20)items.remove();}persistHistory();}
    void loadHistory(){try{Object h=Json.read(prefs.get("history","[]"));for(Object x:(List<?>)h)history.add(x.toString());Object f=Json.read(prefs.get("favorites","[]"));for(Object x:(List<?>)f)favorites.add(x.toString());}catch(Exception ignored){}}
    void persistHistory(){if(qa)return;try{String h=Json.write(history),f=Json.write(favorites);if(h.length()<8000)prefs.put("history",h);if(f.length()<8000)prefs.put("favorites",f);}catch(Exception ignored){}}
    void history(Session session,JButton anchor){JPopupMenu p=new JPopupMenu();item(p,favorites.contains(session.queryText.getText())?"取消收藏":"收藏当前筛选",()->{String q=session.queryText.getText();if(!favorites.remove(q)&&!q.trim().isEmpty())favorites.add(q);remember(q);syncFavorites();saveWorkspace();});p.addSeparator();for(String q:favorites)item(p,"★  "+q,()->session.queryText.setText(q));if(!favorites.isEmpty())p.addSeparator();for(String q:history)if(!favorites.contains(q))item(p,q,()->session.queryText.setText(q));if(history.isEmpty())item(p,"暂无筛选历史",()->{});p.show(anchor,0,anchor.getHeight());}
    void openSettings(String section){
        if(workspace!=null){
            workspace.showNetwork("settings");
            if(section!=null&&workspace.network!=null&&workspace.network.settingsPage!=null){
                workspace.network.settingsPage.selectSection(section);
            }
            return;
        }
        settings();
    }
    void openOnboarding(boolean firstLaunch){
        openSettings("onboarding");
        if(workspace!=null&&workspace.network!=null&&workspace.network.settingsPage!=null){
            workspace.network.settingsPage.onboardingPanel.setFirstLaunchMode(firstLaunch);
            workspace.network.settingsPage.syncLayoutMode();
            workspace.network.settingsPage.refresh();
        }
    }
    FeatureTourOverlay startFeatureTour(Runnable onFinish){
        return FeatureTourOverlay.start(this, onFinish);
    }
    void applyTheme(AppTheme.Spec spec){applyTheme(spec,true);}
    void applyTheme(AppTheme.Spec spec,boolean includeHidden){
        root.setBackground(BG);
        tabs.setBackground(BG);
        status.setForeground(MUTED);
        if(workspace!=null)workspace.applyTheme(includeHidden);
        boolean logsVisible=workspace==null||workspace.network==null||!workspace.network.isVisible();
        for(Session s:new ArrayList<>(sessions)){
            if(includeHidden||(logsVisible&&s.isShowing())){
                s.applyTheme(true);
            }else{
                s.themeDirty=true;
                s.editor.attributeCache.clear();
                s.editor.presentation=null;
            }
        }
        root.revalidate();
        root.repaint();
    }
    void syncHiddenThemes(AppTheme.Spec spec,int gen){
        if(gen!=AppTheme.themeGeneration)return;
        if(workspace!=null&&workspace.network!=null){
            workspace.network.applyTheme(true);
        }
        for(Session s:new ArrayList<>(sessions)){
            if(gen!=AppTheme.themeGeneration)return;
            if(!s.closed&&s.themeStamp!=gen){
                AppTheme.updateSubtreeUI(s);
                s.applyTheme(false);
            }
        }
    }
    void syncSessionTheme(Session s){
        if(s==null||s.closed)return;
        if(s.themeStamp!=AppTheme.themeGeneration){
            AppTheme.updateSubtreeUI(s);
        }
        s.applyTheme(true);
    }
    void settings(){
        if(workspace!=null){openSettings("logs");return;}
        JPanel p=new JPanel(new GridLayout(0,2,12,10));JSpinner cap=new JSpinner(new SpinnerNumberModel(Math.max(1,capacity/1024),1,102400,1));JTextField filter=new JTextField(defaultQuery),src=new JTextField(sourceRoot);p.add(new JLabel("日志缓存容量（KB）"));p.add(cap);p.add(new JLabel("新标签页的默认筛选条件"));p.add(filter);p.add(new JLabel("堆栈源码所在目录"));p.add(src);JCheckBox completion=new JCheckBox("自动补全中包含历史筛选条件",historyCompletion),mru=new JCheckBox("默认使用最近一次筛选条件",mruDefault);p.add(completion);p.add(mru);JTextArea tags=new JTextArea(String.join("\n",ignoredTags),3,24),applications=new JTextArea(String.join("\n",ignoredApps),3,24);p.add(new JLabel("忽略的标签（每行一个）"));p.add(new JScrollPane(tags));p.add(new JLabel("忽略的应用包名（每行一个）"));p.add(new JScrollPane(applications));JLabel hint=new JLabel("容量设置立即应用到所有已打开的标签页。");hint.setForeground(MUTED);p.add(hint);p.add(ToolLayout.action("数据存储…",()->StoragePaths.show(this)));if(JOptionPane.showConfirmDialog(frame,p,"日志设置",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION){workspace.toolActivity.add("settings","保存日志设置","完成");resizeBuffers((Integer)cap.getValue()*1024);defaultQuery=filter.getText();sourceRoot=src.getText();indexSources();ignoredTags.clear();for(String value:tags.getText().split("\\r?\\n"))if(!value.isEmpty())ignoredTags.add(value);ignoredApps.clear();for(String value:applications.getText().split("\\r?\\n"))if(!value.isEmpty())ignoredApps.add(value);refreshAll();historyCompletion=completion.isSelected();mruDefault=mru.isSelected();prefs.putBoolean("historyCompletion",historyCompletion);prefs.putBoolean("mruDefault",mruDefault);prefs.putInt("buffer",capacity);prefs.put("defaultFilter",defaultQuery);prefs.put("sourceRoot",sourceRoot);}}
    void scrollSpeedMenu(Component anchor){JPopupMenu menu=new JPopupMenu();for(int rate:new int[]{0,1,2,5,10,20,40,80})check(menu,rate==0?"即时":rate+" 行/秒",autoScrollRate==rate,()->setScrollSpeed(rate));menu.show(anchor,0,anchor.getHeight());}
    void setScrollSpeed(int value){autoScrollRate=value;if(!qa)prefs.putInt("autoScrollRate",value);for(Session session:sessions){session.editor.setAutoScrollRate(value);session.speed.setText(value==0?"速度：即时":"速度："+value+" 行/秒");}}
    void resizeBuffers(int value){capacity=value;for(Session session:sessions){session.buffer.setLimit(value);session.force=true;session.dirty=true;}}
    void openFile(){JFileChooser c=new JFileChooser();if(c.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return;openArchiveFile(c.getSelectedFile());}
    void openArchiveFile(File file){if(file==null)return;work.submit(()->{try(InputStream in=new FileInputStream(file)){LogArchive archive=LogArchive.read(in);SwingUtilities.invokeLater(()->{newTab();Session s=active;s.halt(false);s.file=true;s.filePath=file.getAbsolutePath();s.fileName=file.getName();s.mine=archive.mine;s.sourceDevice=archive.device;s.editor.clearBlankLines();s.buffer.clear();for(Record r:archive.records)s.buffer.add(r);s.queryText.setText(archive.filter);s.updating=true;s.device.removeAllItems();s.device.addItem(DeviceInfo.file(file.getName()));s.updating=false;s.filter();s.force=true;s.dirty=true;s.message("文件："+file.getName());});}catch(Exception e){SwingUtilities.invokeLater(()->JOptionPane.showMessageDialog(frame,e.getMessage(),"无法打开日志文件",JOptionPane.ERROR_MESSAGE));}});}
    void saveFile(Session s){remember(s.queryText.getText());JFileChooser c=new JFileChooser(StoragePaths.exports().toFile());c.setSelectedFile(new File("日志-"+System.currentTimeMillis()+".json"));if(c.showSaveDialog(frame)!=JFileChooser.APPROVE_OPTION)return;File f=c.getSelectedFile();if(f.exists()&&JOptionPane.showConfirmDialog(frame,"是否覆盖文件："+f.getName()+"?","保存",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        LogArchive archive=new LogArchive(s.buffer.snapshot(),s.queryText.getText(),new HashSet<>(s.mine),new LinkedHashMap<>(s.sourceDevice));work.submit(()->{try(OutputStream out=new FileOutputStream(f)){archive.write(out);s.message("已保存全部 "+archive.records.size()+" 条缓存日志："+f.getName());}catch(Exception e){s.message("保存失败："+e.getMessage());}});}
    void refreshDevices(){if(qa)return;try{String output=adb.exec("devices","-l");List<DeviceInfo> result=new ArrayList<>();for(String line:output.split("\\r?\\n")){if(line.trim().isEmpty()||line.startsWith("List ")||line.startsWith("*"))continue;String[] words=line.trim().split("\\s+");if(words.length<2)continue;String model=words[0];for(String word:words)if(word.startsWith("model:"))model=word.substring(6).replace('_',' ');result.add(new DeviceInfo(words[0],model,words[1].equals("device"),words[1]));}androidDevices=result;publishDevices();}catch(Exception e){SwingUtilities.invokeLater(()->globalMessage("ADB: "+e.getMessage()));}}
    void refreshIosDevices(){if(qa)return;iosDevices=ios.devices();publishDevices();}
    void publishDevices(){List<DeviceInfo> next=new ArrayList<>(androidDevices);next.addAll(iosDevices);SwingUtilities.invokeLater(()->{available=next;for(Session session:new ArrayList<>(sessions))session.devices(next);if(workspace!=null)workspace.refresh();});}
    void chooseDevice(DeviceInfo target){for(Session session:sessions)if(session.serial.equals(target.serial)&&!session.file){for(int i=0;i<tabs.getTabCount();i++){Component panel=tabs.getComponentAt(i);if(panel==session||panel instanceof Container&&SwingUtilities.isDescendingFrom(session,(Container)panel)){tabs.setSelectedIndex(i);break;}}activate(session);session.queryText.requestFocusInWindow();return;}if(active==null||!active.serial.isEmpty()||active.buffer.size()>0||active.file)newTab();Session session=active;session.platformPreference=target.ios()?"iPhone/iPad":"Android";session.updating=true;boolean found=false;for(int i=0;i<session.device.getItemCount();i++)if(session.device.getItemAt(i).equals(target))found=true;if(!found)session.device.addItem(target);session.device.setSelectedItem(target);session.updating=false;tabs.setTitleAt(tabs.getSelectedIndex(),(target.ios()?"iOS · ":"Android · ")+target.label);installTabHeader(tabs.getSelectedIndex());session.serial=target.serial;session.wanted=true;if(target.online)session.begin(true);else session.message("设备离线，连接后将自动采集："+target.label);saveWorkspace();}
    void chooseDevice(Session session,DeviceInfo target){if(session==null||session.closed){chooseDevice(target);return;}session.platformPreference=target.ios()?"iPhone/iPad":"Android";session.updating=true;boolean found=false;for(int i=0;i<session.device.getItemCount();i++)if(session.device.getItemAt(i).serial.equals(target.serial)){found=true;break;}if(!found)session.device.addItem(target);session.device.setSelectedItem(target);session.updating=false;session.switchDevice(target);}
    void iosHelp(){JTextArea text=new JTextArea("iPhone / iPad 日志连接\n\n"+ios.diagnostic+"\n\n1. 在 Windows 安装 Apple Devices（苹果设备）及其设备驱动。\n2. 使用支持数据传输的 USB 线连接设备，解锁并选择“信任此电脑”。\n3. 在左侧 iPhone / iPad 分组或右上设备下拉框选择设备。\n\n优先使用结构化日志；服务不支持时尝试传统日志。\n可用范围取决于设备系统、授权和 App 实际输出；<private> 内容保持原样。\n未实测的 iOS 版本不会标为已验证。\n系统日志里没有输出的埋点无法直接获取。\n\n首次接入请优先使用 USB；本版不自动配置无线配对、开发者模式或隧道。");text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);text.setBackground(BG);JScrollPane scroll=new JScrollPane(text);scroll.setPreferredSize(new Dimension(620,400));JOptionPane.showMessageDialog(frame,scroll,"iPhone / iPad 连接说明",JOptionPane.INFORMATION_MESSAGE);}
    void wireless(){String[] options={"连接","使用配对码配对","取消"};int choice=JOptionPane.showOptionDialog(frame,"Android 11 及以上：配对端口与连接端口不同，请使用手机无线调试页面上的对应端口。","无线连接设备",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,options,options[0]);if(choice<0||choice==2)return;String endpoint=JOptionPane.showInputDialog(frame,"设备地址（IP:端口）");if(endpoint==null)return;if(!endpoint.matches("[a-zA-Z0-9.\\-]+:[0-9]{1,5}")){globalMessage("设备地址格式不正确");return;}String code=choice==1?JOptionPane.showInputDialog(frame,"请输入手机显示的 6 位配对码"):null;if(choice==1&&(code==null||!code.matches("[0-9]{6}")))return;work.submit(()->{try{String value=choice==1?adb.exec("pair",endpoint,code):adb.exec("connect",endpoint);SwingUtilities.invokeLater(()->globalMessage(value));refreshDevices();}catch(Exception e){SwingUtilities.invokeLater(()->globalMessage(e.getMessage()));}});}
    void openLink(String value){try{if(value.startsWith("http")){java.awt.Desktop.getDesktop().browse(new URI(value));return;}SourceLinks location=SourceLinks.parse(value);if(sourceRoot.isEmpty()){JOptionPane.showMessageDialog(frame,"请先在日志设置中配置源码目录，以打开："+value);return;}work.submit(()->{try{Path path=location.resolve(this);if(path==null)throw new IOException("找不到源码文件："+location.file);String content=new String(Files.readAllBytes(path),StandardCharsets.UTF_8);SwingUtilities.invokeLater(()->{JTextArea area=new JTextArea(content);area.setFont(new Font("JetBrains Mono",0,14));area.setEditable(false);JScrollPane scroll=new JScrollPane(area);scroll.setPreferredSize(new Dimension(960,600));try{int row=Math.min(location.line-1,area.getLineCount()-1),from=area.getLineStartOffset(row),end=area.getLineEndOffset(row);area.setCaretPosition(Math.min(end-1,from+location.column-1));}catch(Exception ignored){}JOptionPane.showMessageDialog(frame,scroll,path+":"+location.line+":"+location.column,JOptionPane.PLAIN_MESSAGE);});}catch(Exception e){SwingUtilities.invokeLater(()->JOptionPane.showMessageDialog(frame,e.getMessage()));}});}catch(Exception e){globalMessage(e.getMessage());}}

    static final class DeviceInfo {
        final String serial,label,state;final boolean online; boolean ios(){return serial.startsWith("ios:");}
        DeviceInfo(String serial,String label,boolean online,String state){this.serial=serial;this.label=label;this.online=online;this.state=state;}
        static DeviceInfo file(String name){return new DeviceInfo("file",name,false,"file");}
        public String toString(){return state.equals("file")?"文件："+label:(ios()?"[iOS] ":"[Android] ")+label+" ("+(ios()?serial.substring(4):serial)+")"+(online?"":" ["+ChineseUi.state(state)+"]");}
        public boolean equals(Object o){return o instanceof DeviceInfo&&serial.equals(((DeviceInfo)o).serial);}public int hashCode(){return serial.hashCode();}
    }

    final class Session extends JPanel {
        final DiagnosticEvents diagnosticEvents=new DiagnosticEvents();
        int themeStamp=AppTheme.themeGeneration;
        boolean themeDirty=false;
        LightSession chrome; ApplicationBar applications; CompactFooter footer; Desktop getOwner(){return Desktop.this;}
        final long sharingOwner=sharedLogs.register();
        final LogBuffer buffer=new LogBuffer(capacity);final LogEditor editor=new LogEditor();
        final JComboBox<DeviceInfo> device=new DeviceComboBox();final DeviceRenderer deviceRenderer=new DeviceRenderer();final UndoField queryText=new UndoField();final JLabel state=new JLabel("请选择设备以查看日志"),count=new JLabel("0 条日志"),displayMode=new JLabel("跟随最新日志");boolean synchronousRendering=qa,iosLegacy;int matchedCount;
        final JButton pause,follow,format;JButton historyButton,favoriteButton;JPopupMenu historyPopup;final JButton latest=new JButton("返回最新");JButton speed,range;SessionHeader head;int displayLimit;boolean wasFollowing=true;JButton clearButton,restartButton,previousButton,nextButton,wrapButton,screenshotButton,recordButton;
        volatile Process process;volatile long generation;volatile boolean dirty=true;boolean force=true,paused,wanted,connecting,updating,file,closed,protoDisabled;String serial="",fileName="",cacheDevice="",platformPreference="";volatile boolean captureStarted;
        volatile Map<Integer,String[]> names=new HashMap<>();volatile Set<String> packages=new HashSet<>();Set<String> mine=new HashSet<>();Map<String,Object> sourceDevice=new LinkedHashMap<>();Query query=Query.compile(""),resultQuery;
        String renderedQuery="";long lastAgeRefresh;int api;volatile Set<Integer> jdwp=new HashSet<>();boolean recordSupported;String filePath="";ProguardSupport mapping;JPopupMenu mappingPopup;javax.swing.Timer mappingOpenTimer,mappingHideTimer;
        Session(){super(new BorderLayout());setBackground(BG);setMinimumSize(new Dimension(350,180));
            formatViews.select(editor.format,formatViews.defaultStyle);editor.owner=Desktop.this;editor.setAutoScrollRate(autoScrollRate);editor.foldRules=foldRules;
            device.setPreferredSize(new Dimension(394,30));device.setFont(new Font("Microsoft YaHei UI",0,12));device.setToolTipText("选择设备；请先开启手机 USB 调试并允许此电脑连接");device.setRenderer(deviceRenderer);
            SearchSurface field=new SearchSurface();historyButton=icon("filter","历史筛选与收藏 · Alt+↓",()->showHistory(historyButton));historyButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));field.add(historyButton,BorderLayout.WEST);SearchSurface.styleInput(queryText,"筛选包名、标签或内容 · Ctrl+L");queryText.setFont(new Font("Microsoft YaHei UI",0,13));queryText.setToolTipText("tag:foo level:WARN · 按 Ctrl+Space 查看补全");field.add(queryText);
            JPanel queryTools=flow();queryTools.add(icon("close","清空筛选条件",()->{queryText.setText("");filterImmediate();}));favoriteButton=icon("star","收藏当前筛选",()->toggleFavorite(queryText.getText()));favoriteButton.setName("filter-favorite");queryTools.add(favoriteButton);field.add(queryTools,BorderLayout.EAST);JButton help=icon("help","筛选语法说明",()->queryHelp());help.setPreferredSize(new Dimension(15,24));speed=small(autoScrollRate==0?"速度：即时":"速度："+autoScrollRate+" 行/秒","新日志自动滚动速度",()->scrollSpeedMenu(speed));speed.setPreferredSize(new Dimension(125,26));range=small("显示：全部","仅限制当前显示；按日志记录计数，多行堆栈完整保留",()->rangeMenu(range));range.setPreferredSize(new Dimension(136,26));JPanel right=flow();right.add(range);right.add(speed);right.add(icon("search","查找日志 · Ctrl+F",()->editor.showSearch(true)));right.add(help);head=new SessionHeader(device,field,right);add(head,BorderLayout.NORTH);
            queryText.addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){if(e.isPopupTrigger())showHistory();}public void mouseReleased(MouseEvent e){if(e.isPopupTrigger())showHistory();}});queryText.getInputMap().put(KeyStroke.getKeyStroke("alt DOWN"),"history");queryText.getActionMap().put("history",new AbstractAction(){public void actionPerformed(ActionEvent e){showHistory();}});
            JPanel toolbar=new JPanel();toolbar.setLayout(new BoxLayout(toolbar,BoxLayout.Y_AXIS));toolbar.setBackground(BG);toolbar.setBorder(new CompoundBorder(new MatteBorder(0,0,0,1,new Color(43,45,47)),new EmptyBorder(4,4,0,4)));toolbar.setPreferredSize(new Dimension(34,500));
            clearButton=icon("clear","清空日志",()->clear());toolbar.add(clearButton);
            pause=icon("pause","暂停采集",()->togglePause());toolbar.add(pause);restartButton=icon("restart","重新连接并继续采集／重新加载文件",()->{if(file)loadFile(Paths.get(filePath),false);else begin(false);});toolbar.add(restartButton);
            follow=icon("end","返回最新日志并继续跟随",()->editor.end());toolbar.add(follow);
            previousButton=icon("previous","上一处堆栈源码位置",()->editor.stackOccurrence(-1));nextButton=icon("next","下一处堆栈源码位置",()->editor.stackOccurrence(1));toolbar.add(previousButton);toolbar.add(nextButton);wrapButton=icon("wrap","自动换行",()->toggleWrap());toolbar.add(wrapButton);toolbar.add(separator());
            toolbar.add(icon("import","从文件导入日志",()->openFile()));toolbar.add(icon("export","导出缓存日志",()->saveFile(this)));toolbar.add(separator());
            final JButton[] fmt=new JButton[1];fmt[0]=icon("format","日志显示格式",()->formatMenu(fmt[0]));format=fmt[0];toolbar.add(format);toolbar.add(separator());
            final JButton[] spl=new JButton[1];spl[0]=icon("split","分屏显示",()->{JPopupMenu m=new JPopupMenu();item(m,"左右分屏",()->split(this,JSplitPane.HORIZONTAL_SPLIT));item(m,"上下分屏",()->split(this,JSplitPane.VERTICAL_SPLIT));item(m,"关闭",()->closeSplit(this));m.show(spl[0],0,spl[0].getHeight());});toolbar.add(spl[0]);final JButton[] mapButton=new JButton[1];mapButton[0]=icon("proguard","加载混淆映射，还原堆栈",()->showMappingOptions(mapButton[0]));installMappingHover(mapButton[0]);toolbar.add(mapButton[0]);toolbar.add(separator());screenshotButton=icon("screenshot","截取设备屏幕",()->{workspace.toolActivity.add("logs","截图","已触发");deviceTools.screenshot(this);});recordButton=icon("record","录制设备屏幕",()->{workspace.toolActivity.add("logs","录屏","已触发");deviceTools.record(this);});toolbar.add(screenshotButton);toolbar.add(recordButton);
            applications=new ApplicationBar(this);head.applications=applications;head.add(applications);chrome=new LightSession(this,toolbar,spl[0]);add(chrome);
            state.setForeground(MUTED);count.setForeground(MUTED);state.setVisible(false);displayMode.setForeground(MUTED);
            latest.setToolTipText("跳到末尾并继续跟随 · Ctrl+End");latest.setFont(new Font("Microsoft YaHei UI",0,12));latest.setMargin(new Insets(2,8,2,8));latest.addActionListener(e->editor.end());
            footer=new CompactFooter(this);add(footer,BorderLayout.SOUTH);

            editor.renderComplete=this::updateInteractionState;editor.interact=()->{updateInteractionState();activate(this);};editor.link=Desktop.this::openLink;
            editor.onSelectionMetrics=()->footer.refresh();
            editor.text.addFocusListener(new FocusAdapter(){public void focusGained(FocusEvent e){activate(Session.this);}});queryText.addFocusListener(new FocusAdapter(){public void focusGained(FocusEvent e){activate(Session.this);}public void focusLost(FocusEvent e){remember(queryText.getText());}});
            queryDebounce.setRepeats(false);
            changed(queryText,()->onQueryChanged());queryText.addActionListener(e->{remember(queryText.getText());filterImmediate();});
            queryText.getInputMap().put(KeyStroke.getKeyStroke("control SPACE"),"complete");queryText.getActionMap().put("complete",new AbstractAction(){public void actionPerformed(ActionEvent e){completion();}});
            LogActionMenu context=new LogActionMenu();
            JMenuItem detailsItem=new JMenuItem("查看完整日志详情");detailsItem.addActionListener(e->editor.onDetails.run());context.action(detailsItem,"search","alt ENTER");
            JMenuItem copyItem=new JMenuItem("复制");copyItem.addActionListener(e->editor.copy());context.action(copyItem,"copy","control C");
            JMenuItem copyBodyItem=new JMenuItem("复制完整日志正文");copyBodyItem.addActionListener(e->editor.copyCurrentMessage());context.action(copyBodyItem,"copy");
            JMenuItem addToNotesItem=new JMenuItem("添加到随手笔记…");addToNotesItem.addActionListener(e->{Record row=editor.selected();String fullLog=editor.selectedOrCaretFullText();String sel=editor.text.getSelectedText();String bodyOnly=(sel!=null&&!sel.isEmpty())?sel:editor.messageText().trim();if(fullLog.isEmpty()&&bodyOnly.isEmpty()){message("请先点击或选中要加入随手笔记的日志");return;}workspace.network.ensureNotesPage().showInsertLogDialog(Session.this,fullLog.isEmpty()?bodyOnly:fullLog,bodyOnly.isEmpty()?fullLog:bodyOnly,row);});context.action(addToNotesItem,"compose");

            context.divider();
            JSeparator filterSep=(JSeparator)context.getComponent(context.getComponentCount()-1);
            JMenuItem onlyTagItem=new JMenuItem("仅看此 Tag");onlyTagItem.addActionListener(e->{Record row=editor.selected();if(row!=null&&!row.tag.isEmpty())applyQuickTerm("tag=:"+quote(row.tag),true);});context.action(onlyTagItem,"filter");
            JMenuItem excludeTagItem=new JMenuItem("排除此 Tag");excludeTagItem.addActionListener(e->{Record row=editor.selected();if(row!=null&&!row.tag.isEmpty())applyQuickTerm("-tag=:"+quote(row.tag),false);});context.action(excludeTagItem,"close");
            JMenuItem onlyAppItem=new JMenuItem("仅看此应用");onlyAppItem.addActionListener(e->{Record row=editor.selected();if(row!=null&&!row.app.isEmpty())applyQuickTerm("package=:"+quote(row.app),false);});context.action(onlyAppItem,"phone");
            JMenuItem onlyProcItem=new JMenuItem("仅看此进程");onlyProcItem.addActionListener(e->{Record row=editor.selected();if(row!=null&&!row.process.isEmpty())applyQuickTerm("process:"+quote(row.process),false);});context.action(onlyProcItem,"terminal");

            context.divider();
            JMenuItem bookmarkItem=new JMenuItem("添加书签");bookmarkItem.addActionListener(e->{Record row=editor.selected();if(row!=null)footer.notify(editor.toggleBookmark(row)?"已添加书签（共 "+editor.bookmarkCount()+" 处）":"已取消书签");});context.action(bookmarkItem,"star","control B");
            JMenuItem nextBookmarkItem=new JMenuItem("下一处书签");nextBookmarkItem.addActionListener(e->editor.nextBookmark(1));context.action(nextBookmarkItem,"next","F2");
            JMenuItem clearBookmarkItem=new JMenuItem("清除全部书签");clearBookmarkItem.addActionListener(e->{editor.clearBookmarks();footer.notify("已清除全部书签");});context.action(clearBookmarkItem,"clear");
            JMenuItem timingAnchorItem=new JMenuItem("设为耗时起点");timingAnchorItem.addActionListener(e->{Record row=editor.selected();if(row==null)return;if(editor.timingAnchor==row){editor.setTimingAnchor(null);footer.notify("已清除耗时起点");}else{editor.setTimingAnchor(row);footer.notify("已设为耗时起点，点击任意其他日志查看 Δt");}});context.action(timingAnchorItem,"history");

            context.divider();
            JMenuItem translateItem=new JMenuItem("翻译选中文本…");translateItem.addActionListener(e->{String value=editor.text.getSelectedText();if(value==null||value.trim().isEmpty()){message("请先选中要翻译的日志文本");return;}if(value.codePointCount(0,value.length())>TranslationService.MAX_CHARACTERS){message("选中文本超过 20000 个字符，请缩小选择范围");return;}workspace.showNetwork("translate");workspace.network.translation.takeSelection(value);});context.action(translateItem,"translate");
            JMenu quickToolsMenu=TestQuickTools.selectionMenu(editor.text,workspace,true);context.action(quickToolsMenu,"json");

            JMenu moreMenu=new JMenu("更多操作");
            JMenuItem blankLineItem=new JMenuItem("在末尾插入空白分隔行");blankLineItem.setAccelerator(KeyStroke.getKeyStroke("ENTER"));blankLineItem.putClientProperty("loglens.icon","add");blankLineItem.addActionListener(e->editor.appendBlankLine());moreMenu.add(blankLineItem);
            JMenuItem foldSimilarItem=new JMenuItem("折叠相似日志");foldSimilarItem.putClientProperty("loglens.icon","wrap");foldSimilarItem.addActionListener(e->{String value=editor.text.getSelectedText();if(value==null||value.trim().isEmpty()){Record row=editor.selected();value=row==null?"":row.message.split("\n",-1)[0];}if(!value.isEmpty()&&!value.contains("\n")){foldRules.add(value);refreshAll();saveWorkspace();}});moreMenu.add(foldSimilarItem);
            JMenuItem webSearchItem=new JMenuItem("在网页中搜索");webSearchItem.putClientProperty("loglens.icon","browser");webSearchItem.addActionListener(e->{String value=editor.text.getSelectedText();if(value!=null&&!value.isEmpty())try{java.awt.Desktop.getDesktop().browse(new URI("https://www.google.com/search?q="+java.net.URLEncoder.encode(value,"UTF-8")));}catch(Exception ex){message(ex.getMessage());}});moreMenu.add(webSearchItem);
            JMenuItem scratchItem=new JMenuItem("将 JSON／XML 正文另存为临时文件");scratchItem.putClientProperty("loglens.icon","save");scratchItem.addActionListener(e->scratch(editor.messageText()));moreMenu.add(scratchItem);
            JMenuItem toggleFieldFilterItem=new JMenuItem("添加或移除字段筛选");toggleFieldFilterItem.putClientProperty("loglens.icon","filter");toggleFieldFilterItem.addActionListener(e->{Record row=editor.selected();if(row==null)return;String term=editor.fieldAtCaret().equals("app")?"package=:"+quote(row.app):"tag=:"+quote(row.tag);String old=queryText.getText();queryText.setText(old.contains(term)?old.replace(term,"").trim():old.isEmpty()?term:old+" "+term);filterImmediate();});moreMenu.add(toggleFieldFilterItem);
            JMenuItem ignoreTagItem=new JMenuItem("忽略此标签");ignoreTagItem.putClientProperty("loglens.icon","close");ignoreTagItem.addActionListener(e->{Record row=editor.selected();if(row!=null){ignoredTags.add(row.tag);refreshAll();saveWorkspace();}});moreMenu.add(ignoreTagItem);
            JMenuItem ignoreAppItem=new JMenuItem("忽略此应用");ignoreAppItem.putClientProperty("loglens.icon","close");ignoreAppItem.addActionListener(e->{Record row=editor.selected();if(row!=null){ignoredApps.add(row.app);refreshAll();saveWorkspace();}});moreMenu.add(ignoreAppItem);
            moreMenu.addSeparator();
            JMenuItem splitHItem=new JMenuItem("左右分屏");splitHItem.putClientProperty("loglens.icon","split");splitHItem.addActionListener(e->split(this,JSplitPane.HORIZONTAL_SPLIT));moreMenu.add(splitHItem);
            JMenuItem splitVItem=new JMenuItem("上下分屏");splitVItem.putClientProperty("loglens.icon","split");splitVItem.addActionListener(e->split(this,JSplitPane.VERTICAL_SPLIT));moreMenu.add(splitVItem);
            JMenuItem closeSplitItem=new JMenuItem("关闭当前分屏");closeSplitItem.putClientProperty("loglens.icon","close");closeSplitItem.addActionListener(e->closeSplit(this));moreMenu.add(closeSplitItem);
            moreMenu.addSeparator();
            JMenuItem forceStopItem=new JMenuItem("强行停止应用");forceStopItem.setForeground(RED);forceStopItem.putClientProperty("loglens.icon","pause");forceStopItem.addActionListener(e->deviceTools.terminate(this,"force-stop"));moreMenu.add(forceStopItem);
            JMenuItem killProcItem=new JMenuItem("终止进程");killProcItem.setForeground(RED);killProcItem.putClientProperty("loglens.icon","close");killProcItem.addActionListener(e->deviceTools.terminate(this,"kill"));moreMenu.add(killProcItem);
            JMenuItem crashAppItem=new JMenuItem("触发应用崩溃");crashAppItem.setForeground(RED);crashAppItem.putClientProperty("loglens.icon","scenario");crashAppItem.addActionListener(e->deviceTools.terminate(this,"crash"));moreMenu.add(crashAppItem);
            context.action(moreMenu,"more");

            context.divider();
            JMenuItem clearLogItem=new JMenuItem("清空日志");clearLogItem.setForeground(RED);clearLogItem.addActionListener(e->clear());context.action(clearLogItem,"clear");

            context.addPopupMenuListener(new javax.swing.event.PopupMenuListener(){public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e){Record row=editor.selected();String field=editor.fieldAtCaret();boolean hasRow=row!=null&&!row.system;boolean hasSel=editor.text.getSelectedText()!=null&&!editor.text.getSelectedText().isEmpty();addToNotesItem.setEnabled(hasRow||hasSel);boolean tracked=row!=null&&(jdwp.contains(row.pid)||jdwp.stream().anyMatch(pid->names.containsKey(pid)&&names.get(pid)[0].equals(row.process)));boolean valid=row!=null&&!row.app.isEmpty()&&!row.app.equals("system_process")&&!row.app.startsWith("pid-");String shortTag=hasRow&&!row.tag.isEmpty()?(row.tag.length()>20?row.tag.substring(0,20)+"…":row.tag):"";String shortApp=hasRow&&!row.app.isEmpty()?(row.app.length()>22?row.app.substring(0,22)+"…":row.app):"";onlyTagItem.setVisible(hasRow&&!row.tag.isEmpty());onlyTagItem.setText(shortTag.isEmpty()?"仅看此 Tag":"仅看此 Tag（"+shortTag+"）");onlyTagItem.setToolTipText(hasRow&&!row.tag.isEmpty()?row.tag:null);excludeTagItem.setVisible(hasRow&&!row.tag.isEmpty());excludeTagItem.setText(shortTag.isEmpty()?"排除此 Tag":"排除此 Tag（"+shortTag+"）");excludeTagItem.setToolTipText(hasRow&&!row.tag.isEmpty()?row.tag:null);onlyAppItem.setVisible(hasRow&&!row.app.isEmpty());onlyAppItem.setText(shortApp.isEmpty()?"仅看此应用":"仅看此应用（"+shortApp+"）");onlyAppItem.setToolTipText(hasRow&&!row.app.isEmpty()?row.app:null);onlyProcItem.setVisible(hasRow&&!row.process.isEmpty()&&!row.process.equals(row.app));filterSep.setVisible(onlyTagItem.isVisible()||excludeTagItem.isVisible()||onlyAppItem.isVisible()||onlyProcItem.isVisible());bookmarkItem.setEnabled(hasRow);bookmarkItem.setText(hasRow&&editor.bookmarks.contains(row)?"取消书签":"添加书签");int bmCount=editor.bookmarkCount();nextBookmarkItem.setVisible(bmCount>0);clearBookmarkItem.setVisible(bmCount>0);timingAnchorItem.setEnabled(hasRow);timingAnchorItem.setText(hasRow&&editor.timingAnchor==row?"清除耗时起点":"设为耗时起点");webSearchItem.setEnabled(hasSel);ignoreTagItem.setVisible(field.equals("tag"));ignoreAppItem.setVisible(field.equals("app"));toggleFieldFilterItem.setVisible(field.equals("tag")||field.equals("app"));forceStopItem.setEnabled(tracked&&valid&&!file);killProcItem.setEnabled(tracked&&!file);crashAppItem.setEnabled(tracked&&valid&&api>=26&&!file);clearLogItem.setEnabled(clearButton.isEnabled());context.refreshTheme();}public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e){}public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e){}});editor.text.setComponentPopupMenu(context);
            editor.onLogCopied=workspace.toolActivity::logCopied;
            editor.copyFeedback=this::message;
            for(Component action:context.getComponents())if(action instanceof JMenuItem){
                JMenuItem menuItem=(JMenuItem)action;
                if(menuItem instanceof JMenu){
                    for(Component sub:((JMenu)menuItem).getMenuComponents())if(sub instanceof JMenuItem)workspace.toolActivity.control((JMenuItem)sub,"logs",((JMenuItem)sub).getText());
                }else if(!"复制".equals(menuItem.getText())&&!"复制完整日志正文".equals(menuItem.getText())){
                    workspace.toolActivity.control(menuItem,"logs",menuItem.getText());
                }
            }
            device.addActionListener(e->{if(updating||qa)return;DeviceInfo d=(DeviceInfo)device.getSelectedItem();if(d==null)return;if(!d.serial.equals(serial)){if(!serial.isEmpty()||file||buffer.size()>0){chooseDevice(this,d);return;}file=false;filePath="";protoDisabled=false;serial=d.serial;begin(true);}});
            updating=true;for(DeviceInfo d:available)device.addItem(d);updating=false;queryText.setText(mruDefault&&!history.isEmpty()?history.get(0):defaultQuery);if(!qa){editor.format.fontFamily=prefs.get("fontFamily","JetBrains Mono");editor.format.fontSize=prefs.getInt("fontSize",14);prefs.remove("matchCase");}queryText.discardUndo();
        }
        Component separator(){JPanel p=new JPanel(new BorderLayout());p.setOpaque(false);p.setMaximumSize(new Dimension(24,10));p.setPreferredSize(new Dimension(24,10));p.setBorder(BorderFactory.createEmptyBorder(4,0,4,0));JPanel line=new JPanel();line.setBackground(BORDER);p.add(line);return p;}
        void message(String text){SwingUtilities.invokeLater(()->{if(closed)return;diagnosticEvents.add("capture",text);state.setText(text);if(active==this&&!text.startsWith("已连接"))globalMessage(text);});}
        void setDisplayLimit(int limit){if(!LogWindow.supported(limit))throw new IllegalArgumentException("显示范围无效");editor.cancelSelectionHold();editor.discardPendingRender();displayLimit=limit;range.setText(limit==0?"显示：全部":"显示：最近 "+limit+" 行");dirty=true;force=true;saveWorkspace();}
        void rangeMenu(Component anchor){JPopupMenu menu=new JPopupMenu();for(int limit:new int[]{0,100,200,500})check(menu,limit==0?"全部日志":"最近 "+limit+" 行",displayLimit==limit,()->setDisplayLimit(limit));menu.show(anchor,0,anchor.getHeight());}
        List<Record> displayRows(List<Record> filtered,boolean reset){if(displayLimit>0&&!editor.follow&&!reset&&!editor.records.isEmpty())return editor.pending==null?editor.records:editor.pending;return LogWindow.select(filtered,displayLimit);}
        volatile long filterGeneration;
        final javax.swing.Timer queryDebounce=new javax.swing.Timer(140,e->commitDebouncedFilter());
        private void parseQueryOnly(){
            filterGeneration++;
            editor.cancelSelectionHold();
            editor.discardPendingRender();
            updateFavorite();
            query=Query.parse(queryText.getText(),false,mine,!mine.isEmpty()||!sourceRoot.isEmpty()&&!isMiniProgram());
            queryText.setForeground(query.valid?TEXT:RED);
            queryText.setToolTipText(query.valid?"筛选忽略大小写 · Ctrl+Space：自动补全 · Enter：保存历史 · Ctrl+Z：撤销 · Ctrl+Y：重做":query.error+" · 已按输入原文忽略大小写匹配整条日志");
        }
        void onQueryChanged(){
            if(qa||synchronousRendering){filter();return;}
            parseQueryOnly();
            queryDebounce.restart();
        }
        private void commitDebouncedFilter(){
            if(closed)return;
            if(chrome!=null&&workspace!=null)workspace.refresh();
            dirty=true;force=true;
            refresh(isShowing());
        }
        void filterImmediate(){
            queryDebounce.stop();
            filter();
            if(!qa&&!synchronousRendering)refresh(isShowing());
        }
        void filter(){queryDebounce.stop();parseQueryOnly();if(chrome!=null&&workspace!=null)workspace.refresh();dirty=true;force=true;}
        void applyQuickTerm(String term,boolean replaceExisting){
            String old=queryText.getText().trim();
            if(replaceExisting){queryText.setText(term);remember(term);filterImmediate();return;}
            if(old.contains(term)){queryText.setText(old.replace(term,"").trim().replaceAll("\\s+"," "));filterImmediate();return;}
            String next=old.isEmpty()?term:old+" "+term;
            queryText.setText(next);remember(next);filterImmediate();
        }
        void queryHelp(){JTextArea t=new JTextArea("tag:Network package:com.example level:WARN\n(tag:Network | is:crash) & age:5m\n-tag:Choreographer  tag~:HTTP.*  tag=:Network\nis:crash  is:stacktrace  is:error  is:firebase  is:json\nname:\"我的筛选\"\n\n同一字段的正向条件默认按‘或’组合，其他条件按‘且’组合。\n使用单个 &、| 和括号组合条件。\n筛选统一忽略大小写。Ctrl+Space：自动补全。\npackage:mine 使用本面板配置的 Android 应用包名。\n语法错误标为红色，并按输入原文匹配日志。");t.setEditable(false);t.setBackground(BG);t.setFont(new Font("Microsoft YaHei UI",0,13));JOptionPane.showMessageDialog(frame,t,"日志筛选语法",JOptionPane.PLAIN_MESSAGE);}
        void completion(){String q=queryText.getText(),prefix=q.substring(0,queryText.getCaretPosition());int from=prefix.lastIndexOf(' ')+1;String part=prefix.substring(from);Set<String> values=new LinkedHashSet<>(Arrays.asList("platform:iOS","subsystem:","category:","tag:","package:","process:","message:","line:","level:VERBOSE","level:DEBUG","level:INFO","level:WARN","level:ERROR","level:ASSERT","is:crash","is:stacktrace","is:error","is:firebase","is:json","age:5m","package:mine","name:\"\"","-tag:","tag~:","tag=:"));for(String key:Arrays.asList("tag","package","process","message","line","subsystem","category","platform"))for(String op:Arrays.asList(":","~:","=:")){values.add(key+op);values.add("-"+key+op);}for(String level:Arrays.asList("verbose","debug","info","warn","error","assert"))values.add("is:"+level);for(Record r:buffer.snapshot()){values.add("tag:"+quote(r.tag));if(!r.app.isEmpty())values.add("package:"+r.app);values.add("process:"+r.process);if(values.size()>1000)break;}if(historyCompletion)for(String value:history)if(!value.contains("name:")||favorites.contains(value))values.add(value);JPopupMenu menu=new JPopupMenu();int total=0;for(String value:values)if(value.startsWith(part)){item(menu,value,()->{int caret=queryText.getCaretPosition();queryText.setText(q.substring(0,from)+value+q.substring(caret));queryText.setCaretPosition(from+value.length());queryText.requestFocusInWindow();});if(++total>=30)break;}if(total==0)item(menu,"暂无补全建议",()->{});menu.show(queryText,0,queryText.getHeight());}
        void formatMenu(JButton anchor){JPopupMenu menu=createFormatMenu();Component visible=anchor.isShowing()?anchor:chrome.toolButton;if(visible.isShowing())menu.show(visible,0,visible.getHeight());}
        void toggleWrap(){editor.setWrap(!editor.wrap);updateActions();}
        JPopupMenu createFormatMenu(){JPopupMenu menu=new JPopupMenu();check(menu,"标准视图",editor.format.mode.equals("Standard"),()->{formatViews.select(editor.format,"Standard");force=true;dirty=true;});check(menu,"紧凑视图",editor.format.mode.equals("Compact"),()->{formatViews.select(editor.format,"Compact");force=true;dirty=true;});item(menu,"编辑视图…",()->modifyFormat());menu.addSeparator();check(menu,"自动换行",editor.wrap,()->toggleWrap());check(menu,"隐藏重复字段",editor.format.duplicates,()->{editor.format.duplicates=!editor.format.duplicates;force=true;dirty=true;});item(menu,"项目应用包名（package:mine）…",()->{String value=JOptionPane.showInputDialog(frame,"请输入 Android 应用包名，多个包名用逗号分隔",String.join(",",mine));if(value!=null){mine=new HashSet<>();for(String id:value.split(","))if(!id.trim().isEmpty())mine.add(id.trim());filter();}});return menu;}
        void modifyFormat(){formatViews.show(Desktop.this,this);}
        void devices(List<DeviceInfo> next){if(closed)return;if(file){updating=true;device.removeAllItems();device.addItem(DeviceInfo.file(fileName));for(DeviceInfo candidate:next)device.addItem(candidate);device.setSelectedIndex(0);updating=false;return;}if(!platformPreference.isEmpty()){List<DeviceInfo> filtered=new ArrayList<>();for(DeviceInfo candidate:next)if(candidate.ios()==platformPreference.equals("iPhone/iPad"))filtered.add(candidate);next=filtered;}DeviceInfo previous=(DeviceInfo)device.getSelectedItem();boolean autoSwitched=false;updating=true;device.removeAllItems();for(DeviceInfo d:next)device.addItem(d);if(previous!=null){DeviceInfo match=null;for(DeviceInfo d:next)if(d.serial.equals(previous.serial))match=d;if(match==null)match=new DeviceInfo(previous.serial,previous.label,false,"offline");if(!match.online&&active==this){DeviceInfo fallback=null;for(DeviceInfo d:next)if(d.online&&d.ios()==previous.ios()){fallback=d;break;}if(fallback==null)for(DeviceInfo d:next)if(d.online){fallback=d;break;}if(fallback!=null){match=fallback;autoSwitched=true;}}if(match==previous||!next.contains(match))device.addItem(match);device.setSelectedItem(match);}updating=false;if(applications!=null)applications.update();DeviceInfo selected=(DeviceInfo)device.getSelectedItem();if(selected==null)return;if(autoSwitched){prepareCaptureTarget(selected);serial=selected.serial;if(wanted&&!paused)begin(false);else{halt(true);updateActions();message("原设备已离线，已切换到在线设备："+selected.label);}saveWorkspace();if(chrome!=null)chrome.updateTitle();return;}if(serial.isEmpty()){serial=selected.serial;if(selected.online)begin(true);}else if(wanted&&!paused&&process==null&&!connecting&&selected.online)begin(false);else if(wanted&&!selected.online&&process==null)message("设备已断开，等待重新连接："+serial);}
        void switchDevice(DeviceInfo target){halt(false);prepareCaptureTarget(target);file=false;filePath="";fileName="";serial=target.serial;wanted=true;paused=false;pause.setIcon(new StudioIcon("pause"));pause.setToolTipText("暂停采集");if(target.online)begin(false);else{updateActions();message("设备离线，连接后将自动采集："+target.label);}saveWorkspace();if(chrome!=null)chrome.updateTitle();}
        boolean prepareCaptureTarget(DeviceInfo target){
            String previous=cacheDevice.isEmpty()?serial:cacheDevice;boolean changed=file||!previous.isEmpty()&&!previous.equals(target.serial);
            if(!changed&&cacheDevice.isEmpty()&&buffer.size()>0)for(Record row:buffer.snapshot())if(!row.source.isEmpty()&&!row.source.equals(target.serial)){changed=true;break;}
            if(changed){halt(true);clearSince=0;captureStarted=false;resetDeviceView();}
            cacheDevice=target.serial;return changed;
        }
        void resetDeviceView(){names=new HashMap<>();packages=new HashSet<>();sourceDevice=new LinkedHashMap<>();jdwp=Collections.emptySet();recordSupported=false;protoDisabled=false;clearLocalLogs();}
        void togglePause(){if(file){message("当前为导入文件，未进行设备采集");return;}if(paused){paused=false;pause.setIcon(new StudioIcon("pause"));pause.setToolTipText("暂停采集");begin(false);}else{paused=true;halt(true);pause.setIcon(new StudioIcon("play"));pause.setToolTipText("继续采集");message("日志采集已暂停");}}
        void updateInteractionState(){if(!wasFollowing&&editor.follow&&displayLimit>0)dirty=true;wasFollowing=editor.follow;follow.setContentAreaFilled(editor.follow);follow.setBackground(AppTheme.current().rowHighlight);updateReadingState();}
        void applyTheme(){applyTheme(true);}
        void applyTheme(boolean rerenderLogs){
            themeStamp=AppTheme.themeGeneration;
            themeDirty=!rerenderLogs;
            setBackground(BG);
            if(device instanceof DeviceComboBox)((DeviceComboBox)device).applyTheme();
            state.setForeground(MUTED);
            count.setForeground(MUTED);
            displayMode.setForeground(MUTED);
            queryText.setForeground(query.valid?TEXT:RED);
            queryText.setCaretColor(TEXT);
            if(head!=null)head.applyTheme();
            if(chrome!=null)chrome.applyTheme();
            if(rerenderLogs){
                editor.applyTheme();
            }else{
                editor.applyThemeColorsOnly();
            }
            if(footer!=null)footer.applyTheme();
            updateInteractionState();
            revalidate();
            repaint();
        }
        synchronized boolean appendCaptured(Record row,long epoch){if(epoch!=generation||closed||paused||!wanted)return false;buffer.add(sharedLogs.canonical(row,sharingOwner));dirty=true;return true;}
        long clearSince,clearRevision;
        synchronized void halt(boolean keepWanted){generation++;Process old=process;process=null;connecting=false;if(!keepWanted){wanted=false;clearSince=0;}if(!deviceHub.unsubscribe(this)&&old!=null)old.destroyForcibly();}
        void begin(boolean reset){if(closed)return;DeviceInfo selected=(DeviceInfo)device.getSelectedItem();if(selected==null||!selected.online){message("请选择已授权且在线的设备");return;}if(clearingDevices.contains(selected.serial)){wanted=true;paused=false;pause.setIcon(new StudioIcon("pause"));updateActions();return;}boolean changed=prepareCaptureTarget(selected);if(reset)clearSince=0;final long resumeSince=!reset&&captureStarted?System.currentTimeMillis():0;final long sinceClear=Math.max(clearSince,resumeSince);if(selected.ios()){IosCapture.begin(Desktop.this,this,selected,reset);return;}editor.ios=false;remember(queryText.getText());halt(true);file=false;wanted=true;paused=false;pause.setIcon(new StudioIcon("pause"));pause.setToolTipText("暂停采集");serial=selected.serial;final long g=generation;connecting=true;
            if(reset&&!changed)resetDeviceView();
            message("正在连接："+selected.label+"…");
            deviceHub.subscribe(this,selected,g,reset,resumeSince,sinceClear);
        }
        String identity(Record r){return r.time+"/"+r.nanoPart+"/"+r.pid+"/"+r.tid+"/"+r.level+"/"+r.tag+"/"+r.message;}
        void processEvent(String kind,int pid,String[] name,long epoch){Record r=new Record(System.currentTimeMillis(),pid,pid,"I","Logcat","---------------------------- "+kind+"（"+pid+"） 所属应用："+name[1]+" ----------------------------");r.system=true;r.app=name[1];r.process=name[0];appendCaptured(r,epoch);}
        final ArrayDeque<Record> filteredRows=new ArrayDeque<>();final ArrayDeque<Long> filteredSequences=new ArrayDeque<>();
        boolean filtering;long filterCursor,nextHiddenFilter,lastVisibleAt=System.currentTimeMillis();List<Record> warmRows;Query warmQuery;boolean warmForce;
        boolean compactIdleDom(){
            boolean freed=editor.hibernateDocument();
            if(warmRows!=null){warmRows=null;warmQuery=null;warmForce=false;freed=true;}
            return freed;
        }
        void refresh(){refresh(qa||isShowing());}
        void refresh(boolean visible){
            if(closed)return;
            long now=System.currentTimeMillis();
            if(visible){
                lastVisibleAt=now;
                editor.resumePendingRender();
                if(editor.domHibernated&&warmRows==null&&!filteredRows.isEmpty()){
                    warmRows=new ArrayList<>(filteredRows);
                    warmQuery=query;
                }
            }else if(this!=active&&now-lastVisibleAt>=idleDomCompactMs&&(chrome==null||!chrome.showDetails)&&(editor.records.size()>300||warmRows!=null&&warmRows.size()>500)){
                compactIdleDom();
            }
            if(process!=null&&!serial.startsWith("ios:"))deviceHub.pollResolveIfDue(serial);
            if(visible&&queryText.getText().contains("age:")&&now-lastAgeRefresh>1000){lastAgeRefresh=now;dirty=true;force=true;}
            if(visible){
                if(warmRows!=null){if(warmQuery==query&&!force){List<Record> rows=displayRows(warmRows,warmForce);if(synchronousRendering)editor.update(rows,warmForce);else editor.offer(rows,warmForce);resultQuery=warmQuery;}warmRows=null;warmQuery=null;warmForce=false;}
                updateActions();
            }
            if(!dirty||filtering)return;
            if(!visible&&now<nextHiddenFilter)return;
            if(!visible)nextHiddenFilter=now+(now-lastVisibleAt>30_000L?5000L:1000L);
            dirty=false;boolean reset=force;force=false;long contentRevision=clearRevision;Query current=query;Set<String> tags=new HashSet<>(ignoredTags),apps=new HashSet<>(ignoredApps);
            if(synchronousRendering&&visible){List<Record> filtered=collectFiltered(current,tags,apps,reset,true,-1L);if(filtered==null)return;resultQuery=current;matchedCount=filtered.size();editor.update(displayRows(filtered,reset),reset);updateActions();return;}
            final boolean keepWarmCopy=visible||!editor.domHibernated;
            final long expectedGen=filterGeneration;
            filtering=true;logFilterWork.submit(()->{try{List<Record> filtered=collectFiltered(current,tags,apps,reset,keepWarmCopy,expectedGen);final boolean aborted=filtered==null&&keepWarmCopy;final int totalMatched=filteredRows.size();SwingUtilities.invokeLater(()->{filtering=false;if(closed)return;if(aborted||query!=current||force||contentRevision!=clearRevision||filterGeneration!=expectedGen){dirty=true;force=true;return;}resultQuery=current;matchedCount=totalMatched;if(visible&&(qa||isShowing())){List<Record> rows=filtered!=null?filtered:new ArrayList<>(filteredRows);editor.offer(displayRows(rows,reset),reset);updateActions();}else if(filtered!=null){warmRows=filtered;warmQuery=current;warmForce|=reset;}else{warmForce|=reset;}});}catch(Exception error){SwingUtilities.invokeLater(()->{filtering=false;dirty=true;force=true;message("刷新日志失败："+error.getMessage());});}});
        }
        List<Record> collectFiltered(Query current,Set<String> tags,Set<String> apps,boolean reset){return collectFiltered(current,tags,apps,reset,true,-1L);}
        List<Record> collectFiltered(Query current,Set<String> tags,Set<String> apps,boolean reset,boolean copyResult){return collectFiltered(current,tags,apps,reset,copyResult,-1L);}
        List<Record> collectFiltered(Query current,Set<String> tags,Set<String> apps,boolean reset,boolean copyResult,long expectedGen){
            if(reset){filterCursor=0;filteredRows.clear();filteredSequences.clear();}
            LogBuffer.Delta delta=buffer.since(filterCursor);
            while(!filteredSequences.isEmpty()&&filteredSequences.peekFirst()<delta.first){filteredSequences.removeFirst();filteredRows.removeFirst();}
            long sequence=delta.start;
            long now=System.currentTimeMillis();
            int checked=0;
            for(Record r:delta.rows){
                if((++checked&511)==0&&(closed||(expectedGen>=0&&filterGeneration!=expectedGen)))return null;
                boolean processMarker=r.system&&r.tag.equals("Logcat")&&!r.app.isEmpty();
                if(r.system&&!processMarker||!tags.contains(r.tag)&&!apps.contains(r.app)&&current.matchesContent(r,now)){
                    filteredRows.addLast(r);filteredSequences.addLast(sequence);
                }
                sequence++;
            }
            filterCursor=delta.next;
            return copyResult?new ArrayList<>(filteredRows):null;
        }
        void showHistory(){showHistory(queryText);}
        void showHistory(Component anchor){remember(queryText.getText());historyPopup=createHistoryMenu();if(anchor.isShowing())historyPopup.show(anchor,0,anchor.getHeight());}
        JPopupMenu createHistoryMenu(){
            JPopupMenu menu=new JPopupMenu();List<String> values=new ArrayList<>();values.addAll(favorites);for(String q:history)if(!values.contains(q)&&q.contains("name:"))values.add(q);for(String q:history)if(!values.contains(q))values.add(q);
            final boolean sensitive=false;final Set<String> ids=new HashSet<>(mine);final boolean known=!ids.isEmpty()||!sourceRoot.isEmpty()&&!isMiniProgram();Map<JMenuItem,String> entries=new LinkedHashMap<>();
            int menuRows=0;for(String q:values){if(menuRows++==6)break;JMenuItem entry=new HistoryEntry(q,favorites.contains(q),Math.max(280,Math.min(660,head.getWidth()-48)));entry.setActionCommand(q);entry.setToolTipText(q);entry.addActionListener(e->{applyHistory(q);});menu.add(entry);entries.put(entry,q);}
            if(values.size()>6)item(menu,"查看全部筛选历史…",()->allHistory(values));
            if(values.isEmpty()){JMenuItem empty=new JMenuItem("暂无筛选历史；输入条件后按 Enter 保存");empty.setEnabled(false);menu.add(empty);}else{
                menu.addSeparator();JMenuItem remove=new JMenuItem("删除当前筛选历史");String current=queryText.getText();remove.setEnabled(history.contains(current)||favorites.contains(current));remove.addActionListener(e->{history.remove(current);favorites.remove(current);persistHistory();syncFavorites();saveWorkspace();});menu.add(remove);
            }
            if(!entries.isEmpty())work.submit(()->{List<Record> rows=buffer.snapshot();for(Map.Entry<JMenuItem,String> entry:entries.entrySet()){Query compiled=Query.parse(entry.getValue(),sensitive,ids,known);int matches=0;for(Record row:rows)if(compiled.matches(row))matches++;final int total=matches;SwingUtilities.invokeLater(()->((HistoryEntry)entry.getKey()).count(total));}});
            return menu;
        }
        void applyHistory(String q){remember(queryText.getText());queryText.setText(q);remember(q);saveWorkspace();queryText.requestFocusInWindow();}
        void allHistory(List<String> values){JList<String> list=new JList<>(values.toArray(new String[0]));list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setSelectedValue(queryText.getText(),true);list.setFixedCellHeight(38);list.setVisibleRowCount(9);JScrollPane scroll=new JScrollPane(list);scroll.setPreferredSize(new Dimension(620,360));if(JOptionPane.showConfirmDialog(frame,scroll,"全部筛选历史 · 选择后应用",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION&&list.getSelectedValue()!=null)applyHistory(list.getSelectedValue());}
        void updateReadingState(){if(chrome!=null)chrome.updateTitle();DeviceInfo d=(DeviceInfo)device.getSelectedItem();String mode=paused?"采集已暂停":file?"日志文件":clearingDevices.contains(serial)&&process==null?"本地已清空 · 设备清理中":connecting?"正在连接…":wanted&&process==null&&!file?"等待重连":d==null?"未连接设备":!d.online?"设备已断开":"采集中";displayMode.setText(mode+" · "+(editor.follow?"跟随最新":"阅读历史 · 位置已固定"));latest.setEnabled(!editor.follow);int unread=(!editor.follow&&editor.unreadWhilePaused>0)?editor.unreadWhilePaused:0;if(follow!=null&&follow.getText()!=null&&follow.getText().startsWith("返回最新"))follow.setText(unread>0?"返回最新 (+"+unread+")":"返回最新");displayMode.setToolTipText(displayMode.getText()+" · "+state.getText());if(footer!=null)footer.refresh();}
        void updateFavorite(){if(favoriteButton==null)return;boolean selected=favorites.contains(queryText.getText());if(!Boolean.valueOf(selected).equals(favoriteButton.getClientProperty("favorite-state"))){favoriteButton.putClientProperty("favorite-state",selected);favoriteButton.setSelected(selected);favoriteButton.setIcon(new StudioIcon(selected?"star-filled":"star",selected?new Color(204,145,30):MUTED));favoriteButton.setToolTipText(selected?"已收藏 · 点击取消收藏":"未收藏 · 点击收藏当前筛选");favoriteButton.getAccessibleContext().setAccessibleName(selected?"已收藏":"未收藏");}}
        void updateActions(){updateFavorite();if(applications!=null)applications.update();updateReadingState();count.setText("已显示 "+editor.records.size()+" / "+matchedCount+" 条 · 缓存 "+buffer.size()+" 条"+(buffer.dropped==0?"":" · 已淘汰 "+buffer.dropped+" 条旧日志"));boolean missing=!sourceRoot.isEmpty()&&!isMiniProgram()&&mine.isEmpty()&&queryText.getText().contains("package:mine");editor.banner(paused,missing,resultQuery==query&&buffer.size()>0&&matchedCount==0&&!queryText.getText().isEmpty(),this::togglePause,()->formatMenu(format),()->queryText.setText(""));DeviceInfo selected=(DeviceInfo)device.getSelectedItem();boolean online=selected!=null&&selected.online&&!file;boolean android=online&&!selected.ios();editor.ios=selected!=null&&selected.ios()||file&&"iOS".equals(sourceDevice.get("platform"));
            String emptyTitle=file?"文件中暂无日志":paused?"采集已暂停":connecting?"正在连接设备…":online?"等待设备日志":"连接设备，开始查看日志";
            String emptyHint=file?"可以重新加载文件，或导入其他日志。":online?"收到日志后会自动显示在这里。":"请连接手机，开启 USB 调试，并在手机上允许此电脑。";
            editor.emptyState(buffer.size()==0&&!filtering,emptyTitle,emptyHint,()->openFile());clearButton.setEnabled(online&&buffer.size()>0);pause.setEnabled(online);restartButton.setEnabled(online||file&&!filePath.isEmpty()&&Files.isRegularFile(Paths.get(filePath)));boolean stack=!editor.stackLinks().isEmpty();previousButton.setEnabled(stack);nextButton.setEnabled(stack);screenshotButton.setEnabled(android);recordButton.setEnabled(android&&api>=19&&recordSupported&&!deviceTools.recording.contains(serial));follow.setContentAreaFilled(editor.follow);wrapButton.setContentAreaFilled(editor.wrap);if(footer!=null)footer.refresh();}
        void installMappingHover(JButton anchor){mappingOpenTimer=new javax.swing.Timer(300,e->showMappingOptions(anchor));mappingOpenTimer.setRepeats(false);anchor.addMouseListener(new MouseAdapter(){public void mouseEntered(MouseEvent e){if(mappingHideTimer!=null)mappingHideTimer.stop();if(mappingPopup==null||!mappingPopup.isVisible())mappingOpenTimer.restart();}public void mouseExited(MouseEvent e){mappingOpenTimer.stop();hideMappingOptionsSoon();}});}
        void hideMappingOptionsSoon(){if(mappingHideTimer==null){mappingHideTimer=new javax.swing.Timer(450,e->{if(mappingPopup!=null&&mappingPopup.isVisible())mappingPopup.setVisible(false);});mappingHideTimer.setRepeats(false);}mappingHideTimer.restart();}
        void showMappingOptions(JButton anchor){if(mappingOpenTimer!=null)mappingOpenTimer.stop();if(mappingHideTimer!=null)mappingHideTimer.stop();if(mappingPopup!=null&&mappingPopup.isVisible())return;JPopupMenu menu=new JPopupMenu();JMenuItem local=new JMenuItem("选择本地文件…"),download=new JMenuItem("输入下载链接…");local.addActionListener(e->loadMappingFromFile());download.addActionListener(e->downloadMappingDialog());menu.add(local);menu.add(download);MouseAdapter keepOpen=new MouseAdapter(){public void mouseEntered(MouseEvent e){if(mappingHideTimer!=null)mappingHideTimer.stop();}public void mouseExited(MouseEvent e){hideMappingOptionsSoon();}};menu.addMouseListener(keepOpen);for(Component item:menu.getComponents())item.addMouseListener(keepOpen);menu.addPopupMenuListener(new javax.swing.event.PopupMenuListener(){public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e){}public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e){if(mappingPopup==menu)mappingPopup=null;}public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e){if(mappingPopup==menu)mappingPopup=null;}});mappingPopup=menu;menu.show(anchor,anchor.getWidth(),0);}
        void loadMappingFromFile(){JFileChooser chooser=new JFileChooser();chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Proguard／R8 混淆映射文件","txt","map","pgmap"));if(mapping!=null)chooser.setSelectedFile(mapping.path.toFile());if(chooser.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return;Path path=chooser.getSelectedFile().toPath();loadMappingPath(path,"加载混淆映射失败");}
        void loadMappingPath(Path path,String errorTitle){work.submit(()->{try{ProguardSupport next=ProguardSupport.open(path);SwingUtilities.invokeLater(()->{mapping=next;editor.rewrite=next::rewrite;force=true;dirty=true;saveWorkspace();});}catch(Exception e){SwingUtilities.invokeLater(()->JOptionPane.showMessageDialog(frame,e.getMessage(),errorTitle,JOptionPane.ERROR_MESSAGE));}});}
        void downloadMappingDialog(){JTextField url=new JTextField(48);JTextArea progressText=new JTextArea("",2,62);progressText.setLineWrap(true);progressText.setWrapStyleWord(true);progressText.setEditable(false);progressText.setOpaque(false);JProgressBar progress=new JProgressBar();progress.setIndeterminate(true);progress.setVisible(false);JPanel panel=new JPanel(new GridLayout(0,1,0,8));panel.add(new JLabel("下载链接（HTTP／HTTPS 直链）"));panel.add(url);panel.add(new JLabel("下载完成并通过校验后自动加载，文件保存到："+MappingDownloader.directory()));panel.add(progressText);panel.add(progress);JDialog dialog=new JDialog(frame,"输入混淆映射下载链接",true);JButton start=new JButton("下载并加载"),cancel=new JButton("取消");JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT));buttons.add(start);buttons.add(cancel);JPanel content=new JPanel(new BorderLayout(0,10));content.setBorder(BorderFactory.createEmptyBorder(14,16,12,16));content.add(panel,BorderLayout.CENTER);content.add(buttons,BorderLayout.SOUTH);dialog.setContentPane(content);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);cancel.addActionListener(e->dialog.dispose());start.addActionListener(e->{String address=url.getText().trim();if(address.isEmpty()){progressText.setText("请先输入下载链接。");return;}start.setEnabled(false);cancel.setEnabled(false);url.setEnabled(false);dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);progress.setVisible(true);progressText.setText("正在下载并校验映射文件…");dialog.pack();dialog.setLocationRelativeTo(frame);work.submit(()->{Path downloaded=null;try{downloaded=MappingDownloader.download(address,MappingDownloader.directory());ProguardSupport next=ProguardSupport.open(downloaded);Path finalPath=downloaded;SwingUtilities.invokeLater(()->{mapping=next;editor.rewrite=next::rewrite;force=true;dirty=true;saveWorkspace();message("已下载并加载混淆映射："+finalPath.getFileName());dialog.dispose();});}catch(Exception error){String detail=error.getMessage()==null?error.toString():error.getMessage();Path retained=downloaded;SwingUtilities.invokeLater(()->{progress.setVisible(false);start.setEnabled(true);cancel.setEnabled(true);url.setEnabled(true);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);progressText.setText(retained==null?"下载失败："+detail:"文件已下载但加载失败（文件保留）："+detail);progressText.setToolTipText(retained==null?detail:retained.toString());dialog.pack();dialog.setLocationRelativeTo(frame);});}});});dialog.getRootPane().setDefaultButton(start);dialog.pack();dialog.setMinimumSize(new Dimension(610,190));dialog.setLocationRelativeTo(frame);dialog.setVisible(true);}
        void loadFile(Path path,boolean loadFilter){work.submit(()->{try(InputStream input=Files.newInputStream(path)){LogArchive archive=LogArchive.read(input);SwingUtilities.invokeLater(()->{halt(false);file=true;filePath=path.toString();fileName=path.getFileName().toString();editor.clearBlankLines();buffer.clear();for(Record row:archive.records)buffer.add(row);mine=archive.mine;sourceDevice=archive.device;updating=true;device.removeAllItems();device.addItem(DeviceInfo.file(fileName));updating=false;if(loadFilter)queryText.setText(archive.filter);filter();force=true;dirty=true;message("文件："+fileName);});}catch(Exception e){message("重新加载文件失败："+e.getMessage());}});}
        void clearLocalLogs(){clearRevision++;warmRows=null;warmQuery=null;warmForce=false;if(chrome!=null)chrome.clearDetails();buffer.clear();force=true;dirty=true;matchedCount=0;editor.clearAndFollowLatest();wasFollowing=true;updateActions();}
        void clear(){
            DeviceInfo current=(DeviceInfo)device.getSelectedItem();
            if(file){clearLocalLogs();message("已清空文件视图");return;}
            if(current!=null&&current.ios()){clearLocalLogs();message("已清空本地视图，未清除 iPhone 设备日志");return;}
            if(current==null||!current.online){clearLocalLogs();return;}
            if(api==26){clearLocalLogs();Record skipped=new Record(System.currentTimeMillis(),0,0,"I","","Android 8.0（API 26）跳过设备缓冲区清除，仅清空本地视图。");skipped.system=true;buffer.add(skipped);return;}
            final String target=serial;halt(true);captureStarted=false;clearSince=System.currentTimeMillis();
            boolean first=clearingDevices.add(target);clearLocalLogs();message("本地日志已清空，正在后台清理设备缓冲…");
            if(!first)return;
            deviceHub.prepareDeviceClear(target);
            work.submit(()->{String failure=null;try{String value=adb.exec("-s",target,"shell","logcat","-c");if(!value.trim().isEmpty())throw new IOException(value.trim());}catch(Exception error){failure=error.getMessage();}
                final String error=failure;SwingUtilities.invokeLater(()->{
                    clearingDevices.remove(target);
                    if(!closed&&!file&&serial.equals(target)){
                        if(error==null)message("设备与本地日志缓存已清空");
                        else{Record failed=new Record(System.currentTimeMillis(),0,0,"I","","本地日志已清空，清理设备缓冲失败："+error);failed.system=true;buffer.add(failed);dirty=true;message(failed.message);}
                        updateActions();
                    }
                    // Resume whichever sessions still want this device; selection and manual pause stay unchanged.
                    for(Session next:new ArrayList<>(sessions))if(!next.closed&&!next.file&&next.wanted&&!next.paused&&next.process==null&&!next.connecting&&next.serial.equals(target))next.begin(false);
                });});
        }

    }
    volatile long sourceRevision;final List<String> findHistory=new ArrayList<>();final Map<String,Path> sourceIndex=new ConcurrentHashMap<>();
    Map<String,Object> paletteData(){Map<String,Object> colors=new LinkedHashMap<>();for(int i=0;i<levelColors.length;i++)colors.put("VDIWEA".substring(i,i+1),levelColors[i].getRGB());colors.put("syntax",logColors.data());return colors;}
    void restorePalette(Map<?,?> values){for(int i=0;i<levelColors.length;i++){Object value=values.get("VDIWEA".substring(i,i+1));if(value instanceof Number)levelColors[i]=new Color(((Number)value).intValue(),true);}if(values.get("syntax") instanceof Map)logColors.restore((Map<?,?>)values.get("syntax"));}
    void saveWorkspace(){WorkspaceState.saveAsync(this);}
    void saveWorkspaceNow(){if(qa)return;try{WorkspaceState.save(this);}catch(Exception e){globalMessage("保存工作区失败："+e.getMessage());}}
    void refreshAll(){for(Session session:sessions){session.force=true;session.dirty=true;}}
    void toggleFavorite(String value){if(value.trim().isEmpty())return;if(!favorites.remove(value))favorites.add(value);remember(value);syncFavorites();saveWorkspace();}
    void syncFavorites(){for(Session session:sessions)session.updateFavorite();if(workspace!=null)workspace.refresh();}
    boolean isMiniProgram(){if(sourceRoot.isEmpty())return false;Path root=Paths.get(sourceRoot);return Files.isRegularFile(root.resolve("project.config.json"))&&(Files.isRegularFile(root.resolve("game.json"))||Files.isRegularFile(root.resolve("app.json")));}
    boolean sourceExists(String value){try{return SourceLinks.parse(value).resolve(this)!=null;}catch(Exception e){return false;}}
    void indexSources(){sourceIndex.clear();sourceRevision++;if(sourceRoot.isEmpty())return;work.submit(()->{try{Path base=Paths.get(sourceRoot).toAbsolutePath().normalize();try(java.util.stream.Stream<Path> paths=Files.walk(base,20)){paths.filter(Files::isRegularFile).filter(p->p.getFileName().toString().matches(".*\\.(java|kt|cpp|c|h|js|jsx|ts|tsx)$")).limit(100000).forEach(p->{sourceIndex.put(base.relativize(p).toString().replace('\\','/'),p);sourceIndex.put(p.toString().replace('\\','/'),p);sourceIndex.putIfAbsent(p.getFileName().toString(),p);});}sourceRevision++;}catch(Exception e){SwingUtilities.invokeLater(()->globalMessage("建立源码索引时出错："+e.getMessage()));}});}
    void colorSettings(){new ColorSettings(this).showDialog();}
    void scratch(String value){String content=value.trim();if(content.isEmpty())return;String suffix=content.startsWith("{")||content.startsWith("[")?"json":content.startsWith("<")?"xml":"txt";try{Path folder=StoragePaths.scratches();Files.createDirectories(folder);Path path=Files.createTempFile(folder,"logcat-","."+suffix);Files.write(path,value.getBytes(StandardCharsets.UTF_8));JTextArea text=new JTextArea(value);text.setFont(new Font("JetBrains Mono",0,14));JScrollPane pane=new JScrollPane(text);pane.setPreferredSize(new Dimension(900,560));if(JOptionPane.showConfirmDialog(frame,pane,"临时文件："+path.getFileName(),JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)Files.write(path,text.getText().getBytes(StandardCharsets.UTF_8));}catch(Exception e){globalMessage(e.getMessage());}}
    static String quote(String value){return "\""+value.replace("\\","\\\\").replace("\"","\\\"")+"\"";}
    public static void theme(){AppTheme.installLaf(AppTheme.defaultTheme());}
    static void layout(Container c){c.doLayout();for(Component child:c.getComponents())if(child instanceof Container)layout((Container)child);}
    static void configureWindowChrome(JFrame frame){
        if(!com.formdev.flatlaf.util.SystemInfo.isWindows)return;
        JRootPane root=frame.getRootPane();
        root.putClientProperty(com.formdev.flatlaf.FlatClientProperties.USE_WINDOW_DECORATIONS,Boolean.TRUE);
        root.putClientProperty(com.formdev.flatlaf.FlatClientProperties.TITLE_BAR_SHOW_ICON,Boolean.FALSE);
        root.putClientProperty(com.formdev.flatlaf.FlatClientProperties.TITLE_BAR_SHOW_TITLE,Boolean.FALSE);
        root.putClientProperty(com.formdev.flatlaf.FlatClientProperties.TITLE_BAR_BACKGROUND,LightWorkspace.CHROME_BACKGROUND);
        root.putClientProperty(com.formdev.flatlaf.FlatClientProperties.TITLE_BAR_HEIGHT,28);
        WindowDisplayGuard.install(frame);
    }
    public static void main(String[] args)throws Exception {
        if(args.length==2&&args[0].equals("--associate-source")){Path path=Paths.get(args[1]).toAbsolutePath().normalize();if(!Files.isDirectory(path))throw new IOException("源码目录不存在");StoragePaths.initialize();Preferences config=StoragePaths.preferences();config.put("sourceRoot",path.toString());config.flush();System.out.println("已关联源码目录："+path);return;}

        if(args.length>0&&args[0].equals("--reference-preview")){System.setProperty("java.awt.headless","true");theme();SwingUtilities.invokeAndWait(()->{try{ReferencePreview.write(new File(args[1]));System.exit(0);}catch(Throwable e){e.printStackTrace();System.exit(1);}});return;}
        if(args.length>0&&args[0].equals("--qa")){System.setProperty("java.awt.headless","true");theme();SwingUtilities.invokeAndWait(()->{try{Desktop d=new Desktop(true);Session s=d.active;s.device.addItem(new DeviceInfo("emulator-5554","Pixel XL API 31",true,"device"));for(int i=0;i<29;i++){Record r=new Record(1672246800000L+i*113,22470,22584,i==5||i==17?"E":i==10?"W":i%3==0?"D":"I",i%3==0?"EGL_emulation":i%3==1?"ActivityManager":"Network",i==5?"FATAL EXCEPTION: main\njava.lang.IllegalStateException: Unable to load session\n\tat com.example.app.MainActivity.onCreate(MainActivity.java:42)\n\tCaused by: java.io.IOException: Connection timed out":i==10?"Skipped 154 frames! The application may be doing too much work on its main thread.":i==17?"<html><b>This log must remain plain text</b>":i%2==0?"GET https://example.com/api/session completed in "+(18+i)+" ms":"Displaying com.example.app/.MainActivity: +233ms");r.app="com.example.app";s.buffer.add(r);}s.state.setText("离线预览 · 示例日志");s.refresh();if(!s.editor.text.getText().contains("\n")||!s.editor.text.getText().contains("<html>"))throw new AssertionError("Multiline/plain text missing");
            s.queryText.setText("tag~:[");s.refresh();if(s.query.valid||s.editor.records.size()!=0)throw new AssertionError("Invalid query fallback failed");s.queryText.setText("");s.refresh();d.root.setSize(1520,760);layout(d.root);s.editor.follow=false;s.editor.scroll.getViewport().setViewPosition(new Point(0,0));layout(d.root);BufferedImage image=new BufferedImage(1520,760,BufferedImage.TYPE_INT_RGB);Graphics2D graphics=image.createGraphics();d.root.paint(graphics);graphics.dispose();ImageIO.write(image,"png",new File(args[1]));
            d.split(s,JSplitPane.HORIZONTAL_SPLIT);Session other=d.active;other.queryText.setText("level:ERROR");for(Record r:s.buffer.snapshot())other.buffer.add(r);other.refresh();s.refresh();if(s.editor.records.size()==other.editor.records.size())throw new AssertionError("Split filters not independent");d.closeSplit(other);if(d.sessions.size()!=1)throw new AssertionError("Split close failed");d.newTab();d.moveTab(d.tabs.getSelectedComponent(),-1);d.closeTab(d.tabs.getSelectedComponent());if(d.sessions.size()!=1)throw new AssertionError("Tab close failed");System.out.println("PASS desktop multiline, raw HTML, invalid-query fallback, independent split filters and tab lifecycle");System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.exit(1);}});return;}
        // Native Windows window decorations provide OS rounded corners, Snap, and safe HDMI/DPI hot-plug.
        if (com.formdev.flatlaf.util.SystemInfo.isWindows) System.setProperty("flatlaf.useWindowDecorations", "true");
        ExternalOpen.installPlatformHandlers();
        ExternalOpen.queueStartupArgs(args);
        BufferedImage logo = StartupSplash.loadLogo();
        CompletableFuture<Void> storageReady = CompletableFuture.runAsync(StoragePaths::initialize);
        SwingUtilities.invokeLater(() -> showStartup(logo, storageReady));
    }

    private static void showStartup(BufferedImage logo, CompletableFuture<Void> storageReady) {
        theme();
        JFrame frame = new JFrame(WINDOW_TITLE);
        configureWindowChrome(frame);
        if (logo != null) frame.setIconImages(StartupSplash.windowIcons(logo));
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        Dimension initial = WindowDisplayGuard.clampInitialSize(1680, 960, WindowDisplayGuard.primaryScreenBounds());
        frame.setSize(initial);
        frame.setMinimumSize(new Dimension(800, 450));
        frame.setLocationRelativeTo(null);
        StartupSplash splash = new StartupSplash(logo);
        splash.setFont(UIManager.getFont("Label.font"));
        frame.setContentPane(splash);
        frame.setVisible(true);
        splash.play(() -> storageReady.whenComplete((ignored, failure) -> SwingUtilities.invokeLater(() -> {
            if (!frame.isDisplayable()) return;
            if (failure != null) failure.printStackTrace();
            showWorkspace(frame);
        })));
    }

    private static void showWorkspace(JFrame frame) {
        Desktop desktop = new Desktop(false);
        desktop.frame = frame;
        desktop.installGlobalShortcuts();
        if (!AppTheme.DEFAULT_ID.equals(desktop.themeId)) {
            AppTheme.apply(desktop, AppTheme.byId(desktop.themeId), false, false);
        }
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) {
                desktop.closeWorkspace();
            }
        });
        frame.setContentPane(desktop.root);
        frame.validate();
        frame.repaint();
        boolean openingExternal = ExternalOpen.hasPendingExternalTargets();
        if (!openingExternal) {
            boolean freshInstall = consumeFreshInstallOnboarding(desktop.prefs, currentInstallId());
            boolean seenOnboarding = !freshInstall && desktop.prefs.getBoolean("onboardingShownV2", false);
            boolean doneTour = !freshInstall && desktop.prefs.getBoolean("onboardingTourDone", false);
            if (!seenOnboarding) {
                desktop.pendingFirstTour = !doneTour;
                SwingUtilities.invokeLater(() -> desktop.openOnboarding(true));
            } else if (!doneTour) {
                SwingUtilities.invokeLater(() -> desktop.startFeatureTour(null));
            }
        }
        ExternalOpen.attach(desktop);
        if (!StoragePaths.notice.isEmpty()) {
            JOptionPane.showMessageDialog(frame, StoragePaths.notice, "数据目录", JOptionPane.WARNING_MESSAGE);
        }
    }

    static String currentInstallId() {
        String prop = System.getProperty("loglens.installId");
        if (prop != null && !prop.trim().isEmpty()) return prop.trim();
        try {
            Path loc = Paths.get(Desktop.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path base = Files.isRegularFile(loc) ? loc.getParent() : loc;
            for (int depth = 0; depth < 3 && base != null; depth++, base = base.getParent()) {
                Path stamp = base.resolve(".loglens-install-id");
                if (Files.isRegularFile(stamp)) {
                    String val = new String(Files.readAllBytes(stamp), StandardCharsets.UTF_8).trim();
                    if (!val.isEmpty()) return val;
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /**
     * Returns true once per unique installation (fresh install, overwrite upgrade, or uninstall+reinstall),
     * resetting onboarding & tour flags so both checklists and spotlight guidance display once after install.
     */
    static boolean consumeFreshInstallOnboarding(Preferences prefs, String installId) {
        if (prefs == null || installId == null || installId.trim().isEmpty()) return false;
        String clean = installId.trim();
        String seen = prefs.get("onboardingSeenInstallId", "");
        if (clean.equals(seen)) return false;
        prefs.put("onboardingSeenInstallId", clean);
        prefs.putBoolean("onboardingShownV2", false);
        prefs.putBoolean("onboardingTourDone", false);
        try { prefs.flush(); } catch (Exception ignored) {}
        return true;
    }

    private void closeWorkspace() {
        if (!applications.busy.isEmpty()) {
            globalMessage("应用操作尚未完成，请等待结果后再关闭日志镜。");
            return;
        }
        if (workspace.network != null &&
            (!workspace.network.jsonEditor.confirmClose() || !workspace.network.api.openTabs.confirmClose())) return;
        saveWorkspaceNow();
        ExternalOpen.shutdown();
        uninstallGlobalShortcuts();
        workspace.closeNetwork();
        for (Session session : sessions) session.halt(false);
        if (deviceTools.recording.isEmpty()) {
            frame.dispose();
            System.exit(0);
        } else {
            deviceTools.stopAll();
            frame.setVisible(false);
            new Thread(() -> {
                long until = System.currentTimeMillis() + 45000;
                while (!deviceTools.recording.isEmpty() && System.currentTimeMillis() < until) {
                    try { Thread.sleep(100); }
                    catch (InterruptedException ignored) {}
                }
                System.exit(0);
            }, "loglens-recording-cleanup").start();
        }
    }
}

