package com.loglens.desktop;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/** Multi-engine, multi-modal in-app translation workbench (Text, Image OCR, Document, Webpage). */
final class TranslationWorkspace extends JPanel {
    final Desktop owner;final TranslationService service;final TranslationSettings store;
    final JTabbedPane modes=new JTabbedPane();
    final JComboBox<TranslationService.Engine> method=new JComboBox<>(TranslationService.Engine.values());
    final JComboBox<TranslationService.Language> source=new JComboBox<>(),target=new JComboBox<>();
    final JLabel feedback=ToolLayout.label("免 Key 免费翻译已就绪，端内直接显示译文；支持文本、图片 OCR、文档与网页",12,false);
    final JLabel count=ToolLayout.label("0 / 20000 字符",12,false);
    final JLabel connection=ToolLayout.label("免 Key 免费翻译（MyMemory） · 端内直出",12,false);
    final JButton translate=ToolLayout.primary("翻译",this::primaryAction);
    final JButton cancel=ToolLayout.action("取消",()->stopRequest(true));
    final JButton settings=ToolLayout.action("引擎设置",this::settings);
    final JButton aiSettings=ToolLayout.action("AI 设置",this::openAiSettings);
    final JButton refreshLanguages=ToolLayout.action("刷新语言",this::refreshLanguages);
    final JButton swap=ToolLayout.action("交换",this::swap);
    final JButton copy=ToolLayout.action("复制译文",()->copy(false));
    final JButton copyBoth=ToolLayout.action("复制原文与译文",()->copy(true));
    final JButton clear=ToolLayout.action("清空",this::clear);

    // Tab 0: Text translation
    final JTextArea input=NetworkWorkspace.area(true),output=NetworkWorkspace.area(false);
    final JPanel result=new JPanel(new CardLayout());

    // Tab 1: Image OCR translation
    final JLabel imagePreview=new JLabel("拖入图片文件，或点击上方「选择图片」/「粘贴剪贴板图片 (Ctrl+V)」",SwingConstants.CENTER);
    final JLabel imageInfo=ToolLayout.label("未选择图片 · Windows 离线 OCR（零费用、不上传原图）",12,false);
    final JTextArea ocrSource=NetworkWorkspace.area(true),ocrOutput=NetworkWorkspace.area(false);
    final JButton pickImageBtn=ToolLayout.action("选择图片…",this::pickImage);
    final JButton pasteImageBtn=ToolLayout.action("粘贴截图 (Ctrl+V)",this::pasteImageFromClipboard);
    final JButton ocrOnlyBtn=ToolLayout.action("仅识别文字",()->runOcr(false));
    final JButton ocrTranslateBtn=ToolLayout.primary("识别并翻译",()->runOcr(true));
    final JButton clearImageBtn=ToolLayout.action("清空",this::clearImage);
    final JButton copyOcrSourceBtn=ToolLayout.action("复制识别文本",()->copyText(ocrSource.getText(),"已复制 OCR 识别文本"));
    final JButton copyOcrOutputBtn=ToolLayout.action("复制译文",()->copyText(ocrOutput.getText(),"已复制图片译文"));
    BufferedImage loadedImage;Path loadedImagePath;

    // Tab 2: Document translation
    final JLabel docInfo=ToolLayout.label("支持 .txt、.md、.json、.xml（Android strings.xml）、.docx · 保留原有结构与占位符",12,false);
    final DefaultTableModel docModel=new DefaultTableModel(new String[]{"位置 / 键","原文","译文"},0){
        public boolean isCellEditable(int r,int c){return false;}
    };
    final JTable docTable=new JTable(docModel){
        public String getToolTipText(MouseEvent e){
            int r=rowAtPoint(e.getPoint()),c=columnAtPoint(e.getPoint());
            if(r>=0&&c>=0){Object v=getValueAt(r,c);return v==null?null:v.toString();}
            return null;
        }
    };
    final JTextArea docPreview=NetworkWorkspace.area(false);
    final JButton pickDocBtn=ToolLayout.action("选择文档…",this::pickDocument);
    final JButton translateDocBtn=ToolLayout.primary("翻译文档",this::translateDocument);
    final JButton exportDocBtn=ToolLayout.action("导出译文文件…",this::exportDocument);
    final JButton exportBilingualBtn=ToolLayout.action("导出双语 Markdown…",this::exportBilingual);
    final JButton copyDocPreviewBtn=ToolLayout.action("复制译文预览",()->copyText(docPreview.getText(),"已复制文档译文预览"));
    TranslationExtras.DocumentModel loadedDoc;

    // Tab 3: Webpage translation
    final JTextField webUrlField=new JTextField();
    final JTextArea webSource=NetworkWorkspace.area(true),webOutput=NetworkWorkspace.area(false);
    final JButton webFetchTranslateBtn=ToolLayout.primary("抓取并翻译",()->fetchWeb(true));
    final JButton webFetchOnlyBtn=ToolLayout.action("仅提取正文",()->fetchWeb(false));
    final JButton webOpenBrowserBtn=ToolLayout.action("浏览器打开",this::openWebUrlInBrowser);
    final JButton copyWebOutputBtn=ToolLayout.action("复制译文",()->copyText(webOutput.getText(),"已复制网页译文"));
    final JButton copyWebBothBtn=ToolLayout.action("复制双语对照",()->copyText("原文：\n"+webSource.getText()+"\n\n译文：\n"+webOutput.getText(),"已复制网页原文与译文"));

