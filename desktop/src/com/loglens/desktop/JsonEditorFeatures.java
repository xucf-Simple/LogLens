package com.loglens.desktop;

import com.loglens.core.Json;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.table.*;
import javax.swing.tree.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Layer boundaries and structure editing share offsets, never an alternate transport body. */
final class JsonEditorFeatures {
    static final Color[] LEVELS={new Color(0x25,0x63,0xEB),new Color(0x93,0x33,0xEA),new Color(0x0D,0x94,0x88),new Color(0xD9,0x77,0x06),new Color(0xDB,0x27,0x77),new Color(0x4F,0x46,0xE5)};
    static final Color[] DARK_LEVELS={new Color(0x8B,0xE9,0xFD),new Color(0xBD,0x93,0xF9),new Color(0x50,0xFA,0x7B),new Color(0xFF,0xB8,0x6C),new Color(0xFF,0x79,0xC6),new Color(0xF1,0xFA,0x8C)};
    static Color levelColor(int depth,boolean dark){Color[] palette=dark?DARK_LEVELS:LEVELS;return palette[Math.floorMod(depth,palette.length)];}
    Runnable onStructureChanged=()->{},onCaretChanged=()->{};
    java.util.function.Consumer<String> onSmartPaste=ignored->{};
    java.util.function.Consumer<Graphics2D> diffBackgroundPainter,diffOverlayPainter;
    boolean allowFragmentAssist;
    JsonFragment.Result fragmentCandidate;
    final ApiJsonEditor e;final javax.swing.Timer analysis;final JPanel views=new JPanel(new CardLayout()),visual=new JPanel(new BorderLayout(4,4));
    final JLabel status=new JLabel(""),path=new JLabel("$"),pageInfo=new JLabel();
    final JTree tree=new JTree();final JTable table;final DefaultTableModel rows=new DefaultTableModel(new Object[]{"字段 / 索引","类型","值 / 子项"},0){public boolean isCellEditable(int r,int c){return false;}};
    final JPanel bottom=new JPanel(new BorderLayout(6,0));
    final JPanel structure=new JPanel(new CardLayout());final JTextField replaceText=new JTextField();final JPanel replacement=new JPanel(new BorderLayout(6,0));
    final List<JsonStructure.Node> collapsed=new ArrayList<>();final List<Object> bracketTags=new ArrayList<>();
    JsonStructure model;JsonStructure.Node selected,tableNode,scope;JsonStructure.Invalid error;String revision="",mode="text";int generation,page;boolean readOnly,structureDirty,dark;SwingWorker<JsonStructure,Void> worker;
    JsonEditorFeatures(ApiJsonEditor editor){
        e=editor;readOnly=!e.editable;
        views.add(e.scroll,"text");structure.add(new JScrollPane(tree),"tree");table=new JTable(rows);table.setRowHeight(27);table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);structure.add(new JScrollPane(table),"table");
        JPanel nav=new JPanel(new BorderLayout(6,2));path.setFont(new Font(Font.MONOSPACED,0,12));path.setBorder(BorderFactory.createEmptyBorder(4,8,4,8));nav.add(path);JPanel actions=Desktop.flow();actions.add(button("上层",()->{if(tableNode!=null&&tableNode.parent!=null){tableNode=tableNode.parent;page=0;renderTable();}}));actions.add(button("上一页",()->{if(page>0){page--;renderTable();}}));actions.add(pageInfo);actions.add(button("下一页",()->{if(tableNode!=null&&(page+1)*500<tableNode.children.size()){page++;renderTable();}}));nav.add(actions,BorderLayout.EAST);visual.add(nav,BorderLayout.NORTH);visual.add(structure);JPanel edit=Desktop.flow();edit.add(button("定位文本",this::locateSelected));edit.add(button(e.editable?"编辑值 / 内层 JSON":"查看值 / 内层 JSON",()->{if(readOnly)inspectSelected();else editSelected();}));JButton nodeMenu=button("节点操作",()->{});nodeMenu.setIcon(new StudioIcon("chevron"));nodeMenu.setHorizontalTextPosition(SwingConstants.LEADING);for(ActionListener listener:nodeMenu.getActionListeners())nodeMenu.removeActionListener(listener);nodeMenu.addActionListener(event->{JPopupMenu menu=new JPopupMenu();if(!readOnly)Desktop.item(menu,"添加子项",this::addNode);if(!readOnly)Desktop.item(menu,"删除节点",this::deleteNode);Desktop.item(menu,"复制节点",this::copyNode);Desktop.item(menu,"复制路径",this::copyPath);if(!readOnly)Desktop.item(menu,"粘贴为子项",this::pasteNode);if(!readOnly)Desktop.item(menu,"向上 / 向下移动",this::moveNode);menu.show(nodeMenu,0,nodeMenu.getHeight());});edit.add(nodeMenu);visual.add(edit,BorderLayout.SOUTH);views.add(visual,"structure");
        tree.setRootVisible(true);tree.setShowsRootHandles(true);tree.addTreeWillExpandListener(new TreeWillExpandListener(){public void treeWillExpand(TreeExpansionEvent event){expand((DefaultMutableTreeNode)event.getPath().getLastPathComponent());}public void treeWillCollapse(TreeExpansionEvent event){}});
        tree.addTreeSelectionListener(event->{Object item=tree.getLastSelectedPathComponent();if(item instanceof DefaultMutableTreeNode&&((DefaultMutableTreeNode)item).getUserObject() instanceof JsonStructure.Node){selected=(JsonStructure.Node)((DefaultMutableTreeNode)item).getUserObject();showPath(selected);}});
        table.getSelectionModel().addListSelectionListener(event->{int row=table.getSelectedRow();if(!event.getValueIsAdjusting()&&tableNode!=null&&row>=0&&page*500+row<tableNode.children.size()){selected=tableNode.children.get(page*500+row);showPath(selected);}});
        table.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent event){if(event.getClickCount()==2&&selected!=null){if(selected.container()){tableNode=selected;page=0;renderTable();}else if(readOnly)inspectSelected();else editSelected();}}});
        bottom.setOpaque(true);bottom.setBackground(AppTheme.current().dark?Desktop.PANEL:new Color(0xFA,0xFB,0xFD));bottom.setBorder(BorderFactory.createMatteBorder(1,0,0,0,Desktop.BORDER));
        e.info.setBorder(BorderFactory.createEmptyBorder(4,12,4,10));
        bottom.add(e.info,BorderLayout.WEST);status.setFont(new Font("Microsoft YaHei UI",0,11));status.setToolTipText("单击定位错误或自动补全片段");status.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent event){if(fragmentCandidate!=null&&allowFragmentAssist&&!readOnly)wrapFragment(true);else locateError();}});bottom.add(status);e.add(bottom,BorderLayout.SOUTH);
        replacement.add(replaceText);JPanel replaceButtons=Desktop.flow();replaceButtons.add(button("替换当前",()->replace(false)));replaceButtons.add(button("全部替换",()->replace(true)));replacement.add(replaceButtons,BorderLayout.EAST);replacement.setVisible(false);
        analysis=new javax.swing.Timer(230,event->analyze());analysis.setRepeats(false);
        e.text.addCaretListener(event->{scope=model!=null?model.scope(e.text.getCaretPosition()):null;e.text.repaint();if(e.scroll.getRowHeader()!=null)e.scroll.getRowHeader().repaint();onCaretChanged.run();});
        e.scroll.getRowHeader().addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent event){int at=e.text.viewToModel(new Point(0,event.getY()));JsonStructure.Node node=blockOnLine(at);if(node!=null)toggle(node);}});
        e.scroll.getRowHeader().setToolTipText("点击对象或数组起始行左侧箭头折叠 / 展开");
        e.bind("ENTER","json-newline",this::newline);e.bind("TAB","json-indent",()->indent(false));e.bind("shift TAB","json-unindent",()->indent(true));e.bind("control H","json-replace",()->{e.showFind();replacement.setVisible(!readOnly);});e.bind("control SPACE","json-complete",this::complete);
        if(e.editable){((AbstractDocument)e.text.getDocument()).setDocumentFilter(new DocumentFilter(){public void replace(FilterBypass fb,int offset,int length,String text,AttributeSet attrs)throws BadLocationException{if(!e.syncing&&!e.styling&&!readOnly&&length==0&&text!=null&&text.length()==1&&"}]\"".contains(text)&&offset<fb.getDocument().getLength()&&fb.getDocument().getText(offset,1).equals(text)&&(text.equals("\"")?insideString(offset):!insideString(offset))){SwingUtilities.invokeLater(()->e.text.setCaretPosition(Math.min(e.text.getDocument().getLength(),offset+1)));return;}if(!e.syncing&&!e.styling&&!readOnly&&length==0&&text!=null&&text.length()==1&&"{[\"".contains(text)&&!insideString(offset)){char c=text.charAt(0);String pair=c=='{'?"{}":c=='['?"[]":"\"\"";super.replace(fb,offset,0,pair,attrs);SwingUtilities.invokeLater(()->e.text.setCaretPosition(Math.min(e.text.getDocument().getLength(),offset+1)));}else super.replace(fb,offset,length,text,attrs);}});}
    }
    JButton button(String label,Runnable run){JButton b=ToolLayout.action(label,run);b.setFont(b.getFont().deriveFont(12f));b.setMargin(new Insets(3,7,3,7));return b;}
    void dispose(){analysis.stop();if(worker!=null){worker.cancel(true);worker=null;}}
    void setDark(boolean enabled){dark=enabled;AppTheme.Spec theme=AppTheme.current();Color bg=dark?(theme.dark?theme.bg:new Color(29,34,43)):(theme.dark?Color.WHITE:theme.bg);Color fg=dark?(theme.dark?theme.text:new Color(224,231,240)):(theme.dark?new Color(31,41,55):theme.text);e.setBackground(bg);e.text.setBackground(bg);e.text.setForeground(fg);e.text.setCaretColor(fg);e.scroll.getViewport().setBackground(bg);bottom.setBackground(dark?Desktop.PANEL:new Color(0xFA,0xFB,0xFD));bottom.setBorder(BorderFactory.createMatteBorder(1,0,0,0,Desktop.BORDER));e.styleNow();e.scroll.getRowHeader().repaint();}
    void changed(){generation++;model=null;scope=null;error=null;selected=null;tableNode=null;boolean folded=!collapsed.isEmpty();collapsed.clear();structureDirty=true;if(!mode.equals("text")){tree.setModel(new DefaultTreeModel(new DefaultMutableTreeNode("等待解析当前正文…")));rows.setRowCount(0);path.setText("等待解析当前正文…");}analysis.restart();if(folded)refreshFold();onStructureChanged.run();}
    JsonStructure structure(String text){return new JsonStructure(e.allowComments?JsonComments.strip(text).text:text);}
    void analyze(){analysis.stop();String text=e.text.getText();int version=generation;if(!e.json||text.trim().isEmpty()){status.setText(e.json?"空正文":"文本模式");status.setForeground(ToolLayout.MUTED);onStructureChanged.run();return;}if(text.length()>2*1024*1024){status.setText("大文本 · 实时结构分析暂停；JSON 工具可手动校验（≤8 MiB）");status.setForeground(ToolLayout.MUTED);onStructureChanged.run();return;}if(worker!=null)worker.cancel(true);worker=new SwingWorker<JsonStructure,Void>(){protected JsonStructure doInBackground(){return structure(text);}protected void done(){if(version!=generation)return;try{accept(get(),null,text);}catch(Exception failure){Throwable cause=failure.getCause()==null?failure:failure.getCause();accept(null,cause instanceof JsonStructure.Invalid?(JsonStructure.Invalid)cause:new JsonStructure.Invalid(cause.getMessage(),0),text);}}};worker.execute();}
    void accept(JsonStructure parsed,JsonStructure.Invalid failure,String source){if(!e.text.getText().equals(source))return;model=parsed;error=failure;revision=source;fragmentCandidate=null;scope=model==null?null:model.scope(e.text.getCaretPosition());if(error!=null){if(allowFragmentAssist&&!readOnly)fragmentCandidate=JsonFragment.detect(source);if(fragmentCandidate!=null){status.setText("检测到"+fragmentCandidate.description+"（缺外层 { }）· 点击此处或点「美化」一键补全");status.setForeground(dark?new Color(0xFC,0xD3,0x4D):new Color(0xB4,0x53,0x09));status.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));}else{int[] lc=lineColumn(source,error.offset);status.setText("✕ 第 "+lc[0]+" 行，第 "+lc[1]+" 列："+error.getMessage()+"（点击定位）");status.setForeground(Desktop.RED);status.setCursor(Cursor.getDefaultCursor());}}else{status.setText("● JSON 有效 · "+model.count+" 节点");status.setForeground(dark?new Color(0x50,0xFA,0x7B):new Color(0x15,0x80,0x3D));status.setCursor(Cursor.getDefaultCursor());}if(!mode.equals("text")&&model!=null)buildStructure();e.text.repaint();e.scroll.getRowHeader().repaint();onStructureChanged.run();}
    static int[] lineColumn(String text,int at){int line=1,column=1;for(int i=0;i<Math.min(at,text.length());i++){if(text.charAt(i)=='\n'){line++;column=1;}else column++;}return new int[]{line,column};}
    boolean ensure(){if(model!=null&&revision.equals(e.text.getText()))return true;try{accept(structure(e.text.getText()),null,e.text.getText());return true;}catch(JsonStructure.Invalid ex){accept(null,ex,e.text.getText());locateError();return false;}}
    void menu(Component anchor){JPopupMenu m=new JPopupMenu();populateMenu(m,true);m.show(anchor,0,anchor.getHeight());}
    void populateMenu(JPopupMenu m,boolean full){Desktop.item(m,"文本视图",()->view("text"));Desktop.item(m,"树形视图（多层对象 / 数组）",()->view("tree"));Desktop.item(m,"表格视图（当前层，双击进入）",()->view("table"));m.addSeparator();Desktop.item(m,"校验并定位错误",()->{if(ensure())status.setText("JSON 有效 · "+model.count+" 个节点");});Desktop.item(m,"折叠所有内层对象 / 数组",this::foldAll);Desktop.item(m,"全部展开",()->{collapsed.clear();refreshFold();});Desktop.item(m,"JSONPath 查询…",this::query);m.addSeparator();JCheckBoxMenuItem theme=new JCheckBoxMenuItem("深色编辑区",dark);theme.addActionListener(event->setDark(theme.isSelected()));m.add(theme);JCheckBoxMenuItem ro=new JCheckBoxMenuItem("只读模式",readOnly);ro.setEnabled(e.editable);ro.addActionListener(event->{readOnly=ro.isSelected();e.text.setEditable(!readOnly);if(readOnly)replacement.setVisible(false);});m.add(ro);if(e.editable){Desktop.item(m,"编辑光标处的值 / 内层 JSON…",()->{if(ensure()){selected=model.nodeAt(e.text.getCaretPosition());editSelected();}});if(full){Desktop.item(m,"美化并写入正文",()->transform(true));Desktop.item(m,"压缩并写入正文",()->transform(false));}Desktop.item(m,"按字段名排序当前对象",this::sort);Desktop.item(m,"搜索与替换",()->{e.showFind();replacement.setVisible(!readOnly);e.revalidate();});Desktop.item(m,"插入代码片段 / 字段补全…",this::complete);if(full)Desktop.item(m,"导入 JSON 文件…",this::importFile);}else{Desktop.item(m,"查看光标处的值 / 内层 JSON…",()->{if(ensure()){selected=model.nodeAt(e.text.getCaretPosition());inspectSelected();}});}Desktop.item(m,"导出当前 JSON…",this::exportFile);}
    void view(String value){if(!value.equals("text")&&!ensure())return;mode=value;((CardLayout)views.getLayout()).show(views,value.equals("text")?"text":"structure");if(!value.equals("text")){buildStructure();((CardLayout)structure.getLayout()).show(structure,value);}e.revalidate();e.repaint();onStructureChanged.run();}
    void buildStructure(){DefaultMutableTreeNode root=branch(model.root);tree.setModel(new DefaultTreeModel(root));expand(root);tableNode=model.root;selected=model.root;page=0;renderTable();structureDirty=false;}
    DefaultMutableTreeNode branch(JsonStructure.Node node){DefaultMutableTreeNode item=new DefaultMutableTreeNode(node);if(!node.children.isEmpty())item.add(new DefaultMutableTreeNode("…"));return item;}
    void expand(DefaultMutableTreeNode item){Object v=item.getUserObject();if(!(v instanceof JsonStructure.Node))return;if(item.getChildCount()==1&&!(((DefaultMutableTreeNode)item.getChildAt(0)).getUserObject() instanceof JsonStructure.Node)){item.removeAllChildren();int count=0;for(JsonStructure.Node child:((JsonStructure.Node)v).children){if(count++==2000){item.add(new DefaultMutableTreeNode("此层超过 2000 项，请用分页表格查看"));break;}item.add(branch(child));}((DefaultTreeModel)tree.getModel()).nodeStructureChanged(item);}}
    void renderTable(){rows.setRowCount(0);if(tableNode==null)return;for(int i=page*500;i<Math.min(tableNode.children.size(),(page+1)*500);i++){JsonStructure.Node n=tableNode.children.get(i);rows.addRow(new Object[]{n.key==null?"["+i+"]":n.key,n.type,n.container()?n.children.size()+" 个子项":JsonStructure.brief(model.raw(n))});}selected=tableNode;showPath(tableNode);pageInfo.setText((page+1)+" / "+Math.max(1,(tableNode.children.size()+499)/500));}
    void showPath(JsonStructure.Node n){path.setText(n.path()+(n.type.equals("string")&&nested(n)?(readOnly?" · 字符串内含 JSON，可双击解析查看":" · 字符串内含 JSON，可单独编辑"):""));path.setToolTipText(path.getText());}
    boolean nested(JsonStructure.Node n){if(!n.type.equals("string")||n.string.length()>2*1024*1024)return false;String s=n.string.trim();if(!(s.startsWith("{")||s.startsWith("[")))return false;try{new JsonStructure(s);return true;}catch(Exception ex){return false;}}
    boolean canEdit(){if(readOnly){status.setText("当前为只读模式");return false;}return ensure();}
    void apply(String value){if(!canEdit())return;collapsed.clear();view("text");e.atomicEdit(()->{e.text.select(0,e.text.getDocument().getLength());e.text.replaceSelection(value);});e.text.setCaretPosition(0);analysis.restart();}
    void transform(boolean pretty){
        if(readOnly){status.setText("当前为只读模式");return;}
        if(ensure()){
            String value=JsonStructure.format(e.text.getText(),pretty);
            apply(value);
            return;
        }
        if(allowFragmentAssist&&wrapFragment(pretty))return;
    }
    boolean wrapFragment(boolean pretty){
        if(readOnly||!e.json)return false;
        JsonFragment.Result frag=JsonFragment.detect(e.text.getText());
        if(frag==null)return false;
        String formatted=JsonStructure.format(frag.wrapped,pretty);
        collapsed.clear();
        view("text");
        e.atomicEdit(()->{e.text.select(0,e.text.getDocument().getLength());e.text.replaceSelection(formatted);});
        e.text.setCaretPosition(0);
        ensure();
        onSmartPaste.accept("已识别"+frag.description+"并补全外层 { }（Ctrl+Z 可还原原文）");
        return true;
    }
    boolean tryPasteFragmentFromClipboard(){
        if(!allowFragmentAssist||readOnly||!e.json)return false;
        if(!isBlankOrFullySelected())return false;
        try{
            Object data=Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);
            if(!(data instanceof String))return false;
            return pasteFragment((String)data);
        }catch(Exception ignored){
            return false;
        }
    }
    /** Smart paste for blank/fully-selected JSON editors: auto-beautifies pasted JSON or wraps key-value fragments (Ctrl+Z restores raw paste). */
    boolean pasteFragment(String clip){
        if(!allowFragmentAssist||readOnly||!e.json||clip==null||clip.trim().isEmpty())return false;
        if(!isBlankOrFullySelected())return false;
        String formatted=null;
        String hint=null;
        // 1. Valid strict JSON -> auto-beautify if not already pretty-formatted
        try{
            new JsonStructure(clip);
            String pretty=JsonStructure.format(clip,true);
            if(!pretty.equals(clip)){
                formatted=pretty;
                hint="已自动美化粘贴的 JSON（Ctrl+Z 可还原原文）";
            }else{
                return false;
            }
        }catch(JsonStructure.Invalid ignored){
        }
        // 2. Key-value fragment -> wrap in { } and beautify
        if(formatted==null){
            JsonFragment.Result frag=JsonFragment.detect(clip);
            if(frag==null)return false;
            formatted=JsonStructure.format(frag.wrapped,true);
            hint="已识别"+frag.description+"并补全外层 { } 美化（Ctrl+Z 可还原原文）";
        }
        final String target=formatted;
        collapsed.clear();
        view("text");
        // Two undoable steps: Ctrl+Z once restores the exact raw pasted text; Ctrl+Z again restores prior state.
        e.atomicEdit(()->{e.text.replaceSelection(clip);});
        e.atomicEdit(()->{e.text.select(0,e.text.getDocument().getLength());e.text.replaceSelection(target);});
        e.text.setCaretPosition(0);
        ensure();
        onSmartPaste.accept(hint);
        return true;
    }
    private boolean isBlankOrFullySelected(){
        int len=e.text.getDocument().getLength();
        if(len==0)return true;
        int selStart=e.text.getSelectionStart(),selEnd=e.text.getSelectionEnd();
        if(selStart==0&&selEnd==len)return true;
        return e.text.getText().trim().isEmpty();
    }
    JsonStructure.Node choice(){if(model==null)return null;if(!mode.equals("text")&&selected!=null)return selected;JsonStructure.Node n=model.scope(e.text.getCaretPosition());return n==null?model.root:n;}
    void sort(){if(!canEdit())return;try{apply(JsonStructure.format(model.sort(choice()),true));}catch(Exception ex){message(ex.getMessage());}}
    void locateSelected(){if(selected==null)return;int start=selected.start,end=selected.end;view("text");reveal(start);e.text.select(start,end);e.text.requestFocusInWindow();}
    void inspectSelected(){if(!ensure()||selected==null)return;inspectNode(selected);}
    void inspectNode(JsonStructure.Node node){if(node==null||model==null)return;boolean inner=nested(node);JTextArea source=new JTextArea(inner?node.string:model.raw(node));ApiJsonEditor editor=new ApiJsonEditor(source,false,e.palette,inner?"内层转义 JSON":"只读节点");editor.mode(true);editor.setWrap(true);editor.setPreferredSize(new Dimension(760,460));JButton copyBtn=button("复制格式化 JSON",()->{try{Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(editor.text.getText()),null);editor.features.status.setText("已复制格式化 JSON");}catch(Exception ex){message(ex.getMessage());}});editor.left.add(copyBtn);JOptionPane.showMessageDialog(e,editor,(inner?"内层转义 JSON 预览 · ":"节点只读预览 · ")+node.path(),JOptionPane.PLAIN_MESSAGE);editor.dispose();}
    void copyPath(){if(!ensure()||selected==null)return;try{Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(selected.path()),null);status.setText("已复制路径："+selected.path());}catch(Exception ex){message(ex.getMessage());}}
    void editSelected(){if(!canEdit()||selected==null)return;JsonStructure.Node node=selected;boolean inner=nested(node);JTextArea source=new JTextArea(inner?node.string:model.raw(node));ApiJsonEditor editor=new ApiJsonEditor(source,true,e.palette,"内层 JSON");editor.mode(true);editor.setPreferredSize(new Dimension(760,450));if(JOptionPane.showConfirmDialog(e,editor,(inner?"编辑字符串内的 JSON · ":"编辑节点 · ")+node.path(),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION)try{String value=source.getText();new JsonStructure(value);apply(inner?model.replaceString(node,value):model.replace(node,value));}catch(Exception ex){message("未修改："+ex.getMessage());}editor.restyle.stop();editor.features.analysis.stop();}
    void addNode(){if(!canEdit()||selected==null)return;JsonStructure.Node parent=selected;String key=parent.type.equals("object")?JOptionPane.showInputDialog(e,"新字段名"):"";if(key==null)return;String value=JOptionPane.showInputDialog(e,"子项 JSON 值（字符串需要双引号）","null");if(value==null)return;try{apply(JsonStructure.format(model.add(parent,key,value),true));}catch(Exception ex){message(ex.getMessage());}}
    void deleteNode(){if(!canEdit()||selected==null)return;try{apply(JsonStructure.format(model.remove(selected),true));}catch(Exception ex){message(ex.getMessage());}}
    void copyNode(){if(!ensure()||selected==null)return;try{Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(model.raw(selected)),null);status.setText("已复制节点："+selected.path());}catch(Exception ex){message(ex.getMessage());}}
    void pasteNode(){if(!canEdit()||selected==null)return;try{String value=(String)Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);String key=selected.type.equals("object")?JOptionPane.showInputDialog(e,"粘贴为新字段，字段名："):"";if(key!=null)apply(JsonStructure.format(model.add(selected,key,value),true));}catch(Exception ex){message(ex.getMessage());}}
    void moveNode(){if(!canEdit()||selected==null||selected.parent==null)return;JsonStructure.Node n=selected;String direction=(String)JOptionPane.showInputDialog(e,"移动当前节点（数组索引也会改变）","移动节点",JOptionPane.PLAIN_MESSAGE,null,new String[]{"向上","向下"},"向上");if(direction==null)return;List<JsonStructure.Node> order=new ArrayList<>(n.parent.children);int at=order.indexOf(n),to=at+(direction.equals("向上")?-1:1);if(to<0||to>=order.size())return;Collections.swap(order,at,to);apply(JsonStructure.format(model.replace(n.parent,model.children(n.parent,order)),true));}
    void query(){if(!ensure())return;String query=JOptionPane.showInputDialog(e,"支持 $、.字段、['字段']、[索引]、[*]；例如 $.items[*].id","$");if(query==null)return;try{List<JsonStructure.Node> hits=model.query(query);if(hits.isEmpty()){message("没有匹配节点");return;}String[] labels=new String[Math.min(500,hits.size())];for(int i=0;i<labels.length;i++)labels[i]=hits.get(i).path()+" = "+JsonStructure.brief(model.raw(hits.get(i)));Object result=JOptionPane.showInputDialog(e,"共 "+hits.size()+" 个匹配（列表最多展示 500 个）","JSONPath 查询",JOptionPane.PLAIN_MESSAGE,null,labels,labels[0]);if(result!=null)for(int i=0;i<labels.length;i++)if(labels[i].equals(result)){selected=hits.get(i);locateSelected();break;}}catch(Exception ex){message(ex.getMessage());}}
    void replace(boolean all){if(readOnly)return;String needle=e.findText.getText();if(needle.isEmpty())return;collapsed.clear();if(all){String value=e.text.getText().replace(needle,replaceText.getText());e.atomicEdit(()->{e.text.selectAll();e.text.replaceSelection(value);});}else{if(e.currentFind<0)e.find(true);if(e.currentFind<0)return;int at=e.findHits.get(e.currentFind);e.text.select(at,at+needle.length());e.text.replaceSelection(replaceText.getText());e.find(true);}}
    void complete(){if(readOnly)return;JPopupMenu menu=new JPopupMenu();for(String snippet:new String[]{"{}","[]","true","false","null","\"字段\": \"值\"","{\n  \"key\": \"value\"\n}"})Desktop.item(menu,snippet.replace("\n"," "),()->e.text.replaceSelection(snippet));if(model!=null){Set<String> keys=new LinkedHashSet<>();for(JsonStructure.Node block:model.blocks)for(JsonStructure.Node child:block.children)if(child.key!=null&&keys.size()<30)keys.add(child.key);if(!keys.isEmpty())menu.addSeparator();for(String key:keys)Desktop.item(menu,"字段："+key,()->e.text.replaceSelection(Json.write(key)+": "));}try{Rectangle r=e.text.modelToView(e.text.getCaretPosition());menu.show(e.text,r==null?8:r.x,r==null?8:r.y+r.height);}catch(BadLocationException ex){menu.show(e.text,8,8);}}
    void newline(){if(readOnly)return;int pos=e.text.getSelectionStart();String before=e.text.getText().substring(0,pos);int start=before.lastIndexOf('\n')+1;StringBuilder indent=new StringBuilder();while(start<before.length()&&(before.charAt(start)==' '||before.charAt(start)=='\t'))indent.append(before.charAt(start++));boolean open=before.trim().endsWith("{")||before.trim().endsWith("[");if(open)indent.append("  ");String insert="\n"+indent;String after=e.text.getText().substring(e.text.getSelectionEnd());if(open&&(after.startsWith("}")||after.startsWith("]"))){String closing="\n"+indent.substring(0,Math.max(0,indent.length()-2));e.text.replaceSelection(insert+closing);e.text.setCaretPosition(pos+insert.length());}else e.text.replaceSelection(insert);}
    void indent(boolean remove){if(readOnly)return;int start=e.text.getSelectionStart(),end=e.text.getSelectionEnd();String value=e.text.getText();int first=value.lastIndexOf('\n',Math.max(0,start-1))+1;if(start==end&&!remove){e.text.replaceSelection("  ");return;}String selection=value.substring(first,end);String[] lines=selection.split("\n",-1);for(int i=0;i<lines.length;i++)lines[i]=remove?(lines[i].startsWith("  ")?lines[i].substring(2):lines[i].startsWith(" ")?lines[i].substring(1):lines[i]):"  "+lines[i];e.text.select(first,end);e.text.replaceSelection(String.join("\n",lines));}
    boolean insideString(int at){boolean quoted=false,escaped=false;String s=e.text.getText();for(int i=0;i<Math.min(at,s.length());i++){char c=s.charAt(i);if(c=='"'&&!escaped)quoted=!quoted;escaped=c=='\\'&&!escaped;}return quoted;}
    void locateError(){if(error==null)return;view("text");int at=Math.min(e.text.getDocument().getLength(),error.offset);reveal(at);e.text.setCaretPosition(at);e.text.requestFocusInWindow();try{Rectangle r=e.text.modelToView(at);if(r!=null)e.text.scrollRectToVisible(r);}catch(BadLocationException ignored){}}
    void importFile(){if(readOnly)return;JFileChooser chooser=new JFileChooser(StoragePaths.exports().toFile());if(chooser.showOpenDialog(e)!=JFileChooser.APPROVE_OPTION)return;Path file=chooser.getSelectedFile().toPath();final int expected=generation;new SwingWorker<String,Void>(){protected String doInBackground()throws Exception{if(Files.size(file)>JsonStructure.MAX_TEXT)throw new IllegalArgumentException("结构化导入上限 8 MiB");String value=StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(file))).toString();if(value.startsWith("\ufeff"))value=value.substring(1);new JsonStructure(value);return value;}protected void done(){try{String value=get();if(generation!=expected||readOnly){status.setText("正文已变化，未覆盖；请重新导入");return;}e.atomicEdit(()->{e.text.selectAll();e.text.replaceSelection(value);});view("text");}catch(Exception ex){message("导入失败："+ex.getMessage());}}}.execute();}
    void exportFile(){JFileChooser chooser=new JFileChooser(StoragePaths.exports().toFile());chooser.setSelectedFile(new java.io.File("LogLens.json"));if(chooser.showSaveDialog(e)!=JFileChooser.APPROVE_OPTION)return;Path file=chooser.getSelectedFile().toPath();if(Files.exists(file)&&JOptionPane.showConfirmDialog(e,"覆盖文件？","导出",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;String value=e.text.getText();new SwingWorker<Void,Void>(){protected Void doInBackground()throws Exception{Files.write(file,value.getBytes(StandardCharsets.UTF_8));return null;}protected void done(){try{get();status.setText("已导出："+file);}catch(Exception ex){message(ex.getMessage());}}}.execute();}
    void message(String value){JOptionPane.showMessageDialog(e,value,"JSON 编辑器",JOptionPane.INFORMATION_MESSAGE);}
    JsonStructure.Node blockOnLine(int at){if(model==null)return null;Element lines=e.text.getDocument().getDefaultRootElement();int line=lines.getElementIndex(at),end=lines.getElement(line).getEndOffset();for(int i=model.blockIndex(lines.getElement(line).getStartOffset());i<model.blocks.size();i++){JsonStructure.Node n=model.blocks.get(i);if(n.start>=end)break;if(lines.getElementIndex(n.end-1)>line)return n;}return null;}
    void toggle(JsonStructure.Node node){if(collapsed.contains(node))collapsed.remove(node);else collapsed.add(node);refreshFold();}
    void foldAll(){if(!ensure())return;collapsed.clear();for(JsonStructure.Node node:model.blocks)if(node.parent!=null)collapsed.add(node);refreshFold();}
    void reveal(int at){collapsed.removeIf(n->n.start<at&&at<n.end);refreshFold();}
    boolean hidden(int offset){if(collapsed.isEmpty())return false;Element lines=e.text.getDocument().getDefaultRootElement();int line=lines.getElementIndex(offset);for(JsonStructure.Node n:collapsed)if(line>lines.getElementIndex(n.start)&&line<=lines.getElementIndex(n.end-1))return true;return false;}
    void invalidateViews(View view){if(view instanceof ParagraphView){view.preferenceChanged(null,true,true);return;}for(int i=0;i<view.getViewCount();i++)invalidateViews(view.getView(i));}
    void refreshFold(){invalidateViews(e.text.getUI().getRootView(e.text));e.text.getUI().getRootView(e.text).preferenceChanged(null,true,true);e.text.revalidate();e.scroll.revalidate();e.text.repaint();if(e.scroll.getRowHeader()!=null){e.scroll.getRowHeader().revalidate();e.scroll.getRowHeader().repaint();}}
    int depth(JsonStructure.Node n){int d=0;while(n.parent!=null){n=n.parent;d++;}return d;}
    void paintBefore(Graphics raw){
        Graphics2D g=(Graphics2D)raw.create();
        g.setColor(e.text.getBackground());
        g.fillRect(0,0,e.text.getWidth(),e.text.getHeight());
        if(diffBackgroundPainter!=null)diffBackgroundPainter.accept(g);
        try{
            int caret=Math.max(0,Math.min(e.text.getCaretPosition(),e.text.getDocument().getLength()));
            if(!hidden(caret)){
                Rectangle row=e.text.modelToView(caret);
                if(row!=null){
                    g.setColor(dark?new Color(189,147,249,22):new Color(0xEF,0xF6,0xFF));
                    g.fillRect(0,row.y,e.text.getWidth(),row.height);
                }
            }
        }catch(BadLocationException ignored){}
        g.dispose();
    }
    void paintAfter(Graphics raw){
        if(diffOverlayPainter!=null){
            Graphics2D og=(Graphics2D)raw.create();
            og.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            diffOverlayPainter.accept(og);
            og.dispose();
        }
        if(model==null||!e.json)return;
        Graphics2D g=(Graphics2D)raw.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        Rectangle clip=g.getClipBounds();
        int from=e.text.viewToModel(new Point(0,clip.y)),to=e.text.viewToModel(new Point(e.text.getWidth(),clip.y+clip.height));
        Color idleGuide=dark?new Color(255,255,255,22):new Color(0xE5,0xE9,0xF0);
        Color activeGuide=dark?new Color(189,147,249,130):new Color(0x93,0xC5,0xFD);
        Color braceFill=dark?new Color(189,147,249,38):new Color(59,130,246,24);
        Color braceStroke=dark?new Color(189,147,249,115):new Color(59,130,246,85);
        for(JsonStructure.Node node:model.visibleBlocks(from,to)){
            if(hidden(node.start))continue;
            try{
                Rectangle a=e.text.modelToView(node.start),b=e.text.modelToView(node.end-1);
                if(a==null||b==null||b.y<clip.y||a.y>clip.y+clip.height)continue;
                boolean active=node==scope;
                if(b.y>a.y){
                    g.setColor(active?activeGuide:idleGuide);
                    int x=a.x+3;
                    Element lines=e.text.getDocument().getDefaultRootElement();
                    int startLine=lines.getElementIndex(node.start);
                    int lineStart=lines.getElement(startLine).getStartOffset();
                    int lineEnd=Math.min(e.text.getDocument().getLength(),lines.getElement(startLine).getEndOffset());
                    int firstNonWs=lineStart;
                    String lineText=e.text.getDocument().getText(lineStart,Math.max(0,lineEnd-lineStart));
                    while(firstNonWs<lineEnd&&(lineText.charAt(firstNonWs-lineStart)==' '||lineText.charAt(firstNonWs-lineStart)=='\t'))firstNonWs++;
                    Rectangle indentRect=e.text.modelToView(firstNonWs);
                    if(indentRect!=null)x=indentRect.x+3;
                    g.drawLine(x,a.y+a.height,x,b.y+b.height-3);
                }
                if(active&&node.parent!=null){
                    int bw=Math.max(8,a.width+2);
                    g.setColor(braceFill);
                    g.fillRoundRect(a.x-1,a.y+1,bw,Math.max(10,a.height-2),4,4);
                    g.setColor(braceStroke);
                    g.drawRoundRect(a.x-1,a.y+1,bw,Math.max(10,a.height-2),4,4);
                    if(!hidden(node.end-1)){
                        int ew=Math.max(8,b.width+2);
                        g.setColor(braceFill);
                        g.fillRoundRect(b.x-1,b.y+1,ew,Math.max(10,b.height-2),4,4);
                        g.setColor(braceStroke);
                        g.drawRoundRect(b.x-1,b.y+1,ew,Math.max(10,b.height-2),4,4);
                    }
                }
                if(collapsed.contains(node)){
                    Element lines=e.text.getDocument().getDefaultRootElement();
                    int count=lines.getElementIndex(node.end-1)-lines.getElementIndex(node.start);
                    String badge="… "+count+" 行";
                    Font bf=e.text.getFont().deriveFont(11f);
                    g.setFont(bf);
                    FontMetrics fm=g.getFontMetrics();
                    int lineEnd=lines.getElement(lines.getElementIndex(node.start)).getEndOffset()-1;
                    Rectangle tail=e.text.modelToView(Math.min(e.text.getDocument().getLength(),lineEnd));
                    if(tail!=null){
                        int bx=tail.x+8,bw=fm.stringWidth(badge)+12,bh=Math.max(14,fm.getHeight()+2),by=a.y+(a.height-bh)/2;
                        g.setColor(dark?new Color(255,255,255,18):new Color(0xF1,0xF5,0xF9));
                        g.fillRoundRect(bx,by,bw,bh,6,6);
                        g.setColor(dark?new Color(255,255,255,40):new Color(0xCB,0xD5,0xE1));
                        g.drawRoundRect(bx,by,bw,bh,6,6);
                        g.setColor(dark?new Color(0xA9,0xB1,0xD6):new Color(0x64,0x74,0x8B));
                        g.drawString(badge,bx+6,by+fm.getAscent()+1);
                    }
                }
            }catch(BadLocationException ignored){}
        }
        g.dispose();
    }
    void gutter(Graphics raw,int line,int midY){
        Element root=e.text.getDocument().getDefaultRootElement();
        JsonStructure.Node n=blockOnLine(root.getElement(line).getStartOffset());
        if(n==null)return;
        Graphics2D g=(Graphics2D)raw.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(1.35f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        boolean active=n==scope;
        g.setColor(dark?(active?new Color(0xBD,0x93,0xF9):new Color(0x62,0x72,0xA4)):(active?new Color(0x3B,0x82,0xF6):new Color(0x94,0xA3,0xB8)));
        int cx=9;
        if(collapsed.contains(n)){
            g.drawPolyline(new int[]{cx-2,cx+2,cx-2},new int[]{midY-4,midY,midY+4},3);
        }else{
            g.drawPolyline(new int[]{cx-4,cx,cx+4},new int[]{midY-2,midY+2,midY-2},3);
        }
        g.dispose();
    }
    static EditorKit kit(ApiJsonEditor editor){return new StyledEditorKit(){public ViewFactory getViewFactory(){return element->{String name=element.getName();if(AbstractDocument.ParagraphElementName.equals(name))return new ParagraphView(element){boolean hidden(){return editor.features!=null&&editor.features.hidden(getElement().getStartOffset());}public float getPreferredSpan(int axis){return axis==View.Y_AXIS&&hidden()?0:super.getPreferredSpan(axis);}public float getMinimumSpan(int axis){return axis==View.Y_AXIS&&hidden()?0:super.getMinimumSpan(axis);}public float getMaximumSpan(int axis){return axis==View.Y_AXIS&&hidden()?0:super.getMaximumSpan(axis);}public void paint(Graphics g,Shape a){if(!hidden())super.paint(g,a);}};if(AbstractDocument.ContentElementName.equals(name))return new LabelView(element){
        // A styled string may occupy a single run with no whitespace or other break point.
        @Override public float getMinimumSpan(int axis){return editor.wrap&&axis==View.X_AXIS?0:super.getMinimumSpan(axis);}
    };if(AbstractDocument.SectionElementName.equals(name))return new BoxView(element,View.Y_AXIS);if(StyleConstants.ComponentElementName.equals(name))return new ComponentView(element);if(StyleConstants.IconElementName.equals(name))return new IconView(element);return new LabelView(element);};}};}
}
