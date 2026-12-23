package com.loglens.desktop;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import static com.loglens.desktop.ToolLayout.*;

/** Native API layout. All transport controls and actions belong to NetworkWorkspace. */
final class ApiWorkbench extends JPanel {
    final NetworkWorkspace n;
    final LinkedHashMap<String,Color> palette=ApiJsonEditor.defaults();
    private static final int WRAP_POLICY=1;
    final ApiJsonEditor requestEditor,responseEditor;
    final ApiRequestTabs openTabs;
    final JButton collectionsToggle, environment, compare;
    final JPanel collectionsHost=new JPanel(new BorderLayout()), workspaceBody=new JPanel(new BorderLayout(0,8));
    ApiCollectionSidebar collectionsSidebar;
    boolean collectionsExpanded=true;
    final JLabel targetPreview=label(" ",11,false);
    final JTabbedPane requestTabs=new JTabbedPane(),responseTabs=new JTabbedPane();
    final JPanel bodyCards=new JPanel(new CardLayout()),responseCards=new JPanel(new CardLayout()),editorHost=new JPanel(new BorderLayout()),responsePanel=new JPanel(new BorderLayout()),requestPanel=new JPanel(new BorderLayout());
    final JComboBox<String> route=new JComboBox<>(new String[]{"本机直连","经 LogLens 代理"});
    final JButton save,more,restoreResponse;final JLabel draftState=label("已载入请求",11,false),emptyResponse=label("发送请求后，在这里查看响应",14,false);
    final JSplitPane split;boolean horizontal,focused,updating;List<Object> baseline=Collections.emptyList();
    ApiWorkbench(NetworkWorkspace n){
        super(null);this.n=n;setName("tool-page-api");setBackground(Desktop.BG);
        collectionsHost.setName("api-collections-host");collectionsHost.setBackground(AppTheme.current().dark?Desktop.PANEL:new Color(0xF9,0xFA,0xFB));collectionsHost.setBorder(new CardBorder());collectionsHost.setVisible(false);
        workspaceBody.setOpaque(false);
        add(collectionsHost);add(workspaceBody);
        openTabs=new ApiRequestTabs(n);
        requestEditor=new ApiJsonEditor(n.body,true,palette);requestEditor.allowComments=true;requestEditor.text.setToolTipText("JSON 支持 // 行注释与 /* 多行注释 */；发送时自动去除，草稿保留注释。");responseEditor=new ApiJsonEditor(n.apiResponse,false,ApiJsonEditor.defaults());
        requestEditor.setWrap(true);responseEditor.setWrap(true);
        requestEditor.onWrapChanged=n::save;responseEditor.onWrapChanged=n::save;
        save=ghost("保存到集合","save",n::saveRequest);more=ghost("更多","more",this::moreMenu);restoreResponse=ghost("恢复响应区","split",()->setFocused(false));
        JPanel top=new JPanel(new BorderLayout(0,6));top.setOpaque(false);JPanel context=new JPanel(new BorderLayout(12,0));context.setOpaque(false);n.requestName.setFont(new Font("Microsoft YaHei UI",Font.BOLD,14));n.requestName.setBorder(BorderFactory.createEmptyBorder(5,8,5,8));n.requestName.setToolTipText("请求名称（可编辑）");n.requestName.setColumns(24);n.requestName.setBackground(Color.WHITE);JPanel name=new JPanel(new BorderLayout(10,0));name.setOpaque(false);name.add(n.requestName);draftState.setForeground(MUTED);name.add(draftState,BorderLayout.EAST);context.add(name);collectionsToggle=ghost("集合","split",this::toggleCollections);collectionsToggle.setName("api-collections-toggle");collectionsToggle.setToolTipText("展开或收起请求集合");environment=ghost("项目环境","settings",this::environmentMenu);JPanel actions=flat(collectionsToggle,environment,save,more);context.add(actions,BorderLayout.EAST);top.add(context,BorderLayout.NORTH);
        JPanel address=new JPanel(null){public Dimension getPreferredSize(){return new Dimension(600,42);}public void doLayout(){int w=getWidth(),gap=7,methodWidth=w<760?76:90,routeWidth=w<760?108:150,sendWidth=w<760?82:104,cancelWidth=36,urlWidth=Math.max(90,w-methodWidth-routeWidth-sendWidth-cancelWidth-gap*4);int x=0;n.method.setBounds(x,0,methodWidth,42);x+=methodWidth+gap;n.url.setBounds(x,0,urlWidth,42);x+=urlWidth+gap;route.setBounds(x,0,routeWidth,42);x+=routeWidth+gap;n.send.setBounds(x,0,sendWidth,42);x+=sendWidth+gap;n.cancel.setBounds(x,0,cancelWidth,42);}};address.setOpaque(false);for(JComponent c:new JComponent[]{n.method,n.url,route,n.send,n.cancel})address.add(c);n.method.setBackground(Color.WHITE);n.url.setBackground(Color.WHITE);route.setBackground(Color.WHITE);n.bodyKind.setBackground(Color.WHITE);n.method.setFont(n.method.getFont().deriveFont(Font.BOLD));n.method.setRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> list,Object val,int idx,boolean sel,boolean focus){super.getListCellRendererComponent(list,val,idx,sel,focus);String m=Objects.toString(val,"GET");setFont(getFont().deriveFont(Font.BOLD));if(!sel)setForeground(ApiJsonEditor.methodColor(m));setBorder(BorderFactory.createEmptyBorder(4,8,4,8));return this;}});n.method.addActionListener(e->updateMethodColor());updateMethodColor();n.url.setFont(new Font(Font.MONOSPACED,0,14));n.url.putClientProperty("JTextField.placeholderText","https://api.example.com 或 {{base_url}}/path");
        String ctrlStyle="arc: 8; borderColor: "+AppTheme.hex(Desktop.BORDER);
        n.method.putClientProperty("FlatLaf.style",ctrlStyle);n.url.putClientProperty("FlatLaf.style",ctrlStyle);route.putClientProperty("FlatLaf.style",ctrlStyle);n.bodyKind.putClientProperty("FlatLaf.style",ctrlStyle);n.cancel.putClientProperty("FlatLaf.style",ctrlStyle);
        primary(n.send);n.send.putClientProperty("FlatLaf.style","arc: 8; background: "+AppTheme.hex(Desktop.BLUE)+"; foreground: #FFFFFF; borderWidth: 0; font: bold");
        n.send.setIcon(new StudioIcon("send",Color.WHITE));n.send.setToolTipText("发送请求 · Ctrl+Enter");n.cancel.setText("");n.cancel.setIcon(new StudioIcon("close"));n.cancel.setToolTipText("取消当前请求");top.add(address);
        targetPreview.setForeground(MUTED);
        targetPreview.setBorder(BorderFactory.createEmptyBorder(0,4,0,0));
        top.add(targetPreview,BorderLayout.SOUTH);
        JPanel topWithTabs=new JPanel(new BorderLayout(0,7));
        topWithTabs.setOpaque(false);topWithTabs.add(openTabs,BorderLayout.NORTH);topWithTabs.add(top);
        workspaceBody.add(topWithTabs,BorderLayout.NORTH);
        route.addActionListener(e->{if(!updating){n.viaProxy.setSelected(route.getSelectedIndex()==1);updateRoute();}});n.viaProxy.addItemListener(e->{updating=true;route.setSelectedIndex(n.viaProxy.isSelected()?1:0);updating=false;updateRoute();});
        requestEditor.left.add(n.bodyKind);n.bodyKind.setPreferredSize(new Dimension(132,28));bodyCards.setOpaque(false);bodyCards.add(requestEditor,"text");JPanel file=new JPanel(new BorderLayout(0,16));file.setBackground(Color.WHITE);file.setBorder(BorderFactory.createEmptyBorder(20,20,20,20));file.add(field("上传文件",n.rowFile(n.requestFile,false)),BorderLayout.NORTH);file.add(note("二进制 / multipart 请求使用选中的本地文件。<br>请求头、鉴权和发送通道沿用当前配置。"));bodyCards.add(file,"file");
        JPanel bodyPage=new JPanel(new BorderLayout());bodyPage.setOpaque(false);bodyPage.add(requestEditor.tools,BorderLayout.NORTH);bodyPage.add(bodyCards);addTab(requestTabs,"请求体",bodyPage);addTab(requestTabs,"查询参数",textSection("每行 key=value，发送时添加到 URL 查询参数；支持 # 或 // 开头的整行注释。",n.params));addTab(requestTabs,"请求头",textSection("每行 名称: 值，支持 # 或 // 开头的整行注释。",n.headers));addTab(requestTabs,"鉴权",form(field("鉴权类型",n.auth),field("用户名（Basic）",n.authUser),field("Token / 密码（仅内存）",n.credential),field("API Key 请求头名",n.apiKeyName)));addTab(requestTabs,"环境变量",textSection("每行 key=value，可使用 {{变量名}}；支持 # 或 // 开头的整行注释。",n.variables));addTab(requestTabs,"高级设置",form(field("超时（秒）",n.timeout),n.redirect,field("自定义服务端 CA（可选）",n.rowFile(n.customCA,false)),field("客户端证书 PEM（mTLS）",n.rowFile(n.clientCert,false)),field("客户端私钥 PEM",n.rowFile(n.clientKey,false)),field("私钥密码（仅内存）",n.clientKeyPassword),note("证书校验保持开启；直连不使用系统代理。")));
        requestPanel.setBackground(Color.WHITE);requestPanel.setBorder(new CardBorder());requestPanel.add(requestTabs);requestPanel.setMinimumSize(new Dimension(160,150));n.bodyKind.addActionListener(e->updateBodyType());
        JPanel responseHead=new JPanel(new BorderLayout(8,0));responseHead.setBackground(AppTheme.current().dark?Desktop.PANEL:new Color(0xFA,0xFB,0xFD));responseHead.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,Desktop.BORDER),BorderFactory.createEmptyBorder(7,12,7,12)));JPanel responseMetrics=flat(label("响应",13,true),n.responseInfo);responseHead.add(responseMetrics);
        n.responseInfo.setFont(new Font("Microsoft YaHei UI",Font.BOLD,12));
        compare=ghost("对比上次","split",this::compareResponse);
        JPanel responseActions=flat(compare,ghost("复制正文","copy",()->NetworkWorkspace.copy(n.apiResponse.getText())),ghost("保存完整响应","export",n::saveResponse));
        responseHead.add(responseActions,BorderLayout.EAST);
        Runnable showResponseActions=()->responseActions.setVisible(!n.apiResponse.getText().isEmpty()||!n.apiHeaders.getText().isEmpty());
        Desktop.changed(n.apiResponse,showResponseActions);Desktop.changed(n.apiHeaders,showResponseActions);
        showResponseActions.run();responsePanel.setBackground(Color.WHITE);responsePanel.setBorder(new CardBorder());responsePanel.add(responseHead,BorderLayout.NORTH);
        addTab(responseTabs,"正文",responseEditor);addTab(responseTabs,"响应头",scrolling(n.apiHeaders));JTextArea connection=NetworkWorkspace.area(false);connection.setBackground(Color.WHITE);addTab(responseTabs,"连接信息",scrolling(connection));Desktop.changed(n.apiHeaders,()->{String value=n.apiHeaders.getText();int at=value.indexOf("实际 URL：");connection.setText(at<0?"发送完成后展示实际 URL 与重定向信息。":value.substring(at));connection.setCaretPosition(0);});
        JPanel empty=new JPanel(new GridBagLayout());empty.setBackground(Color.WHITE);emptyResponse.setForeground(MUTED);empty.add(emptyResponse);responseCards.add(responseTabs,"content");responseCards.add(empty,"empty");responsePanel.add(responseCards);responsePanel.setMinimumSize(new Dimension(160,130));Desktop.changed(n.apiResponse,this::refreshResponse);Desktop.changed(n.apiHeaders,this::refreshResponse);n.responseInfo.addPropertyChangeListener("text",e->{refreshResponse();String t=Objects.toString(n.responseInfo.getText(),"");Color rc=(t.startsWith("2")||t.contains("HTTP 2"))?new Color(0x15,0x80,0x3D):(t.startsWith("4")||t.startsWith("5")||t.contains("HTTP 4")||t.contains("HTTP 5")||t.contains("失败")||t.contains("错误"))?new Color(0xDC,0x26,0x26):(t.startsWith("3")||t.contains("HTTP 3"))?Desktop.BLUE:MUTED;n.responseInfo.setForeground(rc);});
        split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,requestPanel,responsePanel){boolean ready;public void doLayout(){if(!ready&&getHeight()>100){ready=true;setDividerLocation(horizontal?.52:.61);}super.doLayout();}public void setOrientation(int o){super.setOrientation(o);ready=false;}};split.setBorder(null);split.setDividerSize(10);split.setContinuousLayout(true);split.setResizeWeight(.61);split.setOpaque(false);editorHost.setOpaque(false);editorHost.add(split);workspaceBody.add(editorHost,BorderLayout.CENTER);
        JPanel collapsed=flat(note("响应区已收起"),restoreResponse);collapsed.setBorder(BorderFactory.createEmptyBorder(4,4,0,0));collapsed.setName("api-response-restore");editorHost.add(collapsed,BorderLayout.SOUTH);collapsed.setVisible(false);
        n.send.addActionListener(e->n.sendRequest());n.cancel.addActionListener(e->openTabs.cancel());

        watch(this::updateDirty,n.requestName,n.url,n.method,n.bodyKind,n.body,n.params,n.headers,n.variables,n.auth,n.authUser,n.credential,n.apiKeyName,n.requestFile,n.viaProxy,n.redirect,n.timeout,n.customCA,n.clientCert,n.clientKey,n.clientKeyPassword);
        bind("control shift T","new-request-tab",n::newRequestTab);
        bind("control ENTER","send-request",()->{if(n.send.isEnabled())n.send.doClick();});bind("control S","save-request",n::saveRequest);bind("control O","open-collection",n::showCollections);
        updateBodyType();refreshResponse();updateComparison();markClean();
    }
    void mountCollections(ApiCollectionSidebar sidebar){
        if(collectionsSidebar==sidebar)return;
        collectionsSidebar=sidebar;
        collectionsHost.removeAll();
        collectionsHost.add(sidebar,BorderLayout.CENTER);
        collectionsHost.setVisible(collectionsExpanded);
        revalidate();doLayout();repaint();
    }
    void toggleCollections(){
        collectionsExpanded=!collectionsExpanded;
        revalidate();doLayout();repaint();
    }
    @Override public void doLayout(){
        int w=getWidth(),h=getHeight();
        boolean showCollections=collectionsSidebar!=null&&collectionsExpanded&&(w==0||w>=680);
        collectionsHost.setVisible(showCollections);
        int colW=showCollections?Math.min(232,Math.max(176,w-520)):0;
        int gap=showCollections?12:0;
        if(showCollections)collectionsHost.setBounds(0,0,colW,h);
        workspaceBody.setBounds(colW+gap,0,Math.max(0,w-colW-gap),h);
    }
    void updateMethodColor(){
        String m=Objects.toString(n.method.getSelectedItem(),"GET");
        n.method.setForeground(ApiJsonEditor.methodColor(m));
    }
    static void addTab(JTabbedPane tabs,String name,Component body){tabs.setFont(new Font("Microsoft YaHei UI",0,13));if(tabs.getTabCount()==0){tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);tabs.setBackground(AppTheme.current().dark?Desktop.PANEL:Color.WHITE);tabs.setUI(new BasicTabbedPaneUI(){protected void installDefaults(){super.installDefaults();tabInsets=new Insets(9,13,9,16);selectedTabPadInsets=new Insets(0,0,0,0);tabAreaInsets=new Insets(0,4,0,0);contentBorderInsets=new Insets(1,0,0,0);}protected void paintTabBackground(Graphics g,int placement,int index,int x,int y,int w,int h,boolean selected){boolean dark=AppTheme.current().dark;g.setColor(dark?Desktop.PANEL:Color.WHITE);g.fillRect(x,y,w,h);g.setColor(selected?Desktop.BLUE:Desktop.BORDER);g.fillRect(x,y+h-(selected?2:1),w,selected?2:1);}protected void paintTabBorder(Graphics g,int placement,int index,int x,int y,int w,int h,boolean selected){}protected void paintText(Graphics g,int placement,Font font,FontMetrics fm,int index,String value,Rectangle r,boolean selected){g.setFont(selected?font.deriveFont(Font.BOLD):font);g.setColor(selected?Desktop.BLUE:Desktop.MUTED);BasicGraphicsUtils.drawStringUnderlineCharAt(g,value,tabPane.getDisplayedMnemonicIndexAt(index),r.x,r.y+fm.getAscent());Object dots=tabPane.getClientProperty("tabDots");if(dots instanceof boolean[]&&index<((boolean[])dots).length&&((boolean[])dots)[index]){Graphics2D g2=(Graphics2D)g.create();g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g2.setColor(new Color(0x16,0xA3,0x4A));g2.fillOval(r.x+r.width+4,r.y+(r.height-6)/2,6,6);g2.dispose();}}protected void paintContentBorder(Graphics g,int placement,int selected){g.setColor(Desktop.BORDER);g.drawLine(0,calculateTabAreaHeight(placement,runCount,maxTabHeight),tabPane.getWidth(),calculateTabAreaHeight(placement,runCount,maxTabHeight));}});}tabs.addTab(name,body);}
    static JPanel flat(Component... cs){JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,8,0));p.setOpaque(false);for(Component c:cs)p.add(c);return p;}
    static JButton ghost(String title,String icon,Runnable action){JButton b=ToolLayout.action(title,action);b.setIcon(new StudioIcon(icon));b.setBorderPainted(false);b.setContentAreaFilled(false);b.setMargin(new Insets(4,6,4,6));b.setFont(new Font("Microsoft YaHei UI",0,12));b.setToolTipText(title);return b;}
    static JPanel textSection(String hint,JTextArea source){JPanel p=new JPanel(new BorderLayout(0,10));p.setBackground(Color.WHITE);p.setBorder(BorderFactory.createEmptyBorder(14,16,14,16));p.add(note(hint),BorderLayout.NORTH);source.setBackground(Color.WHITE);source.setFont(new Font(Font.MONOSPACED,0,14));p.add(scrolling(source));return p;}
    void bind(String key,String name,Runnable action){getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key),name);getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){action.run();}});}
    void updateRoute(){
        route.setToolTipText(n.viaProxy.isSelected()?"经 LogLens 代理 · 应用映射与弱网规则":"本机直连 · 不经过代理");
    }
    void updateBodyType(){boolean file=n.bodyKind.getSelectedIndex()>=3;((CardLayout)bodyCards.getLayout()).show(bodyCards,file?"file":"text");requestEditor.right.setVisible(!file);requestEditor.setJson(n.bodyKind.getSelectedIndex()==0);bodyCards.revalidate();}
    void refreshResponse(){boolean has=!n.apiResponse.getText().isEmpty()||!n.apiHeaders.getText().isEmpty();((CardLayout)responseCards.getLayout()).show(responseCards,has?"content":"empty");emptyResponse.setText(n.responseInfo.getText().equals("请求中…")?"请求中，可点击取消":"发送请求后，在这里查看响应");}
    void setFocused(boolean value){focused=value;if(value){split.setTopComponent(null);editorHost.remove(split);editorHost.add(requestPanel);}else{editorHost.remove(requestPanel);split.setTopComponent(requestPanel);editorHost.add(split);split.setDividerLocation(horizontal?.52:.61);}for(Component c:editorHost.getComponents())if("api-response-restore".equals(c.getName()))c.setVisible(value);revalidate();repaint();}
    void setHorizontal(boolean value){horizontal=value;if(focused)setFocused(false);split.setOrientation(value?JSplitPane.HORIZONTAL_SPLIT:JSplitPane.VERTICAL_SPLIT);split.setResizeWeight(value?.52:.61);split.setDividerLocation(value?.52:.61);n.save();revalidate();}
    List<Object> signature(){List<Object> values=new ArrayList<>();for(JTextComponent c:new JTextComponent[]{n.requestName,n.url,n.body,n.params,n.headers,n.variables,n.requestFile,n.authUser,n.apiKeyName,n.customCA,n.clientCert,n.clientKey})values.add(c.getText());values.add(n.method.getSelectedItem());values.add(n.bodyKind.getSelectedIndex());values.add(n.auth.getSelectedIndex());values.add(Arrays.hashCode(n.credential.getPassword()));values.add(Arrays.hashCode(n.clientKeyPassword.getPassword()));values.add(n.viaProxy.isSelected());values.add(n.redirect.isSelected());values.add(n.timeout.getValue());return values;}
    boolean isDirty(){return !baseline.equals(signature());}
    void markClean(){baseline=signature();updateTabDots();updateDirty();}
    void updateTabDots(){
        requestTabs.putClientProperty("tabDots",new boolean[]{
            !n.body.getText().trim().isEmpty(),
            !n.params.getText().trim().isEmpty(),
            !n.headers.getText().trim().isEmpty(),
            n.auth.getSelectedIndex()>0,
            !n.variables.getText().trim().isEmpty(),
            false
        });
        requestTabs.repaint();
    }
    void renameLoadedRequest(String name){
        baseline.set(0,name);
        n.requestName.setText(name);
        updateDirty();
    }
    void updateDirty(){
        if(openTabs.switching)return;
        boolean dirty=isDirty();
        draftState.setText(dirty?"● 有未保存修改":"已载入请求");
        draftState.setForeground(dirty?new Color(178,116,25):MUTED);
        openTabs.editorChanged(dirty);
        n.updateCollectionEditorState(dirty);
        updateEnvironment();
        updateMethodColor();
        updateTabDots();
    }

    void updateEnvironment(){
        String profile=n.environments.activeName(n.draftProject);
        environment.setEnabled(!n.draftProject.isEmpty());
        environment.putClientProperty("html.disable",true);
        environment.setText(profile.isEmpty()?"项目环境":"环境 · "+(profile.length()>12?profile.substring(0,11)+"…":profile));
        environment.setToolTipText(n.draftProject.isEmpty()?"在项目中的请求可使用共享环境变量":
            "项目环境 · "+(profile.isEmpty()?"当前未启用":profile));
        if(n.url.getText().trim().isEmpty()){targetPreview.setText(" ");return;}
        try{
            Map<String,Object> variables=n.environments.variables(n.draftProject);
            variables.putAll(ApiEnvironments.parse(n.variables.getText()));
            targetPreview.setText("发送目标 · "+ApiEnvironments.target(n.url.getText(),variables));
        }catch(IllegalArgumentException e){
            targetPreview.setText("发送目标 · "+(e.getMessage()!=null&&e.getMessage().startsWith("未定义环境变量")
                ?e.getMessage():"地址待确认"));
        }
    }

    private void environmentMenu(){n.environments.menu(environment,n.draftProject);}

    boolean openDraft(Map<String,Object> data){
        if(!openTabs.openDraft(data,"",null,true,true))return false;
        n.showPage("api");
        return true;
    }

    void newDraft(){n.newRequest();}

    void updateComparison(){
        ApiRequestTabs.Tab tab=openTabs.active;
        compare.setEnabled(tab.previous!=null&&tab.latest!=null&&!tab.sending&&!tab.response.file.isEmpty());
        compare.setToolTipText(compare.isEnabled()?"对比当前标签页最近两次响应":"同一标签页完成两次请求后可对比");
    }

    private void compareResponse(){
        ApiRequestTabs.Tab tab=openTabs.active;
        if(!compare.isEnabled()||GraphicsEnvironment.isHeadless())return;
        Map<String,Object> before=tab.previous, after=tab.latest;
        boolean partial=Boolean.TRUE.equals(before.get("partial"))||Boolean.TRUE.equals(after.get("partial"));
        LabWorkspace.Rows rows=new LabWorkspace.Rows(new String[]{"字段路径","变化","上次","本次"},
            new String[]{"path","kind","before","after"});
        JTable table=LabWorkspace.table(rows);
        table.setDefaultRenderer(Object.class,new javax.swing.table.DefaultTableCellRenderer(){
            @Override public Component getTableCellRendererComponent(JTable table,Object value,boolean selected,boolean focus,int row,int column){
                super.getTableCellRendererComponent(table,value,selected,focus,row,column);
                if(!selected){
                    String kind=Objects.toString(rows.values.get(table.convertRowIndexToModel(row)).get("kind"),"");
                    setForeground(column!=1?Desktop.TEXT:"新增".equals(kind)?new Color(24,120,88):
                        "缺失".equals(kind)?Desktop.RED:new Color(162,103,24));
                }
                return this;
            }
        });
        JLabel summary=new JLabel("正在比较…");
        summary.setBorder(BorderFactory.createEmptyBorder(12,14,10,14));
        JPanel pane=new JPanel(new BorderLayout());
        pane.add(summary,BorderLayout.NORTH);pane.add(scrolling(table));
        JDialog dialog=new JDialog(n.owner.frame,"响应对比 · "+n.requestName.getText(),false);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setContentPane(pane);dialog.setSize(820,500);dialog.setLocationRelativeTo(this);
        dialog.getRootPane().registerKeyboardAction(e->dialog.dispose(),KeyStroke.getKeyStroke("ESCAPE"),WHEN_IN_FOCUSED_WINDOW);
        dialog.setVisible(true);
        n.owner.work.submit(()->{
            NetworkBridge.Call call=n.bridge.call("compare",WorkspaceState.map("left",before,"right",after));
            call.future.whenComplete((value,error)->SwingUtilities.invokeLater(()->{
                if(!dialog.isDisplayable())return;
                if(error!=null){summary.setText("比较失败 · "+NetworkBridge.error(error));return;}
                rows.set(LabWorkspace.maps(value.get("changes")));
                summary.setText("HTTP "+value.get("statusBefore")+" → "+value.get("statusAfter")+"　·　"+
                    value.get("elapsedBefore")+" → "+value.get("elapsedAfter")+" ms　·　"+rows.getRowCount()+" 处差异"+
                    (Boolean.TRUE.equals(value.get("truncated"))?"（最多 2,000 处）":"")+
                    (partial?"　·　按正文预览比较":""));
            }));
        });
    }
    void openCollectionLink(){
        String link=JOptionPane.showInputDialog(this,"粘贴 LogLens 请求链接","打开请求链接",JOptionPane.PLAIN_MESSAGE);
        if(link==null)return;
        try{n.openCollectionLink(link,this);}
        catch(IllegalArgumentException e){JOptionPane.showMessageDialog(this,e.getMessage(),"打开请求链接",JOptionPane.WARNING_MESSAGE);}
    }
    void copyDraftCurl(){
        try{
            Map<String,Object> d=n.draft(false);
            String curl=CurlHarExport.fromDraft(d);
            NetworkWorkspace.copy(curl);
            n.owner.workspace.toolActivity.add("api","复制为 cURL","完成");
            n.message("已复制 cURL 命令到剪贴板（不含内存鉴权凭据）");
        }catch(Exception e){
            n.message("生成 cURL 失败："+e.getMessage());
        }
    }
    JPopupMenu moreMenuContent(){
        JPopupMenu m=new JPopupMenu();
        Desktop.item(m,"新建请求",this::newDraft);
        Desktop.item(m,"打开集合",n::showCollections);
        Desktop.item(m,"打开请求链接…",this::openCollectionLink);
        Desktop.item(m,"发送历史",n::showHistory);
        m.addSeparator();
        Desktop.item(m,"复制为 cURL",this::copyDraftCurl);
        Desktop.item(m,"导入 cURL",n::curl);
        Desktop.item(m,"导入 Postman",n::postman);
        Desktop.item(m,focused?"退出专注":"专注编辑",()->setFocused(!focused));
        Desktop.item(m,horizontal?"上下布局":"左右对照",()->setHorizontal(!horizontal));
        Desktop.item(m,"JSON 配色",this::showPalette);
        m.addSeparator();
        Desktop.item(m,"批量接口回归",()->n.showPage("batch"));
        Desktop.item(m,"接口结果对比",()->n.showPage("compare"));
        Desktop.item(m,"使用说明",()->ToolHelp.show(n,"api","接口工作台"));
        JMenu tools=new JMenu("切换工具");n.addToolMenuItems(tools);m.add(tools);
        return m;
    }
    void moreMenu(){JPopupMenu m=moreMenuContent();m.show(more,0,more.getHeight());}
    JPopupMenu paletteMenu(){JPopupMenu menu=new JPopupMenu();JPanel panel=new JPanel(new BorderLayout(0,12));panel.setBackground(Color.WHITE);panel.setBorder(BorderFactory.createEmptyBorder(14,16,14,16));JPanel title=new JPanel(new GridLayout(0,1,0,6));title.setOpaque(false);title.add(label("请求体语法配色",14,true));title.add(note("仅改变阅读样式，不改变请求正文。"));panel.add(title,BorderLayout.NORTH);JPanel rows=new JPanel(new GridLayout(0,2,15,9));rows.setOpaque(false);for(int i=0;i<ApiJsonEditor.KEYS.length;i++){final String key=ApiJsonEditor.KEYS[i],name=ApiJsonEditor.NAMES[i];rows.add(label(name,12,false));JButton swatch=ToolLayout.action(String.format("#%06X",palette.get(key).getRGB()&0xffffff),()->{Color selected=JColorChooser.showDialog(n.owner.frame,name+"颜色",palette.get(key));if(selected!=null){palette.put(key,selected);requestEditor.styleNow();n.save();menu.setVisible(false);}});swatch.setForeground(palette.get(key));rows.add(swatch);}panel.add(rows);panel.add(ToolLayout.action("恢复默认配色",()->{palette.clear();palette.putAll(ApiJsonEditor.defaults());requestEditor.styleNow();n.save();menu.setVisible(false);}),BorderLayout.SOUTH);menu.add(panel);return menu;}
    void showPalette(){SwingUtilities.invokeLater(()->{JPopupMenu menu=paletteMenu();if(more.isShowing())menu.show(more,more.getWidth()-menu.getPreferredSize().width,more.getHeight());});}
    Map<String,Object> uiState(){Map<String,Object> p=new LinkedHashMap<>();for(Map.Entry<String,Color> e:palette.entrySet())p.put(e.getKey(),String.format("#%06X",e.getValue().getRGB()&0xffffff));return WorkspaceState.map("colors",p,"horizontal",horizontal,"wrapPolicy",WRAP_POLICY,"requestWrap",requestEditor.wrap,"responseWrap",responseEditor.wrap);}
    void restoreUi(Object data){if(!(data instanceof Map))return;Map<?,?> values=(Map<?,?>)data;Object p=values.get("colors");if(p instanceof Map){Map<?,?> cm=(Map<?,?>)p;boolean legacyDefaults="#7E39BF".equalsIgnoreCase(Objects.toString(cm.get("key"),""))&&"#007E77".equalsIgnoreCase(Objects.toString(cm.get("string"),""));if(!legacyDefaults)for(String key:ApiJsonEditor.KEYS){Object c=cm.get(key);if(c instanceof String&&((String)c).matches("#[0-9a-fA-F]{6}"))palette.put(key,Color.decode((String)c));}}requestEditor.styleNow();horizontal=Boolean.TRUE.equals(values.get("horizontal"));split.setOrientation(horizontal?JSplitPane.HORIZONTAL_SPLIT:JSplitPane.VERTICAL_SPLIT);Object policy=values.get("wrapPolicy");boolean currentPolicy=policy instanceof Number&&((Number)policy).intValue()>=WRAP_POLICY;
        requestEditor.setWrap(!currentPolicy||!Boolean.FALSE.equals(values.get("requestWrap")));
        responseEditor.setWrap(!currentPolicy||!Boolean.FALSE.equals(values.get("responseWrap")));}
}
