package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;

/** Independent local JSON documents. No link to API bodies, collections, proxy or log sessions. */
final class JsonWorkspace extends JPanel {
    static final int TOOLBAR_HEIGHT=40,OUTLINE_WIDTH=244;
    static final String SAVE_FOLDER="jsonSaveFolder";
    static final String OPEN_FILES="jsonOpenFiles";
    static final String ACTIVE_FILE="jsonActiveFile";

    final Desktop owner;
    final JTabbedPane tabs=new JTabbedPane();
    final List<Document> documents=new ArrayList<>();
    final JLabel location=new JLabel("新建文档 · 本机编辑");
    final JLabel notice=new JLabel(){
        @Override public Dimension getPreferredSize(){
            Dimension size=super.getPreferredSize();
            size.width=Math.min(size.width,getParent()==null?300:Math.max(0,getParent().getWidth()/3));
            return size;
        }
    };
    final JButton create,open,save,saveAs,copy,clear,pretty,compact,validate,compare,convert,removeComments;
    final JButton more;
    final JButton sortBtn,findBtn,fontDec,fontInc;
    final JToggleButton viewText,viewTree,viewTable,wrapToggle,outlineToggle;
    final JPanel toolbar=new JPanel(new BorderLayout(6,0));
    final JPanel toolbarLeft=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    final JPanel toolbarRight=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0));
    final JPanel viewSegment=new JPanel(new FlowLayout(FlowLayout.LEFT,2,2));
    final JPanel outlinePanel=new JPanel(new BorderLayout());
    final JPanel directory=new JPanel(new BorderLayout(0,8));
    final JPanel tabTrailing=new JPanel(new BorderLayout(8,0));
    final JPanel tabFileActions=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,2));
    final JButton quickAdd=new JButton("+");
    final JComponent sepLeft=verticalDivider(),sepRight=verticalDivider();
    final JLabel outlineHeaderTitle=new JLabel("结构大纲");
    final JLabel outlineCountLabel=new JLabel("");
    final JTextField outlineFilter=new JTextField();
    final DefaultListModel<OutlineItem> outlineModel=new DefaultListModel<>();
    final JList<OutlineItem> outlineList=new JList<>(outlineModel);
    final JLabel outlineEmpty=new JLabel("粘贴或打开有效 JSON 后显示大纲",SwingConstants.CENTER);
    final JPanel outlineBody=new JPanel(new CardLayout());
    final JLabel cursorPathLabel=new JLabel("$");
    final JLabel cursorPosLabel=new JLabel("行 1, 列 1");
    final JButton saveDirTrigger=new JButton("保存目录");
    final JPanel statusMeta=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));
    final JLayeredPane editorLayer;

    final Preferences settings;
    final JTextField folderPath=new JTextField();
    final JButton chooseFolder,openFolder,resetFolder;
    int sequence;
    Path lastFolder,saveFolder;
    boolean outlinePreferred=true;
    private boolean lastOutlineVisible;
    private boolean syncingUi;
    private boolean restoringTabs;

    JsonWorkspace(Desktop owner){this(owner,owner.prefs);}
    JsonWorkspace(Desktop owner,Preferences settings){
        super(new BorderLayout());
        this.owner=owner;
        owner.workspace.toolActivity.watch(notice,"jsoneditor",new String[][]{
            {"已打开：","打开 JSON","完成"},{"打开失败：","打开 JSON","失败"},
            {"已保存","保存 JSON","完成"},{"保存失败：","保存 JSON","失败"}
        });
        this.settings=settings;
        setOpaque(false);
        setName("tool-page-jsoneditor");

        create=ToolLayout.action("新建",()->newDocument("",null));
        open=topBarButton("打开文件",null,false,this::chooseOpen);
        save=topBarButton("保存",null,false,()->save(current(),false));
        saveAs=topBarButton("另存为",null,false,()->save(current(),true));
        clear=new JButton("清空");clear.addActionListener(e->clear());clear.setVisible(false);
        validate=new JButton("校验");validate.addActionListener(e->{Document d=current();if(d!=null)d.editor.features.ensure();});validate.setVisible(false);

        viewText=segmentButton("文本",()->switchView("text"));
        viewTree=segmentButton("树形",()->switchView("tree"));
        viewTable=segmentButton("表格",()->switchView("table"));
        ButtonGroup viewGroup=new ButtonGroup();
        viewGroup.add(viewText);viewGroup.add(viewTree);viewGroup.add(viewTable);
        viewText.setSelected(true);
        viewSegment.setOpaque(true);
        viewSegment.add(viewText);viewSegment.add(viewTree);viewSegment.add(viewTable);

        pretty=new ToolbarAction("美化","json-pretty",true,()->transform(true));
        compact=new ToolbarAction("压缩","json-compact",false,()->transform(false));
        removeComments=new ToolbarAction("清除注释","json-eraser",false,this::removeComments);
        removeComments.setName("json-remove-comments");
        removeComments.setToolTipText("清除字符串外的 // 和 /* … */ 注释并美化；可 Ctrl+Z 撤销");
        sortBtn=new ToolbarAction("排序",null,false,this::sort);
        sortBtn.setToolTipText("按字段名排序当前对象");
        copy=new ToolbarAction("复制全文","copy",false,this::copy);
        copy.setToolTipText("复制全文 · 右键或 Ctrl+Shift+C 仅复制内部字段（去外层 { }）");
        copy.addMouseListener(new MouseAdapter(){
            @Override public void mousePressed(MouseEvent e){if(e.isPopupTrigger())showCopyMenu(e);}
            @Override public void mouseReleased(MouseEvent e){if(e.isPopupTrigger())showCopyMenu(e);}
        });

        findBtn=new ToolbarAction("查找","search",false,this::find);
        findBtn.setToolTipText("查找与替换 (Ctrl+F / Ctrl+H)");
        compare=new ToolbarAction("对比",null,false,this::compare);
        convert=new ToolbarAction("转换",null,false,this::convert);
        fontDec=new ToolbarAction("A-",null,false,()->adjustFontSize(-1));
        fontDec.setToolTipText("缩小字号");
        fontInc=new ToolbarAction("A+",null,false,()->adjustFontSize(1));
        fontInc.setToolTipText("放大字号");
        wrapToggle=toolbarToggle("换行",this::toggleWrap);
        wrapToggle.setToolTipText("切换自动换行");
        outlineToggle=toolbarToggle("大纲",this::toggleOutline);
        outlineToggle.setSelected(outlinePreferred);
        outlineToggle.setToolTipText("显示 / 隐藏右侧结构大纲");
        more=new ToolbarAction("更多","chevron",false,this::showMoreMenu);
        more.setToolTipText("更多 JSON 操作与设置");

        toolbar.setName("json-toolbar");
        toolbar.setOpaque(true);
        toolbarLeft.setOpaque(false);
        toolbarRight.setOpaque(false);
        toolbarLeft.add(viewSegment);
        toolbarLeft.add(sepLeft);
        toolbarLeft.add(pretty);
        toolbarLeft.add(compact);
        toolbarLeft.add(removeComments);
        toolbarLeft.add(sortBtn);
        toolbarLeft.add(copy);

        toolbarRight.add(findBtn);
        toolbarRight.add(compare);
        toolbarRight.add(convert);
        toolbarRight.add(sepRight);
        toolbarRight.add(fontDec);
        toolbarRight.add(fontInc);
        toolbarRight.add(wrapToggle);
        toolbarRight.add(outlineToggle);
        toolbarRight.add(more);

        JPanel leftWrap=new JPanel(new GridBagLayout());leftWrap.setOpaque(false);leftWrap.add(toolbarLeft);
        JPanel rightWrap=new JPanel(new GridBagLayout());rightWrap.setOpaque(false);rightWrap.add(toolbarRight);
        toolbar.add(leftWrap,BorderLayout.WEST);
        toolbar.add(rightWrap,BorderLayout.EAST);

        buildOutlinePanel();

        statusMeta.setOpaque(false);
        cursorPathLabel.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,11));
        cursorPathLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        cursorPathLabel.setToolTipText("当前光标所在 JSONPath · 点击复制");
        cursorPathLabel.addMouseListener(new MouseAdapter(){
            @Override public void mouseClicked(MouseEvent e){
                String p=cursorPathLabel.getText();
                if(p!=null&&!p.isEmpty()){
                    try{Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(p),null);notice.setText("已复制路径："+p);}catch(Exception ignored){}
                }
            }
        });
        cursorPosLabel.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,11));
        saveDirTrigger.setFocusable(false);
        saveDirTrigger.setContentAreaFilled(false);
        saveDirTrigger.setBorderPainted(false);
        saveDirTrigger.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        saveDirTrigger.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,11));
        saveDirTrigger.setMargin(new Insets(0,2,0,2));
        saveDirTrigger.setToolTipText("查看或修改 JSON 默认保存目录");
        saveDirTrigger.addActionListener(e->showTool("JSON 保存目录",directory,()->{}));
        statusMeta.add(notice);
        statusMeta.add(cursorPathLabel);
        statusMeta.add(cursorPosLabel);
        statusMeta.add(saveDirTrigger);

        editorLayer=new JLayeredPane(){
            @Override public void doLayout(){
                int w=getWidth(),h=getHeight();
                tabs.setBounds(0,0,w,h);
                tabs.doLayout();
                int tabH=tabHeaderHeight();
                applyResponsiveToolbar(w);
                toolbar.setBounds(0,tabH,w,TOOLBAR_HEIGHT);
                toolbar.doLayout();
                boolean showOutline=isOutlineVisible(w);
                if(showOutline!=lastOutlineVisible){
                    lastOutlineVisible=showOutline;
                    for(Document doc:documents)updateEditorFrame(doc);
                    tabs.doLayout();
                }
                outlinePanel.setVisible(showOutline);
                if(showOutline){
                    int oy=tabH+TOOLBAR_HEIGHT;
                    outlinePanel.setBounds(Math.max(0,w-OUTLINE_WIDTH),oy,OUTLINE_WIDTH,Math.max(0,h-oy));
                    layoutSubtree(outlinePanel);
                }
            }
        };
        editorLayer.add(tabs,JLayeredPane.DEFAULT_LAYER);
        editorLayer.add(toolbar,JLayeredPane.PALETTE_LAYER);
        editorLayer.add(outlinePanel,JLayeredPane.PALETTE_LAYER);

        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabs.setBackground(Desktop.BG);
        tabs.putClientProperty("JTabbedPane.tabType","underlined");
        tabs.putClientProperty("JTabbedPane.hasFullBorder",false);

        quickAdd.setFocusable(false);
        quickAdd.setFont(new Font("Microsoft YaHei UI",Font.BOLD,15));
        quickAdd.setToolTipText("新建 JSON 标签页 (Ctrl+N)");
        quickAdd.setPreferredSize(new Dimension(28,28));
        quickAdd.addActionListener(e->newDocument("",null));
        JPanel addWrap=new JPanel(new FlowLayout(FlowLayout.LEFT,4,3));
        addWrap.setOpaque(false);
        addWrap.add(quickAdd);
        tabFileActions.setOpaque(false);
        tabFileActions.add(open);
        tabFileActions.add(save);
        tabFileActions.add(saveAs);
        tabTrailing.setOpaque(true);
        tabTrailing.add(addWrap,BorderLayout.WEST);
        tabTrailing.add(tabFileActions,BorderLayout.EAST);
        tabs.putClientProperty("JTabbedPane.trailingComponent",tabTrailing);
        tabs.addChangeListener(event->{updateLocation();if(!restoringTabs)persistActiveFile();});
        add(editorLayer);

        notice.setForeground(ToolLayout.MUTED);
        notice.setFont(notice.getFont().deriveFont(11f));
        notice.setBorder(BorderFactory.createEmptyBorder(0,0,0,4));
        notice.addPropertyChangeListener("text",event->notice.setToolTipText(notice.getText()));

        chooseFolder=ToolLayout.action("选择目录…",this::chooseFolder);
        openFolder=ToolLayout.action("打开目录",this::openFolder);
        resetFolder=ToolLayout.action("恢复默认",()->changeFolder(defaultFolder()));
        chooseFolder.setName("json-choose-folder");
        openFolder.setName("json-open-folder");
        resetFolder.setName("json-reset-folder");
        folderPath.setEditable(false);
        folderPath.setName("json-save-folder");
        folderPath.getAccessibleContext().setAccessibleName("JSON 保存目录");
        folderPath.setPreferredSize(new Dimension(120,32));
        folderPath.setMinimumSize(new Dimension(60,32));
        JLabel folderLabel=ToolLayout.label("保存目录",12,false);
        folderLabel.setLabelFor(folderPath);
        directory.setBorder(BorderFactory.createEmptyBorder(12,14,12,14));
        JPanel folderRow=new JPanel(new BorderLayout(8,0));
        folderRow.setOpaque(false);
        folderRow.add(folderLabel,BorderLayout.WEST);
        folderRow.add(folderPath);
        directory.add(folderRow,BorderLayout.NORTH);
        directory.add(NetworkWorkspace.row(chooseFolder,openFolder,resetFolder),BorderLayout.SOUTH);
        directory.setPreferredSize(new Dimension(580,100));
        loadFolder();

        bind("control Z","json-undo",()->editorAction("undo"));
        bind("control Y","json-redo",()->editorAction("redo"));
        bind("control shift Z","json-redo-shift",()->editorAction("redo-shift"));
        bind("control N","json-new",()->newDocument("",null));
        bind("control T","json-new-tab",()->newDocument("",null));
        bind("control O","json-open",this::chooseOpen);
        bind("control F","json-find",this::find);
        bind("control S","json-save",()->save(current(),false));
        bind("control shift S","json-save-as",()->save(current(),true));
        bind("control W","json-close",()->{Document doc=current();if(doc!=null)close(doc,true);});
        bind("control shift C","json-copy-inner",this::copyInnerFields);

        applyTheme();
        restoreOpenFiles();
    }

    private void buildOutlinePanel(){
        outlinePanel.setName("json-outline");
        outlinePanel.setOpaque(true);
        JPanel header=new JPanel(new BorderLayout(6,0));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(9,12,6,10));
        outlineHeaderTitle.setFont(new Font("Microsoft YaHei UI",Font.BOLD,12));
        outlineCountLabel.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,11));
        header.add(outlineHeaderTitle,BorderLayout.WEST);
        header.add(outlineCountLabel,BorderLayout.EAST);

        JPanel filterWrap=new JPanel(new BorderLayout());
        filterWrap.setOpaque(false);
        filterWrap.setBorder(BorderFactory.createEmptyBorder(0,10,8,10));
        outlineFilter.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,12));
        outlineFilter.putClientProperty("JTextField.placeholderText","筛选字段名…");
        outlineFilter.putClientProperty("JTextField.showClearButton",true);
        Desktop.changed(outlineFilter,this::refreshOutline);
        filterWrap.add(outlineFilter,BorderLayout.CENTER);

        JPanel top=new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(header,BorderLayout.NORTH);
        top.add(filterWrap,BorderLayout.SOUTH);
        outlinePanel.add(top,BorderLayout.NORTH);

        outlineList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        outlineList.setFixedCellHeight(26);
        outlineList.setCellRenderer(new OutlineCellRenderer());
        outlineList.addMouseListener(new MouseAdapter(){
            @Override public void mouseClicked(MouseEvent e){
                int idx=outlineList.locationToIndex(e.getPoint());
                if(idx>=0&&idx<outlineModel.size()){
                    OutlineItem item=outlineModel.get(idx);
                    jumpToOutlineItem(item);
                }
            }
        });
        JScrollPane outlineScroll=new JScrollPane(outlineList);
        outlineScroll.setBorder(null);
        outlineScroll.getVerticalScrollBar().setUnitIncrement(18);
        outlineEmpty.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,12));
        outlineBody.setOpaque(false);
        outlineBody.add(outlineScroll,"list");
        outlineBody.add(outlineEmpty,"empty");
        outlinePanel.add(outlineBody,BorderLayout.CENTER);
    }

    private static void layoutSubtree(Container root){
        root.doLayout();
        for(Component c:root.getComponents())if(c instanceof Container)layoutSubtree((Container)c);
    }

    private int tabHeaderHeight(){
        if(tabs.getTabCount()>0){
            try{
                Rectangle r=tabs.getBoundsAt(0);
                if(r!=null&&r.height>18)return r.y+r.height;
            }catch(Exception ignored){}
        }
        return 34;
    }

    boolean isOutlineVisible(int width){
        return outlinePreferred&&width>=920;
    }

    private void applyResponsiveToolbar(int w){
        boolean full=w>=960;
        boolean medium=w>=820;
        boolean showViews=w>=600;
        boolean showRightSecondary=w>=740;

        viewSegment.setVisible(showViews);
        sepLeft.setVisible(showViews);
        sortBtn.setVisible(medium);

        findBtn.setVisible(showRightSecondary);
        compare.setVisible(showRightSecondary);
        convert.setVisible(showRightSecondary);
        sepRight.setVisible(full);
        fontDec.setVisible(full);
        fontInc.setVisible(full);
        wrapToggle.setVisible(full);
        outlineToggle.setVisible(w>=920);

        boolean tight=w<640;
        Insets pad=tight?new Insets(4,6,4,6):new Insets(5,9,5,9);
        for(JButton b:new JButton[]{pretty,compact,removeComments,copy,more}){
            b.setBorder(BorderFactory.createEmptyBorder(pad.top,pad.left,pad.bottom,pad.right));
        }

        open.setVisible(w>=660);
        save.setVisible(w>=580);
        saveAs.setVisible(w>=760);
    }

    private static JComponent verticalDivider(){
        JPanel p=new JPanel(){
            @Override protected void paintComponent(Graphics g){
                g.setColor(Desktop.BORDER);
                int x=getWidth()/2;
                g.drawLine(x,4,x,getHeight()-4);
            }
        };
        p.setOpaque(false);
        p.setPreferredSize(new Dimension(7,22));
        return p;
    }

    private static JButton topBarButton(String label,String icon,boolean primary,Runnable run){
        JButton b=new JButton(label,icon==null?null:new StudioIcon(icon));
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI",primary?Font.BOLD:Font.PLAIN,12));
        b.setMargin(new Insets(3,10,3,10));
        b.addActionListener(e->run.run());
        return b;
    }

    private static JToggleButton segmentButton(String label,Runnable run){
        JToggleButton b=new JToggleButton(label);
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,12));
        b.setMargin(new Insets(3,9,3,9));
        b.addActionListener(e->run.run());
        return b;
    }

    private static JToggleButton toolbarToggle(String label,Runnable run){
        JToggleButton b=new JToggleButton(label);
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,12));
        b.setMargin(new Insets(4,8,4,8));
        b.addActionListener(e->run.run());
        return b;
    }

    private static final class ToolbarAction extends JButton {
        private final boolean primary;
        ToolbarAction(String label,String icon,boolean primary,Runnable run){
            super(label,icon==null?null:new StudioIcon(icon));
            this.primary=primary;
            setFont(new Font("Microsoft YaHei UI",primary?Font.BOLD:Font.PLAIN,12));
            refreshColor();
            setBorder(BorderFactory.createEmptyBorder(5,9,5,9));
            setContentAreaFilled(false);
            setRolloverEnabled(true);
            setFocusPainted(false);
            setFocusable(false);
            setIconTextGap(5);
            addActionListener(e->run.run());
        }
        void refreshColor(){
            AppTheme.Spec theme=AppTheme.current();
            setForeground(primary?(theme.dark?theme.accent:new Color(0x1D,0x4E,0xD8)):Desktop.TEXT);
        }
        @Override protected void paintComponent(Graphics raw){
            Graphics2D g=(Graphics2D)raw.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            AppTheme.Spec theme=AppTheme.current();
            boolean pressed=getModel().isPressed(),hover=getModel().isRollover();
            if(pressed||hover||primary){
                Color bg;
                if(theme.dark){
                    bg=pressed?theme.navSelection:primary?AppTheme.blend(theme.panel,theme.accent,0.22f):theme.rowHighlight;
                }else{
                    bg=pressed?(primary?new Color(0xDB,0xEA,0xFE):new Color(0xE2,0xE8,0xF0))
                        :primary?(hover?new Color(0xDB,0xEA,0xFE):new Color(0xEF,0xF6,0xFF))
                        :new Color(0xF1,0xF5,0xF9);
                }
                g.setColor(bg);
                g.fillRoundRect(0,0,getWidth(),getHeight(),8,8);
                if(primary){
                    g.setColor(theme.dark?AppTheme.blend(theme.border,theme.accent,0.45f):new Color(0xBF,0xDB,0xFE));
                    g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,8,8);
                }
            }
            g.dispose();
            super.paintComponent(raw);
        }
    }

    private void switchView(String mode){
        if(syncingUi)return;
        Document d=current();
        if(d==null)return;
        d.editor.features.view(mode);
        syncToolbarState();
    }

    private void sort(){
        Document d=current();
        if(d!=null){d.editor.features.sort();updateTitle(d);}
    }

    private void adjustFontSize(int delta){
        Document d=current();
        if(d==null)return;
        int next=Math.max(11,Math.min(22,d.editor.fontSize+delta));
        for(Document doc:documents)doc.editor.setFontSize(next);
        notice.setText("字号 "+next+" px");
    }

    private void toggleWrap(){
        if(syncingUi)return;
        Document d=current();
        if(d==null)return;
        d.editor.setWrap(wrapToggle.isSelected());
    }

    void toggleOutline(){
        if(syncingUi)return;
        outlinePreferred=outlineToggle.isSelected();
        editorLayer.revalidate();
        editorLayer.repaint();
    }

    void setOutlineVisible(boolean visible){
        outlinePreferred=visible;
        syncingUi=true;
        try{outlineToggle.setSelected(visible);}finally{syncingUi=false;}
        editorLayer.revalidate();
        editorLayer.repaint();
    }

    private void showMoreMenu(){
        JPopupMenu menu=new JPopupMenu();
        Document d=current();
        if(!open.isVisible()){
            Desktop.item(menu,"新建文档 (Ctrl+N)",()->newDocument("",null));
            Desktop.item(menu,"打开文件… (Ctrl+O)",this::chooseOpen);
            Desktop.item(menu,"保存 (Ctrl+S)",()->save(current(),false));
            Desktop.item(menu,"另存为… (Ctrl+Shift+S)",()->save(current(),true));
            menu.addSeparator();
        }
        if(!findBtn.isVisible()){
            Desktop.item(menu,"查找与替换 (Ctrl+F)",this::find);
            Desktop.item(menu,"JSON 对比…",this::compare);
            Desktop.item(menu,"格式转换 (YAML / XML / CSV)…",this::convert);
            menu.addSeparator();
        }
        Desktop.item(menu,"校验并定位错误",()->validate.doClick(0));
        if(d!=null){
            if(d.editor.features.fragmentCandidate!=null){
                Desktop.item(menu,"补全键值对为完整 JSON（包一层 { }）",()->d.editor.features.wrapFragment(true));
            }
            Desktop.item(menu,"复制内部字段（不含最外层 { }）",this::copyInnerFields);
            Desktop.item(menu,"按字段名排序当前对象",this::sort);
            Desktop.item(menu,"折叠所有内层对象 / 数组",()->d.editor.features.foldAll());
            Desktop.item(menu,"全部展开",()->{d.editor.features.collapsed.clear();d.editor.features.refreshFold();});
            Desktop.item(menu,"JSONPath 查询…",()->d.editor.features.query());
            menu.addSeparator();
            Desktop.item(menu,"文本视图",()->switchView("text"));
            Desktop.item(menu,"树形视图（多层对象 / 数组）",()->switchView("tree"));
            Desktop.item(menu,"表格视图（当前层，双击进入）",()->switchView("table"));
            menu.addSeparator();
            Desktop.check(menu,"自动换行",d.editor.wrap,()->{d.editor.setWrap(!d.editor.wrap);syncToolbarState();});
            Desktop.check(menu,"只读模式",d.editor.features.readOnly,()->{
                d.editor.features.readOnly=!d.editor.features.readOnly;
                d.editor.text.setEditable(!d.editor.features.readOnly);
                if(d.editor.features.readOnly)d.editor.features.replacement.setVisible(false);
            });
            Desktop.item(menu,"放大字号 (A+)",()->adjustFontSize(1));
            Desktop.item(menu,"缩小字号 (A-)",()->adjustFontSize(-1));
            menu.addSeparator();
        }
        Desktop.item(menu,"保存目录设置…",()->showTool("JSON 保存目录",directory,()->{}));
        Desktop.item(menu,"清空当前文档",this::clear);
        menu.show(more,Math.min(0,more.getWidth()-menu.getPreferredSize().width),more.getHeight()+4);
    }

    private void syncToolbarState(){
        Document d=current();
        if(d==null)return;
        syncingUi=true;
        try{
            String mode=d.editor.features.mode;
            viewText.setSelected("text".equals(mode));
            viewTree.setSelected("tree".equals(mode));
            viewTable.setSelected("table".equals(mode));
            wrapToggle.setSelected(d.editor.wrap);
            outlineToggle.setSelected(outlinePreferred);
        }finally{syncingUi=false;}
    }

    private void updateCursorStatus(){
        Document d=current();
        if(d==null)return;
        int pos=Math.max(0,Math.min(d.editor.text.getCaretPosition(),d.editor.text.getDocument().getLength()));
        int[] lc=JsonEditorFeatures.lineColumn(d.editor.text.getText(),pos);
        cursorPosLabel.setText("行 "+lc[0]+", 列 "+lc[1]);
        String path="$";
        if(d.editor.features.model!=null){
            JsonStructure.Node node=d.editor.features.model.nodeAt(pos);
            if(node!=null)path=node.path();
        }
        cursorPathLabel.setText(path.length()>44?"…"+path.substring(path.length()-43):path);
        cursorPathLabel.setToolTipText("当前路径："+path+"（点击复制）");
    }

    private void refreshOutline(){
        Document d=current();
        outlineModel.clear();
        if(d==null||d.editor.features.model==null){
            outlineCountLabel.setText("");
            ((CardLayout)outlineBody.getLayout()).show(outlineBody,"empty");
            return;
        }
        JsonStructure model=d.editor.features.model;
        String filter=outlineFilter.getText().trim().toLowerCase(Locale.ROOT);
        List<OutlineItem> items=new ArrayList<>();
        collectOutline(model,model.root,0,filter,items);
        for(OutlineItem item:items)outlineModel.addElement(item);
        outlineCountLabel.setText(model.count+" 节点");
        ((CardLayout)outlineBody.getLayout()).show(outlineBody,items.isEmpty()?"empty":"list");
        outlineEmpty.setText(items.isEmpty()&&!filter.isEmpty()?"没有匹配的字段":"粘贴或打开有效 JSON 后显示大纲");
    }

    private void collectOutline(JsonStructure model,JsonStructure.Node node,int level,String filter,List<OutlineItem> out){
        if(out.size()>=600||node==null)return;
        if(level>0){
            String label=node.key!=null?node.key:(node.parent!=null?"["+node.parent.children.indexOf(node)+"]":"$");
            boolean match=filter.isEmpty()||label.toLowerCase(Locale.ROOT).contains(filter)||node.path().toLowerCase(Locale.ROOT).contains(filter);
            if(match){
                String badge=node.type.equals("object")?"{"+node.children.size()+"}"
                    :node.type.equals("array")?"["+node.children.size()+"]"
                    :JsonStructure.brief(model.raw(node));
                if(badge.length()>22)badge=badge.substring(0,21)+"…";
                out.add(new OutlineItem(node,level-1,label,node.type,badge));
            }
        }
        int maxDepth=filter.isEmpty()?2:4;
        if(level<maxDepth&&node.container()){
            for(JsonStructure.Node child:node.children){
                collectOutline(model,child,level+1,filter,out);
                if(out.size()>=600)return;
            }
        }
    }

    void jumpToOutlineItem(OutlineItem item){
        Document d=current();
        if(d==null||item==null||item.node==null)return;
        d.editor.features.view("text");
        syncToolbarState();
        int target=Math.min(item.node.start,d.editor.text.getDocument().getLength());
        d.editor.features.reveal(target);
        d.editor.text.setCaretPosition(target);
        d.editor.text.requestFocusInWindow();
        try{
            Rectangle r=d.editor.text.modelToView(target);
            if(r!=null){
                Rectangle view=new Rectangle(0,Math.max(0,r.y-48),Math.max(20,r.width),r.height+120);
                d.editor.text.scrollRectToVisible(view);
            }
        }catch(Exception ignored){}
        updateCursorStatus();
    }

    static final class OutlineItem {
        final JsonStructure.Node node;
        final int indent;
        final String label,type,badge;
        OutlineItem(JsonStructure.Node node,int indent,String label,String type,String badge){
            this.node=node;this.indent=indent;this.label=label;this.type=type;this.badge=badge;
        }
    }

    private static final class OutlineCellRenderer extends JComponent implements ListCellRenderer<OutlineItem> {
        private OutlineItem item;
        private boolean selected;
        private final Font plainFont=new Font("Microsoft YaHei UI",Font.PLAIN,12);
        private final Font boldFont=new Font("Microsoft YaHei UI",Font.BOLD,12);
        private final Font badgeFont=new Font("Microsoft YaHei UI",Font.PLAIN,10);
        OutlineCellRenderer(){setOpaque(true);}
        @Override public Component getListCellRendererComponent(JList<? extends OutlineItem> list,OutlineItem item,int index,boolean selected,boolean focus){
            this.item=item;this.selected=selected;
            return this;
        }
        @Override protected void paintComponent(Graphics raw){
            if(item==null)return;
            Graphics2D g=(Graphics2D)raw.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            AppTheme.Spec theme=AppTheme.current();
            boolean dark=theme.dark;
            int w=getWidth(),h=getHeight();
            g.setColor(selected?(dark?theme.navSelection:new Color(0xEF,0xF6,0xFF)):(dark?Desktop.PANEL:Color.WHITE));
            g.fillRect(0,0,w,h);
            int x=10+item.indent*14;
            if(item.indent>0){
                g.setColor(dark?new Color(255,255,255,22):new Color(0xE2,0xE8,0xF0));
                g.drawLine(x-7,0,x-7,h);
            }
            // Right-aligned badge
            int badgeReserve=10;
            if(item.badge!=null&&!item.badge.isEmpty()){
                g.setFont(badgeFont);
                FontMetrics bfm=g.getFontMetrics();
                String b=item.badge;
                int bw=bfm.stringWidth(b)+10;
                int bh=17,by=(h-bh)/2,bx=w-10-bw;
                if(bx>x+46){
                    if(item.node.container()){
                        g.setColor(dark?new Color(255,255,255,16):new Color(0xF1,0xF5,0xF9));
                        g.fillRoundRect(bx,by,bw,bh,6,6);
                        g.setColor(dark?new Color(0x94,0xA3,0xB8):new Color(0x64,0x74,0x8B));
                    }else{
                        g.setColor(dark?new Color(0x62,0x72,0xA4):new Color(0x94,0xA3,0xB8));
                    }
                    g.drawString(b,bx+5,by+bfm.getAscent()+(bh-bfm.getHeight())/2);
                    badgeReserve=bw+16;
                }
            }
            // Type glyph
            String glyph=item.type.equals("object")?"{}":item.type.equals("array")?"[]":"·";
            Color glyphColor=item.type.equals("object")?(dark?new Color(0xBD,0x93,0xF9):new Color(0x25,0x63,0xEB))
                :item.type.equals("array")?(dark?new Color(0x50,0xFA,0x7B):new Color(0x0D,0x94,0x88))
                :(dark?new Color(0x62,0x72,0xA4):new Color(0x94,0xA3,0xB8));
            g.setFont(badgeFont.deriveFont(Font.BOLD,10.5f));
            FontMetrics gfm=g.getFontMetrics();
            g.setColor(glyphColor);
            g.drawString(glyph,x,(h-gfm.getHeight())/2+gfm.getAscent());
            int textX=x+16;
            // Label (clipped cleanly if long)
            Font lf=item.indent==0&&item.node.container()?boldFont:plainFont;
            g.setFont(lf);
            FontMetrics lfm=g.getFontMetrics();
            Color keyColor=selected?(dark?theme.accent:new Color(0x1D,0x4E,0xD8))
                :(item.type.equals("object")?(dark?new Color(0xFF,0x79,0xC6):new Color(0x0F,0x17,0x2A))
                :item.type.equals("array")?(dark?new Color(0x8B,0xE9,0xFD):new Color(0x0F,0x76,0x6E))
                :Desktop.TEXT);
            g.setColor(keyColor);
            int maxTextW=Math.max(20,w-textX-badgeReserve);
            String label=item.label;
            if(lfm.stringWidth(label)>maxTextW){
                while(label.length()>1&&lfm.stringWidth(label+"…")>maxTextW)label=label.substring(0,label.length()-1);
                label=label+"…";
            }
            g.drawString(label,textX,(h-lfm.getHeight())/2+lfm.getAscent());
            g.dispose();
        }
    }

    void updateEditorFrame(Document doc){
        int rightInset=isOutlineVisible(editorLayer.getWidth())?OUTLINE_WIDTH:0;
        doc.editor.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createEmptyBorder(TOOLBAR_HEIGHT,0,0,rightInset),
            BorderFactory.createMatteBorder(0,1,1,1,Desktop.BORDER)
        ));
    }

    void applyTheme(){
        AppTheme.Spec theme=AppTheme.current();
        boolean dark=theme.dark;
        tabs.setBackground(Desktop.BG);
        tabs.putClientProperty("FlatLaf.style","underlineColor: "+AppTheme.hex(Desktop.BLUE)+"; inactiveUnderlineColor: "+AppTheme.hex(Desktop.BLUE)+"; tabSelectionHeight: 2; selectedForeground: "+AppTheme.hex(Desktop.BLUE));
        tabTrailing.setBackground(Desktop.BG);

        quickAdd.putClientProperty("FlatLaf.style","arc: 8; borderWidth: 0; background: null; foreground: "+AppTheme.hex(ToolLayout.MUTED));
        String fileBtnStyle="arc: 7; borderColor: "+AppTheme.hex(Desktop.BORDER)+"; background: "+AppTheme.hex(dark?Desktop.PANEL:Color.WHITE)+"; foreground: "+AppTheme.hex(Desktop.TEXT);
        for(JButton b:new JButton[]{open,save,saveAs})b.putClientProperty("FlatLaf.style",fileBtnStyle);

        Color barBg=dark?Desktop.PANEL:Color.WHITE;
        toolbar.setBackground(barBg);
        toolbar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1,1,1,1,Desktop.BORDER),
            BorderFactory.createEmptyBorder(0,8,0,8)
        ));

        Color segBg=dark?AppTheme.blend(Desktop.BG,Desktop.PANEL,0.4f):new Color(0xF1,0xF5,0xF9);
        viewSegment.setBackground(segBg);
        viewSegment.setBorder(BorderFactory.createLineBorder(dark?Desktop.BORDER:new Color(0xE2,0xE8,0xF0),1,true));
        String segBtnStyle="arc: 6; borderWidth: 0; background: null; foreground: "+AppTheme.hex(ToolLayout.MUTED)
            +"; selectedBackground: "+AppTheme.hex(dark?theme.navSelection:Color.WHITE)
            +"; selectedForeground: "+AppTheme.hex(dark?theme.text:new Color(0x0F,0x17,0x2A));
        for(JToggleButton b:new JToggleButton[]{viewText,viewTree,viewTable})b.putClientProperty("FlatLaf.style",segBtnStyle);

        String toggleStyle="arc: 8; borderWidth: 0; background: null; foreground: "+AppTheme.hex(Desktop.TEXT)
            +"; hoverBackground: "+AppTheme.hex(dark?theme.rowHighlight:new Color(0xF1,0xF5,0xF9))
            +"; selectedBackground: "+AppTheme.hex(dark?AppTheme.blend(theme.panel,theme.accent,0.22f):new Color(0xEF,0xF6,0xFF))
            +"; selectedForeground: "+AppTheme.hex(dark?theme.accent:new Color(0x1D,0x4E,0xD8));
        for(JToggleButton b:new JToggleButton[]{wrapToggle,outlineToggle})b.putClientProperty("FlatLaf.style",toggleStyle);

        for(Component c:toolbarLeft.getComponents())if(c instanceof ToolbarAction)((ToolbarAction)c).refreshColor();
        for(Component c:toolbarRight.getComponents())if(c instanceof ToolbarAction)((ToolbarAction)c).refreshColor();

        outlinePanel.setBackground(dark?Desktop.PANEL:Color.WHITE);
        outlinePanel.setBorder(BorderFactory.createMatteBorder(0,0,1,1,Desktop.BORDER));
        outlineHeaderTitle.setForeground(Desktop.TEXT);
        outlineCountLabel.setForeground(ToolLayout.MUTED);
        outlineList.setBackground(dark?Desktop.PANEL:Color.WHITE);
        outlineEmpty.setForeground(ToolLayout.MUTED);
        outlineFilter.putClientProperty("FlatLaf.style","arc: 7; background: "+AppTheme.hex(dark?Desktop.BG:new Color(0xF8,0xFA,0xFC))+"; borderColor: "+AppTheme.hex(Desktop.BORDER));

        notice.setForeground(ToolLayout.MUTED);
        cursorPathLabel.setForeground(dark?theme.accent:new Color(0x25,0x63,0xEB));
        cursorPosLabel.setForeground(ToolLayout.MUTED);
        saveDirTrigger.setForeground(ToolLayout.MUTED);

        for(Document d:documents){
            d.title.setForeground(Desktop.TEXT);
            if(d.editor.features!=null)d.editor.features.setDark(dark);
            updateEditorFrame(d);
        }
        if(comparePanel!=null)comparePanel.applyTheme();
        toolbar.repaint();
        outlinePanel.repaint();
        repaint();
    }

    static Path defaultFolder(){return StoragePaths.root().resolve("Json").toAbsolutePath().normalize();}
    void loadFolder(){
        saveFolder=defaultFolder();String saved=settings.get(SAVE_FOLDER,"");
        if(!saved.isEmpty())try{Path path=Paths.get(saved);if(!path.isAbsolute())throw new IllegalArgumentException("保存目录必须是绝对路径");saveFolder=path.normalize();}catch(Exception error){notice.setText("保存目录配置无效，暂用默认目录："+message(error));}
        try{ensureFolder();}catch(Exception error){notice.setText("保存目录暂不可用："+message(error)+"；请选择其他目录");}updateFolder();
    }
    Path ensureFolder()throws Exception{Files.createDirectories(saveFolder);if(!Files.isWritable(saveFolder))throw new java.io.IOException("目录不可写："+saveFolder);return saveFolder;}
    void updateFolder(){folderPath.setText(saveFolder.toString());folderPath.setCaretPosition(0);folderPath.setToolTipText(saveFolder.toString());resetFolder.setEnabled(!saveFolder.equals(defaultFolder()));}
    void setFolder(Path folder)throws Exception{
        Path path=folder.toAbsolutePath().normalize();Files.createDirectories(path);if(!Files.isWritable(path))throw new java.io.IOException("目录不可写："+path);
        if(path.equals(defaultFolder()))settings.remove(SAVE_FOLDER);else settings.put(SAVE_FOLDER,path.toString());settings.flush();saveFolder=path;updateFolder();
    }
    void changeFolder(Path folder){try{setFolder(folder);notice.setText("保存目录已更新："+saveFolder+" · 新文档与转换导出默认使用此目录");}catch(Exception error){notice.setText("更换保存目录失败："+message(error));}}
    void chooseFolder(){JFileChooser chooser=new JFileChooser(saveFolder.toFile());chooser.setDialogTitle("选择 JSON 保存目录");chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);chooser.setAcceptAllFileFilterUsed(false);if(chooser.showOpenDialog(owner.frame)==JFileChooser.APPROVE_OPTION)changeFolder(chooser.getSelectedFile().toPath());}
    void openFolder(){try{java.awt.Desktop.getDesktop().open(ensureFolder().toFile());}catch(Exception error){notice.setText("打开保存目录失败："+message(error));}}
    JFileChooser openChooser(){return new JFileChooser((lastFolder==null?saveFolder:lastFolder).toFile());}
    JFileChooser saveChooser(Document d)throws Exception{JFileChooser chooser=new JFileChooser(ensureFolder().toFile());chooser.setDialogTitle("保存 JSON 文档");chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("JSON 文档 (*.json)","json"));chooser.setSelectedFile(saveFolder.resolve(d.file==null?d.untitled+".json":d.file.getFileName().toString()).toFile());return chooser;}

    final class Document {
        final JTextArea source=new JTextArea();final ApiJsonEditor editor;final JLabel title=new JLabel();final String untitled;Path file;String saved;boolean loading;SwingWorker<JsonComments.Result,Void> commentWorker;
        Document(String value,Path file){
            this.file=file;untitled="JSON "+(++sequence);saved=value;source.setText(value);
            editor=new ApiJsonEditor(source,true,ApiJsonEditor.defaults(),"JSON 文档");
            editor.tools.setVisible(false);
            updateEditorFrame(this);
            if(AppTheme.current().dark)editor.features.setDark(true);
            editor.features.allowFragmentAssist=true;
            editor.features.onSmartPaste=msg->{
                if(current()==this){
                    notice.setText(msg);
                    updateTitle(this);
                    updateLocation();
                }
            };
            editor.features.onStructureChanged=()->{
                if(current()==this){
                    syncToolbarState();
                    refreshOutline();
                    updateCursorStatus();
                }
            };
            editor.features.onCaretChanged=()->{
                if(current()==this)updateCursorStatus();
            };
            Desktop.changed(source,()->{updateTitle(this);updateLocation();});
        }
        boolean dirty(){return !saved.equals(source.getText());}
    }

    Document current(){Component selected=tabs.getSelectedComponent();for(Document d:documents)if(d.editor==selected)return d;return null;}
    private void editorAction(String name){
        Document d=current();
        if(d!=null)d.editor.text.getActionMap().get(name).actionPerformed(new java.awt.event.ActionEvent(d.editor.text,java.awt.event.ActionEvent.ACTION_PERFORMED,name));
    }
    void bind(String key,String name,Runnable action){getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key),name);getActionMap().put(name,new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent event){action.run();}});}
    Document newDocument(String value,Path file){
        if(documents.size()>=16){notice.setText("最多同时打开 16 个 JSON 文档，请先关闭部分标签页");return null;}
        long total=value.length();for(Document item:documents)total+=item.source.getDocument().getLength();
        if(total>32L*1024*1024){notice.setText("已达 32 MiB 文档总量，请先保存并关闭部分文档");return null;}
        Document d=new Document(value,file);documents.add(d);tabs.addTab("",d.editor);
        tabs.setTabComponentAt(tabs.indexOfComponent(d.editor),documentHeader(d));
        updateTitle(d);tabs.setSelectedComponent(d.editor);updateLocation();return d;
    }
    JPanel documentHeader(Document d){
        JPanel header=new JPanel(new FlowLayout(FlowLayout.LEFT,5,0));header.setOpaque(false);header.add(d.title);
        // Mouse events on custom tab children do not bubble to JTabbedPane.
        java.awt.event.MouseAdapter select=new java.awt.event.MouseAdapter(){public void mousePressed(java.awt.event.MouseEvent event){
            if(!SwingUtilities.isLeftMouseButton(event)||event.isPopupTrigger()||event.isConsumed())return;
            int at=tabs.indexOfComponent(d.editor);if(at<0||!tabs.isEnabledAt(at))return;
            tabs.setSelectedIndex(at);tabs.requestFocusInWindow();
        }};
        header.addMouseListener(select);d.title.addMouseListener(select);
        header.add(Desktop.icon("close","关闭 JSON 文档",()->close(d,true)));return header;
    }
    void updateTitle(Document d){
        String name=d.file==null?d.untitled:d.file.getFileName().toString();
        d.title.setText(name+(d.dirty()?" *":""));
        d.title.setToolTipText(d.file==null?"尚未保存":d.file.toString());
        int at=tabs.indexOfComponent(d.editor);
        if(at>=0){tabs.setTitleAt(at,name);tabs.setToolTipTextAt(at,d.title.getToolTipText());}
    }
    void updateLocation(){
        Document d=current();if(d==null)return;
        JPanel status=d.editor.features.bottom;
        if(statusMeta.getParent()!=status){status.add(statusMeta,BorderLayout.EAST);status.revalidate();}
        removeComments.setEnabled(d.commentWorker==null);
        String value=(d.file==null?"未保存的本地文档":d.file.toString())+(d.dirty()?" · 有未保存修改":"");
        location.setText(value);location.setToolTipText(value);d.editor.info.setToolTipText(value);
        syncToolbarState();
        refreshOutline();
        updateCursorStatus();
    }
    boolean confirm(Document d){if(d==null||!d.dirty())return true;int answer=JOptionPane.showConfirmDialog(owner.frame,"保存对 “"+d.title.getText()+"” 的修改吗？","未保存的 JSON 文档",JOptionPane.YES_NO_CANCEL_OPTION,JOptionPane.QUESTION_MESSAGE);return answer==JOptionPane.NO_OPTION||answer==JOptionPane.YES_OPTION&&save(d,false);}
    boolean confirmClose(){for(Document d:new ArrayList<>(documents))if(!confirm(d))return false;return true;}
    boolean close(Document d,boolean ask){if(ask&&!confirm(d))return false;int at=tabs.indexOfComponent(d.editor);if(at<0)return false;if(d.commentWorker!=null){d.commentWorker.cancel(true);d.commentWorker=null;}d.editor.restyle.stop();d.editor.features.analysis.stop();if(d.editor.features.worker!=null)d.editor.features.worker.cancel(true);documents.remove(d);tabs.removeTabAt(at);if(documents.isEmpty())newDocument("",null);updateLocation();persistOpenFiles();return true;}
    void chooseOpen(){JFileChooser chooser=openChooser();chooser.setDialogTitle("打开 JSON 文档");chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("JSON / 带注释 JSON / 文本 (*.json, *.jsonc, *.txt)","json","jsonc","txt"));chooser.setMultiSelectionEnabled(true);if(chooser.showOpenDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;java.io.File[] files=chooser.getSelectedFiles();if(files.length==0&&chooser.getSelectedFile()!=null)files=new java.io.File[]{chooser.getSelectedFile()};for(java.io.File file:files)openFile(file.toPath());}
    void openFile(Path input){Path file=input.toAbsolutePath().normalize();for(Document d:documents)if(file.equals(d.file)){tabs.setSelectedComponent(d.editor);return;}notice.setText("正在读取："+file.getFileName());new SwingWorker<String,Void>(){protected String doInBackground()throws Exception{return read(file);}protected void done(){try{String value=get();if(openText(file,value)==null)return;notice.setText("已打开："+file.getFileName()+" · 内容仅保留在当前文档，点击保存才写入文件");}catch(Exception error){notice.setText("打开失败："+message(error));}}}.execute();}
    static String read(Path file)throws Exception{if(!Files.isRegularFile(file))throw new IllegalArgumentException("请选择普通文件");if(Files.size(file)>JsonStructure.MAX_TEXT)throw new IllegalArgumentException("文件超过 8 MiB，请拆分后打开");String value=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(file))).toString();return value.startsWith("\ufeff")?value.substring(1):value;}
    Document openText(Path file,String value){file=file.toAbsolutePath().normalize();for(Document d:documents)if(file.equals(d.file)){tabs.setSelectedComponent(d.editor);return d;}Document blank=current();Document doc=newDocument(value,file);if(doc==null)return null;lastFolder=file.getParent();if(blank!=null&&blank.file==null&&!blank.dirty()&&blank.source.getText().isEmpty()&&documents.size()==2)close(blank,false);persistOpenFiles();return doc;}
    boolean save(Document d,boolean another){if(d==null)return false;Path file=d.file;if(another||file==null){JFileChooser chooser;try{chooser=saveChooser(d);}catch(Exception error){notice.setText("保存目录不可用："+message(error)+"；请选择其他目录");return false;}if(chooser.showSaveDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return false;file=chooser.getSelectedFile().toPath().toAbsolutePath().normalize();for(Document other:documents)if(other!=d&&file.equals(other.file)){JOptionPane.showMessageDialog(owner.frame,"该文件已在另一个文档中打开，请切换到对应标签页。");return false;}if(Files.exists(file)&&JOptionPane.showConfirmDialog(owner.frame,"文件已存在，是否覆盖？\n"+file,"保存 JSON",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return false;}try{saveTo(d,file);notice.setText("已保存："+file);return true;}catch(Exception error){notice.setText("保存失败："+message(error));return false;}}
    void saveTo(Document doc,Path path)throws Exception{String value=doc.source.getText();StoragePaths.atomic(path,value.getBytes(StandardCharsets.UTF_8));doc.saved=value;doc.file=path.toAbsolutePath().normalize();lastFolder=doc.file.getParent();updateTitle(doc);updateLocation();persistOpenFiles();}

    private boolean persistTabsEnabled(){
        return settings!=null&&(!owner.qa||settings!=owner.prefs);
    }

    private void persistOpenFiles(){
        if(restoringTabs||!persistTabsEnabled())return;
        try{
            List<String> paths=new ArrayList<>();
            for(Document d:documents){
                if(d.file!=null){
                    String p=d.file.toAbsolutePath().normalize().toString();
                    if(!paths.contains(p))paths.add(p);
                }
            }
            settings.put(OPEN_FILES,com.loglens.core.Json.write(paths));
            Document cur=current();
            if(cur!=null&&cur.file!=null)settings.put(ACTIVE_FILE,cur.file.toAbsolutePath().normalize().toString());
            else settings.remove(ACTIVE_FILE);
            settings.flush();
        }catch(Exception ignored){}
    }

    private void persistActiveFile(){
        if(restoringTabs||!persistTabsEnabled())return;
        try{
            Document cur=current();
            String next=cur!=null&&cur.file!=null?cur.file.toAbsolutePath().normalize().toString():"";
            String prev=settings.get(ACTIVE_FILE,"");
            if(next.equals(prev))return;
            if(next.isEmpty())settings.remove(ACTIVE_FILE);else settings.put(ACTIVE_FILE,next);
            settings.flush();
        }catch(Exception ignored){}
    }

    private void restoreOpenFiles(){
        if(!persistTabsEnabled()){
            newDocument("",null);
            return;
        }
        restoringTabs=true;
        try{
            List<Path> toOpen=new ArrayList<>();
            String rawList=settings==null?null:settings.get(OPEN_FILES,null);
            boolean pruned=false;
            if(rawList!=null){
                try{
                    Object parsed=com.loglens.core.Json.read(rawList);
                    if(parsed instanceof List){
                        Set<Path> seen=new LinkedHashSet<>();
                        for(Object item:(List<?>)parsed){
                            if(!(item instanceof String))continue;
                            String s=((String)item).trim();
                            if(s.isEmpty())continue;
                            try{
                                Path p=Paths.get(s).toAbsolutePath().normalize();
                                if(Files.isRegularFile(p)&&seen.add(p)&&toOpen.size()<16)toOpen.add(p);
                                else pruned=true;
                            }catch(Exception ignored){pruned=true;}
                        }
                    }
                }catch(Exception ignored){}
            }else if(saveFolder!=null&&Files.isDirectory(saveFolder)){
                // First launch after upgrade: auto-load recently saved JSON files from saveFolder
                try(java.util.stream.Stream<Path> stream=Files.list(saveFolder)){
                    List<Path> found=new ArrayList<>();
                    stream.filter(Files::isRegularFile).filter(p->{
                        String name=p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".json")||name.endsWith(".jsonc");
                    }).forEach(found::add);
                    found.sort((a,b)->{
                        try{return Long.compare(Files.getLastModifiedTime(b).toMillis(),Files.getLastModifiedTime(a).toMillis());}
                        catch(Exception e){return a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString());}
                    });
                    for(int i=0;i<Math.min(8,found.size());i++)toOpen.add(found.get(i).toAbsolutePath().normalize());
                }catch(Exception ignored){}
            }

            String activeRaw=settings==null?"":settings.get(ACTIVE_FILE,"");
            Path activePath=null;
            if(!activeRaw.isEmpty()){
                try{activePath=Paths.get(activeRaw).toAbsolutePath().normalize();}catch(Exception ignored){}
            }
            Document activeDoc=null;
            for(Path p:toOpen){
                try{
                    String content=read(p);
                    Document doc=newDocument(content,p);
                    if(doc!=null&&p.equals(activePath))activeDoc=doc;
                }catch(Exception ignored){pruned=true;}
            }
            if(documents.isEmpty()){
                newDocument("",null);
            }else if(activeDoc!=null){
                tabs.setSelectedComponent(activeDoc.editor);
                updateLocation();
            }else{
                tabs.setSelectedIndex(0);
                updateLocation();
            }
            if(pruned){
                restoringTabs=false;
                persistOpenFiles();
            }
        }finally{
            restoringTabs=false;
        }
    }
    void find(){Document d=current();if(d!=null){d.editor.features.view("text");syncToolbarState();d.editor.showFind();}}
    void transform(boolean pretty){Document d=current();if(d!=null){d.editor.features.transform(pretty);updateTitle(d);}}
    void removeComments(){
        Document d=current();if(d==null||d.commentWorker!=null)return;
        if(d.editor.features.readOnly){notice.setText("当前文档为只读模式，请先关闭只读模式再清除注释");return;}
        String source=d.source.getText();int version=d.editor.features.generation;
        notice.setForeground(ToolLayout.MUTED);notice.setText("正在清除注释并校验 JSON…");
        d.commentWorker=new SwingWorker<JsonComments.Result,Void>(){
            protected JsonComments.Result doInBackground(){return JsonComments.clean(source);}
            protected void done(){
                if(!documents.contains(d)||d.commentWorker!=this)return;d.commentWorker=null;updateLocation();
                if(current()!=d||version!=d.editor.features.generation||!source.equals(d.source.getText())||d.editor.features.readOnly){notice.setText("文档或编辑状态已变化，未应用清理结果；请重新点击清除注释");return;}
                try{
                    JsonComments.Result result=get();if(result.comments==0){notice.setText("未发现字符串外的注释，正文未修改");return;}
                    d.editor.features.collapsed.clear();d.editor.features.view("text");
                    d.editor.atomicEdit(()->{d.editor.text.selectAll();d.editor.text.replaceSelection(result.text);});d.editor.text.setCaretPosition(0);
                    notice.setText("已清除 "+result.comments+" 处注释并格式化 · Ctrl+Z 可完整撤销 · 点击保存才写入文件");
                }catch(Exception error){
                    Throwable cause=error;while(cause.getCause()!=null)cause=cause.getCause();String position="";
                    if(cause instanceof JsonStructure.Invalid){int[] lc=JsonEditorFeatures.lineColumn(source,((JsonStructure.Invalid)cause).offset);position="第 "+lc[0]+" 行，第 "+lc[1]+" 列：";}
                    notice.setForeground(Desktop.RED);notice.setText("清除失败："+position+message(cause)+"；原文未修改");
                }finally{notice.setToolTipText(notice.getText());}
            }
        };d.commentWorker.execute();updateLocation();
    }
    void clear(){Document d=current();if(d==null||d.source.getText().isEmpty())return;if(d.editor.features.readOnly){notice.setText("当前文档为只读模式，请先关闭只读模式再编辑");return;}if(JOptionPane.showConfirmDialog(owner.frame,"清空当前 JSON 文档？可使用 Ctrl+Z 撤销。","清空文档",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;d.editor.features.view("text");d.editor.atomicEdit(()->{d.editor.text.selectAll();d.editor.text.replaceSelection("");});}
    void copy(){Document d=current();if(d==null)return;try{Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(d.source.getText()),null);notice.setText("已复制当前 JSON 文档全文");}catch(Exception error){notice.setText("复制失败："+message(error));}}
    private void showCopyMenu(MouseEvent e){
        LogActionMenu menu=new LogActionMenu();
        JMenuItem full=new JMenuItem("复制全文");full.addActionListener(ev->copy());menu.action(full,"copy");
        JMenuItem inner=new JMenuItem("复制内部字段（去外层 { }）");inner.addActionListener(ev->copyInnerFields());menu.action(inner,"json","control shift C");
        menu.show(e.getComponent(),0,e.getComponent().getHeight()+4);
    }
    void copyInnerFields(){
        Document d=current();if(d==null)return;
        try{
            String inner=JsonFragment.extractInnerFields(d.source.getText());
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(inner),null);
            notice.setText("已复制内部字段（不含最外层 { }），可直接贴回原 JSON 对象");
        }catch(Exception error){
            notice.setText("复制内部字段失败："+message(error));
        }
    }
    JFrame compareFrame;JsonComparePanel comparePanel;
    void compare(){
        if(compareFrame!=null&&compareFrame.isDisplayable()){
            if((compareFrame.getExtendedState()&Frame.ICONIFIED)!=0)compareFrame.setExtendedState(compareFrame.getExtendedState()&~Frame.ICONIFIED);
            WindowDisplayGuard.ensureVisible(compareFrame);
            compareFrame.toFront();
            compareFrame.requestFocus();
            return;
        }
        JsonComparePanel panel=new JsonComparePanel(this);
        comparePanel=panel;
        JFrame win=new JFrame("JSON 对比 · 工作台");
        compareFrame=win;
        win.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        if(owner.frame!=null&&!owner.frame.getIconImages().isEmpty())win.setIconImages(owner.frame.getIconImages());
        win.setContentPane(panel);
        Rectangle available=WindowDisplayGuard.primaryScreenBounds();
        if(owner.frame!=null&&owner.frame.getGraphicsConfiguration()!=null){
            GraphicsConfiguration gc=owner.frame.getGraphicsConfiguration();
            Rectangle b=gc.getBounds();
            Insets ins=Toolkit.getDefaultToolkit().getScreenInsets(gc);
            available=new Rectangle(b.x+ins.left,b.y+ins.top,Math.max(400,b.width-ins.left-ins.right),Math.max(300,b.height-ins.top-ins.bottom));
        }
        int w=Math.max(960,Math.min(1600,(int)(available.width*0.90)));
        int h=Math.max(660,Math.min(1020,(int)(available.height*0.88)));
        win.setSize(w,h);
        win.setMinimumSize(new Dimension(760,500));
        win.setLocation(available.x+Math.max(0,(available.width-w)/2),available.y+Math.max(0,(available.height-h)/2));
        WindowDisplayGuard.install(win);
        win.addWindowListener(new java.awt.event.WindowAdapter(){
            @Override public void windowClosed(java.awt.event.WindowEvent e){
                panel.close();
                if(compareFrame==win){compareFrame=null;comparePanel=null;}
            }
        });
        win.setVisible(true);
    }
    void convert(){Document d=current();if(d==null)return;JsonConvertPanel panel=new JsonConvertPanel(d.source.getText(),saveFolder);owner.workspace.toolActivity.watch(panel.status,"jsoneditor",new String[][]{{"已生成 ","转换 JSON","完成"},{"转换失败：","转换 JSON","失败"},{"已导出：","导出转换结果","完成"},{"导出失败：","导出转换结果","失败"}});showTool("JSON 格式转换",panel,panel::close);}
    void showTool(String title,JPanel panel,Runnable cleanup){JDialog dialog=new JDialog(owner.frame,title,true);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);dialog.setContentPane(panel);dialog.pack();Rectangle available=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();dialog.setSize(Math.min(dialog.getWidth(),Math.max(400,available.width-40)),Math.min(dialog.getHeight(),Math.max(350,available.height-40)));dialog.setLocationRelativeTo(owner.frame);dialog.getRootPane().registerKeyboardAction(event->dialog.dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);try{dialog.setVisible(true);}finally{cleanup.run();dialog.dispose();}}
    static String message(Throwable error){while(error.getCause()!=null)error=error.getCause();return Objects.toString(error.getMessage(),error.toString());}
}
