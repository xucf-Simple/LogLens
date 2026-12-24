package com.loglens.desktop;

import com.loglens.core.Json;import com.loglens.core.Record;
import javax.swing.*;import javax.swing.event.*;import javax.swing.table.*;
import java.awt.*;import java.awt.datatransfer.StringSelection;import java.awt.event.*;import java.io.*;import java.net.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;import java.util.*;import java.util.List;import java.util.concurrent.*;import java.util.function.Consumer;

/** Network and API workspaces share the existing light chrome, not the log buffer. */
final class NetworkWorkspace extends JPanel {
    final Desktop owner;final ProxyDiagnostics diagnostics;final NetworkBridge bridge;final LabWorkspace lab;final JPanel sidebar=new JPanel(),main=new JPanel(new BorderLayout()),pages=new WorkspaceIndex.Pages();
    final AnalyticsHelp analyticsGuide=new AnalyticsHelp();
    static final String[] NETWORK_PAGES={"capture","connect","throttle","local","remote","breakpoints","compare","batch"};
    final JTabbedPane networkTabs=new JTabbedPane();boolean selectingNetworkTab;
    ApiWorkbench api;ApiCollections collectionView;final QrGenerator qr;final DeepLinkWorkspace deepLink;final JsonWorkspace jsonEditor;final TranslationWorkspace translation;
    final JPanel headerActions=Desktop.flow();
    final JLabel breadcrumb=new JLabel("工作区 / 调试工具");
    final JButton analyticsHelp=button("使用说明",()->{if(this.page.equals("analytics"))analyticsGuide.show(this);else ToolHelp.show(this,this.page,this.title.getText());});
    final JLabel title=new JLabel("网络会话"),status=new JLabel("代理未启动 · 请求由本机发出"),connection=new JLabel("代理未启动"),captureConnection=new JLabel("代理未启动 · 缓存 0 条");
    final Map<String,String> collectionProjects=new LinkedHashMap<>();
    String draftProject="";
    final ApiEnvironments environments = new ApiEnvironments(this);
    Map<String,Object> loadedCollection;
    final List<Map<String,Object>> rules=new ArrayList<>(),flows=new ArrayList<>(),collections=new ArrayList<>(),history=new ArrayList<>();final Queue<Map<String,Object>> incoming=new ArrayBlockingQueue<>(128);final java.util.concurrent.atomic.AtomicLong droppedFlows=new java.util.concurrent.atomic.AtomicLong();
    final JComboBox<String> bind=new JComboBox<>(new String[]{"仅本机 127.0.0.1","局域网 0.0.0.0"});final JSpinner port=number(8899,1,65535);final JTextField allowed=new JTextField(),upstreamCA=new JTextField(),proxyFilter=new JTextField(),clients=new JTextField("*");final JCheckBox decrypt=new JCheckBox("解密 HTTPS（设备需信任调试证书）",true);
    final JButton start=new JButton("启动代理"),stop=new JButton("停止代理"),send=new JButton("发送"),cancel=new JButton("取消请求"),labTools=button("切换工具",this::labMenu);Map<String,Object> proxyStatus=new LinkedHashMap<>();String page="capture",responseFile="";long flowWeight;
    NetworkCaptureView captureView;
    final FlowModel flowModel=new FlowModel();final JTable flowTable=new JTable(flowModel);final JTextArea flowMeta=area(false),requestText=area(false),responseText=area(false),relatedText=area(false);
    final DefaultListModel<String> localNames=new DefaultListModel<>(),remoteNames=new DefaultListModel<>(),collectionNames=new DefaultListModel<>();final JList<String> localList=new JList<>(localNames),remoteList=new JList<>(remoteNames),collectionList=new JList<>(collectionNames);
    final RuleEditor local=new RuleEditor("local"),remote=new RuleEditor("remote");
    final JCheckBox throttleEnabled=new JCheckBox("启用弱网"),shared=new JCheckBox("该客户端的并发请求共享总带宽",true);final JTextField throttleHost=new JTextField("*"),throttleClient=new JTextField("*");final JSpinner down=bandwidth(512),up=bandwidth(128),latency=number(400,0,60000),jitter=number(0,0,30000);
    final JComboBox<String> method=new JComboBox<>(new String[]{"GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS"}),bodyKind=new JComboBox<>(new String[]{"JSON","表单","原文","二进制文件","multipart 文件"}),auth=new JComboBox<>(new String[]{"无鉴权","Bearer Token","Basic Auth","API Key"});
    final JTextField url=new JTextField(),requestName=new JTextField("新请求"),requestFile=new JTextField(),authUser=new JTextField(),apiKeyName=new JTextField("X-Api-Key"),customCA=new JTextField(),clientCert=new JTextField(),clientKey=new JTextField();final JPasswordField credential=new JPasswordField(),clientKeyPassword=new JPasswordField();
    final JTextArea params=area(true),headers=area(true),body=area(true),variables=area(true),apiResponse=area(false),apiHeaders=area(false);final JCheckBox viaProxy=new JCheckBox("经 LogLens 代理（应用映射与弱网）"),redirect=new JCheckBox("跟随重定向",true);final JSpinner timeout=number(30,1,600);final JLabel responseInfo=new JLabel("尚未发送请求");
    final Map<String,JButton> nav=new LinkedHashMap<>();final javax.swing.Timer flush;
    NetworkWorkspace(Desktop owner){this(owner,null,null);}
    NetworkWorkspace(Desktop owner,TranslationService translationService,TranslationSettings translationSettings){
        super(null);this.owner=owner;diagnostics=new ProxyDiagnostics(this);qr=new QrGenerator(owner);deepLink=new DeepLinkWorkspace(this);jsonEditor=new JsonWorkspace(owner);translation=translationService==null?new TranslationWorkspace(owner):new TranslationWorkspace(owner,translationService,translationSettings,false);bridge=new NetworkBridge(owner);lab=new LabWorkspace(this);bridge.events=event->{if("proxyDiagnostic".equals(event.get("event")))diagnostics.receive(event);else lab.receive(event);};bridge.flow=flow->{if(!incoming.offer(flow)){incoming.poll();incoming.offer(flow);droppedFlows.incrementAndGet();}};setBackground(Desktop.BG);
        sidebar.setBackground(Desktop.PANEL);sidebar.setLayout(new BoxLayout(sidebar,BoxLayout.Y_AXIS));sidebar.setBorder(BorderFactory.createEmptyBorder(24,14,18,14));JLabel brand=new JLabel("日志镜 · LogLens");brand.setFont(brand.getFont().deriveFont(Font.BOLD,18f));sidebar.add(brand);sidebar.add(Box.createVerticalStrut(24));side("＋ 新建接口请求","api",()->{api.newDraft();showPage("api");});section("网络调试");side("网络会话","capture",()->showPage("capture"));section("接口集合");side("接口请求","api",()->showPage("api"));collectionList.setOpaque(false);collectionList.setBackground(Desktop.PANEL);collectionList.setFixedCellHeight(32);collectionList.addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&collectionList.getSelectedIndex()>=0){openCollectionRequest(collections.get(collectionList.getSelectedIndex()),owner.frame);}});JScrollPane cs=new JScrollPane(collectionList);cs.setBorder(null);cs.setOpaque(false);cs.getViewport().setOpaque(false);sidebar.add(cs);sidebar.add(Box.createVerticalGlue());JLabel note=new JLabel("配置本机保存 · 凭据不自动保存");note.setForeground(Desktop.MUTED);note.setFont(note.getFont().deriveFont(11f));sidebar.add(note);
        main.setBackground(Desktop.BG);JPanel heading=new JPanel(new BorderLayout(12,0));heading.setOpaque(false);heading.setBorder(BorderFactory.createEmptyBorder(17,24,11,24));title.setFont(title.getFont().deriveFont(Font.BOLD,20f));JPanel caption=new JPanel();caption.setLayout(new BoxLayout(caption,BoxLayout.Y_AXIS));caption.setOpaque(false);breadcrumb.setForeground(Desktop.MUTED);breadcrumb.setFont(breadcrumb.getFont().deriveFont(12f));breadcrumb.setBorder(BorderFactory.createEmptyBorder(0,0,6,0));caption.add(breadcrumb);caption.add(title);heading.add(caption);heading.add(headerActions,BorderLayout.EAST);main.add(heading,BorderLayout.NORTH);
        pages.setBackground(Desktop.BG);pages.setBorder(BorderFactory.createEmptyBorder(0,24,12,24));pages.add(networkPage(),"network");pages.add(rulePage(local,localList),"local");pages.add(rulePage(remote,remoteList),"remote");pages.add(apiPage(),"api");pages.add(qr,"qrcode");pages.add(deepLink,"deeplink");pages.add(jsonEditor,"jsoneditor");pages.add(translation,"translate");lab.install(pages);groupNetworkPages();
        for(javax.swing.text.JTextComponent field:Arrays.asList(flowMeta,requestText,responseText,captureView.requestJsonEditor.text,captureView.responseJsonEditor.text,api.responseEditor.text)){
            JPopupMenu selection=field.getComponentPopupMenu();
            if(selection==null){selection=new JPopupMenu();Desktop.item(selection,"复制",field::copy);field.setComponentPopupMenu(selection);}
            selection.add(TestQuickTools.selectionMenu(field,owner.workspace,false));
        }
        owner.workspace.toolActivity.observeToolControls(pages,()->page);main.add(pages);status.setOpaque(true);status.setBackground(Desktop.PANEL);status.setForeground(Desktop.MUTED);status.setBorder(BorderFactory.createEmptyBorder(9,16,9,16));main.add(status,BorderLayout.SOUTH);add(sidebar);add(main);
        if(!owner.qa)restore(NetworkState.load());refreshLists();flowTable.setAutoCreateRowSorter(true);captureView.configureTable();flowTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        flowTable.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting())selectFlow();});flush=new javax.swing.Timer(200,e->flushFlows());flush.start();local.edit(-1);remote.edit(-1);stop.setEnabled(false);cancel.setEnabled(false);showPage("capture");
    }
    static JSpinner number(int value,int min,int max){return new JSpinner(new SpinnerNumberModel(value,min,max,1));}
    static Number bandwidthValue(Object value){
        if(!(value instanceof Number))throw new IllegalArgumentException("带宽必须是数字");double number=((Number)value).doubleValue();
        if(!Double.isFinite(number)||number<0||number>10000000||java.math.BigDecimal.valueOf(number).stripTrailingZeros().scale()>2)throw new IllegalArgumentException("带宽须为 0–10000000 kbps，最多两位小数");
        if(number==Math.rint(number))return Integer.valueOf((int)number);return Double.valueOf(number);
    }
    static JSpinner bandwidth(int initial){
        SpinnerNumberModel model=new SpinnerNumberModel(initial,0,10000000,1){
            public void setValue(Object value){super.setValue(bandwidthValue(value));}
            Object adjacent(int direction){java.math.BigDecimal value=java.math.BigDecimal.valueOf(getNumber().doubleValue()).add(java.math.BigDecimal.valueOf(direction));if(value.signum()<0||value.compareTo(java.math.BigDecimal.valueOf(10000000))>0)return null;return bandwidthValue(value.doubleValue());}
            public Object getNextValue(){return adjacent(1);}public Object getPreviousValue(){return adjacent(-1);}
        };
        JSpinner spinner=new JSpinner(model);JSpinner.NumberEditor editor=new JSpinner.NumberEditor(spinner,"#,##0.##");editor.getFormat().setParseBigDecimal(true);
        javax.swing.text.NumberFormatter formatter=new javax.swing.text.NumberFormatter(editor.getFormat()){public Object stringToValue(String text)throws java.text.ParseException{Object value=super.stringToValue(text);try{return bandwidthValue(value);}catch(IllegalArgumentException error){throw new java.text.ParseException(error.getMessage(),0);}}};formatter.setValueClass(Number.class);editor.getTextField().setFormatterFactory(new javax.swing.text.DefaultFormatterFactory(formatter));spinner.setEditor(editor);spinner.setToolTipText("单位 kbps；支持两位小数，0 表示不限速");return spinner;
    }
    static void setBandwidth(JSpinner spinner,Object value){if(value instanceof Number)try{spinner.setValue(value);}catch(IllegalArgumentException ignored){}}
    static JTextArea area(boolean edit){JTextArea a=new JTextArea();a.setEditable(edit);a.setLineWrap(true);a.setWrapStyleWord(false);a.setFont(new Font(Font.MONOSPACED,0,13));a.setMargin(new Insets(10,10,10,10));a.setBackground(AppTheme.current().dark?Desktop.BG:new Color(251,252,254));a.setForeground(Desktop.TEXT);return a;}
    static JButton button(String text,Runnable action){JButton b=new JButton(text);b.setFont(b.getFont().deriveFont(13f));b.setMargin(new Insets(6,10,6,10));b.addActionListener(e->action.run());return b;}
    static final class WrapLayout extends FlowLayout {WrapLayout(){super(FlowLayout.LEFT,8,5);}public Dimension preferredLayoutSize(Container target){synchronized(target.getTreeLock()){int available=target.getWidth();Container ancestor=target;while(available<=0&&ancestor.getParent()!=null){ancestor=ancestor.getParent();available=ancestor.getWidth();}if(available<=0)available=800;Insets in=target.getInsets();available=Math.max(100,available-in.left-in.right-16);int x=0,rowHeight=0,height=10,maxWidth=0;for(Component c:target.getComponents())if(c.isVisible()){Dimension d=c.getPreferredSize();if(x>0&&x+d.width>available){maxWidth=Math.max(maxWidth,x);height+=rowHeight+5;x=0;rowHeight=0;}x+=d.width+8;rowHeight=Math.max(rowHeight,d.height);}return new Dimension(Math.max(maxWidth,x)+in.left+in.right,height+rowHeight+in.top+in.bottom);}}}
    static JPanel row(Component... children){JPanel p=new JPanel(new WrapLayout());p.setOpaque(false);for(Component c:children)p.add(c);return p;}
    static final class FormPanel extends JPanel implements Scrollable {protected void addImpl(Component c,Object constraints,int index){if(c instanceof JComponent)((JComponent)c).setAlignmentX(0);super.addImpl(c,constraints,index);}public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}public int getScrollableUnitIncrement(Rectangle v,int orientation,int direction){return 20;}public int getScrollableBlockIncrement(Rectangle v,int orientation,int direction){return 120;}public boolean getScrollableTracksViewportWidth(){return true;}public boolean getScrollableTracksViewportHeight(){return false;}}
    static JPanel column(){JPanel p=new FormPanel();p.setOpaque(false);p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));return p;}
    static JPanel field(String name,JComponent control){JPanel p=new JPanel(new BorderLayout(0,7));p.setOpaque(false);JLabel label=new JLabel(name);label.setForeground(Desktop.MUTED);label.setToolTipText(name);label.setFont(label.getFont().deriveFont(12f));p.add(label,BorderLayout.NORTH);p.add(control);return p;}
    static JPanel grid(Component... values){JPanel p=new JPanel(new GridLayout(0,2,18,15));p.setOpaque(false);for(Component value:values)p.add(value);return p;}
    static JSplitPane split(int orientation,Component first,Component second,double ratio){return new JSplitPane(orientation,first,second){boolean ready;public void doLayout(){if(!ready&&getWidth()>100&&getHeight()>100){ready=true;setDividerLocation(ratio);}super.doLayout();}};}
    static JScrollPane scroll(Component c){JScrollPane s=new JScrollPane(c);s.setBorder(null);s.getVerticalScrollBar().setUnitIncrement(20);s.getViewport().setBackground(Desktop.BG);if(c instanceof JTable)s.setColumnHeaderView(((JTable)c).getTableHeader());return s;}
    static JPanel form(JComponent... sections){JPanel p=column();for(JComponent section:sections){section.setAlignmentX(0);p.add(section);p.add(Box.createVerticalStrut(18));}return p;}
    void section(String text){JLabel label=new JLabel(text);label.setForeground(Desktop.MUTED);label.setFont(label.getFont().deriveFont(12f));label.setBorder(BorderFactory.createEmptyBorder(18,4,10,4));sidebar.add(label);}
    void side(String text,String key,Runnable action){JButton b=button(text,action);b.setHorizontalAlignment(SwingConstants.LEFT);if(!text.startsWith("＋")){b.setBorderPainted(false);b.setContentAreaFilled(false);b.setBorder(BorderFactory.createEmptyBorder(7,10,7,10));}b.setMaximumSize(new Dimension(Integer.MAX_VALUE,38));b.setAlignmentX(0);sidebar.add(b);sidebar.add(Box.createVerticalStrut(5));nav.put(key,b);}
    static boolean isNetworkPage(String name){return networkPageIndex(name)>=0;}
    static int networkPageIndex(String name){for(int i=0;i<NETWORK_PAGES.length;i++)if(NETWORK_PAGES[i].equals(name))return i;return -1;}
    String selectedTool(){return isNetworkPage(page)?"capture":page;}
    JPanel networkPage(){
        networkTabs.setName("network-session-tabs");networkTabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);networkTabs.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,14));
        networkTabs.putClientProperty("JTabbedPane.tabType","underlined");networkTabs.putClientProperty("FlatLaf.style","underlineColor: #2f6feb; inactiveUnderlineColor: #2f6feb; tabSelectionHeight: 2; selectedForeground: #2f6feb");networkTabs.putClientProperty("JTabbedPane.hasFullBorder",false);
        networkTabs.addTab("网络会话",capturePage());networkTabs.addTab("代理连接与证书",connectionPage());networkTabs.addTab("弱网模拟",throttlePage());
        networkTabs.setToolTipTextAt(0,"查看请求列表、交互详情和关联日志");networkTabs.setToolTipTextAt(1,"配置监听、手机接入与调试证书");networkTabs.setToolTipTextAt(2,"配置上下行带宽、延迟与作用范围");
        networkTabs.getAccessibleContext().setAccessibleName("网络会话页面切换");
        networkTabs.addChangeListener(e->{if(!selectingNetworkTab&&networkTabs.getSelectedIndex()>=0)showPage(NETWORK_PAGES[networkTabs.getSelectedIndex()]);});
        JPanel group=new JPanel(new BorderLayout());group.setName("tool-page-network");group.setOpaque(false);group.add(networkTabs);return group;
    }
    void groupNetworkPages(){
        String[] labels={"本地映射","远程映射","请求与响应断点","接口结果对比","批量接口回归"};
        for(int i=3;i<NETWORK_PAGES.length;i++){
            Component found=null;for(Component c:pages.getComponents())if(("tool-page-"+NETWORK_PAGES[i]).equals(c.getName())){found=c;break;}
            if(found==null)throw new IllegalStateException("Missing network page: "+NETWORK_PAGES[i]);
            pages.remove(found);networkTabs.addTab(labels[i-3],found);
        }
    }
    TerminalWorkspace terminal;
    TestQuickTools testTools;
    TestChecklistWorkspace checklistPage;
    RichNotesWorkspace notesPage;
    SettingsWorkspace settingsPage;
    WebViewInspectorWorkspace webviewPage;
    XmindWorkspace xmindPage;
    private final Map<Component, Integer> pageThemeStamp = new IdentityHashMap<>();
    RichNotesWorkspace ensureNotesPage(){
        if(notesPage==null){
            notesPage=new RichNotesWorkspace(this);
            pages.add(notesPage,"notes");
        }
        return notesPage;
    }
    TestChecklistWorkspace ensureChecklistPage(){
        if(checklistPage==null){
            checklistPage=new TestChecklistWorkspace(this);
            pages.add(checklistPage,"checklist");
        }
        return checklistPage;
    }
    XmindWorkspace ensureXmindPage(){
        if(xmindPage==null){
            xmindPage=new XmindWorkspace(this);
            pages.add(xmindPage,"xmind");
        }
        return xmindPage;
    }

    void showPage(String name){
        if("terminal".equals(name)&&terminal==null){
            terminal=new TerminalWorkspace(owner);
            pages.add(terminal,"terminal");
        }
        if("testtools".equals(name)&&testTools==null){
            testTools=new TestQuickTools(this);
            pages.add(testTools,"testtools");
        }
        if("checklist".equals(name)&&checklistPage==null){
            checklistPage=new TestChecklistWorkspace(this);
            pages.add(checklistPage,"checklist");
        }
        if("notes".equals(name)&&notesPage==null){
            notesPage=new RichNotesWorkspace(this);
            pages.add(notesPage,"notes");
        }
        if("settings".equals(name)&&settingsPage==null){
            settingsPage=new SettingsWorkspace(owner);
            pages.add(settingsPage,"settings");
        }
        if("webview".equals(name)&&webviewPage==null){
            webviewPage=new WebViewInspectorWorkspace(this);
            pages.add(webviewPage,"webview");
        }
        if("xmind".equals(name)&&xmindPage==null){
            xmindPage=new XmindWorkspace(this);
            pages.add(xmindPage,"xmind");
        }
        if(!"webview".equals(name)&&webviewPage!=null){
            webviewPage.onPageHidden();
        }
        if(!"notes".equals(name)&&notesPage!=null){
            notesPage.onPageHidden();
        }
        if(!"xmind".equals(name)&&xmindPage!=null){
            xmindPage.onPageHidden();
        }
        if(!"settings".equals(name)&&settingsPage!=null&&settingsPage.onboardingPanel.firstLaunchMode){
            settingsPage.onboardingPanel.markOnboardingSeen();
        }
        boolean enteringJson=name.equals("jsoneditor")&&!name.equals(page);
        page=name;int networkIndex=networkPageIndex(name);
        if(networkIndex>=0&&networkTabs.getSelectedIndex()!=networkIndex){selectingNetworkTab=true;try{networkTabs.setSelectedIndex(networkIndex);}finally{selectingNetworkTab=false;}}

        ((CardLayout)pages.getLayout()).show(pages,networkIndex>=0?"network":name);
        status.setVisible(!name.equals("qrcode")&&!name.equals("deeplink")&&!name.equals("jsoneditor")&&!name.equals("translate")&&!name.equals("terminal")&&!name.equals("testtools")&&!name.equals("checklist")&&!name.equals("notes")&&!name.equals("settings")&&!name.equals("webview")&&!name.equals("xmind"));if(name.equals("deeplink"))deepLink.refreshDevices();if(name.equals("qrcode"))qr.refreshDevices();
        title.setText(networkIndex>=0?"网络会话":name.equals("settings")?"设置":name.equals("xmind")?"Xmind 工具箱":name.equals("webview")?"WebView 调试":name.equals("checklist")?"测试清单":name.equals("notes")?"随手笔记":name.equals("testtools")?"测试快捷工具":name.equals("terminal")?"终端":name.equals("translate")?"翻译工具":name.equals("jsoneditor")?"JSON 编辑器":name.equals("deeplink")?"Deep Link 调试":name.equals("qrcode")?"二维码生成":name.equals("api")?"接口工作台":name.equals("local")?"本地映射":name.equals("remote")?"远程映射":lab.title(name));
        breadcrumb.setText(name.equals("settings")?"工作区 / 系统设置":"工作区 / 调试工具");
        nav.forEach((key,b)->{b.setBackground(key.equals(selectedTool())?AppTheme.current().rowHighlight:Desktop.PANEL);b.setContentAreaFilled(key.equals(selectedTool()));});
        boolean json=name.equals("jsoneditor"),apiPage=name.equals("api"),xmind=name.equals("xmind"),xmindFull=xmind&&xmindPage!=null&&xmindPage.fullscreen,wvInspect=name.equals("webview")&&webviewPage!=null&&webviewPage.isInspectingTab();
        breadcrumb.setVisible(!json&&!apiPage&&!xmind&&!wvInspect);
        JPanel heading=(JPanel)((BorderLayout)main.getLayout()).getLayoutComponent(BorderLayout.NORTH);
        heading.setVisible(!apiPage&&!wvInspect&&!json&&!xmind);
        heading.setBorder(BorderFactory.createEmptyBorder(17,24,11,24));
        pages.setBorder(BorderFactory.createEmptyBorder(xmindFull?0:(wvInspect?4:((json||xmind)?4:(apiPage?10:0))),xmindFull?0:(wvInspect?10:((json||xmind)?10:(apiPage?14:24))),xmindFull?0:(wvInspect?6:((json||xmind)?6:12)),xmindFull?0:(wvInspect?10:((json||xmind)?10:(apiPage?16:24)))));
        if(owner.workspace!=null){
            if(enteringJson&&owner.workspace.network==this&&isVisible())owner.workspace.prepareJsonWorkspace();
            if(owner.workspace.network==this)owner.workspace.syncSidebar();
            owner.workspace.refresh();
            owner.workspace.revalidate();
            owner.workspace.repaint();
        }
        if("terminal".equals(name))terminal.entered();
        if("settings".equals(name)){settingsPage.syncLayoutMode();settingsPage.refresh();}
        if("webview".equals(name))webviewPage.onPageShown();
        if("notes".equals(name))notesPage.onPageShown();
        if("xmind".equals(name))xmindPage.onPageShown();
        Component activeCard=visiblePageComponent();
        if(activeCard!=null&&pageThemeStamp.getOrDefault(activeCard,-1)!=AppTheme.themeGeneration){
            syncPageTheme(activeCard,AppTheme.current(),true);
        }
        lab.opened(name);revalidate();repaint();
    }
    void refreshWebViewChrome(){
        if(!"webview".equals(page))return;
        boolean wvInspect=webviewPage!=null&&webviewPage.isInspectingTab();
        breadcrumb.setVisible(!wvInspect);
        JPanel heading=(JPanel)((BorderLayout)main.getLayout()).getLayoutComponent(BorderLayout.NORTH);
        if(heading!=null)heading.setVisible(!wvInspect);
        pages.setBorder(BorderFactory.createEmptyBorder(wvInspect?4:0,wvInspect?10:24,wvInspect?6:12,wvInspect?10:24));
        main.revalidate();main.repaint();
    }
    void refreshXmindChrome(){
        if(!"xmind".equals(page))return;
        boolean full=xmindPage!=null&&xmindPage.fullscreen;
        pages.setBorder(BorderFactory.createEmptyBorder(full?0:4,full?0:10,full?0:6,full?0:10));
        if(owner.workspace!=null){
            owner.workspace.revalidate();
            owner.workspace.doLayout();
            owner.workspace.repaint();
        }
        main.revalidate();main.repaint();
    }
    Component visiblePageComponent(){
        for(Component c:pages.getComponents())if(c.isVisible())return c;
        return null;
    }
    void updateVisibleUI(){
        JPanel heading=(JPanel)((BorderLayout)main.getLayout()).getLayoutComponent(BorderLayout.NORTH);
        if(heading!=null)AppTheme.updateSubtreeUI(heading);
        AppTheme.updateSubtreeUI(status);
        Component activeCard=visiblePageComponent();
        if(activeCard!=null)AppTheme.updateSubtreeUI(activeCard);
    }
    void syncPageTheme(Component comp,AppTheme.Spec spec,boolean updateUi){
        if(comp==null)return;
        if(updateUi)AppTheme.updateSubtreeUI(comp);
        if(comp==settingsPage)settingsPage.applyTheme();
        else if(comp==checklistPage)checklistPage.applyTheme();
        else if(comp==notesPage)notesPage.applyTheme();
        else if(comp==jsonEditor)jsonEditor.applyTheme();
        else if(comp==terminal)terminal.applyTheme();
        else if(comp==webviewPage)webviewPage.applyTheme();
        else if(comp==xmindPage)xmindPage.applyTheme();
        else if("tool-page-network".equals(comp.getName())&&captureView!=null)captureView.applyTheme();
        AppTheme.rethemeTree(comp,spec);
        pageThemeStamp.put(comp,AppTheme.themeGeneration);
    }
    void applyTheme(){applyTheme(true);}
    void applyTheme(boolean includeHidden){
        AppTheme.Spec spec=AppTheme.current();
        setBackground(Desktop.BG);
        sidebar.setBackground(Desktop.PANEL);
        collectionList.setBackground(Desktop.PANEL);
        main.setBackground(Desktop.BG);
        pages.setBackground(Desktop.BG);
        title.setForeground(Desktop.TEXT);
        breadcrumb.setForeground(Desktop.MUTED);
        status.setBackground(Desktop.PANEL);
        status.setForeground(Desktop.MUTED);
        nav.forEach((key,b)->{b.setBackground(key.equals(selectedTool())?spec.rowHighlight:Desktop.PANEL);b.setContentAreaFilled(key.equals(selectedTool()));});
        Component visible=visiblePageComponent();
        if(visible!=null){
            syncPageTheme(visible,spec,false);
        }
        if(includeHidden){
            for(Component comp:pages.getComponents()){
                if(comp!=visible&&pageThemeStamp.getOrDefault(comp,-1)!=AppTheme.themeGeneration){
                    syncPageTheme(comp,spec,!owner.qa);
                }
            }
        }
        revalidate();
        repaint();
    }
    public void doLayout(){int sw=getParent() instanceof LightWorkspace?0:getWidth()>=1000?248:0;sidebar.setVisible(sw>0);sidebar.setBounds(0,0,sw,getHeight());main.setBounds(sw,0,Math.max(0,getWidth()-sw),getHeight());}
    void message(String value){status.setText(value);status.setToolTipText(value);}
    void call(String action,Map<String,Object> args,Consumer<Map<String,Object>> done){final String activityPage=page;diagnostics.operation(action,"开始",args,null);message("正在处理…");owner.work.submit(()->{NetworkBridge.Call request=bridge.call(action,args);request.future.whenComplete((value,error)->SwingUtilities.invokeLater(()->{if(error!=null){owner.workspace.toolActivity.command(activityPage,action,false);diagnostics.operation(action,"失败",args,error);if(!Boolean.TRUE.equals(proxyStatus.get("running")))start.setEnabled(true);message("失败："+NetworkBridge.error(error));return;}owner.workspace.toolActivity.command(activityPage,action,true);diagnostics.operation(action,"完成",args,null);message("操作已完成");done.accept(value);}));});}
    Map<String,Object> config(){List<Object> ruleData=new ArrayList<>(rules);return WorkspaceState.map("rules",ruleData,"throttle",throttleData(),"upstreamCA",upstreamCA.getText().trim(),"breakpoints",lab.breakpoints(),"scenario",lab.scenario());}
    Map<String,Object> throttleData(){return WorkspaceState.map("enabled",throttleEnabled.isSelected(),"download",down.getValue(),"upload",up.getValue(),"latency",latency.getValue(),"jitter",jitter.getValue(),"host",throttleHost.getText().trim(),"client",throttleClient.getText().trim(),"shared",shared.isSelected());}
    void apply(){Map<String,Object> data=config();call("configure",WorkspaceState.map("config",data),v->{save();message("网络规则已应用 · 版本 "+v.get("version")+" · 新映射作用于后续请求，弱网即时更新在途传输");});}
    void save(){
        try{writeState(false,null);}
        catch(Exception e){message("保存网络配置失败："+e.getMessage());}
    }
    void writeState(boolean clearDraft,String renamedDraft) throws Exception{
        if(owner.qa)return;
        Map<String,Object> savedDraft=null;
        if(!clearDraft){
            try{savedDraft=NetworkState.safeDraft(draft(false));}
            catch(Exception ignored){}
            if(savedDraft!=null&&renamedDraft!=null)savedDraft.put("name",renamedDraft);
        }
        NetworkState.save(WorkspaceState.map("config",savedConfig(),"lab",lab.state(),"draft",savedDraft,
            "collections",collections,"collectionProjects",collectionProjects,"draftProject",draftProject,"apiEnvironments",environments.state(),
            "draftCollectionName",loadedCollection==null?null:loadedCollection.get("name"),
            "history",history,"port",port.getValue(),"allowed",allowed.getText(),"tls",decrypt.isSelected(),"apiUi",api.uiState()));
    }
    void restore(Map<String,Object> data){try{Map<?,?> c=data.get("config") instanceof Map?(Map<?,?>)data.get("config"):Collections.emptyMap();if(data.get("lab") instanceof Map)lab.restore((Map<?,?>)data.get("lab"));upstreamCA.setText(Objects.toString(c.get("upstreamCA"),""));if(c.get("rules") instanceof List)for(Object r:(List<?>)c.get("rules"))if(r instanceof Map)rules.add((Map<String,Object>)r);if(c.get("throttle") instanceof Map){Map<?,?> t=(Map<?,?>)c.get("throttle");throttleEnabled.setSelected(Boolean.TRUE.equals(t.get("enabled")));setBandwidth(down,t.get("download"));setBandwidth(up,t.get("upload"));setNumber(latency,t.get("latency"));setNumber(jitter,t.get("jitter"));throttleHost.setText(Objects.toString(t.get("host"),"*"));throttleClient.setText(Objects.toString(t.get("client"),"*"));shared.setSelected(!Boolean.FALSE.equals(t.get("shared")));}if(data.get("collectionProjects") instanceof Map)
            ((Map<?,?>)data.get("collectionProjects")).forEach((id,label)->{
                if(id instanceof String&&!((String)id).isEmpty()&&label instanceof String&&!((String)label).trim().isEmpty())
                    collectionProjects.put((String)id,(String)label);
            });
        environments.restore(data.get("apiEnvironments"));
        if(data.get("draft") instanceof Map){
            loadDraft((Map<String,Object>)data.get("draft"));
            draftProject=knownProject(Objects.toString(data.get("draftProject"),""));
        }if(data.get("collections") instanceof List)for(Object c1:(List<?>)data.get("collections"))if(c1 instanceof Map)collections.add((Map<String,Object>)c1);if(data.get("draftCollectionName") instanceof String)loadedCollection=findCollection(draftProject,(String)data.get("draftCollectionName"));if(data.get("history") instanceof List)for(Object h:(List<?>)data.get("history"))if(h instanceof Map)history.add((Map<String,Object>)h);setNumber(port,data.get("port"));allowed.setText(Objects.toString(data.get("allowed"),""));decrypt.setSelected(!Boolean.FALSE.equals(data.get("tls")));api.restoreUi(data.get("apiUi"));api.markClean();}catch(Exception e){message("部分网络配置未恢复："+e.getMessage());}}
    static void setNumber(JSpinner spinner,Object n){if(n instanceof Number)try{spinner.setValue(((Number)n).intValue());}catch(Exception ignored){}}
    JPanel capturePage(){captureView=new NetworkCaptureView(this);return captureView;}
    static final class TimeCell implements Comparable<TimeCell> {
        final double time;final int index;final String text;
        TimeCell(double time,int index,String text){this.time=time;this.index=index;this.text=text;}
        @Override public int compareTo(TimeCell o){
            int c=Double.compare(time,o.time);
            return c!=0?c:Integer.compare(index,o.index);
        }
        @Override public String toString(){return text;}
    }
    final class FlowModel extends AbstractTableModel {final String[] names={"时间","方法","地址","状态","耗时","命中规则","客户端"};public int getRowCount(){return flows.size();}public int getColumnCount(){return names.length;}public String getColumnName(int c){return names[c];}public Object getValueAt(int r,int c){Map<String,Object> f=flows.get(r);if(c==0){double t=num(f.get("time"));return new TimeCell(t,r,new SimpleDateFormat("HH:mm:ss.SSS").format(new Date((long)(t*1000))));}return c==1?f.get("method"):c==2?f.get("url"):c==3?f.get("status"):c==4?f.get("elapsedMs")+" ms":c==5?f.get("rule"):f.get("client");}}
    static double num(Object x){return x instanceof Number?((Number)x).doubleValue():0;}
    void flushFlows(){
        diagnostics.flush();
        if(page.equals("deeplink"))deepLink.refreshDevices();if(page.equals("qrcode"))qr.refreshDevices();
        int count=0,previousSize=flows.size();boolean trimmed=false;Set<Integer> updated=new LinkedHashSet<>();Map<String,Object> selected=selectedFlow();Object selectedId=selected==null?null:selected.get("id");Map<String,Object> flow;
        while(count++<100&&(flow=incoming.poll())!=null){int old=-1;for(int i=0;i<flows.size();i++)if(Objects.equals(flow.get("id"),flows.get(i).get("id"))){old=i;break;}long weight=Json.write(flow).length()*2L;if(old>=0){flowWeight-=Json.write(flows.set(old,flow)).length()*2L;updated.add(old);}else flows.add(flow);flowWeight+=weight;while(flows.size()>2000||flowWeight>16*1024*1024){flowWeight-=Json.write(flows.remove(0)).length()*2L;trimmed=true;}}
        if(count>1){
            if(trimmed)flowModel.fireTableDataChanged();
            else{
                if(flows.size()>previousSize)flowModel.fireTableRowsInserted(previousSize,flows.size()-1);
                for(int row:updated)if(row<previousSize)flowModel.fireTableRowsUpdated(row,row);
            }
            if(selectedId!=null){
                int matching=-1;
                for(int i=0;i<flows.size();i++)if(Objects.equals(selectedId,flows.get(i).get("id"))){matching=i;break;}
                int visible=matching<0?-1:flowTable.convertRowIndexToView(matching);
                if(visible<0){
                    flowTable.clearSelection();
                    selectFlow();
                }else if(flowTable.getSelectedRow()!=visible){
                    flowTable.setRowSelectionInterval(visible,visible);
                }else if(trimmed||updated.contains(matching)){
                    selectFlow();
                }
            }
            updateCaptureStatus();
            captureView.refreshDomains();
        }
        lab.flush();
    }
    Map<String,Object> savedConfig(){Map<String,Object> value=config();Map<String,Object> scene=NetworkState.safeDraft(lab.scenario());scene.put("enabled",false);value.put("scenario",scene);List<Object> points=new ArrayList<>();for(Object rule:lab.breakpoints()){Map<String,Object> copy=new LinkedHashMap<>((Map<String,Object>)rule);copy.put("enabled",false);points.add(copy);}value.put("breakpoints",points);return value;}
    void addToolMenuItems(JComponent menu){
        for(String[] entry:owner.workspace.orderedTools()){
            JMenuItem item=new JMenuItem(entry[1]);
            item.addActionListener(e->showPage(entry[0]));
            menu.add(item);
        }
    }
    void labMenu(){JPopupMenu menu=new JPopupMenu();addToolMenuItems(menu);if(labTools.isShowing())menu.show(labTools,0,labTools.getHeight());}
    void updateCaptureStatus(){captureConnection.setText((Boolean.TRUE.equals(proxyStatus.get("running"))?"代理采集中":"代理已停止")+" · 缓存 "+flows.size()+" 条 · 正文预览最多 64KiB"+(droppedFlows.get()>0?" · 界面繁忙，已跳过 "+droppedFlows.get()+" 条旧记录":""));}
    void clearFlows(){
        incoming.clear();flows.clear();flowWeight=0;droppedFlows.set(0);
        flowModel.fireTableDataChanged();flowTable.clearSelection();captureView.refreshDomains();selectFlow();updateCaptureStatus();
    }
    Map<String,Object> selectedFlow(){
        int row=flowTable.getSelectedRow();
        if(row<0||row>=flowTable.getRowCount())return null;
        int index=flowTable.convertRowIndexToModel(row);
        return index<flows.size()?flows.get(index):null;
    }
    void selectFlow(){
        Map<String,Object> f=selectedFlow();
        captureView.showFlow(f);
        if(f==null){
            for(JTextArea text:Arrays.asList(flowMeta,requestText,responseText,relatedText))
                if(text.getDocument().getLength()>0)text.setText("");
            return;
        }
        flowMeta.setText("客户端协议："+flowField(f,"protocol")+"\n上游协议："+flowField(f,"upstreamProtocol")+
            "\n故障场景："+Objects.toString(f.get("scenario"),"无")+"\n断点修改："+(Boolean.TRUE.equals(f.get("breakpointEdited"))?"是":"否")+
            "\n说明："+flowField(f,"note")+"\n原始地址："+Objects.toString(f.get("originalURL"),flowField(f,"url"))+
            "\n实际目标："+flowField(f,"target")+"\n客户端："+flowField(f,"client")+"\n规则："+flowField(f,"rule")+
            " / 版本 "+flowField(f,"ruleVersion")+"\n上传 / 下载："+flowField(f,"uploadBytes")+" / "+flowField(f,"downloadBytes")+" 字节"+
            "\n请求标识："+flowField(f,"requestId")+"\n错误："+flowField(f,"error")+
            "\n\n请求头：\n"+headerText(f.get("requestHeaders"))+"\n响应头：\n"+headerText(f.get("responseHeaders")));
        requestText.setText(pretty(Objects.toString(f.get("requestBody"),"")));
        responseText.setText(pretty(Objects.toString(f.get("responseBody"),"")));
        for(JTextArea text:Arrays.asList(flowMeta,requestText,responseText))text.setCaretPosition(0);
        captureView.refreshBodyEditors();
        String id=Objects.toString(f.get("requestId"),"");
        StringBuilder logs=new StringBuilder();
        if(!id.isEmpty())for(Desktop.Session session:owner.sessions)
            for(Record record:session.buffer.snapshot())if(record.message.contains(id))logs.append(record.line()).append('\n');
        relatedText.setText(id.isEmpty()?"请求没有可用的 request_id / trace_id；无法精确关联 App 日志。":
            logs.length()==0?"标识："+id+"\n当前日志缓存中未找到共同标识。":logs.toString());
        relatedText.setCaretPosition(0);
    }
    private static String flowField(Map<String,Object> flow,String key){
        String text=Objects.toString(flow.get(key),"");
        return text.isEmpty()?"—":text;
    }
    static List<Object> replayHeaders(Object raw){
        List<Object> out=new ArrayList<>();
        Set<String> skip=new HashSet<>(Arrays.asList("host","content-length","transfer-encoding","connection","keep-alive","proxy-connection","te","upgrade","accept-encoding"));
        if(raw instanceof List){
            for(Object p:(List<?>)raw){
                if(p instanceof List&&((List<?>)p).size()==2){
                    String k=Objects.toString(((List<?>)p).get(0),"").trim();
                    String v=Objects.toString(((List<?>)p).get(1),"");
                    if(k.isEmpty()||k.startsWith(":")||skip.contains(k.toLowerCase(Locale.ROOT)))continue;
                    out.add(Arrays.asList(k,v));
                }
            }
        }
        return out;
    }
    static String decodeQueryPart(String part){
        try{return URLDecoder.decode(part,StandardCharsets.UTF_8.name());}
        catch(Exception ignored){return part;}
    }
    static Map<String,Object> buildReplayDraft(Map<String,Object> f){
        String rawUrl=Objects.toString(f.get("url"),"");
        String baseUrl=rawUrl;
        List<Object> queryPairs=new ArrayList<>();
        int qAt=rawUrl.indexOf('?');
        if(qAt>=0){
            int hashAt=rawUrl.indexOf('#',qAt);
            String queryStr=hashAt>=0?rawUrl.substring(qAt+1,hashAt):rawUrl.substring(qAt+1);
            String fragment=hashAt>=0?rawUrl.substring(hashAt):"";
            baseUrl=rawUrl.substring(0,qAt)+fragment;
            if(!queryStr.isEmpty()){
                for(String seg:queryStr.split("&")){
                    if(seg.isEmpty())continue;
                    int eq=seg.indexOf('=');
                    String k=eq>=0?decodeQueryPart(seg.substring(0,eq)):decodeQueryPart(seg);
                    String v=eq>=0?decodeQueryPart(seg.substring(eq+1)):"";
                    if(!k.isEmpty())queryPairs.add(Arrays.asList(k,v));
                }
            }
        }
        String name="抓包重发请求";
        try{
            URI uri=new URI(baseUrl);
            String path=uri.getPath();
            if(path!=null&&!path.isEmpty()&&!path.equals("/"))name=path;
            else if(uri.getHost()!=null&&!uri.getHost().isEmpty())name=uri.getHost();
        }catch(Exception ignored){}
        List<Object> cleanHeaders=replayHeaders(f.get("requestHeaders"));
        String bodyText=Objects.toString(f.get("requestBody"),"");
        String bodyKindVal="raw";
        String lowerHeaders=headerText(cleanHeaders).toLowerCase(Locale.ROOT);
        if(lowerHeaders.contains("application/x-www-form-urlencoded"))bodyKindVal="form";
        else if(lowerHeaders.contains("multipart/form-data"))bodyKindVal="multipart";
        Map<String,Object> req=WorkspaceState.map(
            "name",name,
            "url",baseUrl,
            "method",Objects.toString(f.get("method"),"GET"),
            "headers",cleanHeaders,
            "queryPairs",queryPairs,
            "body",bodyText,
            "bodyKind",bodyKindVal,
            "variables",Collections.emptyMap()
        );
        return req;
    }
    void replay(){
        Map<String,Object> f=selectedFlow();if(f==null)return;
        Map<String,Object> req=buildReplayDraft(f);
        if(!api.openDraft(req))return;
        // Carry over original captured response for immediate reference & first-replay diffing
        String resBody=Objects.toString(f.get("responseBody"),"");
        String resHeaders=headerText(f.get("responseHeaders"));
        Object statusObj=f.get("status");
        int statusCode=statusObj instanceof Number?((Number)statusObj).intValue():0;
        if(!resBody.isEmpty()||!resHeaders.isEmpty()||statusCode>0){
            ApiRequestTabs.Tab tab=api.openTabs.active;
            String info="原抓包响应 · HTTP "+(statusCode>0?statusCode:"—")+" · "+Objects.toString(f.get("elapsedMs"),"0")+" ms（修改上方参数后点「发送」重发）";
            String fullHeaders=resHeaders+(resHeaders.isEmpty()?"":"\n")+"实际 URL："+Objects.toString(f.get("url"),"");
            tab.response=new ApiRequestTabs.Response(pretty(resBody),fullHeaders,info,"");
            tab.latest=WorkspaceState.map("body",resBody,"status",statusCode,"elapsedMs",f.get("elapsedMs"),"partial",false);
            api.openTabs.render(tab);
        }
        message("已带入原请求的地址、参数、请求头、正文与原抓包响应；修改后点击「发送」重发。");
    }
    void copyFlowCurl(){
        Map<String,Object> f=selectedFlow();if(f==null)return;
        String curl=CurlHarExport.fromFlow(f);
        copy(curl);
        owner.workspace.toolActivity.add("capture","复制为 cURL","完成");
        message("已复制 cURL 命令到剪贴板");
    }
    void diagnoseFlow(){
        Map<String,Object> f=selectedFlow();if(f==null)return;
        String summary="请求："+Objects.toString(f.get("method"),"GET")+" "+Objects.toString(f.get("url"),"")
            +"\n状态："+Objects.toString(f.get("status"),"—")+" · 耗时 "+Objects.toString(f.get("elapsedMs"),"—")+" ms"
            +"\n错误："+Objects.toString(f.get("error"),"无")
            +"\n\n请求头：\n"+headerText(f.get("requestHeaders"))
            +"\n请求正文：\n"+Objects.toString(f.get("requestBody"),"")
            +"\n\n响应头：\n"+headerText(f.get("responseHeaders"))
            +"\n响应正文：\n"+Objects.toString(f.get("responseBody"),"");
        LogAiPanel.showTextDiagnosis(captureView,owner,"AI 诊断网络请求","capture","AI 诊断接口",summary);
    }
    void exportHar(){
        if(flows.isEmpty()){message("当前没有可导出的抓包记录。");return;}
        JFileChooser c=new JFileChooser(StoragePaths.exports().toFile());
        c.setSelectedFile(new File("LogLens-capture.har"));
        if(c.showSaveDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;
        Path output=c.getSelectedFile().toPath();
        if(!overwrite(output))return;
        List<Map<String,Object>> snapshot=new ArrayList<>(flows);
        owner.work.submit(()->{
            try{
                String har=CurlHarExport.toHar(snapshot);
                Files.write(output,har.getBytes(StandardCharsets.UTF_8));
                SwingUtilities.invokeLater(()->{
                    owner.workspace.toolActivity.add("capture","导出 HAR","完成");
                    message("已导出 HAR 1.2（已脱敏认证头与查询凭据）："+output);
                });
            }catch(Exception e){
                SwingUtilities.invokeLater(()->message("导出 HAR 失败："+e.getMessage()));
            }
        });
    }
    void fromFlow(RuleEditor editor){Map<String,Object> f=selectedFlow();if(f==null)return;editor.edit(-1);editor.pattern.setText(Objects.toString(f.get("url"),""));editor.method.setSelectedItem(Objects.toString(f.get("method"),"*"));showPage(editor.kind);}
    void exportFlows(){JFileChooser c=new JFileChooser(StoragePaths.exports().toFile());c.setSelectedFile(new File("LogLens-network.json"));if(c.showSaveDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;List<Object> safe=new ArrayList<>();for(Map<String,Object> f:flows){Map<String,Object> v=new LinkedHashMap<>(f);v.put("requestHeaders",NetworkState.safeHeaders(f.get("requestHeaders")));v.put("responseHeaders",NetworkState.safeHeaders(f.get("responseHeaders")));v.put("requestBody","[默认不导出请求正文，避免泄漏凭据]");v.put("responseBody","[默认不导出响应正文，可在界面单独复制]");v.put("url",NetworkState.safeUrl(Objects.toString(f.get("url"),"")));v.put("target",NetworkState.safeUrl(Objects.toString(f.get("target"),"")));safe.add(v);}Path output=c.getSelectedFile().toPath();if(!overwrite(output))return;owner.work.submit(()->{try{Files.write(output,Json.write(WorkspaceState.map("format","LogLens Network 1","previewLimit",65536,"flows",safe)).getBytes(StandardCharsets.UTF_8));SwingUtilities.invokeLater(()->message("已导出网络会话（正文为有限预览）："+output));}catch(Exception e){SwingUtilities.invokeLater(()->message(e.getMessage()));}});}

    JPanel rulePage(RuleEditor editor,JList<String> list){return NetworkToolPages.rules(this,editor,list);}
    int ruleIndex(String kind,int visible){for(int i=0,n=0;i<rules.size();i++)if(kind.equals(rules.get(i).get("kind"))){if(n++==visible)return i;}return -1;}
    void refreshLists(){localNames.clear();remoteNames.clear();for(Map<String,Object> r:rules)("local".equals(r.get("kind"))?localNames:remoteNames).addElement((Boolean.FALSE.equals(r.get("enabled"))?"○ ":"● ")+Objects.toString(r.get("name"),"规则")+" · "+r.get("pattern"));collectionNames.clear();for(Map<String,Object> c:collections)collectionNames.addElement(Objects.toString(c.get("name"),"请求"));if(collectionView!=null)collectionView.refresh();
        if(owner.workspace!=null&&owner.workspace.network==this&&owner.workspace.apiCollections!=null)
            owner.workspace.apiCollections.refresh();
    }
    void updateCollectionEditorState(boolean dirty) {
        if (owner.workspace != null && owner.workspace.network == this && owner.workspace.apiCollections != null)
            owner.workspace.apiCollections.updateEditorState(dirty);
    }
    final class RuleEditor extends JPanel {
        final String kind;int index=-1;final JTextField name=new JTextField(),pattern=new JTextField(),file=new JTextField(),target=new JTextField(),scope=new JTextField("*"),testUrl=new JTextField();final JComboBox<String> method=new JComboBox<>(new String[]{"*","GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS"});final JCheckBox enabled=new JCheckBox("启用此规则",true),query=new JCheckBox("匹配查询参数"),credentials=new JCheckBox("跨域传递 Authorization / Cookie（默认移除）"),preserve=new JCheckBox("保留原查询参数",true),missingError=new JCheckBox("文件缺失时返回错误（默认回源并标记）");final JSpinner code=number(200,200,599);final JTextArea responseHeaders=area(true);final JLabel matchResult=new JLabel("支持通配符 *，规则顺序为同类型首个命中");
        RuleEditor(String kind){super(new BorderLayout());this.kind=kind;NetworkToolPages.editor(this);}
        NetworkWorkspace owner(){return NetworkWorkspace.this;}
        void edit(int at){index=at;Map<String,Object> r=at>=0?rules.get(at):new LinkedHashMap<>();name.setText(Objects.toString(r.get("name"),"新"+(kind.equals("local")?"本地":"远程")+"映射"));pattern.setText(Objects.toString(r.get("pattern"),"https://api.example.com/*"));method.setSelectedItem(Objects.toString(r.get("method"),"*"));scope.setText(Objects.toString(r.get("client"),"*"));file.setText(Objects.toString(r.get("file"),""));target.setText(Objects.toString(r.get("target"),"https://staging.example.com/*"));enabled.setSelected(!Boolean.FALSE.equals(r.get("enabled")));query.setSelected(Boolean.TRUE.equals(r.get("query")));credentials.setSelected(Boolean.TRUE.equals(r.get("credentials")));preserve.setSelected(!Boolean.FALSE.equals(r.get("preserveQuery")));missingError.setSelected("error".equals(r.get("missing")));setNumber(code,r.get("status"));responseHeaders.setText(headerText(r.get("headers")));}
        void commit(){try{new URI(pattern.getText().replace("*","demo"));if(!pattern.getText().startsWith("http://")&&!pattern.getText().startsWith("https://"))throw new IOException("匹配地址须包含 http:// 或 https://");Map<String,Object> r=WorkspaceState.map("kind",kind,"name",name.getText(),"pattern",pattern.getText().trim(),"method",method.getSelectedItem(),"client",scope.getText().trim(),"enabled",enabled.isSelected(),"query",query.isSelected(),"file",file.getText(),"target",target.getText(),"status",code.getValue(),"headers",parsePairs(responseHeaders.getText(),':'),"missing",missingError.isSelected()?"error":"origin","credentials",credentials.isSelected(),"preserveQuery",preserve.isSelected());if(index>=0)rules.set(index,r);else {rules.add(r);index=rules.size()-1;}refreshLists();apply();}catch(Exception e){message("规则无效："+e.getMessage());}}
        void move(int direction){if(index<0)return;int next=index+direction;if(next<0||next>=rules.size())return;Collections.swap(rules,index,next);index=next;refreshLists();apply();}
        void test(){try{String rule=ruleAddress(pattern.getText(),query.isSelected()),candidate=ruleAddress(testUrl.getText(),query.isSelected());String regex="\\Q"+rule.replace("*","\\E.*\\Q")+"\\E";boolean match=candidate.matches(regex);matchResult.setText(match?"URL 命中（方法与客户端按规则配置）":"URL 未命中");}catch(Exception e){matchResult.setText("地址或模式无效");}}
    }
    static String ruleAddress(String value,boolean query) throws URISyntaxException {
        URI uri=new URI(value);String scheme=Objects.toString(uri.getScheme(),"").toLowerCase(Locale.ROOT),authority=Objects.toString(uri.getRawAuthority(),"").toLowerCase(Locale.ROOT);
        if(scheme.equals("https")&&authority.endsWith(":443"))authority=authority.substring(0,authority.length()-4);
        if(scheme.equals("http")&&authority.endsWith(":80"))authority=authority.substring(0,authority.length()-3);
        String path=Objects.toString(uri.getRawPath(),"");return scheme+"://"+authority+(path.isEmpty()?"/":path)+(query&&uri.getRawQuery()!=null?"?"+uri.getRawQuery():"");
    }
    JComponent rowFile(JTextField text,boolean directories){JPanel p=new JPanel(new BorderLayout(8,0));p.setOpaque(false);p.add(text);p.add(button("选择",()->{JFileChooser c=new JFileChooser();if(directories)c.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);if(c.showOpenDialog(owner.frame)==JFileChooser.APPROVE_OPTION)text.setText(c.getSelectedFile().getAbsolutePath());}),BorderLayout.EAST);return p;}
    void importRules(){JFileChooser c=new JFileChooser();if(c.showOpenDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;Path path=c.getSelectedFile().toPath();owner.work.submit(()->{try{if(Files.size(path)>1048576)throw new IOException("规则文件超过 1MiB");Map<?,?> data=(Map<?,?>)Json.read(new String(Files.readAllBytes(path),StandardCharsets.UTF_8));List<?> values=(List<?>)data.get("rules");List<Map<String,Object>> loaded=new ArrayList<>();for(Object r:values){Map<String,Object> v=(Map<String,Object>)r;if(!Arrays.asList("local","remote").contains(v.get("kind")))throw new IOException("未知规则类型");v.put("enabled",false);loaded.add(v);}SwingUtilities.invokeLater(()->{rules.addAll(loaded);refreshLists();apply();message("已导入 "+loaded.size()+" 条规则，默认关闭，请核对路径和目标后启用。");});}catch(Exception e){SwingUtilities.invokeLater(()->message("导入失败："+e.getMessage()));}});}
    void exportRules(){JFileChooser c=new JFileChooser(StoragePaths.exports().toFile());c.setSelectedFile(new File("LogLens-network-rules.json"));if(c.showSaveDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;Path p=c.getSelectedFile().toPath();if(!overwrite(p))return;try{Files.write(p,Json.write(WorkspaceState.map("rules",rules,"throttle",throttleData())).getBytes(StandardCharsets.UTF_8));message("已导出规则配置；本地响应文件需单独携带。");}catch(Exception e){message(e.getMessage());}}
    JPanel throttlePage(){return NetworkToolPages.throttle(this);}
    void preset(double d,double u,int l){down.setValue(d);up.setValue(u);latency.setValue(l);jitter.setValue(0);throttleEnabled.setSelected(d>0||u>0||l>0);}
    JPanel connectionPage(){return NetworkToolPages.connection(this);}
    void setProxyStatus(Map<String,Object> value){proxyStatus=value;diagnostics.status(value);boolean running=Boolean.TRUE.equals(value.get("running"));start.setEnabled(!running);stop.setEnabled(running);bind.setEnabled(!running);port.setEnabled(!running);allowed.setEnabled(!running);decrypt.setEnabled(!running);connection.setToolTipText("公开证书指纹："+value.get("fingerprint"));connection.setText(running?"采集中 · "+value.get("host")+":"+value.get("port")+" · HTTPS "+(Boolean.TRUE.equals(value.get("tls"))?"解密":"隧道转发"):"代理已停止 · 手机设置过代理时请恢复原设置");captureConnection.setText(connection.getText()+" · 缓存 "+flows.size()+" 条");message(connection.getText());save();}
    void localAddresses(){diagnostics.note("正在读取本机可用的局域网 IPv4 地址");owner.work.submit(()->{StringBuilder values=new StringBuilder("手机应填写电脑的局域网 IP，不能填写 0.0.0.0：\n");try{Enumeration<NetworkInterface> ns=NetworkInterface.getNetworkInterfaces();while(ns.hasMoreElements()){NetworkInterface n=ns.nextElement();if(!n.isUp()||n.isLoopback())continue;Enumeration<InetAddress> as=n.getInetAddresses();while(as.hasMoreElements()){InetAddress a=as.nextElement();if(a instanceof Inet4Address)values.append(n.getDisplayName()).append("  http://").append(a.getHostAddress()).append(':').append(port.getValue()).append("/\n");}}}catch(Exception e){values.append(e.getMessage());}SwingUtilities.invokeLater(()->{diagnostics.note(values.toString());JOptionPane.showMessageDialog(owner.frame,values.toString(),"本机地址",JOptionPane.INFORMATION_MESSAGE);});});}
    void exportCertificate(){diagnostics.note("请求导出公开 CA；导出或下载不代表设备已安装或信任");String file=Objects.toString(proxyStatus.get("certificate"),"");if(file.isEmpty()||!Files.isRegularFile(Paths.get(file))){message("请先开启 HTTPS 解密并启动代理以生成本机证书。");return;}JFileChooser c=new JFileChooser(StoragePaths.exports().toFile());c.setSelectedFile(new File("LogLens-debug-ca.crt"));if(c.showSaveDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;Path p=c.getSelectedFile().toPath();if(!overwrite(p))return;try{Files.copy(Paths.get(file),p,StandardCopyOption.REPLACE_EXISTING);diagnostics.note("公开 CA 已导出，不包含私钥；设备安装与信任仍需验证");message("已导出公开证书（没有私钥）。SHA-256："+proxyStatus.get("fingerprint"));}catch(Exception e){message(e.getMessage());}}

    JPanel apiPage(){return NetworkToolPages.api(this);}
    static List<Object> parsePairs(String text,char separator){List<Object> out=new ArrayList<>();for(String line:text.split("\\r?\\n")){if(line.trim().isEmpty()||(line.trim().startsWith("#")||line.trim().startsWith("//")))continue;int at=line.indexOf(separator);if(at<=0)throw new IllegalArgumentException("每行需为 名称"+separator+"值："+line);String k=line.substring(0,at).trim(),v=line.substring(at+1).trim();if(k.contains("\r")||v.contains("\r"))throw new IllegalArgumentException("参数不能包含换行");out.add(Arrays.asList(k,v));}return out;}
    Map<String,Object> draft(boolean includeAuth){
        Map<String,Object> vars=includeAuth?environments.variables(draftProject):new LinkedHashMap<>();
        vars.putAll(ApiEnvironments.parse(variables.getText()));
        List<Object> hs=parsePairs(headers.getText(),':');
        List<Object> query=parsePairs(params.getText(),'=');
        String address=url.getText().trim();
        int kind=bodyKind.getSelectedIndex();
        String raw=body.getText();
        boolean hasContent=false;
        for(Object p:hs)if(((List<?>)p).get(0).toString().equalsIgnoreCase("Content-Type"))hasContent=true;
        if(!hasContent&&kind<2)hs.add(Arrays.asList("Content-Type",kind==0?"application/json":"application/x-www-form-urlencoded"));
        if(includeAuth){
            String token=new String(credential.getPassword());
            if(auth.getSelectedIndex()==1)hs.add(Arrays.asList("Authorization","Bearer "+token));
            else if(auth.getSelectedIndex()==2)hs.add(Arrays.asList("Authorization","Basic "+Base64.getEncoder().encodeToString((authUser.getText()+":"+token).getBytes(StandardCharsets.UTF_8))));
            else if(auth.getSelectedIndex()==3)hs.add(Arrays.asList(apiKeyName.getText(),token));
        }
        String payloadKind=kind==4?"multipart":kind==3?"file":kind==1?"form":"raw";
        return WorkspaceState.map("name",requestName.getText(),"url",address,"method",method.getSelectedItem(),"headers",hs,"body",raw,
            "bodyKind",payloadKind,"file",kind>=3?requestFile.getText():"","variables",vars,"proxy",viaProxy.isSelected(),
            "redirect",redirect.isSelected(),"ca",customCA.getText(),"clientCertificate",clientCert.getText(),"clientKey",clientKey.getText(),
            "clientKeyPassword",includeAuth?new String(clientKeyPassword.getPassword()):"","timeout",timeout.getValue(),"editorJson",kind==0,
            "queryPairs",query);
    }

    private static String queryPairText(Object saved){
        StringJoiner lines=new StringJoiner("\n");
        if(saved instanceof List)for(Object value:(List<?>)saved){
            if(value instanceof List&&((List<?>)value).size()==2){
                List<?> pair=(List<?>)value;
                lines.add(Objects.toString(pair.get(0),"")+"="+Objects.toString(pair.get(1),""));
            }
        }
        return lines.toString();
    }

    void sendRequest(){
        ApiRequestTabs.Tab tab=api.openTabs.active;
        if(tab.sending)return;
        Map<String,Object> request,historyEntry;
        try{
            request=draft(true);
            historyEntry=NetworkState.safeDraft(draft(false));
            if(bodyKind.getSelectedIndex()==0&&!body.getText().trim().isEmpty()&&!body.getText().contains("{{"))
                Json.read(JsonComments.strip(body.getText()).text);
        }catch(Exception e){message("请求格式无效："+e.getMessage());return;}
        tab.sending=true;tab.cancelRequested=false;
        tab.response=new ApiRequestTabs.Response("","","请求中…","");
        api.openTabs.render(tab);
        message("正在发送请求 · 可以切换到其他标签页。");
        owner.work.submit(()->{
            NetworkBridge.Call command=bridge.call("request",WorkspaceState.map("request",request,"timeout",request.get("timeout")));
            SwingUtilities.invokeLater(()->{
                tab.call=command;
                if(tab.cancelRequested)owner.work.submit(()->bridge.cancel(command.id));
            });
            command.future.whenComplete((value,error)->SwingUtilities.invokeLater(()->finishRequest(tab,request,historyEntry,value,error)));
        });
    }

    private void finishRequest(ApiRequestTabs.Tab tab, Map<String,Object> request, Map<String,Object> historyEntry,
                               Map<String,Object> value, Throwable error){
        tab.call=null;tab.sending=false;tab.cancelRequested=false;
        if(error!=null){
            owner.workspace.toolActivity.failed("api","发送请求",error);
            lab.apiError(request,NetworkBridge.error(error));
            tab.response=new ApiRequestTabs.Response(NetworkBridge.error(error),"","请求失败 / 已取消","");
            api.openTabs.render(tab);
            message("请求失败："+NetworkBridge.error(error));
            return;
        }
        owner.workspace.toolActivity.add("api","发送请求 · HTTP "+value.get("status"),"完成");
        tab.previous=tab.latest;
        tab.latest=WorkspaceState.map("body",value.get("body"),"status",value.get("status"),"elapsedMs",value.get("elapsedMs"),
            "partial",num(value.get("bytes"))>num(value.get("previewLimit")));
        tab.response=new ApiRequestTabs.Response(pretty(Objects.toString(value.get("body"),"")),
            headerText(value.get("headers"))+"\n实际 URL："+value.get("url")+"\n重定向："+Json.write(value.get("redirects")),
            value.get("status")+" · "+value.get("elapsedMs")+" ms · "+value.get("bytes")+" 字节",
            Objects.toString(value.get("bodyPath"),""));
        lab.apiResult(value,request);
        history.add(0,historyEntry);
        while(history.size()>30)history.remove(history.size()-1);
        api.openTabs.render(tab);
        save();
        message("请求已完成 · 正文预览最多 64KiB，可保存完整响应。");
    }

    private static Map<String,Object> emptyRequest(){
        return WorkspaceState.map("name","新请求","method","GET","url","","headers",Collections.emptyList(),
            "body","","variables",Collections.emptyMap(),"editorJson",true);
    }
    void newRequest(){newRequest("");}
    void newRequestTab(){api.openTabs.openDraft(emptyRequest(),"",null,false,false);}
    boolean newRequest(String project){return api.openTabs.openDraft(emptyRequest(),project,null,false,true);}
    void resetRequest(String project){
        loadDraft(emptyRequest());draftProject=knownProject(project);api.markClean();
    }
    static boolean jsonDraft(Map<String,Object> data){
        if(data.get("editorJson") instanceof Boolean)return Boolean.TRUE.equals(data.get("editorJson"));
        String body=Objects.toString(data.get("body"),"").trim();
        if(headerText(data.get("headers")).toLowerCase(Locale.ROOT).contains("application/json"))return true;
        if(body.startsWith("{")||body.startsWith("["))return true;
        if(body.startsWith("//")||body.startsWith("/*")){
            try{
                String stripped=JsonComments.strip(body).text.trim();
                return stripped.startsWith("{")||stripped.startsWith("[");
            }catch(Exception ignored){
                return body.contains("{")&&body.contains("\":");
            }
        }
        return false;
    }
    void loadDraft(Map<String,Object> data){loadedCollection=null;draftProject="";requestName.setText(Objects.toString(data.get("name"),"导入请求"));url.setText(Objects.toString(data.get("url"),""));url.setCaretPosition(0);method.setSelectedItem(Objects.toString(data.get("method"),"GET"));headers.setText(headerText(data.get("headers")));headers.setCaretPosition(0);params.setText(queryPairText(data.get("queryPairs")));params.setCaretPosition(0);body.setText(Objects.toString(data.get("body"),""));requestFile.setText(Objects.toString(data.get("file"),""));bodyKind.setSelectedIndex("multipart".equals(data.get("bodyKind"))?4:"file".equals(data.get("bodyKind"))?3:"form".equals(data.get("bodyKind"))?1:jsonDraft(data)?0:2);variables.setText("");clientKeyPassword.setText("");authUser.setText("");apiKeyName.setText("X-Api-Key");if(data.get("variables") instanceof Map){StringBuilder text=new StringBuilder();((Map<?,?>)data.get("variables")).forEach((k,v)->text.append(k).append('=').append(v).append('\n'));variables.setText(text.toString());}viaProxy.setSelected(Boolean.TRUE.equals(data.get("proxy")));redirect.setSelected(!Boolean.FALSE.equals(data.get("redirect")));customCA.setText(Objects.toString(data.get("ca"),""));clientCert.setText(Objects.toString(data.get("clientCertificate"),""));clientKey.setText(Objects.toString(data.get("clientKey"),""));credential.setText("");auth.setSelectedIndex(0);timeout.setValue(30);setNumber(timeout,data.get("timeout"));responseFile="";apiResponse.setText("");apiHeaders.setText("");responseInfo.setText("尚未发送请求");if(api!=null){api.updateBodyType();api.updateRoute();api.markClean();}}
    String knownProject(String id){return collectionProjects.containsKey(id)?id:"";}
    String projectOf(Map<String,Object> item){return knownProject(Objects.toString(item.get("project"),""));}
    String createCollectionProject(String label){
        String name=label.trim();
        if(name.isEmpty())throw new IllegalArgumentException("请输入项目名称");
        if(collectionProjects.values().stream().anyMatch(name::equalsIgnoreCase))
            throw new IllegalArgumentException("已存在同名项目");
        String id=UUID.randomUUID().toString();
        collectionProjects.put(id,name);
        refreshLists();save();
        return id;
    }
    Map<String,Object> findCollection(String project,String name){
        for(Map<String,Object> item:collections)
            if(project.equals(projectOf(item))&&name.equals(item.get("name")))return item;
        return null;
    }
    int collectionIndex(Map<String,Object> item){
        for(int i=0;i<collections.size();i++)if(collections.get(i)==item)return i;
        return -1;
    }
    boolean openCollectionRequest(Map<String,Object> item,Component parent){
        if(collectionIndex(item)<0)return false;
        if(!api.openTabs.openDraft(ApiCollections.request(item),projectOf(item),item,false,true))return false;
        showPage("api");
        return true;
    }

    void copyCollectionRequest(Map<String,Object> item) throws Exception{
        requireSavedRequest(item);
        String project=projectOf(item), base=Objects.toString(item.get("name"),"请求")+" 副本", name=base;
        for(int suffix=2;findCollection(project,name)!=null||api.openTabs.hasDraftNamed(project,name);suffix++)name=base+" "+suffix;
        Map<String,Object> copy=ApiCollections.request(item);
        copy.put("name",name);
        if(api.openTabs.openDraft(copy,project,null,true,true)){
            showPage("api");
            requestName.requestFocusInWindow();
            requestName.selectAll();
            owner.workspace.toolActivity.add("api","复制为新请求","完成");
            message("已复制为新请求草稿。");
        }
    }

    boolean favorite(Map<String,Object> item){return Boolean.TRUE.equals(item.get("favorite"));}

    void toggleFavorite(Map<String,Object> item) throws Exception{
        requireSavedRequest(item);
        boolean wasFavorite=favorite(item);
        if(wasFavorite)item.remove("favorite");else item.put("favorite",true);
        try{writeState(false,null);}
        catch(Exception e){if(wasFavorite)item.put("favorite",true);else item.remove("favorite");throw e;}
        refreshLists();
        owner.workspace.toolActivity.add("api",wasFavorite?"取消收藏请求":"收藏请求","完成");
    }

    boolean moveCollectionRequest(Map<String,Object> item,String project,Map<String,Object> before){
        int from=collectionIndex(item);
        int target=collectionIndex(before);
        if(from<0||!project.isEmpty()&&!collectionProjects.containsKey(project)||item==before||
            before!=null&&(target<0||!project.equals(projectOf(before))))return false;
        String name=Objects.toString(item.get("name"),"请求");
        if(!project.equals(projectOf(item))&&findCollection(project,name)!=null){
            message("目标项目已有同名请求，请先修改请求名称。");
            return false;
        }
        collections.remove(from);
        if(project.isEmpty())item.remove("project");else item.put("project",project);
        collections.add(before==null?collections.size():target-(from<target?1:0),item);
        if(item==loadedCollection){draftProject=project;api.updateDirty();}
        else {ApiRequestTabs.Tab open=api.openTabs.find(item);if(open!=null)open.project=project;}
        refreshLists();save();owner.workspace.toolActivity.add("api","移动集合请求","完成");
        return true;
    }
    void renameCollectionRequest(Map<String,Object> item,String label) throws Exception{
        requireSavedRequest(item);
        String name=label.trim();
        if(name.isEmpty())throw new IllegalArgumentException("请输入请求名称");
        if(name.equals(item.get("name")))return;
        if(findCollection(projectOf(item),name)!=null)throw new IllegalArgumentException("此分组已有同名请求");

        Map<String,Object> previous=new LinkedHashMap<>(item);
        Map<String,Object> request=ApiCollections.request(item);
        request.put("name",name);
        item.put("name",name);
        item.put("request",request);
        boolean active=item==loadedCollection;
        try{writeState(false,active?name:null);}
        catch(Exception e){item.clear();item.putAll(previous);throw e;}
        ApiRequestTabs.Tab open=api.openTabs.find(item);
        if(open!=null)api.openTabs.renamed(open,name);
        refreshLists();
        owner.workspace.toolActivity.add("api","重命名集合请求","完成");
        message("已重命名请求");
    }
    void deleteCollectionRequest(Map<String,Object> item) throws Exception{
        int index=requireSavedRequest(item);
        boolean active=item==loadedCollection;
        ApiRequestTabs.Tab open=api.openTabs.find(item);
        if(open!=null&&open.sending)throw new IllegalStateException("请等待当前请求完成或取消后再删除");
        String project=draftProject;
        collections.remove(index);
        if(active){loadedCollection=null;draftProject="";}
        try{writeState(active,null);}
        catch(Exception e){
            collections.add(index,item);
            if(active){loadedCollection=item;draftProject=project;}
            throw e;
        }
        api.openTabs.removed(open);
        refreshLists();
        owner.workspace.toolActivity.add("api","永久删除集合请求","完成");
        message("已永久删除集合请求");
    }
    String collectionLink(Map<String,Object> item) throws Exception{
        requireSavedRequest(item);
        String id=Objects.toString(item.get("collectionId"),"");
        if(!id.isEmpty())return "loglens://request/"+id;
        id=UUID.randomUUID().toString();
        item.put("collectionId",id);
        try{writeState(false,null);}
        catch(Exception e){item.remove("collectionId");throw e;}
        return "loglens://request/"+id;
    }
    boolean openCollectionLink(String link,Component parent){
        String prefix="loglens://request/";
        String value=link.trim();
        if(!value.startsWith(prefix)||!value.substring(prefix.length()).matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
            throw new IllegalArgumentException("请输入有效的 LogLens 请求链接");
        String id=value.substring(prefix.length());
        for(Map<String,Object> item:collections)
            if(id.equals(item.get("collectionId")))return openCollectionRequest(item,parent);
        throw new IllegalArgumentException("本机集合中找不到该请求");
    }
    int requireSavedRequest(Map<String,Object> item){
        int index=collectionIndex(item);
        if(index<0)throw new IllegalArgumentException("请求已从集合移除");
        return index;
    }
    boolean saveRequest(){
        try{
            Map<String,Object> draft=NetworkState.safeDraft(draft(false));
            String name=requestName.getText().trim();
            if(name.isEmpty())throw new IOException("请输入请求名称");
            Map<String,Object> existing=findCollection(draftProject,name);
            if(existing!=null&&existing!=loadedCollection)
                throw new IOException("此项目已有同名请求");
            Map<String,Object> item=loadedCollection!=null?loadedCollection:existing;
            boolean added=item==null;
            if(added){item=new LinkedHashMap<>();collections.add(item);}
            Map<String,Object> previous=new LinkedHashMap<>(item);
            Map<String,Object> previouslyLoaded=loadedCollection;
            draft.put("name",name);
            item.put("name",name);item.put("request",draft);
            if(draftProject.isEmpty())item.remove("project");else item.put("project",draftProject);
            loadedCollection=item;
            try{writeState(false,null);}
            catch(Exception failure){
                if(added)collections.remove(collections.size()-1);else{item.clear();item.putAll(previous);}
                loadedCollection=previouslyLoaded;
                throw failure;
            }
            refreshLists();api.markClean();owner.workspace.toolActivity.add("api","保存请求到集合","完成");
            message((draftProject.isEmpty()?"已保存请求到本机集合。":"已保存到项目 "+collectionProjects.get(draftProject)+"。")+"鉴权字段不保存；正文中的敏感信息请使用变量。");
            return true;
        }catch(Exception e){message(e.getMessage());return false;}
    }
    JPopupMenu collectionMenu(){JPopupMenu menu=new JPopupMenu();if(collections.isEmpty()){JMenuItem empty=new JMenuItem("尚无保存的请求，请先保存到集合或导入 Postman");empty.setEnabled(false);menu.add(empty);}for(Map<String,Object> item:collections)Desktop.item(menu,Objects.toString(item.get("name"),"请求"),()->{openCollectionRequest(item,owner.frame);});return menu;}
    void showCollections(){collectionView=new ApiCollections(this,false);collectionView.showDialog();}
    void showHistory(){collectionView=new ApiCollections(this,true);collectionView.showDialog();}
    void curl(){JTextArea input=area(true);input.setRows(10);input.setColumns(65);if(JOptionPane.showConfirmDialog(owner.frame,scroll(input),"粘贴 cURL（仅解析，不执行命令）",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;call("importCurl",WorkspaceState.map("text",input.getText()),value->{if(!api.openDraft(value))return;message("已解析为请求草稿，请核对变量与鉴权后发送。");});}
    void postman(){JFileChooser c=new JFileChooser();if(c.showOpenDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;Path path=c.getSelectedFile().toPath();owner.work.submit(()->{try{if(Files.size(path)>4*1024*1024)throw new IOException("集合超过 4MiB");Map<?,?> document=(Map<?,?>)Json.read(new String(Files.readAllBytes(path),StandardCharsets.UTF_8));List<Map<String,Object>> imported=new ArrayList<>();importPostman(document,imported);SwingUtilities.invokeLater(()->{collections.addAll(imported);refreshLists();save();message("已导入 "+imported.size()+" 个静态请求；脚本、Runner、集合鉴权继承不执行，请核对变量和鉴权。");});}catch(Exception e){SwingUtilities.invokeLater(()->message("导入失败："+e.getMessage()));}});}
    static void importPostman(Map<?,?> source,List<Map<String,Object>> out){Object items=source.get("item");if(!(items instanceof List))return;for(Object item:(List<?>)items){if(!(item instanceof Map))continue;Map<?,?> m=(Map<?,?>)item;if(m.get("item") instanceof List){importPostman(m,out);continue;}if(!(m.get("request") instanceof Map))continue;Map<?,?> r=(Map<?,?>)m.get("request");Object u=r.get("url");String url=u instanceof Map?Objects.toString(((Map<?,?>)u).get("raw"),""):Objects.toString(u,"");List<Object> hs=new ArrayList<>();if(r.get("header") instanceof List)for(Object h:(List<?>)r.get("header"))if(h instanceof Map&&!Boolean.TRUE.equals(((Map<?,?>)h).get("disabled")))hs.add(Arrays.asList(Objects.toString(((Map<?,?>)h).get("key"),""),Objects.toString(((Map<?,?>)h).get("value"),"")));String body=r.get("body") instanceof Map?Objects.toString(((Map<?,?>)r.get("body")).get("raw"),""):"";Map<String,Object> req=NetworkState.safeDraft(WorkspaceState.map("url",url,"method",Objects.toString(r.get("method"),"GET"),"headers",hs,"body",body,"name",Objects.toString(m.get("name"),"导入请求")));out.add(WorkspaceState.map("name",req.get("name"),"request",req));}}
    void saveResponse(){if(responseFile.isEmpty()||!Files.isRegularFile(Paths.get(responseFile))){message("没有可保存的完整响应");return;}JFileChooser c=new JFileChooser(StoragePaths.exports().toFile());c.setSelectedFile(new File("response.bin"));if(c.showSaveDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;Path target=c.getSelectedFile().toPath(),source=Paths.get(responseFile);if(!overwrite(target))return;owner.work.submit(()->{try{Files.copy(source,target,StandardCopyOption.REPLACE_EXISTING);SwingUtilities.invokeLater(()->message("已保存完整响应："+target));}catch(Exception e){SwingUtilities.invokeLater(()->message(e.getMessage()));}});}
    boolean overwrite(Path target){return !Files.exists(target)||JOptionPane.showConfirmDialog(owner.frame,"覆盖已有文件？\n"+target,"确认覆盖",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION;}
    static String headerText(Object value){StringBuilder text=new StringBuilder();if(value instanceof List)for(Object p:(List<?>)value)if(p instanceof List&&((List<?>)p).size()==2)text.append(((List<?>)p).get(0)).append(": ").append(((List<?>)p).get(1)).append('\n');return text.toString();}
    static void copy(String value){Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(value),null);}
    static String pretty(String text){try{Json.read(text);StringBuilder out=new StringBuilder();boolean quoted=false,escaped=false;int depth=0;for(char c:text.toCharArray()){if(quoted){out.append(c);if(c=='"'&&!escaped)quoted=false;escaped=c=='\\'&&!escaped;continue;}if(c=='"'){quoted=true;out.append(c);}else if(c=='{'||c=='['){out.append(c).append('\n');depth++;indent(out,depth);}else if(c=='}'||c==']'){out.append('\n');indent(out,--depth);out.append(c);}else if(c==','){out.append(c).append('\n');indent(out,depth);}else if(c==':')out.append(": ");else if(!Character.isWhitespace(c))out.append(c);}return out.toString();}catch(Exception ignored){return text;}}
    static void indent(StringBuilder out,int n){for(int i=0;i<n;i++)out.append("  ");}
    void close(){if(captureView!=null)captureView.dispose();if(lab!=null)lab.dispose();if(testTools!=null)testTools.close();if(terminal!=null)terminal.close();if(notesPage!=null)notesPage.close();if(webviewPage!=null)webviewPage.disposeAll();if(xmindPage!=null)xmindPage.close();diagnostics.close();qr.close();translation.close();save();flush.stop();bridge.close();}
}
