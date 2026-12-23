package com.loglens.desktop;

import com.loglens.core.*;
import com.loglens.core.Record;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/** Visible, device-bound application controls. All transport work runs outside Swing's EDT. */
final class ApplicationBar extends JPanel {
    final Desktop.Session session;final Desktop owner;final ApplicationService service;
    final JButton selector=new JButton(),restart=new JButton("重启应用"),install=new JButton("安装测试包"),uninstall=new JButton("卸载应用"),more=new JButton("更多应用工具");
    final JButton copyPackage=new JButton("复制包名",new StudioIcon("copy"));java.util.function.Consumer<String> packageClipboard=ApplicationBar::copy;
    final JLabel version=new JLabel(){public boolean contains(int x,int y){return false;}};final JPanel feedback=new JPanel(new BorderLayout(8,0));final JTextArea resultBody=new JTextArea();final JLabel result=new JLabel();final JButton resultDetails=new JButton("操作详情"),retry=new JButton("重试"),locate=new JButton("定位标记");
    final JLabel appName=clickThroughLabel(),appId=clickThroughLabel();
    static JLabel clickThroughLabel(){JLabel label=new JLabel(){public boolean contains(int x,int y){return false;}};label.putClientProperty("html.disable",true);return label;}
    ActionShelf shelf;
    private ForegroundActivityPanel foregroundPanel;
    static final String[][] MENU_ACTIONS={{"stop","停止当前应用"},{"settings","打开系统应用设置"},{"diagnostics","导出诊断包…"},{"launch","启动当前应用"},{"scope","仅看此应用日志"},{"link","打开应用链接…"},{"info","复制应用信息"},{"clearData","清空应用数据…"},{"validate","重新验证应用 / iOS 开发服务"}};
    String selectorTitle="请选择当前应用",selectorSubtitle="从当前设备读取已安装应用";
    AppInfo selected;String selectedDevice="",deviceKey="",developerReason="iOS 开发服务尚未检查，请刷新应用列表";boolean verified,validating;long revision;JPopupMenu popup;
    String resultText="";Runnable retryAction;Record marker;String markerLabel="";
    interface Work {String run()throws Exception;}
    ApplicationBar(Desktop.Session session){
        super(null);this.session=session;owner=session.getOwner();service=owner.applications;setOpaque(false);
        selector.setHorizontalAlignment(SwingConstants.LEFT);selector.setIcon(new StudioIcon("phone"));selector.setIconTextGap(10);selector.addActionListener(e->choose());
        for(JButton b:Arrays.asList(restart,install,uninstall,more)){b.setMargin(new Insets(4,10,4,10));b.setFont(b.getFont().deriveFont(13f));add(b);}add(selector);selector.setLayout(null);selector.add(version);selector.add(copyPackage);selector.add(appName);selector.add(appId);appName.setFont(selector.getFont().deriveFont(Font.BOLD));appName.setIcon(new StudioIcon("chevron"));appName.setHorizontalTextPosition(SwingConstants.LEADING);appName.setIconTextGap(4);appId.setFont(selector.getFont().deriveFont(12f));appId.setForeground(Desktop.MUTED);copyPackage.setMargin(new Insets(2,4,2,4));copyPackage.setFont(copyPackage.getFont().deriveFont(12f));copyPackage.setToolTipText("复制包名；不会打开应用选择窗口");copyPackage.addActionListener(e->copyPackageId(currentPackageId(),session::message));version.setForeground(Desktop.MUTED);version.setHorizontalAlignment(SwingConstants.RIGHT);
        LogActionMenu.styleTrigger(more,true);install.setForeground(Desktop.BLUE);uninstall.setForeground(Desktop.RED);selector.setToolTipText("选择当前设备上的应用；不会自动修改日志筛选");
        restart.addActionListener(e->{ApplicationService.Target t=target();if(t!=null)restart(t);});
        install.addActionListener(e->choosePackage());uninstall.addActionListener(e->{ApplicationService.Target t=target();if(t!=null)confirmDestructive(t,false);});more.addActionListener(e->showMore());
        feedback.setBackground(new Color(247,249,252));feedback.setBorder(BorderFactory.createEmptyBorder(12,12,12,12));feedback.setPreferredSize(new Dimension(560,180));
        result.setFont(result.getFont().deriveFont(Font.BOLD,12f));feedback.add(result,BorderLayout.NORTH);
        resultBody.setEditable(false);resultBody.setLineWrap(true);resultBody.setWrapStyleWord(true);resultBody.setFont(new Font("Microsoft YaHei UI",0,12));
        feedback.add(new JScrollPane(resultBody));JPanel actions=Desktop.flow();for(JButton b:Arrays.asList(locate,retry,resultDetails)){b.setMargin(new Insets(2,6,2,6));b.setFont(b.getFont().deriveFont(12f));actions.add(b);}feedback.add(actions,BorderLayout.SOUTH);feedback.setVisible(false);retry.setVisible(false);locate.setEnabled(false);
        resultDetails.addActionListener(e->{if(session.footer!=null)session.footer.hidePopup();showResult();});retry.addActionListener(e->{if(session.footer!=null)session.footer.hidePopup();if(retryAction!=null)retryAction.run();});locate.addActionListener(e->{if(session.footer!=null)session.footer.hidePopup();locate();});initShelf();update();
    }
    void restart(ApplicationService.Target t){run("重启应用",t,()->{if(t.device.ios())return service.restart(t);stage("正在停止应用",t);service.stop(t);stage("正在启动应用",t);return service.launch(t);},()->restart(t));}
    void stage(String name,ApplicationService.Target t){SwingUtilities.invokeLater(()->feedback(name+" · "+t.description(),null,null));}
    Desktop.DeviceInfo device(){return (Desktop.DeviceInfo)session.device.getSelectedItem();}
    ApplicationService.Target target(){Desktop.DeviceInfo d=device();if(d==null||!d.online||session.file)return null;return new ApplicationService.Target(d,verified&&d.serial.equals(selectedDevice)?selected:null);}
    boolean sameDevice(ApplicationService.Target t){Desktop.DeviceInfo d=device();return !session.closed&&!session.file&&d!=null&&d.serial.equals(t.device.serial);}
    void update(){
        if(foregroundPanel!=null)foregroundPanel.deviceChanged();
        Desktop.DeviceInfo d=device();boolean connected=d!=null&&d.online&&!session.file;String key=d==null?"":d.serial+":"+connected;
        if(!key.equals(deviceKey)){deviceKey=key;revision++;verified=false;validating=false;developerReason="iOS 开发服务尚未检查，请刷新应用列表";if(connected&&!owner.qa&&selected!=null&&d.serial.equals(selectedDevice))validate(new ApplicationService.Target(d,selected),false);}
        boolean chosen=connected&&verified&&selected!=null&&d.serial.equals(selectedDevice),busy=connected&&service.busy(d.serial);String why=!connected?"请先连接并授权设备":busy?"当前设备有应用操作正在执行":!chosen?"请先选择并验证当前应用":"";
        selector.setEnabled(connected&&!busy);install.setEnabled(connected&&!busy);install.setToolTipText(connected?(d.ios()?"选择 IPA；需要设备接受的有效签名和授权":"选择单文件 APK，核对后覆盖安装并保留数据"):why);
        boolean launch=chosen&&(!d.ios()||developerReason.isEmpty());restart.setEnabled(launch&&!busy);restart.setToolTipText(!why.isEmpty()?why:!launch?developerReason:"停止后重新启动当前应用，保留本地数据");uninstall.setEnabled(chosen&&!busy);uninstall.setToolTipText(why.isEmpty()?"确认后卸载当前应用及其本地数据":why);more.setEnabled(true);more.setToolTipText(why.isEmpty()?"启动、停止、应用日志、链接和诊断等工具":why);
        String title=selected!=null&&d!=null&&d.serial.equals(selectedDevice)?selected.name:"请选择当前应用";String sub=selected!=null&&d!=null&&d.serial.equals(selectedDevice)?selected.id:"从当前设备读取已安装应用";if(validating)sub="正在验证设备上的应用…";else if(selected!=null&&!chosen)sub+=" · 待验证";
        selectorTitle=title;selectorSubtitle=sub;copyPackage.setVisible(!currentPackageId().isEmpty());copyPackage.setEnabled(!currentPackageId().isEmpty());version.setText(chosen&&!selected.version.isEmpty()?"v"+selected.version:"");version.setToolTipText(chosen?"已安装 "+selected.versionText():"");version.setEnabled(selector.isEnabled());layoutSelector();updatePinned();selector.setToolTipText(title+" · "+sub+(chosen?" · 已安装 "+selected.versionText():""));
    }
    void initShelf(){java.util.LinkedHashMap<String,JButton> buttons=new java.util.LinkedHashMap<>();buttons.put("restart",restart);buttons.put("install",install);buttons.put("copyPackage",copyPackage);for(String[] entry:MENU_ACTIONS){final String name=entry[1];JButton button=new JButton(name);button.addActionListener(e->{JMenuItem item=findMenuItem(name);if(item!=null&&item.isEnabled())item.doClick();});buttons.put(entry[0],button);add(button);}buttons.put("uninstall",uninstall);setBorder(BorderFactory.createMatteBorder(0,0,1,0,Desktop.BORDER));shelf=new ActionShelf(owner,"appActionShelf.v1",buttons,"restart","install");selector.setContentAreaFilled(false);selector.setBorder(BorderFactory.createEmptyBorder(2,4,2,4));more.setText("更多");rebuildShelf();}
    JMenuItem findMenuItem(String name){for(Component c:createMoreMenu().getComponents())if(c instanceof JMenuItem&&name.equals(((JMenuItem)c).getText()))return (JMenuItem)c;return null;}
    void updatePinned(){if(shelf==null)return;ApplicationService.Target t=target();boolean chosen=t!=null&&t.app!=null&&!service.busy(t.device.serial),launch=chosen&&(!t.device.ios()||developerReason.isEmpty());for(String[] entry:MENU_ACTIONS){boolean enabled=chosen;String id=entry[0];if(id.equals("launch")||id.equals("stop"))enabled=launch;else if(id.equals("scope"))enabled=chosen&&(!t.device.ios()||!t.app.executable.isEmpty());else if(id.equals("link")||id.equals("settings")||id.equals("clearData"))enabled=chosen&&!t.device.ios();else if(id.equals("diagnostics"))enabled=t!=null;shelf.buttons.get(id).setEnabled(enabled);}copyPackage.setVisible(shelf.pinned.contains("copyPackage"));}
    void rebuildShelf(){if(shelf==null)return;shelf.reload();for(JButton button:shelf.buttons.values()){button.setVisible(shelf.pinned.contains(keyOf(button)));if(button.getParent()!=this)add(button);button.setContentAreaFilled(false);}copyPackage.setVisible(shelf.pinned.contains("copyPackage"));updatePinned();revalidate();repaint();}
    String keyOf(JButton button){for(java.util.Map.Entry<String,JButton> entry:shelf.buttons.entrySet())if(entry.getValue()==button)return entry.getKey();return "";}
    java.util.List<JButton> actionButtons(){java.util.List<JButton> buttons=new java.util.ArrayList<>();if(shelf!=null)for(String id:shelf.visible())buttons.add(shelf.buttons.get(id));buttons.add(more);return buttons;}
    static int buttonWidth(JButton button){return Math.max(58,Math.min(250,button.getPreferredSize().width));}
    int actionWidth(){int total=0;for(JButton button:actionButtons())total+=buttonWidth(button)+6;return total;}
    int heightFor(int width){if(width-actionWidth()>=220)return 44;int x=0,rows=1;for(JButton button:actionButtons()){int size=buttonWidth(button)+6;if(x+size>width&&x>0){rows++;x=0;}x+=size;}return 44+rows*34+4;}
    public void doLayout(){int width=getWidth(),reserve=actionWidth();boolean inline=width-reserve>=220;int sw=inline?width-reserve:width;selector.setBounds(0,1,Math.max(0,sw),42);int x=inline?sw+6:0,y=inline?5:46;for(JButton button:actionButtons()){int bw=Math.min(buttonWidth(button),width);if(x+bw>width&&x>0){x=0;y+=34;}button.setBounds(x,y,bw,30);x+=bw+6;}layoutSelector();}
    void layoutSelector(){int width=selector.getWidth(),vw=version.getText().isEmpty()?0:Math.min(version.getPreferredSize().width,Math.max(0,width/3));version.setVisible(vw>0);version.setBounds(Math.max(0,width-vw-8),6,vw,30);int available=Math.max(0,width-40-(vw>0?vw+18:8));int arrowWidth=appName.getIcon().getIconWidth()+appName.getIconTextGap();int nameWidth=Math.min(available,appName.getFontMetrics(appName.getFont()).stringWidth(selectorTitle)+arrowWidth+4);appName.setBounds(34,6,nameWidth,30);version.setLocation(34+nameWidth+10,6);appName.setText(fit(selectorTitle,appName.getFont(),Math.max(0,nameWidth-arrowWidth)));appId.setVisible(false);appName.setEnabled(selector.isEnabled());selector.setMargin(new Insets(2,6,2,6));selector.setText("");selector.getAccessibleContext().setAccessibleName("当前应用 · "+selectorTitle+" · "+selectorSubtitle);}
    String currentPackageId(){Desktop.DeviceInfo d=device();return !session.file&&selected!=null&&d!=null&&d.serial.equals(selectedDevice)?selected.id:"";}
    boolean copyPackageId(String id,java.util.function.Consumer<String> feedback){if(!AppInfo.validId(id))return false;try{
        packageClipboard.accept(id);
        owner.workspace.toolActivity.application("复制包名","完成",id,null,"");
        feedback.accept("已复制包名："+id);return true;
    }catch(Exception error){
        owner.workspace.toolActivity.application("复制包名","失败",id,null,"");
        feedback.accept("复制包名失败："+Objects.toString(error.getMessage(),error.toString()));return false;
    }}
    void select(ApplicationService.Target t,AppInfo app){if(!sameDevice(t))return;selected=app;selectedDevice=t.device.serial;verified=true;validating=false;revision++;update();owner.saveWorkspace();}
    void validate(ApplicationService.Target t,boolean label){long r=++revision;validating=true;owner.work.submit(()->{try{AppInfo app=service.details(t,label);String reason=service.developerStatus(t);SwingUtilities.invokeLater(()->{if(r!=revision||!sameDevice(t))return;developerReason=reason;select(t,app);});}catch(Exception e){SwingUtilities.invokeLater(()->{if(r!=revision||!sameDevice(t))return;validating=false;verified=false;update();session.message("应用验证失败："+e.getMessage());});}});}
    void choose(){ApplicationService.Target t=target();if(t==null)return;JDialog dialog=new JDialog(owner.frame,"选择当前应用 · "+t.device.label,true);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);JPanel panel=new JPanel(new BorderLayout(10,10));panel.setBorder(BorderFactory.createEmptyBorder(18,18,16,18));JTextField search=new JTextField();JCheckBox system=new JCheckBox("包含系统应用");JButton refresh=new JButton("刷新");JPanel top=new JPanel(new BorderLayout(8,8));top.add(SearchSurface.filter(search,"搜索应用名称、包名 / Bundle ID"));JPanel options=Desktop.flow();options.add(system);options.add(refresh);top.add(options,BorderLayout.EAST);panel.add(top,BorderLayout.NORTH);
        JLabel hint=new JLabel("读取设备上的应用；选择后核对版本，筛选条件保持不变。");DefaultListModel<AppInfo> model=new DefaultListModel<>();ApplicationList list=new ApplicationList(model,id->copyPackageId(id,text->{hint.setText(text);hint.setToolTipText(text);}));panel.add(new JScrollPane(list));
        hint.setForeground(Desktop.MUTED);JButton use=new JButton("选择应用"),cancel=new JButton("取消"),fromLog=new JButton("从选中日志定位");use.setEnabled(false);Record row=session.editor.selected();fromLog.setEnabled(row!=null&&(!t.device.ios()?AppInfo.validId(row.app):!row.process.isEmpty()));List<AppInfo> all=new ArrayList<>();final long[] request={0};Runnable filter=()->{String q=search.getText().trim().toLowerCase(Locale.ROOT);model.clear();for(AppInfo a:all)if((a.name+" "+a.id).toLowerCase(Locale.ROOT).contains(q))model.addElement(a);hint.setText("匹配 "+model.size()+" 个已安装应用；选择时读取名称与版本。");};Desktop.changed(search,filter);list.addListSelectionListener(e->use.setEnabled(list.getSelectedValue()!=null));
        Runnable load=()->{long n=++request[0];boolean include=system.isSelected();refresh.setEnabled(false);hint.setText("正在读取已安装应用…");owner.work.submit(()->{try{List<AppInfo> apps=service.list(t,include);SwingUtilities.invokeLater(()->{if(!dialog.isDisplayable()||n!=request[0])return;all.clear();all.addAll(apps);filter.run();refresh.setEnabled(true);});}catch(Exception ex){SwingUtilities.invokeLater(()->{if(n!=request[0]||!dialog.isDisplayable())return;hint.setText("读取失败："+ex.getMessage());hint.setToolTipText(ex.getMessage());refresh.setEnabled(true);});}});};refresh.addActionListener(e->load.run());system.addActionListener(e->load.run());fromLog.addActionListener(e->{if(row==null)return;if(!t.device.ios())search.setText(row.app);else{AppInfo found=null;for(AppInfo a:all)if(!a.executable.isEmpty()&&a.executable.equals(row.process)){if(found!=null){hint.setText("多个应用使用相同进程名，请手动核对 Bundle ID");return;}found=a;}if(found==null){hint.setText("未找到与进程对应的应用；子系统名称不能作为 Bundle ID");return;}search.setText(found.id);}});
        use.addActionListener(e->{AppInfo app=list.getSelectedValue();if(app==null)return;dialog.dispose();if(sameDevice(t)){selected=app;selectedDevice=t.device.serial;verified=false;validate(new ApplicationService.Target(t.device,app),true);update();}});list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(e.getClickCount()==2&&use.isEnabled())use.doClick();}});cancel.addActionListener(e->dialog.dispose());JPanel buttons=Desktop.flow();buttons.add(fromLog);buttons.add(cancel);buttons.add(use);JPanel bottom=new JPanel(new BorderLayout(4,8));bottom.add(hint,BorderLayout.NORTH);bottom.add(buttons,BorderLayout.EAST);panel.add(bottom,BorderLayout.SOUTH);dialog.setContentPane(panel);dialog.setSize(820,570);dialog.setLocationRelativeTo(owner.frame);dialog.getRootPane().setDefaultButton(use);SwingUtilities.invokeLater(load);dialog.setVisible(true);
    }
    JPopupMenu createMoreMenu(){ApplicationService.Target t=target();JPopupMenu menu=new JPopupMenu();if(t==null)return menu;boolean chosen=t.app!=null,launch=chosen&&(!t.device.ios()||developerReason.isEmpty());add(menu,"启动当前应用",launch,launch?"":chosen?developerReason:"请先选择应用",()->run("启动应用",t,()->service.launch(t),()->run("启动应用",t,()->service.launch(t),null)));add(menu,"停止当前应用",launch,launch?"保留本地数据":chosen?developerReason:"请先选择应用",()->run("停止应用",t,()->service.stop(t),null));menu.addSeparator();add(menu,"仅看此应用日志",chosen&&(!t.device.ios()||!t.app.executable.isEmpty()),"在现有条件上追加应用范围，可用 Ctrl+Z 撤销",()->scope(t));add(menu,"打开应用链接…",chosen&&!t.device.ios(),t.device.ios()?"当前 iOS 组件不支持定向打开 Deep Link":"输入应用已注册的完整链接",()->deepLink(t));add(menu,"复制应用信息",chosen,"复制名称、版本、标识和设备信息",()->copy(ApplicationService.info(t,new LinkedHashMap<>(session.sourceDevice))));add(menu,"导出诊断包…",true,"导出当前会话缓存日志与环境信息，截图可选",()->diagnostics(t));menu.addSeparator();add(menu,"打开系统应用设置",chosen&&!t.device.ios(),"仅支持 Android",()->run("打开系统应用设置",t,()->service.settings(t),null));add(menu,"清空应用数据…",chosen&&!t.device.ios(),"仅支持 Android；确认后重置登录和本地数据",()->confirmDestructive(t,true));menu.addSeparator();add(menu,"重新验证应用 / iOS 开发服务",chosen,"重新读取应用版本和启动/停止服务状态",()->validate(t,false));return menu;}
    JMenuItem foregroundActivityItem(){
        JMenuItem item=new JMenuItem("查看当前 Activity");
        ApplicationService.Target current=target();
        item.setEnabled(current!=null&&!current.device.ios());
        item.setToolTipText(current==null?"请先连接并授权 Android 设备":
            current.device.ios()?"Activity 查看适用于 Android":"读取这台设备的前台页面");
        item.addActionListener(e->showForegroundActivity());
        return item;
    }
    void showForegroundActivity(){
        ApplicationService.Target current=target();
        if(current==null||current.device.ios()||GraphicsEnvironment.isHeadless())return;
        if(foregroundPanel!=null)foregroundPanel.close();
        foregroundPanel=new ForegroundActivityPanel(this,current);
        foregroundPanel.showFrom(more);
    }
    JMenuItem installedBundlesItem(){
        JMenuItem item=new JMenuItem("查看当前包下发了哪些 Bundle");ApplicationService.Target current=target();
        item.setEnabled(current!=null&&current.app!=null&&!current.device.ios());
        item.setToolTipText(current==null?"请先连接并授权 Android 设备":current.device.ios()?"当前仅支持 Android":current.app==null?"请先选择并验证当前应用":"读取系统已安装的 APK 分包列表");
        item.addActionListener(e->showInstalledBundles());return item;
    }
    void showInstalledBundles(){
        ApplicationService.Target current=target();if(current==null||current.app==null||current.device.ios())return;
        JDialog dialog=new JDialog(owner.frame,"当前应用已安装的 Bundle · "+current.app.id,false);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        String[] columns={"类型","Bundle / APK","大小","设备路径"};javax.swing.table.DefaultTableModel model=new javax.swing.table.DefaultTableModel(columns,0){public boolean isCellEditable(int r,int c){return false;}};
        JTable table=new JTable(model){
            public String getToolTipText(java.awt.event.MouseEvent e){
                int row=rowAtPoint(e.getPoint()),col=columnAtPoint(e.getPoint());
                if(row>=0&&col>=0){Object v=getValueAt(row,col);return v==null?null:v.toString();}
                return null;
            }
        };
        ToolLayout.styleTable(table);
        table.setRowHeight(30);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] minWidths={84,220,92,480};
        for(int c=0;c<minWidths.length;c++){
            table.getColumnModel().getColumn(c).setMinWidth(minWidths[c]);
            table.getColumnModel().getColumn(c).setPreferredWidth(minWidths[c]);
        }
        JScrollPane tableScroll=new JScrollPane(table,ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        JTextArea detail=new JTextArea(3,40);
        detail.setEditable(false);detail.setLineWrap(true);detail.setWrapStyleWord(false);
        detail.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        detail.setBackground(new Color(247,249,252));
        detail.setBorder(BorderFactory.createEmptyBorder(6,8,6,8));
        detail.setText("选择一行查看完整 Bundle 名称与设备路径");
        JButton copyRow=new JButton("复制选中路径");copyRow.setEnabled(false);
        JPanel detailHeader=new JPanel(new BorderLayout(8,0));detailHeader.setOpaque(false);
        JLabel detailTitle=new JLabel("完整信息（支持选中复制）");detailTitle.setForeground(Desktop.MUTED);detailTitle.setFont(detailTitle.getFont().deriveFont(12f));
        detailHeader.add(detailTitle,BorderLayout.WEST);detailHeader.add(copyRow,BorderLayout.EAST);
        JPanel detailBox=new JPanel(new BorderLayout(0,4));detailBox.setOpaque(false);
        detailBox.add(detailHeader,BorderLayout.NORTH);
        JScrollPane detailScroll=new JScrollPane(detail);detailScroll.setPreferredSize(new Dimension(100,82));
        detailBox.add(detailScroll,BorderLayout.CENTER);
        Runnable syncDetail=()->{
            int row=table.getSelectedRow();
            if(row<0||row>=model.getRowCount()){
                detail.setText("选择一行查看完整 Bundle 名称与设备路径");
                copyRow.setEnabled(false);
                return;
            }
            String kind=Objects.toString(model.getValueAt(row,0),"");
            String name=Objects.toString(model.getValueAt(row,1),"");
            String size=Objects.toString(model.getValueAt(row,2),"");
            String path=Objects.toString(model.getValueAt(row,3),"");
            detail.setText("类型："+kind+"    大小："+size+"\n名称："+name+"\n路径："+path);
            detail.setCaretPosition(0);
            copyRow.setEnabled(!path.isEmpty());
        };
        table.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting())syncDetail.run();});
        copyRow.addActionListener(e->{
            int row=table.getSelectedRow();
            if(row>=0&&row<model.getRowCount()){
                String path=Objects.toString(model.getValueAt(row,3),"");
                if(!path.isEmpty())copy(path);
            }
        });
        Runnable fitColumns=()->{
            java.awt.FontMetrics fm=table.getFontMetrics(table.getFont());
            java.awt.FontMetrics hfm=table.getTableHeader().getFontMetrics(table.getTableHeader().getFont());
            int total=0;
            for(int c=0;c<columns.length;c++){
                int w=Math.max(minWidths[c],hfm.stringWidth(columns[c])+28);
                for(int r=0;r<model.getRowCount();r++){
                    String val=Objects.toString(model.getValueAt(r,c),"");
                    w=Math.max(w,fm.stringWidth(val)+28);
                }
                int cap=c==1?620:c==3?1400:260;
                w=Math.min(w,cap);
                table.getColumnModel().getColumn(c).setPreferredWidth(w);
                total+=w;
            }
            int viewportWidth=tableScroll.getViewport().getWidth();
            if(viewportWidth>total){
                javax.swing.table.TableColumn last=table.getColumnModel().getColumn(columns.length-1);
                last.setPreferredWidth(last.getPreferredWidth()+(viewportWidth-total));
            }
        };
        JLabel status=new JLabel("读取 Android Package Manager 当前安装的 APK 分包；不包含服务端未落盘的投放记录。");status.setForeground(Desktop.MUTED);
        JButton refresh=new JButton("刷新"),copy=new JButton("复制清单"),close=new JButton("关闭");copy.setEnabled(false);
        final String[] report={""};final long[] ticket={0};
        Runnable load=()->{long revision=++ticket[0];if(!service.acquire(current)){status.setText("设备正在执行其他应用操作，请稍后刷新。");return;}refresh.setEnabled(false);copy.setEnabled(false);status.setText("正在读取分包列表与文件大小…");owner.work.submit(()->{try{List<ApplicationService.InstalledBundle> bundles=service.installedBundles(current);String text=ApplicationService.bundleReport(current,bundles);SwingUtilities.invokeLater(()->{service.release(current);if(!dialog.isDisplayable()||ticket[0]!=revision)return;model.setRowCount(0);for(ApplicationService.InstalledBundle b:bundles)model.addRow(new Object[]{b.name.equals("base.apk")?"基础包":"动态分包",b.name,b.sizeText(),b.path});fitColumns.run();if(model.getRowCount()>0)table.setRowSelectionInterval(0,0);syncDetail.run();report[0]=text;copy.setEnabled(true);refresh.setEnabled(true);status.setText("读取到 "+bundles.size()+" 个已安装 APK 分包 · 由 Android Package Manager 返回");session.getOwner().workspace.toolActivity.applicationDetails("查看当前包下发的 Bundle","完成",current.app.id,text);session.diagnosticEvents.add("application",text);});}catch(Exception error){SwingUtilities.invokeLater(()->{service.release(current);if(!dialog.isDisplayable()||ticket[0]!=revision)return;model.setRowCount(0);syncDetail.run();report[0]="";refresh.setEnabled(true);status.setText("读取失败："+Objects.toString(error.getMessage(),error.toString()));status.setToolTipText(status.getText());session.getOwner().workspace.toolActivity.applicationDetails("查看当前包下发的 Bundle","失败",current.app.id,Objects.toString(error.getMessage(),error.toString()));session.diagnosticEvents.add("application","查看当前包下发的 Bundle失败 · "+current.app.id+" · "+Objects.toString(error.getMessage(),error.toString()));});}});};
        refresh.addActionListener(e->load.run());copy.addActionListener(e->{if(!report[0].isEmpty()){copy(report[0]);session.getOwner().workspace.toolActivity.applicationDetails("复制 Bundle 清单","完成",current.app.id,report[0]);session.diagnosticEvents.add("application","复制 Bundle 清单 · "+current.app.id);}});close.addActionListener(e->dialog.dispose());
        JPanel buttons=Desktop.flow();buttons.add(refresh);buttons.add(copy);buttons.add(close);JPanel bottomBar=new JPanel(new BorderLayout(8,8));bottomBar.setBorder(BorderFactory.createEmptyBorder(6,0,0,0));bottomBar.add(status);bottomBar.add(buttons,BorderLayout.EAST);
        JPanel south=new JPanel(new BorderLayout(0,8));south.setOpaque(false);south.add(detailBox,BorderLayout.CENTER);south.add(bottomBar,BorderLayout.SOUTH);
        JPanel content=new JPanel(new BorderLayout(8,8));content.setBorder(BorderFactory.createEmptyBorder(14,14,14,14));content.add(new JLabel("当前选择 · "+current.app.name+"  ·  "+current.app.id),BorderLayout.NORTH);content.add(tableScroll,BorderLayout.CENTER);content.add(south,BorderLayout.SOUTH);
        dialog.setContentPane(content);dialog.setSize(1020,520);dialog.setMinimumSize(new Dimension(720,380));dialog.setLocationRelativeTo(owner.frame);
        dialog.getRootPane().registerKeyboardAction(e->dialog.dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setVisible(true);fitColumns.run();load.run();
    }
    void showMore(){
        JPopupMenu available=createMoreMenu();
        LogActionMenu menu=new LogActionMenu();
        String packageId=currentPackageId();
        if(!packageId.isEmpty()){
            menu.note(packageId);
            if(verified)menu.note("已安装 "+selected.versionText());
            menu.divider();
        }
        menu.action(foregroundActivityItem(),"search");
        menu.action(installedBundlesItem(),"import");
        menu.divider();
        if(shelf!=null){
            for(String id:shelf.order){
                if(shelf.pinned.contains(id))continue;
                JButton button=shelf.buttons.get(id);
                JMenuItem item=null;
                for(Component component:available.getComponents()){
                    if(component instanceof JMenuItem&&button.getText().equals(((JMenuItem)component).getText())){
                        item=(JMenuItem)component;
                        break;
                    }
                }
                if(item==null){
                    item=new JMenuItem(button.getText(),button.getIcon());
                    item.setEnabled(button.isEnabled());
                    item.addActionListener(event->button.doClick());
                }
                if(id.equals("uninstall")||id.equals("clearData")){
                    menu.divider();
                    item.setForeground(Desktop.RED);
                }
                menu.action(item,applicationIcon(id));
            }
            menu.divider();
            JMenuItem customize=new JMenuItem("自定义应用操作栏…");
            customize.addActionListener(event->shelf.edit(owner.root,"自定义应用操作栏"));
            menu.action(customize,"format");
        }
        popup=menu;
        menu.showFrom(more,true);
    }
    private static String applicationIcon(String id){
        switch(id){
            case "restart":return "restart";
            case "install":return "import";
            case "copyPackage":case "info":return "copy";
            case "launch":return "play";
            case "stop":return "pause";
            case "settings":return "settings";
            case "diagnostics":return "export";
            case "scope":return "filter";
            case "link":return "link";
            case "clearData":case "uninstall":return "clear";
            default:return "search";
        }
    }
    static void add(JPopupMenu m,String text,boolean enabled,String hint,Runnable r){JMenuItem item=new JMenuItem(text);item.setEnabled(enabled);item.setToolTipText(hint);item.addActionListener(e->r.run());m.add(item);}
    void scope(ApplicationService.Target t){if(!sameDevice(t))return;try{session.queryText.setText(ApplicationService.scopedQuery(session.queryText.getText(),t));owner.saveWorkspace();session.queryText.requestFocusInWindow();}catch(Exception e){session.message(e.getMessage());}}
    void confirmDestructive(ApplicationService.Target t,boolean clear){if(t.app==null)return;String name=clear?"清空应用数据":"卸载应用";JPanel p=fields("目标设备",t.device.toString(),"当前应用",t.app.name,"应用标识",t.app.id,"当前版本",t.app.versionText(),"影响",clear?"重置登录、设置与本地数据，保留应用安装。":"删除此应用及其本地数据。此操作无法撤销。");if(JOptionPane.showOptionDialog(owner.frame,confirmation(p),name+"确认",JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,new String[]{"取消","确认"+name},"取消")!=1)return;run(name,t,()->clear?service.clear(t):service.uninstall(t),()->confirmDestructive(t,clear));}
    void choosePackage(){ApplicationService.Target t=target();if(t==null)return;JFileChooser chooser=new JFileChooser();chooser.setDialogTitle("选择测试包 · "+t.device.label);chooser.setFileFilter(new FileNameExtensionFilter(t.device.ios()?"iOS 测试包 (*.ipa)":"Android 单文件测试包 (*.apk)",t.device.ios()?"ipa":"apk"));if(chooser.showOpenDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;Path path=chooser.getSelectedFile().toPath();inspectPackage(t,path,"","");}
    void reinstallFromActivity(Path path,String digest,String id){
        ApplicationService.Target target=target();
        if(target==null){session.message("请先选择在线设备，再从活动打开测试包");return;}
        boolean ios=path.toString().toLowerCase(Locale.ROOT).endsWith(".ipa");
        if(ios!=target.device.ios()){session.message("当前设备与该测试包的平台不匹配");return;}
        inspectPackage(target,path,digest,id);
    }
    void inspectPackage(ApplicationService.Target t,Path path,String digest,String expectedId){
        feedback("正在读取测试包 · "+path.getFileName(),null,null);
        owner.work.submit(()->{
            try{
                PackageInfo pkg=PackageInfo.read(path,t.device.ios());
                if(!digest.isEmpty()&&(!digest.equals(pkg.sha256)||!expectedId.isEmpty()&&!expectedId.equals(pkg.app.id)))
                    throw new IOException("活动中的测试包已发生变化，请通过「安装测试包」重新选择");
                AppInfo installed=null;
                for(AppInfo app:service.list(t,true)){
                    if(app.id.equals(pkg.app.id)){installed=service.details(new ApplicationService.Target(t.device,app),false);break;}
                }
                AppInfo current=installed;
                SwingUtilities.invokeLater(()->confirmInstall(t,pkg,current));
            }catch(Exception error){
                SwingUtilities.invokeLater(()->{
                    owner.workspace.toolActivity.application("读取测试包","失败",expectedId,path,"");
                    failure("读取测试包",t,error,this::choosePackage);
                    if(!digest.isEmpty())session.message("无法从活动打开测试包 · "+path.getFileName()+"。请检查文件是否仍在原位置且内容一致。");
                });
            }
        });
    }
    void confirmInstall(ApplicationService.Target t,PackageInfo pkg,AppInfo installed){JPanel p=fields("目标设备",t.device.toString(),"测试包",pkg.path.toString(),"包内应用",pkg.app.name,"应用标识",pkg.app.id,"包内版本",pkg.app.versionText(),"设备已安装",installed==null?"未安装此应用":installed.versionText(),"安装方式","覆盖安装并保留数据；不会自动卸载、清数据或降级。","核对",t.app!=null&&!t.app.id.equals(pkg.app.id)?"这是另一个应用，将安装上述标识。":"请核对设备、应用和版本。");JCheckBox launch=new JCheckBox("安装成功后启动应用",true),filter=new JCheckBox("安装成功后仅看此应用日志",false);if(pkg.ios){launch.setEnabled(developerReason.isEmpty());if(!launch.isEnabled()){launch.setSelected(false);launch.setToolTipText(developerReason);}p.add(new JLabel("iOS 要求有效签名和设备授权，安装结果由设备决定。"));p.add(new JLabel(""));}p.add(launch);p.add(filter);int choice=JOptionPane.showOptionDialog(owner.frame,confirmation(p),"核对测试包后安装",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,new String[]{"取消","重新选择","开始安装"},"开始安装");if(choice!=2){
        owner.workspace.toolActivity.application("安装测试包","已取消",pkg.app.id,pkg.path,pkg.sha256);
        if(choice==1)choosePackage();
        return;
    }boolean start=launch.isSelected(),only=filter.isSelected();ApplicationService.Target installedTarget=new ApplicationService.Target(t.device,pkg.app);run("安装测试包",installedTarget,()->{String value=service.install(installedTarget,pkg);AppInfo actual;try{actual=service.details(installedTarget,false);}catch(Exception e){return value+"\n安装命令已完成，但设备应用信息未能复核："+e.getMessage()+"。请重连设备后重新验证应用；未继续启动或修改筛选。";}SwingUtilities.invokeLater(()->{select(installedTarget,actual);if(only&&sameDevice(installedTarget))scope(new ApplicationService.Target(t.device,actual));});if(start){try{value+="\n启动结果："+service.launch(installedTarget);}catch(Exception e){value+="\n安装已成功，但启动失败："+e.getMessage();}}return value;},()->confirmInstall(t,pkg,installed),pkg);}
    void deepLink(ApplicationService.Target t){JTextField field=new JTextField(owner.prefs.get("lastDeepLink",""),46);JPanel p=fields("目标设备",t.device.toString(),"当前应用",t.app.id);p.add(new JLabel("应用链接"));field.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));p.add(field);if(JOptionPane.showConfirmDialog(owner.frame,p,"打开应用链接",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION)return;String value=field.getText().trim();owner.prefs.put("lastDeepLink",value);run("打开应用链接",t,()->service.link(t,value),null);}
    void diagnostics(ApplicationService.Target t){DiagnosticBundlePanel.show(session);}
    void run(String name,ApplicationService.Target t,Work task,Runnable retryTask){run(name,t,task,retryTask,null);}
    void run(String name,ApplicationService.Target t,Work task,Runnable retryTask,PackageInfo pkg){if(t==null){session.message("请先连接设备并选择应用");return;}if(!service.acquire(t)){session.message("该设备正在执行应用操作，请稍后再试");return;}long start=System.nanoTime();feedback(name+"中 · "+t.description(),null,null);update();owner.work.submit(()->{try{String output=task.run();SwingUtilities.invokeLater(()->{service.release(t);recordOperation(name,"完成",t,pkg);if(name.equals("卸载应用")){for(Desktop.Session other:owner.sessions){ApplicationBar bar=other.applications;if(bar!=null&&bar.selected!=null&&bar.selectedDevice.equals(t.device.serial)&&bar.selected.id.equals(t.app.id)){bar.selected=null;bar.verified=false;bar.validating=false;bar.revision++;}}owner.saveWorkspace();}String message=DateTimeFormatter.ofPattern("HH:mm:ss").format(LocalTime.now())+" · "+name+"完成 · "+t.description()+" · "+String.format(Locale.ROOT,"%.1f 秒",(System.nanoTime()-start)/1e9);mark(message);feedback(message+"\n"+output,null,marker);updateAll();});}catch(Exception e){SwingUtilities.invokeLater(()->{service.release(t);recordOperation(name,"失败",t,pkg);failure(name,t,e,retryTask);updateAll();});}});}
    void recordOperation(String name,String result,ApplicationService.Target target,PackageInfo file){
        owner.workspace.toolActivity.application(name,result,target.app==null?"":target.app.id,
            file==null?null:file.path,file==null?"":file.sha256);
    }
    void updateAll(){for(Desktop.Session s:owner.sessions)if(s.applications!=null)s.applications.update();}
    void failure(String name,ApplicationService.Target t,Exception e,Runnable retryTask){boolean denied=e instanceof ApplicationService.ClearDenied;Runnable action=denied?()->run("打开系统应用设置",t,()->service.settings(t),null):retryTask;feedback(DateTimeFormatter.ofPattern("HH:mm:ss").format(LocalTime.now())+" · "+name+"失败 · "+t.description()+"\n"+Objects.toString(e.getMessage(),e.toString())+(t.device.ios()?"\n请检查设备授权、签名及对应版本的开发服务；LogLens 不会自动修改这些配置。":""),action,null);if(denied)retry.setText("打开系统应用设置");}
    void feedback(String text,Runnable again,Record anchor){session.diagnosticEvents.add("application",text);resultText=text;retryAction=again;retry.setText("重试");result.setText(text.split("\n",2)[0]);result.setToolTipText(text);retry.setVisible(again!=null);locate.setEnabled(anchor!=null);resultBody.setText(text.length()>65536?text.substring(0,65536)+"\n…完整内容请打开操作详情。":text);resultBody.setCaretPosition(0);feedback.setVisible(true);feedback.revalidate();if(session.footer!=null)session.footer.applicationChanged();}
    void mark(String label){marker=session.closed||session.editor.disposed||session.editor.records.isEmpty()?null:session.editor.records.get(session.editor.records.size()-1);markerLabel=label;if(marker!=null)session.editor.setOperationMark(marker,label);}
    void locate(){if(marker==null)return;for(LogEditor.Mark m:session.editor.marks)if(m.r==marker){session.editor.stopFollowing();session.editor.text.setCaretPosition(Math.min(m.end,session.editor.text.getDocument().getLength()));try{Rectangle rect=session.editor.text.modelToView(m.end);if(rect!=null)session.editor.text.scrollRectToVisible(rect);}catch(Exception ignored){}return;}session.message("该操作标记不在当前显示范围中；可切换到全部日志或调整筛选。");}
    void showResult(){JTextArea area=new JTextArea(resultText,14,76);area.setEditable(false);area.setLineWrap(true);area.setWrapStyleWord(true);area.setCaretPosition(0);JPanel p=new JPanel(new BorderLayout(8,8));p.add(new JScrollPane(area));JButton copy=new JButton("复制完整结果");copy.addActionListener(e->copy(resultText));p.add(copy,BorderLayout.SOUTH);JOptionPane.showMessageDialog(owner.frame,p,"应用操作结果",JOptionPane.PLAIN_MESSAGE);}
    static void copy(String text){Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text),null);}
    static JScrollPane confirmation(JPanel p){JScrollPane scroll=new JScrollPane(p);scroll.setBorder(BorderFactory.createEmptyBorder());scroll.setPreferredSize(new Dimension(760,Math.min(540,p.getPreferredSize().height+8)));scroll.getVerticalScrollBar().setUnitIncrement(18);return scroll;}
    static JPanel fields(String... values){JPanel p=new JPanel();p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));p.setBorder(BorderFactory.createEmptyBorder(16,16,16,16));for(int i=0;i<values.length;i+=2){JPanel row=new JPanel(new BorderLayout(12,0));JLabel key=new JLabel(values[i]);key.setForeground(Desktop.MUTED);key.setPreferredSize(new Dimension(116,24));key.setVerticalAlignment(SwingConstants.TOP);JTextArea value=new JTextArea(values[i+1],Math.max(1,(values[i+1].length()+54)/55),48);value.setLineWrap(true);value.setWrapStyleWord(true);value.setEditable(false);value.setOpaque(false);value.setFont(key.getFont());row.add(key,BorderLayout.WEST);row.add(value);row.setAlignmentX(0);row.setMaximumSize(new Dimension(Integer.MAX_VALUE,Math.max(26,value.getPreferredSize().height)));p.add(row);p.add(Box.createVerticalStrut(12));}return p;}
    static String fit(String text,Font font,int width){FontMetrics metrics=new JLabel().getFontMetrics(font);if(metrics.stringWidth(text)<=width)return text;int n=text.length();while(n>0&&metrics.stringWidth(text.substring(0,n)+"…")>width)n--;if(n>0&&Character.isHighSurrogate(text.charAt(n-1)))n--;return text.substring(0,n)+"…";}
    static String h(String value){return value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;");}
}
