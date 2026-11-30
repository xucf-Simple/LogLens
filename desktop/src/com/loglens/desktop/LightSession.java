package com.loglens.desktop;
import javax.swing.*;
import java.awt.*;import java.awt.event.*;

/** New chrome around the original renderer, capture actions and filtering controls. */
final class LightSession extends JPanel {
    JButton viewMode;ActionShelf shelf;final Desktop.Session session;final DetailPane details;final JPanel tools;
    final JButton toggle,toolButton;JPopupMenu toolPopup;boolean showDetails=true;
    LightSession(Desktop.Session s,JPanel legacy,JButton split){
        super(null);session=s;setBackground(Desktop.BG);tools=legacy;details=new DetailPane(s.getOwner(),()->toggleDetails());toggle=Desktop.icon("split","展开或收起日志详情",this::toggleDetails);
        JPanel actions=(JPanel)s.head.controls;actions.removeAll();actions.setLayout(new FlowLayout(FlowLayout.LEFT,4,0));
        java.util.LinkedHashMap<String,JButton> catalog=new java.util.LinkedHashMap<>();
        // Snapshot before buttons are reparented into the visible strip.
        for(Component component:legacy.getComponents())if(component instanceof JButton){JButton button=(JButton)component;if(button.getIcon() instanceof StudioIcon){String id=((StudioIcon)button.getIcon()).kind;catalog.put(id,button);}}
        JButton find=Desktop.icon("search","查找日志 · Ctrl+F",()->s.editor.showSearch(true));catalog.put("find",find);catalog.put("details",toggle);
        String[][] names={{"pause","暂停"},{"clear","清空"},{"find","查找"},{"export","导出"},{"wrap","换行"},{"screenshot","截图"},{"record","录屏"},{"split","分屏"},{"format","显示格式"},{"proguard","混淆映射"},{"import","导入日志"},{"restart","重新连接"},{"end","返回最新"},{"previous","上一处源码"},{"next","下一处源码"},{"details","日志详情"}};
        java.util.LinkedHashMap<String,JButton> ordered=new java.util.LinkedHashMap<>();for(String[] item:names)if(catalog.containsKey(item[0])){JButton button=catalog.get(item[0]);label(button,item[1]);ordered.put(item[0],button);}
        String[][] extras={{"diagnostics","导出诊断包…"},{"iosHelp","iPhone / iPad 连接说明"},{"syntax","筛选语法说明"},{"settings","日志设置"},{"colors","颜色与字体"},{"shortcuts","快捷键"},{"workspace","保存工作区"}};Runnable[] extraActions={()->DiagnosticBundlePanel.show(s),()->s.getOwner().iosHelp(),s::queryHelp,()->s.getOwner().settings(),()->s.getOwner().colorSettings(),()->s.getOwner().shortcuts(),()->s.getOwner().saveWorkspace()};for(int i=0;i<extras.length;i++){JButton button=new JButton(extras[i][1]);button.setToolTipText(extras[i][1]);final Runnable action=extraActions[i];button.addActionListener(e->action.run());label(button,extras[i][1]);ordered.put(extras[i][0],button);}
        ToolActivity activity=s.getOwner().workspace.toolActivity;
        for(JButton action:ordered.values())if(action!=s.screenshotButton&&action!=s.recordButton)activity.control(action,"logs",action.getText());
        shelf=new ActionShelf(s.getOwner(),"logActionShelf.v1",ordered,"pause","clear","find","export");
        toolButton=new JButton("工具");toolButton.setToolTipText("日志工具及自定义工具栏");toolButton.addActionListener(e->showTools());LogActionMenu.styleTrigger(toolButton,false);viewMode=Desktop.small("","显示范围与跟随速度",this::showViewMode);viewMode.setIcon(new StudioIcon("chevron"));viewMode.setHorizontalTextPosition(SwingConstants.LEADING);viewMode.setPreferredSize(new Dimension(220,30));s.range.addPropertyChangeListener("text",e->syncViewMode());s.speed.addPropertyChangeListener("text",e->syncViewMode());rebuildActions();
        add(s.editor);add(details);s.editor.setBorder(BorderFactory.createEmptyBorder(0,24,2,24));
        s.editor.onDetails=()->openSelectedDetails(true);s.editor.onFollowLatest=this::collapseForLatest;details.onCopied=this::collapseAfterCopy;details.copyFeedback=s::message;
        s.editor.text.addCaretListener(e->{if(!s.editor.rendering&&showDetails){boolean empty=details.selected==null;details.select(s.editor.selected(),s.editor.format);if(empty&&details.selected!=null){revalidate();doLayout();repaint();}}});
        s.editor.text.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(!SwingUtilities.isLeftMouseButton(e)||e.getClickCount()!=1||e.isControlDown()||e.isMetaDown())return;int at=s.editor.text.viewToModel(e.getPoint());if(s.editor.markAt(at)==null)return;try{Rectangle line=s.editor.text.modelToView(at);if(line!=null&&e.getY()>=line.y&&e.getY()<line.y+line.height)openSelectedDetails(false);}catch(javax.swing.text.BadLocationException ignored){}}});
    }
    static void label(JButton button,String text){button.setText(text);button.setPreferredSize(new Dimension(text.length()>2?96:68,30));button.setMaximumSize(button.getPreferredSize());button.setIconTextGap(6);}
    void openSelectedDetails(boolean popup){if(session.editor.selected()==null)return;showDetails=true;details.select(session.editor.selected(),session.editor.format);revalidate();doLayout();repaint();if(popup&&getWidth()<1050)LogDetails.show(session.getOwner(),session.editor.selected(),session.editor.format);}
    void collapseForLatest(){if(!showDetails)return;showDetails=false;revalidate();doLayout();repaint();}
    void collapseAfterCopy(){if(!showDetails)return;LogEditor editor=session.editor;LogEditor.ViewAnchor reading=editor.new ViewAnchor(editor.scroll.getViewport().getViewPosition());long manual=editor.manualRevision,revision=editor.viewportRevision;collapseForLatest();Desktop.layout(editor);if(reading!=null){editor.restoreWrapAnchor(reading);SwingUtilities.invokeLater(()->{if(!editor.disposed&&!showDetails&&!editor.follow&&manual==editor.manualRevision&&revision==editor.viewportRevision)editor.restoreWrapAnchor(reading);});}}
    void toggleDetails(){if(details.selected==null){details.select(session.editor.selected(),session.editor.format);if(details.selected==null)return;showDetails=true;}else showDetails=!showDetails;revalidate();doLayout();repaint();}
    void rebuildActions(){if(shelf==null)return;shelf.reload();JPanel actions=(JPanel)session.head.controls;actions.removeAll();for(String id:shelf.visible())actions.add(shelf.buttons.get(id));actions.add(toolButton);syncViewMode();actions.add(viewMode);actions.revalidate();actions.repaint();}
    void syncViewMode(){if(viewMode!=null)viewMode.setText((session.displayLimit==0?"全部日志":"最近 "+session.displayLimit+" 行")+" · "+(session.getOwner().autoScrollRate==0?"实时跟随":session.getOwner().autoScrollRate+" 行/秒"));}
    void showViewMode(){JPopupMenu popup=new JPopupMenu();JMenu range=new JMenu("显示范围");for(int limit:new int[]{0,100,200,500})Desktop.check(range.getPopupMenu(),limit==0?"全部日志":"最近 "+limit+" 行",session.displayLimit==limit,()->session.setDisplayLimit(limit));JMenu speed=new JMenu("跟随速度");for(int rate:new int[]{0,1,2,5,10,20,40,80})Desktop.check(speed.getPopupMenu(),rate==0?"实时跟随":rate+" 行/秒",session.getOwner().autoScrollRate==rate,()->session.getOwner().setScrollSpeed(rate));popup.add(range);popup.add(speed);popup.show(viewMode,0,viewMode.getHeight());}
    JMenuItem menuAction(String id){JButton button=shelf.buttons.get(id);if(id.equals("format")){JMenu menu=new JMenu(button.getToolTipText());for(Component c:session.createFormatMenu().getComponents())menu.add(c);return menu;}
        if(id.equals("split")){JMenu menu=new JMenu("分屏");Desktop.item(menu.getPopupMenu(),"左右分屏",()->session.getOwner().split(session,JSplitPane.HORIZONTAL_SPLIT));Desktop.item(menu.getPopupMenu(),"上下分屏",()->session.getOwner().split(session,JSplitPane.VERTICAL_SPLIT));Desktop.item(menu.getPopupMenu(),"关闭分屏",()->session.getOwner().closeSplit(session));return menu;}
        if(id.equals("proguard")){JMenu menu=new JMenu("加载混淆映射，还原堆栈");menu.setEnabled(button.isEnabled());Desktop.item(menu.getPopupMenu(),"选择本地文件…",session::loadMappingFromFile);((JMenuItem)menu.getItem(0)).setActionCommand("mapping.local");Desktop.item(menu.getPopupMenu(),"输入下载链接…",session::downloadMappingDialog);((JMenuItem)menu.getItem(1)).setActionCommand("mapping.download");return menu;}
        JMenuItem item=new JMenuItem(button.getText(),button.getIcon());item.setEnabled(button.isEnabled());item.addActionListener(e->button.doClick());return item;}
    void showTools(){
        LogActionMenu popup=new LogActionMenu();
        boolean supplementalGroup=false;
        for(String id:shelf.order){
            if(shelf.pinned.contains(id))continue;
            String icon=toolIcon(id);
            boolean supplemental=id.equals("diagnostics")||id.equals("iosHelp")||id.equals("syntax")||id.equals("settings")||id.equals("colors")||id.equals("shortcuts")||id.equals("workspace");
            if(supplemental&&!supplementalGroup)popup.divider();
            popup.action(menuAction(id),icon);
            supplementalGroup|=supplemental;
        }
        popup.divider();
        JMenuItem customize=new JMenuItem("自定义日志工具栏…");
        customize.addActionListener(event->shelf.edit(session.getOwner().root,"自定义日志工具栏"));
        popup.action(customize,"format");
        toolPopup=popup;
        popup.showFrom(toolButton,false);
    }
    private static String toolIcon(String id){
        switch(id){
            case "split":return "split";
            case "format":return "format";
            case "proguard":return "proguard";
            case "diagnostics":return "export";
            case "iosHelp":return "phone";
            case "syntax":return "filter";
            case "settings":return "settings";
            case "colors":return "compose";
            case "shortcuts":return "history";
            case "workspace":return "save";
            default:return null;
        }
    }
    public void doLayout(){int width=getWidth(),detailWidth=showDetails&&details.selected!=null&&width>=1050?320:0;details.setVisible(detailWidth>0);session.editor.setBounds(0,0,Math.max(0,width-detailWidth),getHeight());details.setBounds(width-detailWidth,0,detailWidth,getHeight());}
    void clearDetails(){details.clear();revalidate();doLayout();repaint();}
    void updateTitle(){Desktop owner=session.getOwner();int index=owner.tabs.getSelectedIndex();session.head.title.setText(index<0?"实时日志":owner.tabs.getTitleAt(index));session.head.title.setToolTipText(session.head.title.getText());session.head.subtitle.setText(session.file?"工作区 / 导入日志":session.serial.startsWith("ios:")?"工作区 / iOS 日志":"工作区 / Android 调试");session.pause.setText(session.paused?"继续":"暂停");}
}
