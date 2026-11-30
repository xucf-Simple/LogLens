package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;

/** Independent local JSON documents. No link to API bodies, collections, proxy or log sessions. */
final class JsonWorkspace extends JPanel {
    final Desktop owner;final JTabbedPane tabs=new JTabbedPane();final List<Document> documents=new ArrayList<>();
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
    private final JButton[] primaryActions,expandedActions;
    private boolean toolsExpanded;
    final JPanel floatingTools=new FloatingTools(),directory=new JPanel(new BorderLayout(0,8));
    static final int FLOAT_GAP=14,SCROLL_TAIL=78;
    static final String SAVE_FOLDER="jsonSaveFolder";
    final Preferences settings;final JTextField folderPath=new JTextField();final JButton chooseFolder,openFolder,resetFolder;
    int sequence;Path lastFolder,saveFolder;
    JsonWorkspace(Desktop owner){this(owner,owner.prefs);}
    JsonWorkspace(Desktop owner,Preferences settings){
        super(new BorderLayout());this.owner=owner;owner.workspace.toolActivity.watch(notice,"jsoneditor",new String[][]{{"已打开：","打开 JSON","完成"},{"打开失败：","打开 JSON","失败"},{"已保存","保存 JSON","完成"},{"保存失败：","保存 JSON","失败"}});this.settings=settings;setOpaque(false);setName("tool-page-jsoneditor");
        create=ToolLayout.action("新建",()->newDocument("",null));open=ToolLayout.action("打开文件",this::chooseOpen);save=ToolLayout.action("保存",()->save(current(),false));saveAs=ToolLayout.action("另存为",()->save(current(),true));
        clear=new FloatingAction("清空",null,false,this::clear);
        pretty=new FloatingAction("美化","json-pretty",true,()->transform(true));
        compact=new FloatingAction("压缩","json-compact",false,()->transform(false));
        copy=new FloatingAction("复制全文","copy",false,this::copy);
        validate=new FloatingAction("校验",null,false,()->{Document d=current();if(d!=null)d.editor.features.ensure();});
        compare=new FloatingAction("对比",null,false,this::compare);
        convert=new FloatingAction("转换格式",null,false,this::convert);
        removeComments=new FloatingAction("清除注释","json-eraser",false,this::removeComments);removeComments.setName("json-remove-comments");removeComments.setToolTipText("清除字符串外的 // 和 /* … */ 注释并美化；可 Ctrl+Z 撤销");
        more=new FloatingAction("更多","chevronLeft",false,()->setToolsExpanded(!toolsExpanded));
        primaryActions=new JButton[]{pretty,compact,removeComments,copy};
        expandedActions=new JButton[]{
            menuAction("文件","folder",this::fileMenu),
            new FloatingAction("查找","search",false,this::find),
            validate,compare,convert,
            menuAction("视图与编辑","chevron",this::viewMenu),
            new FloatingAction("保存目录",null,false,()->showTool("JSON 保存目录",directory,()->{})),clear
        };
        for(JButton button:primaryActions)floatingTools.add(button);
        for(JButton button:expandedActions){button.setVisible(false);floatingTools.add(button);}
        floatingTools.add(more);
        floatingTools.setName("json-floating-tools");
        JLayeredPane editorLayer=new JLayeredPane(){
            @Override public void doLayout(){
                tabs.setBounds(0,0,getWidth(),getHeight());
                Dimension size=floatingTools.getPreferredSize();
                int width=Math.min(size.width,Math.max(0,getWidth()-2*FLOAT_GAP));
                Document d=current();
                int statusHeight=d==null?0:d.editor.features.bottom.getPreferredSize().height;
                int y=Math.max(0,getHeight()-statusHeight-FLOAT_GAP-size.height);
                int compactRight=Math.min(getWidth()-FLOAT_GAP,(getWidth()+primaryToolsWidth())/2);
                int x=toolsExpanded?Math.max(FLOAT_GAP,compactRight-width):(getWidth()-width)/2;
                floatingTools.setBounds(x,y,width,size.height);
            }
        };
        editorLayer.add(tabs,JLayeredPane.DEFAULT_LAYER);
        editorLayer.add(floatingTools,JLayeredPane.PALETTE_LAYER);
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);tabs.setBackground(Color.WHITE);tabs.addChangeListener(event->updateLocation());add(editorLayer);
        notice.setForeground(ToolLayout.MUTED);notice.setFont(notice.getFont().deriveFont(11f));
        notice.setBorder(BorderFactory.createEmptyBorder(0,0,0,8));
        notice.addPropertyChangeListener("text",event->notice.setToolTipText(notice.getText()));
        chooseFolder=ToolLayout.action("选择目录…",this::chooseFolder);openFolder=ToolLayout.action("打开目录",this::openFolder);resetFolder=ToolLayout.action("恢复默认",()->changeFolder(defaultFolder()));
        chooseFolder.setName("json-choose-folder");openFolder.setName("json-open-folder");resetFolder.setName("json-reset-folder");
        folderPath.setEditable(false);folderPath.setName("json-save-folder");folderPath.getAccessibleContext().setAccessibleName("JSON 保存目录");folderPath.setPreferredSize(new Dimension(120,32));folderPath.setMinimumSize(new Dimension(60,32));
        JLabel folderLabel=ToolLayout.label("保存目录",12,false);folderLabel.setLabelFor(folderPath);
        directory.setBorder(BorderFactory.createEmptyBorder(12,14,12,14));
        JPanel folderRow=new JPanel(new BorderLayout(8,0));folderRow.setOpaque(false);folderRow.add(folderLabel,BorderLayout.WEST);folderRow.add(folderPath);
        directory.add(folderRow,BorderLayout.NORTH);
        directory.add(NetworkWorkspace.row(chooseFolder,openFolder,resetFolder),BorderLayout.SOUTH);
        directory.setPreferredSize(new Dimension(580,100));loadFolder();
        bind("control Z","json-undo",()->editorAction("undo"));
        bind("control Y","json-redo",()->editorAction("redo"));
        bind("control shift Z","json-redo-shift",()->editorAction("redo-shift"));
        bind("control N","json-new",()->newDocument("",null));bind("control T","json-new-tab",()->newDocument("",null));bind("control O","json-open",this::chooseOpen);bind("control F","json-find",this::find);bind("control S","json-save",()->save(current(),false));bind("control shift S","json-save-as",()->save(current(),true));bind("control W","json-close",()->{Document doc=current();if(doc!=null)close(doc,true);});newDocument("",null);
    }
    private static final class FloatingTools extends JPanel {
        FloatingTools(){
            super(new FlowLayout(FlowLayout.CENTER,3,0));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(7,8,10,8));
        }
        @Override protected void paintComponent(Graphics raw){
            Graphics2D g=(Graphics2D)raw.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int width=getWidth(),height=getHeight();
            g.setColor(new Color(35,60,44,10));
            g.fillRoundRect(0,4,width,height-4,24,24);
            g.setColor(new Color(35,60,44,15));
            g.fillRoundRect(2,4,width-4,height-6,21,21);
            g.setColor(Color.WHITE);
            g.fillRoundRect(2,1,width-4,height-6,20,20);
            g.setColor(new Color(224,232,222));
            g.drawRoundRect(2,1,width-5,height-7,20,20);
            g.dispose();
        }
    }
    private static final class FloatingAction extends JButton {
        private final boolean primary;
        FloatingAction(String label,String icon,boolean primary){
            super(label,icon==null?null:actionIcon(icon,primary));
            this.primary=primary;
            setFont(getFont().deriveFont(primary?Font.BOLD:Font.PLAIN,13f));
            setForeground(primary?new Color(39,86,66):Desktop.TEXT);
            setBorder(BorderFactory.createEmptyBorder(6,9,6,9));
            setContentAreaFilled(false);
            setRolloverEnabled(true);
            setFocusPainted(false);
            setIconTextGap(5);
        }
        FloatingAction(String label,String icon,boolean primary,Runnable run){
            this(label,icon,primary);
            addActionListener(e->run.run());
        }
        static StudioIcon actionIcon(String icon,boolean primary){
            return new StudioIcon(icon,primary?new Color(43,97,73):new Color(86,109,96));
        }
        @Override protected void paintComponent(Graphics raw){
            Graphics2D g=(Graphics2D)raw.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            if(getModel().isPressed()||getModel().isRollover()||primary){
                g.setColor(getModel().isPressed()?new Color(215,229,216):primary?new Color(233,242,232):new Color(242,246,241));
                g.fillRoundRect(0,0,getWidth(),getHeight(),12,12);
            }
            if(isFocusOwner()){
                g.setColor(new Color(92,144,117));
                g.drawRoundRect(1,1,getWidth()-3,getHeight()-3,11,11);
            }
            g.dispose();
            super.paintComponent(raw);
        }
    }
    private int primaryToolsWidth(){
        Insets insets=floatingTools.getInsets();
        int gap=((FlowLayout)floatingTools.getLayout()).getHgap();
        int width=insets.left+insets.right+(primaryActions.length+2)*gap+more.getPreferredSize().width;
        for(JButton button:primaryActions)width+=button.getPreferredSize().width;
        return width;
    }
    private void setToolsExpanded(boolean expanded){
        toolsExpanded=expanded;
        for(JButton button:primaryActions)button.setVisible(!expanded);
        for(JButton button:expandedActions)button.setVisible(expanded);
        more.setText(expanded?"收起":"更多");
        more.setIcon(FloatingAction.actionIcon(expanded?"chevronRight":"chevronLeft",false));
        floatingTools.getParent().revalidate();
        floatingTools.getParent().repaint();
    }
    private FloatingAction menuAction(String label,String icon,java.util.function.Supplier<JPopupMenu> items){
        FloatingAction button=new FloatingAction(label,icon,false);
        button.addActionListener(event->{
            JPopupMenu menu=items.get();
            menu.show(button,0,-menu.getPreferredSize().height-6);
        });
        return button;
    }
    private JPopupMenu fileMenu(){
        JPopupMenu menu=new JPopupMenu();
        for(JButton button:new JButton[]{create,open,save,saveAs})Desktop.item(menu,button.getText(),()->button.doClick(0));
        return menu;
    }
    private JPopupMenu viewMenu(){
        JPopupMenu menu=new JPopupMenu();
        Document d=current();
        if(d!=null){
            d.editor.features.populateMenu(menu,false);
            menu.addSeparator();
            Desktop.item(menu,"格式化显示",()->d.editor.mode(true));
            Desktop.item(menu,"原始显示",()->d.editor.mode(false));
            Desktop.check(menu,"自动换行",d.editor.wrap,()->d.editor.wrapButton.doClick(0));
        }
        return menu;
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
        Document(String value,Path file){this.file=file;untitled="JSON "+(++sequence);saved=value;source.setText(value);editor=new ApiJsonEditor(source,true,ApiJsonEditor.defaults(),"JSON 文档");
            editor.tools.setVisible(false);
            Insets margin=editor.text.getMargin();
            editor.text.setMargin(new Insets(margin.top,margin.left,SCROLL_TAIL,margin.right));
            editor.features.visual.setBorder(BorderFactory.createEmptyBorder(0,0,SCROLL_TAIL,0));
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
    Document newDocument(String value,Path file){if(documents.size()>=16){notice.setText("最多同时打开 16 个 JSON 文档，请先关闭部分标签页");return null;}long total=value.length();for(Document item:documents)total+=item.source.getDocument().getLength();if(total>32L*1024*1024){notice.setText("已达 32 MiB 文档总量，请先保存并关闭部分文档");return null;}Document d=new Document(value,file);documents.add(d);tabs.addTab("",d.editor);tabs.setTabComponentAt(tabs.indexOfComponent(d.editor),documentHeader(d));updateTitle(d);tabs.setSelectedComponent(d.editor);updateLocation();return d;}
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
    void updateTitle(Document d){String name=d.file==null?d.untitled:d.file.getFileName().toString();d.title.setText(name+(d.dirty()?" *":""));d.title.setToolTipText(d.file==null?"尚未保存":d.file.toString());int at=tabs.indexOfComponent(d.editor);if(at>=0){tabs.setTitleAt(at,name);tabs.setToolTipTextAt(at,d.title.getToolTipText());}}
    void updateLocation(){
        Document d=current();if(d==null)return;
        JPanel status=d.editor.features.bottom;
        if(notice.getParent()!=status){status.add(notice,BorderLayout.EAST);status.revalidate();}
        removeComments.setEnabled(d.commentWorker==null);
        String value=(d.file==null?"未保存的本地文档":d.file.toString())+(d.dirty()?" · 有未保存修改":"");
        location.setText(value);location.setToolTipText(value);d.editor.info.setToolTipText(value);
    }
    boolean confirm(Document d){if(d==null||!d.dirty())return true;int answer=JOptionPane.showConfirmDialog(owner.frame,"保存对 “"+d.title.getText()+"” 的修改吗？","未保存的 JSON 文档",JOptionPane.YES_NO_CANCEL_OPTION,JOptionPane.QUESTION_MESSAGE);return answer==JOptionPane.NO_OPTION||answer==JOptionPane.YES_OPTION&&save(d,false);}
    boolean confirmClose(){for(Document d:new ArrayList<>(documents))if(!confirm(d))return false;return true;}
    boolean close(Document d,boolean ask){if(ask&&!confirm(d))return false;int at=tabs.indexOfComponent(d.editor);if(at<0)return false;if(d.commentWorker!=null){d.commentWorker.cancel(true);d.commentWorker=null;}d.editor.restyle.stop();d.editor.features.analysis.stop();if(d.editor.features.worker!=null)d.editor.features.worker.cancel(true);documents.remove(d);tabs.removeTabAt(at);if(documents.isEmpty())newDocument("",null);updateLocation();return true;}
    void chooseOpen(){JFileChooser chooser=openChooser();chooser.setDialogTitle("打开 JSON 文档");chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("JSON / 带注释 JSON / 文本 (*.json, *.jsonc, *.txt)","json","jsonc","txt"));chooser.setMultiSelectionEnabled(true);if(chooser.showOpenDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;java.io.File[] files=chooser.getSelectedFiles();if(files.length==0&&chooser.getSelectedFile()!=null)files=new java.io.File[]{chooser.getSelectedFile()};for(java.io.File file:files)openFile(file.toPath());}
    void openFile(Path input){Path file=input.toAbsolutePath().normalize();for(Document d:documents)if(file.equals(d.file)){tabs.setSelectedComponent(d.editor);return;}notice.setText("正在读取："+file.getFileName());new SwingWorker<String,Void>(){protected String doInBackground()throws Exception{return read(file);}protected void done(){try{String value=get();if(openText(file,value)==null)return;notice.setText("已打开："+file.getFileName()+" · 内容仅保留在当前文档，点击保存才写入文件");}catch(Exception error){notice.setText("打开失败："+message(error));}}}.execute();}
    static String read(Path file)throws Exception{if(!Files.isRegularFile(file))throw new IllegalArgumentException("请选择普通文件");if(Files.size(file)>JsonStructure.MAX_TEXT)throw new IllegalArgumentException("文件超过 8 MiB，请拆分后打开");String value=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(file))).toString();return value.startsWith("\ufeff")?value.substring(1):value;}
    Document openText(Path file,String value){file=file.toAbsolutePath().normalize();for(Document d:documents)if(file.equals(d.file)){tabs.setSelectedComponent(d.editor);return d;}Document blank=current();Document doc=newDocument(value,file);if(doc==null)return null;lastFolder=file.getParent();if(blank!=null&&blank.file==null&&!blank.dirty()&&blank.source.getText().isEmpty()&&documents.size()==2)close(blank,false);return doc;}
    boolean save(Document d,boolean another){if(d==null)return false;Path file=d.file;if(another||file==null){JFileChooser chooser;try{chooser=saveChooser(d);}catch(Exception error){notice.setText("保存目录不可用："+message(error)+"；请选择其他目录");return false;}if(chooser.showSaveDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return false;file=chooser.getSelectedFile().toPath().toAbsolutePath().normalize();for(Document other:documents)if(other!=d&&file.equals(other.file)){JOptionPane.showMessageDialog(owner.frame,"该文件已在另一个文档中打开，请切换到对应标签页。");return false;}if(Files.exists(file)&&JOptionPane.showConfirmDialog(owner.frame,"文件已存在，是否覆盖？\n"+file,"保存 JSON",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return false;}try{saveTo(d,file);notice.setText("已保存："+file);return true;}catch(Exception error){notice.setText("保存失败："+message(error));return false;}}
    void saveTo(Document doc,Path path)throws Exception{String value=doc.source.getText();StoragePaths.atomic(path,value.getBytes(StandardCharsets.UTF_8));doc.saved=value;doc.file=path.toAbsolutePath().normalize();lastFolder=doc.file.getParent();updateTitle(doc);updateLocation();}
    void find(){Document d=current();if(d!=null){d.editor.features.view("text");d.editor.showFind();}}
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
    void compare(){JsonComparePanel panel=new JsonComparePanel(this);showTool("JSON 对比",panel,panel::close);}
    void convert(){Document d=current();if(d==null)return;JsonConvertPanel panel=new JsonConvertPanel(d.source.getText(),saveFolder);owner.workspace.toolActivity.watch(panel.status,"jsoneditor",new String[][]{{"已生成 ","转换 JSON","完成"},{"转换失败：","转换 JSON","失败"},{"已导出：","导出转换结果","完成"},{"导出失败：","导出转换结果","失败"}});showTool("JSON 格式转换",panel,panel::close);}
    void showTool(String title,JPanel panel,Runnable cleanup){JDialog dialog=new JDialog(owner.frame,title,true);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);dialog.setContentPane(panel);dialog.pack();Rectangle available=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();dialog.setSize(Math.min(dialog.getWidth(),Math.max(400,available.width-40)),Math.min(dialog.getHeight(),Math.max(350,available.height-40)));dialog.setLocationRelativeTo(owner.frame);dialog.getRootPane().registerKeyboardAction(event->dialog.dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);try{dialog.setVisible(true);}finally{cleanup.run();dialog.dispose();}}
    static String message(Throwable error){while(error.getCause()!=null)error=error.getCause();return Objects.toString(error.getMessage(),error.toString());}
}