    interface Browser {void open(URI uri)throws Exception;}
    Browser browser=uri->java.awt.Desktop.getDesktop().browse(uri);
    static final int MAX_WEB_URL=1800;
    Consumer<String> clipboard=text->Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text),null);
    TranslationService.Config config=new TranslationService.Config("","",7890);
    boolean remember=true,loading,loadingSettings,disposed,saving;
    long generation;String detected="";
    SwingWorker<?,Void> worker,settingsWorker;TranslationService.Call call;
    JDialog settingsDialog;SettingsForm lastSettingsForm;

    static final String[][] COMMON={{"zh-CN","中文（简体）"},{"zh-TW","中文（繁体）"},{"en","英语"},{"ja","日语"},{"ko","韩语"},{"fr","法语"},{"de","德语"},{"es","西班牙语"},{"pt","葡萄牙语"},{"ru","俄语"},{"ar","阿拉伯语"},{"hi","印地语"},{"id","印度尼西亚语"},{"vi","越南语"},{"th","泰语"},{"ms","马来语"},{"ta","泰米尔语"},{"te","泰卢固语"},{"bn","孟加拉语"},{"tr","土耳其语"},{"it","意大利语"}};

    TranslationWorkspace(Desktop owner){this(owner,new TranslationService(),TranslationSettings.local(),!owner.qa);}
    TranslationWorkspace(Desktop owner,TranslationService service,TranslationSettings store,boolean restore){
        super(new BorderLayout(0,8));
        this.owner=owner;this.service=service;this.store=store;
        setOpaque(false);setName("tool-page-translate");

        Font uiFont=new Font("Microsoft YaHei UI",Font.PLAIN,14);
        input.getAccessibleContext().setAccessibleName("翻译原文");output.getAccessibleContext().setAccessibleName("翻译结果");
        for(JTextArea area:new JTextArea[]{input,output,ocrSource,ocrOutput,docPreview,webSource,webOutput}){
            area.setFont(uiFont);area.setLineWrap(true);area.setWrapStyleWord(true);
        }
        docPreview.setFont(new Font(Font.MONOSPACED,Font.PLAIN,13));

        method.setPreferredSize(new Dimension(268,32));
        method.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,13));
        source.setPreferredSize(new Dimension(192,32));target.setPreferredSize(new Dimension(192,32));
        swap.setToolTipText("交换源语言与目标语言");
        List<TranslationService.Language> common=new ArrayList<>();
        for(String[] lang:COMMON)common.add(new TranslationService.Language(lang[0],lang[1]));
        installLanguages(common,"auto","zh-CN");

        JPanel engineRow=ToolLayout.row(ToolLayout.label("引擎",12,true),method,settings,aiSettings,refreshLanguages);
        JPanel langRow=ToolLayout.row(ToolLayout.label("从",12,false),source,swap,ToolLayout.label("到",12,false),target,translate,cancel);
        JPanel heading=new JPanel(new BorderLayout(0,4));heading.setOpaque(false);
        heading.add(engineRow,BorderLayout.NORTH);
        heading.add(langRow,BorderLayout.CENTER);
        heading.add(ToolLayout.row(connection),BorderLayout.SOUTH);
        add(heading,BorderLayout.NORTH);

        modes.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,13));
        modes.addTab("文本翻译",buildTextTab(uiFont));
        modes.addTab("图片 OCR",buildImageTab());
        modes.addTab("文档翻译",buildDocumentTab());
        modes.addTab("网页翻译",buildWebTab());
        add(modes,BorderLayout.CENTER);
        add(ToolLayout.wrap(feedback),BorderLayout.SOUTH);

        ToolLayout.watch(()->{if(!loading)invalidateResult();},input,source,target);
        ToolLayout.watch(()->{if(!loading)updateActions();},ocrSource,webSource,webUrlField);
        method.addActionListener(e->{if(!loading)invalidateResult();});
        modes.addChangeListener(e->updateActions());

        ((AbstractDocument)input.getDocument()).setDocumentFilter(new DocumentFilter(){
            public void insertString(FilterBypass f,int at,String text,AttributeSet a)throws BadLocationException{replace(f,at,0,text,a);}
            public void replace(FilterBypass f,int at,int length,String text,AttributeSet a)throws BadLocationException{
                if(f.getDocument().getLength()-length+(text==null?0:text.length())>TranslationService.MAX_CHARACTERS*2){
                    message("输入过长，单次最多翻译 20000 个字符，请分段粘贴");return;
                }
                super.replace(f,at,length,text,a);
            }
        });
        input.getInputMap().put(KeyStroke.getKeyStroke("control ENTER"),"translate");
        input.getActionMap().put("translate",new AbstractAction(){public void actionPerformed(ActionEvent e){translate();}});
        ocrSource.getInputMap().put(KeyStroke.getKeyStroke("control ENTER"),"translate-ocr");
        ocrSource.getActionMap().put("translate-ocr",new AbstractAction(){public void actionPerformed(ActionEvent e){translateOcrText();}});
        webSource.getInputMap().put(KeyStroke.getKeyStroke("control ENTER"),"translate-web");
        webSource.getActionMap().put("translate-web",new AbstractAction(){public void actionPerformed(ActionEvent e){translateWebText();}});

        if(restore&&Files.exists(store.file))restore();
        updateActions();
    }

    private JComponent buildTextTab(Font uiFont){
        JPanel original=ToolLayout.card("原文",ToolLayout.scrolling(input),ToolLayout.footer(count,clear));
        JPanel translated=ToolLayout.card("译文",ToolLayout.scrolling(output),ToolLayout.footer(copy,copyBoth,ToolLayout.note("Ctrl+Enter 快速翻译")));
        JTextArea guide=NetworkWorkspace.area(false);
        guide.setLineWrap(true);guide.setWrapStyleWord(true);guide.setFont(uiFont);
        guide.setText("Google 网页快捷翻译（浏览器模式）\n\n点击「打开网页翻译」，将在默认浏览器中查看译文。短文本随链接带入，长文本自动复制到剪贴板。\n\n想在 LogLens 端内直接看译文？\n\n请在上方「引擎」下拉框选择：\n· 免 Key 免费翻译（MyMemory）：零配置，开箱即用；\n· AI 大模型翻译：复用日志解析的 AI 接口，技术文本效果最佳；\n· 本地 LibreTranslate：连接本机/内网自托管服务，可完全离线；\n· Google Cloud 官方 API：使用自己的官方 API Key。");
        guide.setCaretPosition(0);
        result.setOpaque(false);
        result.add(translated,"native");
        result.add(ToolLayout.card("网页快捷翻译",ToolLayout.scrolling(guide),ToolLayout.note("译文在浏览器中显示 · 使用浏览器的网络连接")),"web");
        return ToolLayout.columns(original,result,.5);
    }

    private JComponent buildImageTab(){
        JPanel tab=new JPanel(new BorderLayout(0,8));tab.setOpaque(false);tab.setBorder(BorderFactory.createEmptyBorder(6,0,0,0));
        JPanel bar=ToolLayout.row(pickImageBtn,pasteImageBtn,ocrOnlyBtn,ocrTranslateBtn,clearImageBtn);
        JPanel top=new JPanel(new BorderLayout(0,4));top.setOpaque(false);top.add(bar,BorderLayout.NORTH);top.add(ToolLayout.row(imageInfo),BorderLayout.SOUTH);
        tab.add(top,BorderLayout.NORTH);

        imagePreview.setForeground(ToolLayout.MUTED);
        imagePreview.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,13));
        imagePreview.setPreferredSize(new Dimension(260,170));
        imagePreview.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        JPanel previewCard=ToolLayout.card("图片预览（支持拖拽图片 / Ctrl+V 粘贴截图）",ToolLayout.scrolling(imagePreview),null);
        JPanel ocrSrcCard=ToolLayout.card("OCR 识别原文（可编辑修正后直接点翻译）",ToolLayout.scrolling(ocrSource),ToolLayout.footer(copyOcrSourceBtn,ToolLayout.action("翻译识别文本",this::translateOcrText)));
        JPanel ocrOutCard=ToolLayout.card("图片译文",ToolLayout.scrolling(ocrOutput),ToolLayout.footer(copyOcrOutputBtn));
        JSplitPane leftStack=ToolLayout.vertical(previewCard,ocrSrcCard,.46);
        tab.add(ToolLayout.columns(leftStack,ocrOutCard,.52),BorderLayout.CENTER);

        TransferHandler dropImage=new TransferHandler(){
            public boolean canImport(TransferSupport s){
                return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor)||s.isDataFlavorSupported(DataFlavor.imageFlavor);
            }
            @SuppressWarnings("unchecked")
            public boolean importData(TransferSupport s){
                try{
                    if(s.isDataFlavorSupported(DataFlavor.imageFlavor)){
                        Image img=(Image)s.getTransferable().getTransferData(DataFlavor.imageFlavor);
                        setLoadedImage(toBufferedImage(img),null,"剪贴板图片");
                        return true;
                    }
                    if(s.isDataFlavorSupported(DataFlavor.javaFileListFlavor)){
                        List<File> files=(List<File>)s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                        if(!files.isEmpty()){loadImageFile(files.get(0).toPath());return true;}
                    }
                }catch(Exception ex){message("载入图片失败："+reason(ex));}
                return false;
            }
        };
        tab.setTransferHandler(dropImage);imagePreview.setTransferHandler(dropImage);
        tab.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("control V"),"paste-img");
        tab.getActionMap().put("paste-img",new AbstractAction(){
            public void actionPerformed(ActionEvent e){
                Component focus=KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                if(focus instanceof JTextComponent&&!clipboardHasImage()){((JTextComponent)focus).paste();return;}
                pasteImageFromClipboard();
            }
        });
        return tab;
    }

    private JComponent buildDocumentTab(){
        JPanel tab=new JPanel(new BorderLayout(0,8));tab.setOpaque(false);tab.setBorder(BorderFactory.createEmptyBorder(6,0,0,0));
        JPanel bar=ToolLayout.row(pickDocBtn,translateDocBtn,exportDocBtn,exportBilingualBtn);
        JPanel top=new JPanel(new BorderLayout(0,4));top.setOpaque(false);top.add(bar,BorderLayout.NORTH);top.add(ToolLayout.row(docInfo),BorderLayout.SOUTH);
        tab.add(top,BorderLayout.NORTH);

        ToolLayout.styleTable(docTable);
        docTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        docTable.getColumnModel().getColumn(0).setPreferredWidth(160);
        docTable.getColumnModel().getColumn(1).setPreferredWidth(320);
        docTable.getColumnModel().getColumn(2).setPreferredWidth(320);
        docTable.getSelectionModel().addListSelectionListener(e->{
            if(!e.getValueIsAdjusting())showSelectedDocSegment();
        });
        JPanel tableCard=ToolLayout.card("双语对照表（支持拖入 .txt / .md / .json / .xml / .docx）",ToolLayout.scrolling(docTable),null);
        JPanel previewCard=ToolLayout.card("选中项详情 / 译文结构预览",ToolLayout.scrolling(docPreview),ToolLayout.footer(copyDocPreviewBtn,ToolLayout.action("预览完整译文文件",this::showFullDocPreview)));
        tab.add(ToolLayout.vertical(tableCard,previewCard,.62),BorderLayout.CENTER);

        TransferHandler dropDoc=new TransferHandler(){
            public boolean canImport(TransferSupport s){return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);}
            @SuppressWarnings("unchecked")
            public boolean importData(TransferSupport s){
                try{
                    List<File> files=(List<File>)s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if(!files.isEmpty()){loadDocumentFile(files.get(0).toPath());return true;}
                }catch(Exception ex){message("打开文档失败："+reason(ex));}
                return false;
            }
        };
        tab.setTransferHandler(dropDoc);docTable.setTransferHandler(dropDoc);
        return tab;
    }

    private JComponent buildWebTab(){
        JPanel tab=new JPanel(new BorderLayout(0,8));tab.setOpaque(false);tab.setBorder(BorderFactory.createEmptyBorder(6,0,0,0));
        webUrlField.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,13));
        webUrlField.setPreferredSize(new Dimension(320,34));
        webUrlField.putClientProperty("JTextField.placeholderText","输入网页地址，例如 https://developer.android.com/...");
        webUrlField.addActionListener(e->fetchWeb(true));
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0));actions.setOpaque(false);
        actions.add(webFetchTranslateBtn);actions.add(webFetchOnlyBtn);actions.add(webOpenBrowserBtn);
        JPanel urlBar=new JPanel(new BorderLayout(8,0));urlBar.setOpaque(false);
        urlBar.add(ToolLayout.label("网址",12,true),BorderLayout.WEST);
        urlBar.add(webUrlField,BorderLayout.CENTER);
        urlBar.add(actions,BorderLayout.EAST);
        tab.add(urlBar,BorderLayout.NORTH);

        JPanel srcCard=ToolLayout.card("网页提取正文（已去除脚本与样式，可编辑）",ToolLayout.scrolling(webSource),ToolLayout.footer(ToolLayout.action("翻译当前正文",this::translateWebText)));
        JPanel dstCard=ToolLayout.card("网页译文",ToolLayout.scrolling(webOutput),ToolLayout.footer(copyWebOutputBtn,copyWebBothBtn));
        tab.add(ToolLayout.columns(srcCard,dstCard,.5),BorderLayout.CENTER);
        return tab;
    }

    TranslationService.Engine engine(){
        Object sel=method.getSelectedItem();
        return sel instanceof TranslationService.Engine?(TranslationService.Engine)sel:TranslationService.Engine.FREE;
    }

    void selectEngine(TranslationService.Engine eng){
        if(eng==null)eng=TranslationService.Engine.FREE;
        method.setSelectedItem(eng);
    }

    boolean api(){return engine()==TranslationService.Engine.GOOGLE_API;}
    boolean webMode(){return engine()==TranslationService.Engine.WEB;}
    boolean inAppEngine(){return !webMode();}

    void message(String text){feedback.setText(text);feedback.setToolTipText(text);}
    String code(JComboBox<TranslationService.Language> box){Object item=box.getSelectedItem();return item instanceof TranslationService.Language?((TranslationService.Language)item).code:"";}
    void choose(JComboBox<TranslationService.Language> box,String code){for(int i=0;i<box.getItemCount();i++)if(box.getItemAt(i).code.equalsIgnoreCase(code)){box.setSelectedIndex(i);return;}if(TranslationService.language(code)){TranslationService.Language lang=new TranslationService.Language(code,code);box.addItem(lang);box.setSelectedItem(lang);}}
    void installLanguages(List<TranslationService.Language> languages,String from,String to){boolean before=loading;loading=true;source.removeAllItems();target.removeAllItems();source.addItem(new TranslationService.Language("auto","自动识别"));for(TranslationService.Language language:languages){source.addItem(language);target.addItem(language);}choose(source,from);choose(target,to);loading=before;}

    void invalidateResult(){
        stopRequest(false);output.setText("");detected="";
        TranslationService.Engine eng=engine();
        switch(eng){
            case FREE:message("免 Key 免费翻译已就绪 · 点击翻译或 Ctrl+Enter 在端内查看译文");break;
            case AI:message(owner.logAi.hasKey()?"AI 翻译已就绪（模型 "+owner.logAi.config().model+"）· 点击翻译直接端内输出":"AI 翻译复用日志解析的 AI 配置 · 请先点击「AI 设置」填写 Key");break;
            case LIBRE:message("本地 LibreTranslate 已就绪（"+config.libreUrl+"）· 点击翻译在端内输出");break;
            case GOOGLE_API:message("Google Cloud 官方 API · 点击翻译后发送原文至 Google Cloud");break;
            case WEB:message("网页快捷翻译 · 点击打开网页翻译后在浏览器查看译文（无需 API Key）");break;
        }
        updateActions();
    }

    void updateActions(){
        String text=input.getText();int size=text.codePointCount(0,text.length());
        TranslationService.Engine eng=engine();
        boolean isWeb=eng==TranslationService.Engine.WEB;
        boolean isGoogle=eng==TranslationService.Engine.GOOGLE_API;
        boolean isAi=eng==TranslationService.Engine.AI;
        boolean busy=worker!=null,ready=!disposed&&!loadingSettings&&!saving;
        int tab=modes.getSelectedIndex();

        count.setText(size+" / 20000 字符"+(isWeb&&size>5000?" · 网页需分段":""));
        count.setForeground(size>TranslationService.MAX_CHARACTERS?Desktop.RED:ToolLayout.MUTED);

        String primaryLabel=tab==0?(isWeb?"打开网页翻译":"翻译"):tab==1?"识别并翻译":tab==2?"翻译文档":"抓取并翻译";
        translate.setText(primaryLabel);
        boolean canPrimary=ready&&!busy;
        if(tab==0)canPrimary=canPrimary&&(isWeb||!text.trim().isEmpty())&&size<=TranslationService.MAX_CHARACTERS;
        else if(tab==1)canPrimary=canPrimary&&(loadedImage!=null||!ocrSource.getText().trim().isEmpty());
        else if(tab==2)canPrimary=canPrimary&&loadedDoc!=null&&!loadedDoc.segments.isEmpty();
        else if(tab==3)canPrimary=canPrimary&&(!webUrlField.getText().trim().isEmpty()||!webSource.getText().trim().isEmpty());
        translate.setEnabled(canPrimary);

        cancel.setEnabled(busy);cancel.setVisible(busy||!isWeb);
        aiSettings.setVisible(isAi);aiSettings.setEnabled(ready);
        refreshLanguages.setVisible(isGoogle);refreshLanguages.setEnabled(ready&&!busy&&!config.key.isEmpty());
        settings.setEnabled(ready);method.setEnabled(ready);
        copy.setEnabled(!output.getText().isEmpty());copyBoth.setEnabled(copy.isEnabled());
        swap.setEnabled(ready&&!busy&&(!code(source).equals("auto")||!detected.isEmpty()));

        // Tab-specific button states
        pickImageBtn.setEnabled(ready&&!busy);pasteImageBtn.setEnabled(ready&&!busy);
        ocrOnlyBtn.setEnabled(ready&&!busy&&loadedImage!=null);
        ocrTranslateBtn.setEnabled(ready&&!busy&&(loadedImage!=null||!ocrSource.getText().trim().isEmpty()));
        clearImageBtn.setEnabled(ready&&!busy&&(loadedImage!=null||!ocrSource.getText().isEmpty()||!ocrOutput.getText().isEmpty()));
        copyOcrSourceBtn.setEnabled(!ocrSource.getText().isEmpty());
        copyOcrOutputBtn.setEnabled(!ocrOutput.getText().isEmpty());

        pickDocBtn.setEnabled(ready&&!busy);
        translateDocBtn.setEnabled(ready&&!busy&&loadedDoc!=null&&!loadedDoc.segments.isEmpty());
        boolean hasDocTranslation=loadedDoc!=null&&loadedDoc.segments.stream().anyMatch(s->!s.translated.isEmpty());
        exportDocBtn.setEnabled(ready&&!busy&&hasDocTranslation);
        exportBilingualBtn.setEnabled(ready&&!busy&&loadedDoc!=null&&!loadedDoc.segments.isEmpty());
        copyDocPreviewBtn.setEnabled(!docPreview.getText().isEmpty());

        webFetchTranslateBtn.setEnabled(ready&&!busy);webFetchOnlyBtn.setEnabled(ready&&!busy);
        webOpenBrowserBtn.setEnabled(ready&&!busy);
        copyWebOutputBtn.setEnabled(!webOutput.getText().isEmpty());
        copyWebBothBtn.setEnabled(!webOutput.getText().isEmpty()&&!webSource.getText().isEmpty());

        ((CardLayout)result.getLayout()).show(result,isWeb?"web":"native");
        if(loadingSettings){
            connection.setText("正在读取翻译设置…");
        }else if(eng==TranslationService.Engine.FREE){
            connection.setText("免 Key 免费翻译（MyMemory） · 端内直出 · "+(config.host.isEmpty()?"本机直连":"HTTP 代理 "+config.host+":"+config.port)+(config.myMemoryEmail.isEmpty()?"":" · 已配置提额邮箱"));
        }else if(eng==TranslationService.Engine.AI){
            LogAiService.Config aiCfg=owner.logAi.config();
            connection.setText(owner.logAi.hasKey()?"AI 翻译 · 复用模型 "+aiCfg.model+(aiCfg.proxyHost.isEmpty()?" · 本机直连":" · 代理 "+aiCfg.proxyHost+":"+aiCfg.proxyPort):"AI 翻译 · 尚未配置 AI Key（点击上方「AI 设置」配置）");
        }else if(eng==TranslationService.Engine.LIBRE){
            connection.setText("本地 LibreTranslate · "+config.libreUrl+(config.libreKey.isEmpty()?"（免 Key）":"（已配置 Key）"));
        }else if(eng==TranslationService.Engine.GOOGLE_API){
            connection.setText(config.key.isEmpty()?"Google Cloud API · 尚未配置 API Key（点击「引擎设置」）":(config.host.isEmpty()?"Google Cloud Translation · 本机直连":"Google Cloud Translation · HTTP 代理 "+config.host+":"+config.port));
        }else{
            connection.setText("Google 网页快捷翻译 · 无需 API Key · 译文在浏览器中查看");
        }
        connection.setForeground(ToolLayout.MUTED);
    }

    void primaryAction(){
        int tab=modes.getSelectedIndex();
        if(tab==0)translate();
        else if(tab==1){if(ocrSource.getText().trim().isEmpty())runOcr(true);else translateOcrText();}
        else if(tab==2)translateDocument();
        else if(tab==3){if(webSource.getText().trim().isEmpty())fetchWeb(true);else translateWebText();}
    }

    void takeSelection(String text){
        if(text==null||text.trim().isEmpty()){message("请先在日志中选中要翻译的文本");return;}
        if(text.codePointCount(0,text.length())>TranslationService.MAX_CHARACTERS){message("选中文本超过 20000 个字符，请缩小选择范围");return;}
        modes.setSelectedIndex(0);
        loading=true;stopRequest(false);input.setText(text);choose(source,"auto");output.setText("");detected="";loading=false;input.setCaretPosition(0);
        message(webMode()?"已带入选中的日志 · 点击打开网页翻译后，在浏览器查看译文":"已带入选中的日志 · 点击翻译或按 Ctrl+Enter 在端内翻译（当前引擎："+engine().label+"）");
        updateActions();
    }

    private boolean ensureInAppEngineReady(TranslationService.Engine eng){
        if(eng==TranslationService.Engine.WEB){
            message("当前为网页快捷模式，请切换为端内引擎（如「免 Key 免费翻译」或「AI 翻译」）后执行此操作");
            return false;
        }
        if(eng==TranslationService.Engine.GOOGLE_API&&config.key.isEmpty()){
            message("请先在翻译设置中填写 Google API Key");settings();return false;
        }
        if(eng==TranslationService.Engine.AI&&!owner.logAi.hasKey()){
            message("请先配置 AI API Key（与日志 AI 解析共用）");openAiSettings();return false;
        }
        return true;
    }

    // ==================== Tab 0: Text Translation ====================

    void translate(){
        if(disposed||loadingSettings||saving||worker!=null)return;
        final String text=input.getText(),from=code(source),to=code(target);
        final TranslationService.Engine eng=engine();
        final TranslationService.Config submitted=config;
        if(eng==TranslationService.Engine.WEB){openWeb(text,from,to);return;}
        if(!ensureInAppEngineReady(eng))return;
        try{
            TranslationService.validateText(text,from,to);
            if(eng==TranslationService.Engine.GOOGLE_API)submitted.validate();
            else if(eng==TranslationService.Engine.LIBRE)submitted.validateLibre();
            else if(eng==TranslationService.Engine.FREE)submitted.validateMyMemory();
        }catch(IllegalArgumentException e){
            message(e.getMessage());
            if(eng==TranslationService.Engine.GOOGLE_API&&config.key.isEmpty())settings();
            return;
        }
        output.setText("");detected="";
        final long revision=++generation;
        final TranslationService.Call task=new TranslationService.Call();call=task;
        message("正在使用 "+eng.label+" 翻译 "+text.codePointCount(0,text.length())+" 个字符…");
        worker=new SwingWorker<TranslationService.Reply,Void>(){
            protected TranslationService.Reply doInBackground()throws Exception{
                return service.translate(eng,text,from,to,submitted,owner.logAi,task);
            }
            protected void done(){
                if(disposed||generation!=revision)return;
                worker=null;call=null;
                try{
                    TranslationService.Reply res=get();
                    output.setText(res.text);output.setCaretPosition(0);
                    detected=res.detected;
                    message((res.cached?"已使用本次运行中的缓存":"翻译完成（"+eng.label+"）")
                        +(from.equals("auto")&&!detected.isEmpty()?" · 检测到 "+languageName(detected):"")
                        +" · "+text.codePointCount(0,text.length())+" 个原文字符");
                }catch(CancellationException e){message("已取消翻译");}
                catch(Exception e){message("翻译失败："+reason(e));}
                updateActions();
            }
        };
        worker.execute();updateActions();
    }

    static String webUrl(String from,String to,String text){
        try{return "https://translate.google.com/?hl=zh-CN&sl="+URLEncoder.encode(from,"UTF-8")+"&tl="+URLEncoder.encode(to,"UTF-8")+"&op=translate"+(text.isEmpty()?"":"&text="+URLEncoder.encode(text,"UTF-8"));}catch(UnsupportedEncodingException e){throw new AssertionError(e);}
    }

    void openWeb(String text,String from,String to){
        try{if(!text.trim().isEmpty())TranslationService.validateText(text,from,to);}catch(IllegalArgumentException e){message(e.getMessage());return;}
        String link=webUrl(from,to,text);final boolean paste=link.length()>MAX_WEB_URL;
        if(paste){try{clipboard.accept(text);}catch(Exception e){message("剪贴板暂不可用，未打开网页；请稍后重试，原文仍保留在这里");return;}link=webUrl(from,to,"");}
        final boolean split=text.codePointCount(0,text.length())>5000;final URI uri=URI.create(link);final long revision=++generation;message(paste?"已复制完整原文，正在打开网页…":"正在打开谷歌翻译网页…");
        worker=new SwingWorker<Void,Void>(){protected Void doInBackground()throws Exception{browser.open(uri);return null;}protected void done(){if(disposed||generation!=revision)return;worker=null;try{get();message(paste?"已打开网页，完整原文已复制 · "+(split?"网页每次最多 5000 字符，请分段 Ctrl+V 粘贴，或切换端内引擎":"请在网页按 Ctrl+V 粘贴翻译"):text.trim().isEmpty()?"已打开谷歌翻译网页，可切换文字、图片、文档或网站翻译":"已打开网页并带入原文 · 译文请在浏览器中查看");}catch(Exception e){message("打开浏览器失败，请手动访问 translate.google.com；原文仍保留"+(paste?"，也已复制到剪贴板":""));}updateActions();}};worker.execute();updateActions();
    }

    // ==================== Tab 1: Image OCR Translation ====================

    private void pickImage(){
        if(GraphicsEnvironment.isHeadless())return;
        JFileChooser fc=new JFileChooser();
        fc.setDialogTitle("选择待识别与翻译的图片");
        fc.setFileFilter(new FileNameExtensionFilter("图片文件 (*.png, *.jpg, *.jpeg, *.bmp, *.gif)","png","jpg","jpeg","bmp","gif"));
        if(fc.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){
            loadImageFile(fc.getSelectedFile().toPath());
        }
    }

    void loadImageFile(Path file){
        try{
            BufferedImage img=ImageIO.read(file.toFile());
            if(img==null)throw new IOException("无法解码该图片，请尝试 PNG / JPG / BMP 格式");
            setLoadedImage(img,file,file.getFileName().toString());
        }catch(Exception ex){
            message("载入图片失败："+reason(ex));
        }
    }

    private boolean clipboardHasImage(){
        try{
            Transferable t=Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
            return t!=null&&t.isDataFlavorSupported(DataFlavor.imageFlavor);
        }catch(Exception e){return false;}
    }

    void pasteImageFromClipboard(){
        try{
            Transferable t=Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
            if(t==null){message("剪贴板为空，请先截图（Win+Shift+S）或复制图片后再粘贴");return;}
            if(t.isDataFlavorSupported(DataFlavor.imageFlavor)){
                Image img=(Image)t.getTransferData(DataFlavor.imageFlavor);
                setLoadedImage(toBufferedImage(img),null,"剪贴板截图");
                return;
            }
            if(t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)){
                @SuppressWarnings("unchecked")
                List<File> files=(List<File>)t.getTransferData(DataFlavor.javaFileListFlavor);
                if(!files.isEmpty()){loadImageFile(files.get(0).toPath());return;}
            }
            message("剪贴板中没有图片，请先截图（Win+Shift+S）或复制图片文件");
        }catch(Exception ex){
            message("读取剪贴板图片失败："+reason(ex));
        }
    }

    void setLoadedImage(BufferedImage img,Path path,String name){
        loadedImage=img;loadedImagePath=path;
        ocrSource.setText("");ocrOutput.setText("");
        int maxW=420,maxH=220;
        double scale=Math.min(1.0,Math.min((double)maxW/Math.max(1,img.getWidth()),(double)maxH/Math.max(1,img.getHeight())));
        int sw=Math.max(1,(int)Math.round(img.getWidth()*scale)),sh=Math.max(1,(int)Math.round(img.getHeight()*scale));
        Image scaled=img.getScaledInstance(sw,sh,Image.SCALE_SMOOTH);
        imagePreview.setText("");
        imagePreview.setIcon(new ImageIcon(scaled));
        imageInfo.setText("已载入："+name+"（"+img.getWidth()+" × "+img.getHeight()+" px）· 点击「识别并翻译」");
        message("图片已载入，点击「识别并翻译」即可进行本机离线 OCR 并端内翻译");
        updateActions();
    }

    private static BufferedImage toBufferedImage(Image img){
        if(img instanceof BufferedImage)return (BufferedImage)img;
        int w=Math.max(1,img.getWidth(null)),h=Math.max(1,img.getHeight(null));
        BufferedImage b=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=b.createGraphics();g.drawImage(img,0,0,null);g.dispose();
        return b;
    }

    void clearImage(){
        stopRequest(false);loadedImage=null;loadedImagePath=null;
        imagePreview.setIcon(null);
        imagePreview.setText("拖入图片文件，或点击上方「选择图片」/「粘贴剪贴板图片 (Ctrl+V)」");
        imageInfo.setText("未选择图片 · Windows 离线 OCR（零费用、不上传原图）");
        ocrSource.setText("");ocrOutput.setText("");
        message("已清空图片与 OCR 内容");updateActions();
    }

    void runOcr(boolean alsoTranslate){
        if(disposed||loadingSettings||saving||worker!=null)return;
        if(loadedImage==null){message("请先选择或粘贴一张图片");return;}
        final TranslationService.Engine eng=engine();
        if(alsoTranslate&&!ensureInAppEngineReady(eng))return;
        final String from=code(source),to=code(target);
        final TranslationService.Config submitted=config;
        final BufferedImage img=loadedImage;final Path imgPath=loadedImagePath;
        final long revision=++generation;
        final TranslationService.Call task=new TranslationService.Call();call=task;
        ocrOutput.setText("");
        message(alsoTranslate?"正在执行 Windows 离线 OCR 识别并翻译…":"正在执行 Windows 离线 OCR 文字识别…");
        worker=new SwingWorker<String[],Void>(){
            protected String[] doInBackground()throws Exception{
                String extracted=imgPath!=null&&Files.isRegularFile(imgPath)
                    ?TranslationExtras.ocrImage(imgPath,from,task)
                    :TranslationExtras.ocrImage(img,from,task);
                String translated="";
                if(alsoTranslate){
                    TranslationService.Reply reply=service.translate(eng,extracted,from,to,submitted,owner.logAi,task);
                    translated=reply.text;
                }
                return new String[]{extracted,translated};
            }
            protected void done(){
                if(disposed||generation!=revision)return;
                worker=null;call=null;
                try{
                    String[] res=get();
                    ocrSource.setText(res[0]);ocrSource.setCaretPosition(0);
                    if(alsoTranslate){
                        ocrOutput.setText(res[1]);ocrOutput.setCaretPosition(0);
                        message("图片 OCR 识别与翻译完成（"+res[0].length()+" 字符）");
                    }else{
                        message("图片 OCR 识别完成（"+res[0].length()+" 字符），可编辑后点击翻译");
                    }
                }catch(CancellationException e){message("已取消图片识别与翻译");}
                catch(Exception e){message("图片处理失败："+reason(e));}
                updateActions();
            }
        };
        worker.execute();updateActions();
    }

    void translateOcrText(){
        translateCustomArea(ocrSource,ocrOutput,"图片文本");
    }

    // ==================== Tab 2: Document Translation ====================

    private void pickDocument(){
        if(GraphicsEnvironment.isHeadless())return;
        JFileChooser fc=new JFileChooser();
        fc.setDialogTitle("选择要翻译的文档");
        fc.setFileFilter(new FileNameExtensionFilter("支持的文档 (*.txt, *.md, *.json, *.xml, *.docx)","txt","md","json","xml","docx"));
        if(fc.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){
            loadDocumentFile(fc.getSelectedFile().toPath());
        }
    }

    void loadDocumentFile(Path file){
        try{
            TranslationExtras.DocumentModel doc=TranslationExtras.parseDocument(file);
            setLoadedDocument(doc);
        }catch(Exception ex){
            message("解析文档失败："+reason(ex));
        }
    }

    void setLoadedDocument(TranslationExtras.DocumentModel doc){
        stopRequest(false);
        loadedDoc=doc;
        docModel.setRowCount(0);
        for(TranslationExtras.Segment s:doc.segments){
            docModel.addRow(new Object[]{s.key,s.source,s.translated});
        }
        docInfo.setText(doc.fileName+" · "+doc.summary);
        if(docModel.getRowCount()>0){
            docTable.setRowSelectionInterval(0,0);
            showSelectedDocSegment();
        }else{
            docPreview.setText("文档中未找到可翻译的文本条目。");
        }
        message("已载入文档「"+doc.fileName+"」（共 "+doc.segments.size()+" 条），点击「翻译文档」开始端内翻译");
        updateActions();
    }

    private void showSelectedDocSegment(){
        if(loadedDoc==null)return;
        int row=docTable.getSelectedRow();
        if(row<0||row>=loadedDoc.segments.size())return;
        TranslationExtras.Segment s=loadedDoc.segments.get(row);
        docPreview.setText("["+s.key+"]\n\n原文：\n"+s.source+"\n\n译文：\n"+(s.translated.isEmpty()?"（尚未翻译）":s.translated));
        docPreview.setCaretPosition(0);
    }

    private void showFullDocPreview(){
        if(loadedDoc==null)return;
        try{
            docPreview.setText(loadedDoc.rebuildText());
            docPreview.setCaretPosition(0);
            message("已生成「"+loadedDoc.fileName+"」完整译文结构预览");
        }catch(Exception ex){
            message("生成预览失败："+reason(ex));
        }
    }

    void translateDocument(){
        if(disposed||loadingSettings||saving||worker!=null)return;
        if(loadedDoc==null||loadedDoc.segments.isEmpty()){message("请先选择要翻译的文档");return;}
        final TranslationService.Engine eng=engine();
        if(!ensureInAppEngineReady(eng))return;
        final String from=code(source),to=code(target);
        final TranslationService.Config submitted=config;
        final TranslationExtras.DocumentModel doc=loadedDoc;
        final long revision=++generation;
        final TranslationService.Call task=new TranslationService.Call();call=task;
        message("正在翻译文档「"+doc.fileName+"」（0 / "+doc.segments.size()+"）…");
        worker=new SwingWorker<Void,Void>(){
            protected Void doInBackground()throws Exception{
                TranslationExtras.translateDocument(doc,service,eng,from,to,submitted,owner.logAi,task,(doneCount,total)->{
                    SwingUtilities.invokeLater(()->{
                        if(!disposed&&generation==revision){
                            message("正在使用 "+eng.label+" 翻译文档："+doneCount+" / "+total+"…");
                            if(doneCount-2>=0&&doneCount-2<docModel.getRowCount()){
                                docModel.setValueAt(doc.segments.get(doneCount-2).translated,doneCount-2,2);
                            }
                        }
                    });
                });
                return null;
            }
            protected void done(){
                if(disposed||generation!=revision)return;
                worker=null;call=null;
                for(int i=0;i<doc.segments.size()&&i<docModel.getRowCount();i++){
                    docModel.setValueAt(doc.segments.get(i).translated,i,2);
                }
                try{
                    get();
                    showFullDocPreview();
                    message("文档翻译完成（共 "+doc.segments.size()+" 项）· 可直接点击「导出译文文件」或「导出双语 Markdown」");
                }catch(CancellationException e){message("已取消文档翻译（已翻译条目保留在表格中）");}
                catch(Exception e){message("文档翻译中断："+reason(e));}
                updateActions();
            }
        };
        worker.execute();updateActions();
    }

    private void exportDocument(){
        if(loadedDoc==null||GraphicsEnvironment.isHeadless())return;
        JFileChooser fc=new JFileChooser();
        fc.setDialogTitle("导出译文文件");
        String ext=loadedDoc.defaultExportExtension();
        String base=loadedDoc.fileName.contains(".")?loadedDoc.fileName.substring(0,loadedDoc.fileName.lastIndexOf('.')):loadedDoc.fileName;
        fc.setSelectedFile(new File(base+"_"+code(target)+"."+ext));
        if(fc.showSaveDialog(this)==JFileChooser.APPROVE_OPTION){
            try{
                loadedDoc.exportTo(fc.getSelectedFile().toPath());
                message("已导出译文文件："+fc.getSelectedFile().getAbsolutePath());
            }catch(Exception ex){
                message("导出失败："+reason(ex));
            }
        }
    }

    private void exportBilingual(){
        if(loadedDoc==null||GraphicsEnvironment.isHeadless())return;
        JFileChooser fc=new JFileChooser();
        fc.setDialogTitle("导出双语对照 Markdown");
        String base=loadedDoc.fileName.contains(".")?loadedDoc.fileName.substring(0,loadedDoc.fileName.lastIndexOf('.')):loadedDoc.fileName;
        fc.setSelectedFile(new File(base+"_bilingual.md"));
        if(fc.showSaveDialog(this)==JFileChooser.APPROVE_OPTION){
            try{
                Files.write(fc.getSelectedFile().toPath(),loadedDoc.exportBilingualMarkdown().getBytes(StandardCharsets.UTF_8));
                message("已导出双语对照文件："+fc.getSelectedFile().getAbsolutePath());
            }catch(Exception ex){
                message("导出失败："+reason(ex));
            }
        }
    }

    // ==================== Tab 3: Webpage Translation ====================

    void fetchWeb(boolean alsoTranslate){
        if(disposed||loadingSettings||saving||worker!=null)return;
        final String rawUrl=webUrlField.getText().trim();
        final TranslationService.Engine eng=engine();
        if(alsoTranslate&&!ensureInAppEngineReady(eng))return;
        final String from=code(source),to=code(target);
        final TranslationService.Config submitted=config;
        final long revision=++generation;
        final TranslationService.Call task=new TranslationService.Call();call=task;
        webOutput.setText("");
        message(alsoTranslate?"正在抓取网页正文并端内翻译…":"正在抓取并提取网页正文…");
        worker=new SwingWorker<String[],Void>(){
            protected String[] doInBackground()throws Exception{
                TranslationExtras.WebArticle article=TranslationExtras.fetchWebpage(rawUrl,submitted.host,submitted.port,task);
                String translated="";
                if(alsoTranslate){
                    TranslationService.Reply reply=service.translate(eng,article.text,from,to,submitted,owner.logAi,task);
                    translated=reply.text;
                }
                return new String[]{article.url,article.text,translated,Integer.toString(article.paragraphs.size())};
            }
            protected void done(){
                if(disposed||generation!=revision)return;
                worker=null;call=null;
                try{
                    String[] res=get();
                    webUrlField.setText(res[0]);
                    webSource.setText(res[1]);webSource.setCaretPosition(0);
                    if(alsoTranslate){
                        webOutput.setText(res[2]);webOutput.setCaretPosition(0);
                        message("网页正文抓取并翻译完成（提取 "+res[3]+" 段，共 "+res[1].length()+" 字符）");
                    }else{
                        message("网页正文提取完成（提取 "+res[3]+" 段，共 "+res[1].length()+" 字符），可编辑后点击翻译");
                    }
                }catch(CancellationException e){message("已取消网页抓取与翻译");}
                catch(Exception e){message("网页处理失败："+reason(e));}
                updateActions();
            }
        };
        worker.execute();updateActions();
    }

    void translateWebText(){
        translateCustomArea(webSource,webOutput,"网页正文");
    }

    private void openWebUrlInBrowser(){
        try{
            String normalized=TranslationExtras.normalizeWebUrl(webUrlField.getText());
            browser.open(URI.create(normalized));
            message("已在默认浏览器中打开原网页");
        }catch(Exception ex){
            message("打开浏览器失败："+reason(ex));
        }
    }

    private void translateCustomArea(JTextArea srcArea,JTextArea dstArea,String label){
        if(disposed||loadingSettings||saving||worker!=null)return;
        final String text=srcArea.getText(),from=code(source),to=code(target);
        final TranslationService.Engine eng=engine();
        if(!ensureInAppEngineReady(eng))return;
        try{TranslationService.validateText(text,from,to);}catch(IllegalArgumentException e){message(e.getMessage());return;}
        final TranslationService.Config submitted=config;
        final long revision=++generation;
        final TranslationService.Call task=new TranslationService.Call();call=task;
        dstArea.setText("");
        message("正在翻译"+label+"（"+text.codePointCount(0,text.length())+" 字符）…");
        worker=new SwingWorker<TranslationService.Reply,Void>(){
            protected TranslationService.Reply doInBackground()throws Exception{
                return service.translate(eng,text,from,to,submitted,owner.logAi,task);
            }
            protected void done(){
                if(disposed||generation!=revision)return;
                worker=null;call=null;
                try{
                    TranslationService.Reply res=get();
                    dstArea.setText(res.text);dstArea.setCaretPosition(0);
                    message(label+"翻译完成（"+eng.label+"）");
                }catch(CancellationException e){message("已取消翻译");}
                catch(Exception e){message("翻译失败："+reason(e));}
                updateActions();
            }
        };
        worker.execute();updateActions();
    }

    // ==================== Shared Actions & Settings ====================

    String languageName(String code){for(int i=0;i<source.getItemCount();i++)if(source.getItemAt(i).code.equalsIgnoreCase(code))return source.getItemAt(i).toString();return code;}

    void refreshLanguages(){
        if(disposed||loadingSettings||saving||worker!=null||!api())return;
        final TranslationService.Config submitted=config;
        try{submitted.validate();}catch(IllegalArgumentException e){message(e.getMessage());return;}
        final long revision=++generation;final TranslationService.Call task=new TranslationService.Call();call=task;
        message("正在读取 Google 支持的语言列表…");
        worker=new SwingWorker<List<TranslationService.Language>,Void>(){
            protected List<TranslationService.Language> doInBackground()throws Exception{return service.languages(submitted,task);}
            protected void done(){
                if(disposed||generation!=revision)return;worker=null;call=null;
                try{
                    List<TranslationService.Language> languages=get();
                    installLanguages(languages,code(source),code(target));
                    message("已更新 "+languages.size()+" 种语言 · 未发送待翻译原文");
                }catch(CancellationException e){message("已取消读取语言列表");}
                catch(Exception e){message("读取语言失败："+reason(e));}
                updateActions();
            }
        };
        worker.execute();updateActions();
    }

    void stopRequest(boolean notify){
        generation++;
        if(call!=null){call.cancel();call=null;}
        if(worker!=null){worker.cancel(true);worker=null;}
        if(notify){message("已取消当前翻译任务");updateActions();}
    }

    void clear(){
        stopRequest(false);input.setText("");output.setText("");detected="";service.clearCache();
        message("已清空原文、译文和本次运行中的翻译缓存");updateActions();
    }

    void swap(){
        String from=code(source),to=code(target);
        if(from.equals("auto"))from=detected;
        if(from.isEmpty())return;
        String translated=output.getText();
        if(translated.codePointCount(0,translated.length())>TranslationService.MAX_CHARACTERS){message("译文超过 20000 个字符，请分段复制到原文后再翻译");return;}
        loading=true;stopRequest(false);choose(source,to);choose(target,from);
        if(!translated.isEmpty()&&modes.getSelectedIndex()==0)input.setText(translated);
        output.setText("");detected="";loading=false;
        message("语言已交换，点击翻译开始下一次请求");updateActions();
    }

    void copy(boolean both){
        if(output.getText().isEmpty())return;
        copyText(both?"原文：\n"+input.getText()+"\n\n译文：\n"+output.getText():output.getText(),both?"已复制原文与译文":"已复制译文");
    }

    private void copyText(String text,String successMessage){
        if(text==null||text.isEmpty())return;
        try{clipboard.accept(text);message(successMessage);}
        catch(Exception e){message("复制失败，剪贴板暂不可用；可在译文中手动选择复制");}
    }

    String reason(Throwable error){
        while(error.getCause()!=null)error=error.getCause();
        String text=Objects.toString(error.getMessage(),"请求未完成");
        text=TranslationService.redact(text,config.key);
        text=TranslationService.redact(text,config.libreKey);
        return text.length()>400?text.substring(0,400)+"…":text;
    }

    void restore(){
        loadingSettings=true;
        settingsWorker=new SwingWorker<TranslationService.Config,Void>(){
            boolean savedRemember=true;
            protected TranslationService.Config doInBackground()throws Exception{
                TranslationSettings.Saved saved=store.load();
                savedRemember=saved.remember;
                String key=saved.encoded.isEmpty()?"":store.codec.unprotect(saved.encoded);
                String libreKey=saved.libreEncoded.isEmpty()?"":store.codec.unprotect(saved.libreEncoded);
                return new TranslationService.Config(key,saved.host,saved.port,TranslationService.Engine.byId(saved.engine),saved.libreUrl,libreKey,saved.myMemoryEmail);
            }
            protected void done(){
                if(disposed)return;loadingSettings=false;settingsWorker=null;
                try{
                    config=get();remember=savedRemember;
                    loading=true;selectEngine(config.engine);loading=false;
                    message("已恢复翻译引擎配置（默认："+engine().label+"）· 端内可直接翻译");
                }catch(Exception e){
                    message("读取翻译设置失败，已使用免 Key 免费翻译："+reason(e));
                }
                updateActions();
            }
        };
        settingsWorker.execute();
    }

    void openAiSettings(){
        LogAiPanel.openSettings(this,owner,aiSettings,this::message,()->{
            service.clearCache();
            updateActions();
        });
    }

    void settings(){
        if(disposed||loadingSettings||saving)return;
        if(settingsDialog!=null&&settingsDialog.isDisplayable()){settingsDialog.toFront();return;}
        lastSettingsForm=new SettingsForm();
        if(GraphicsEnvironment.isHeadless())return;
        settingsDialog=new JDialog(SwingUtilities.getWindowAncestor(this),"翻译引擎与连接设置",Dialog.ModalityType.MODELESS);
        settingsDialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        settingsDialog.add(lastSettingsForm);
        settingsDialog.setSize(680,620);
        settingsDialog.setMinimumSize(new Dimension(500,460));
        settingsDialog.setLocationRelativeTo(this);
        settingsDialog.getRootPane().registerKeyboardAction(e->settingsDialog.dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);
        settingsDialog.setVisible(true);
    }

    final class SettingsForm extends JPanel {
        final JComboBox<TranslationService.Engine> defaultEngine=new JComboBox<>(TranslationService.Engine.values());
        final JTextField myMemoryEmail=new JTextField(28);
        final JTextField libreUrl=new JTextField(32);
        final JPasswordField libreKey=new JPasswordField(24);
        final JPasswordField key=new JPasswordField(32);
        final JCheckBox rememberKey=new JCheckBox("在当前 Windows 账户下记住 Key（DPAPI 加密保存）",remember);
        final JComboBox<String> mode=new JComboBox<>(new String[]{"本机直连","HTTP 代理"});
        final JTextField host=new JTextField(22);
        final JSpinner port=new JSpinner(new SpinnerNumberModel(config.port,1,65535,1));
        final JLabel hint=ToolLayout.label("免 Key 免费引擎开箱即用；AI 翻译直接复用日志解析配置；原文与译文仅留存于内存",12,false);
        final JButton openAiBtn=ToolLayout.action("配置 AI 接口与 Key…",TranslationWorkspace.this::openAiSettings);
        final JButton save=ToolLayout.primary("保存设置",this::save);
        final JButton cancelForm=ToolLayout.action("取消",()->{if(settingsDialog!=null)settingsDialog.dispose();});

        SettingsForm(){
            super(new BorderLayout(8,8));setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
            if(!Platform.windows()){rememberKey.setSelected(false);rememberKey.setEnabled(false);rememberKey.setText("Mac 测试版：Key 仅在本次运行使用");}
            defaultEngine.setSelectedItem(engine());
            myMemoryEmail.setText(config.myMemoryEmail);
            myMemoryEmail.putClientProperty("JTextField.placeholderText","可选：填写邮箱可将 MyMemory 每日免费额度提升至 50000 字符");
            libreUrl.setText(config.libreUrl);
            libreKey.setText(config.libreKey);libreKey.setEchoChar('●');
            libreKey.putClientProperty("JTextField.placeholderText","本机 Docker 部署通常留空即可");
            key.setText(config.key);key.getAccessibleContext().setAccessibleName("Google Translation API Key");key.setEchoChar('●');
            host.setText(config.host.isEmpty()?"127.0.0.1":config.host);
            mode.setSelectedIndex(config.host.isEmpty()?0:1);

            JComponent fields=ToolLayout.form(
                ToolLayout.field("默认翻译引擎",defaultEngine),
                ToolLayout.field("MyMemory 提额邮箱（可选）",myMemoryEmail),
                ToolLayout.row(ToolLayout.note("AI 大模型翻译与日志「AI 解析」共用接口、模型与加密 Key："),openAiBtn),
                ToolLayout.field("本地 LibreTranslate 接口地址",libreUrl),
                ToolLayout.field("LibreTranslate API Key（可选）",libreKey),
                ToolLayout.field("Google Cloud API Key（可选）",key),
                rememberKey,
                ToolLayout.field("网络连接方式（自动绕过 localhost）",mode),
                ToolLayout.row(ToolLayout.field("HTTP 代理主机",host),ToolLayout.field("端口",port)),
                ToolLayout.note("凭据仅使用当前 Windows 账户 DPAPI 加密写入 translation-settings.json；翻译草稿、OCR 与缓存均不落盘。")
            );
            add(fields,BorderLayout.CENTER);
            JPanel bottom=new JPanel(new BorderLayout(0,4));
            bottom.add(ToolLayout.wrap(hint),BorderLayout.CENTER);
            bottom.add(ToolLayout.footer(ToolLayout.action("LibreTranslate 部署指南",()->owner.openLink("https://github.com/LibreTranslate/LibreTranslate")),save,cancelForm),BorderLayout.SOUTH);
            add(bottom,BorderLayout.SOUTH);
            mode.addActionListener(e->proxyEnabled());
            proxyEnabled();
        }
        void proxyEnabled(){host.setEnabled(mode.getSelectedIndex()==1);port.setEnabled(mode.getSelectedIndex()==1);}
        void save(){
            if(saving||disposed)return;
            char[] chars=key.getPassword();final String secret=new String(chars).trim();Arrays.fill(chars,'\0');
            char[] lchars=libreKey.getPassword();final String lsecret=new String(lchars).trim();Arrays.fill(lchars,'\0');
            final String proxy=mode.getSelectedIndex()==0?"":host.getText().trim();
            final int number=(Integer)port.getValue();
            final boolean keep=rememberKey.isSelected();
            final TranslationService.Engine nextEngine=(TranslationService.Engine)defaultEngine.getSelectedItem();
            final String nextLibreUrl=libreUrl.getText().trim().isEmpty()?TranslationService.DEFAULT_LIBRE_URL:libreUrl.getText().trim();
            final String nextEmail=myMemoryEmail.getText().trim();
            try{
                if(!secret.isEmpty())new TranslationService.Config(secret,proxy,number).validate();
                if(mode.getSelectedIndex()==1&&proxy.isEmpty())throw new IllegalArgumentException("请填写 HTTP 代理主机");
                new TranslationService.Config(secret,proxy,number,nextEngine,nextLibreUrl,lsecret,nextEmail).validateLibre();
                new TranslationService.Config(secret,proxy,number,nextEngine,nextLibreUrl,lsecret,nextEmail).validateMyMemory();
            }catch(IllegalArgumentException e){hint.setText(e.getMessage());return;}

            saving=true;setFormEnabled(false);stopRequest(false);hint.setText("正在保存翻译设置…");updateActions();
            settingsWorker=new SwingWorker<Void,Void>(){
                protected Void doInBackground()throws Exception{
                    store.save(secret,proxy,number,keep,nextEngine.id,nextLibreUrl,lsecret,nextEmail);
                    return null;
                }
                protected void done(){
                    if(disposed)return;saving=false;settingsWorker=null;setFormEnabled(true);proxyEnabled();
                    try{
                        get();
                        config=new TranslationService.Config(secret,proxy,number,nextEngine,nextLibreUrl,lsecret,nextEmail);
                        remember=keep;
                        loading=true;selectEngine(nextEngine);loading=false;
                        service.clearCache();output.setText("");detected="";
                        hint.setText("翻译设置已保存");
                        message("翻译设置已保存 · 当前引擎："+engine().label);
                        if(settingsDialog!=null)settingsDialog.dispose();
                    }catch(Exception e){hint.setText("保存失败："+reason(e));}
                    updateActions();
                }
            };
            settingsWorker.execute();
        }
        private void setFormEnabled(boolean on){
            defaultEngine.setEnabled(on);myMemoryEmail.setEnabled(on);libreUrl.setEnabled(on);libreKey.setEnabled(on);
            key.setEnabled(on);mode.setEnabled(on);rememberKey.setEnabled(on&&Platform.windows());
            host.setEnabled(on);port.setEnabled(on);save.setEnabled(on);cancelForm.setEnabled(on);openAiBtn.setEnabled(on);
        }
    }

    void close(){
        disposed=true;stopRequest(false);
        if(settingsWorker!=null)settingsWorker.cancel(true);
        if(settingsDialog!=null)settingsDialog.dispose();
        service.clearCache();
        config=new TranslationService.Config("","",7890);
        if(lastSettingsForm!=null){lastSettingsForm.key.setText("");lastSettingsForm.libreKey.setText("");}
    }
}
