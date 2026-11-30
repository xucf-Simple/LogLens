package com.loglens.desktop;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.io.*;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/** Manual translation workbench. Opening it or editing a draft never sends text. */
final class TranslationWorkspace extends JPanel {
    final Desktop owner;final TranslationService service;final TranslationSettings store;
    final JTextArea input=NetworkWorkspace.area(true),output=NetworkWorkspace.area(false);
    final JComboBox<String> method=new JComboBox<>(new String[]{"网页快捷翻译（免 Key）","官方 API（端内译文）"});
    final JComboBox<TranslationService.Language> source=new JComboBox<>(),target=new JComboBox<>();
    final JLabel feedback=ToolLayout.label("默认使用网页翻译，无需 API Key；点击后在浏览器查看译文",12,false),count=ToolLayout.label("0 / 20000 字符",12,false),connection=ToolLayout.label("网页快捷翻译 · 无需 API Key",12,false);
    final JButton translate=ToolLayout.primary("翻译",this::translate),cancel=ToolLayout.action("取消",()->stopRequest(true)),settings=ToolLayout.action("翻译设置",this::settings),refreshLanguages=ToolLayout.action("刷新语言",this::refreshLanguages),swap=ToolLayout.action("交换语言",this::swap),copy=ToolLayout.action("复制译文",()->copy(false)),copyBoth=ToolLayout.action("复制原文与译文",()->copy(true)),clear=ToolLayout.action("清空",this::clear);
    final JPanel result=new JPanel(new CardLayout());
    interface Browser {void open(URI uri)throws Exception;}
    Browser browser=uri->java.awt.Desktop.getDesktop().browse(uri);
    static final int MAX_WEB_URL=1800;
    Consumer<String> clipboard=text->Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text),null);
    TranslationService.Config config=new TranslationService.Config("","",7890);boolean remember=true,loading,loadingSettings,disposed,saving;long generation;String detected="";
    SwingWorker<?,Void> worker,settingsWorker;TranslationService.Call call;JDialog settingsDialog;SettingsForm lastSettingsForm;
    static final String[][] COMMON={{"zh-CN","中文（简体）"},{"zh-TW","中文（繁体）"},{"en","英语"},{"ja","日语"},{"ko","韩语"},{"fr","法语"},{"de","德语"},{"es","西班牙语"},{"pt","葡萄牙语"},{"ru","俄语"},{"ar","阿拉伯语"},{"hi","印地语"},{"id","印度尼西亚语"},{"vi","越南语"},{"th","泰语"},{"ms","马来语"},{"ta","泰米尔语"},{"te","泰卢固语"},{"bn","孟加拉语"},{"tr","土耳其语"},{"it","意大利语"}};
    TranslationWorkspace(Desktop owner){this(owner,new TranslationService(),TranslationSettings.local(),!owner.qa);}
    TranslationWorkspace(Desktop owner,TranslationService service,TranslationSettings store,boolean restore){
        super(new BorderLayout(0,10));this.owner=owner;this.service=service;this.store=store;setOpaque(false);setName("tool-page-translate");
        input.getAccessibleContext().setAccessibleName("翻译原文");output.getAccessibleContext().setAccessibleName("翻译结果");
        input.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,14));output.setFont(input.getFont());output.setLineWrap(true);input.setLineWrap(true);
        source.setPreferredSize(new Dimension(205,32));target.setPreferredSize(new Dimension(205,32));List<TranslationService.Language> common=new ArrayList<>();for(String[] lang:COMMON)common.add(new TranslationService.Language(lang[0],lang[1]));installLanguages(common,"auto","zh-CN");
        JPanel commands=ToolLayout.row(ToolLayout.label("从",12,false),source,swap,ToolLayout.label("到",12,false),target,translate,cancel,settings,refreshLanguages);
        JPanel heading=new JPanel(new BorderLayout(0,4));heading.setOpaque(false);heading.add(ToolLayout.row(ToolLayout.label("翻译方式",12,true),method,ToolLayout.note("Ctrl+Enter 开始翻译")),BorderLayout.NORTH);heading.add(commands);heading.add(ToolLayout.row(connection),BorderLayout.SOUTH);add(heading,BorderLayout.NORTH);
        JPanel original=ToolLayout.card("原文",ToolLayout.scrolling(input),ToolLayout.footer(count,clear));JPanel translated=ToolLayout.card("译文",ToolLayout.scrolling(output),ToolLayout.footer(copy,copyBoth));
        JTextArea guide=NetworkWorkspace.area(false);guide.setLineWrap(true);guide.setWrapStyleWord(true);guide.setFont(input.getFont());guide.setText("无需 API Key\n\n点击“打开网页翻译”，在默认浏览器中查看译文。短文本会随链接带入；长文本会完整复制到剪贴板。网页每次最多翻译 5000 字符，超过时请分段粘贴，或使用官方 API 模式。\n\n图片、文档、网站翻译\n\n可在谷歌翻译网页顶部切换，选择图片或文件，或输入网站地址。\n\n想在 LogLens 内看译文？\n\n上方切换为“官方 API”，再点击“API 设置”填写自己的 Google Cloud Translation Key。API 模式目前翻译文字，费用以 Google 账户实际用量为准。");guide.setCaretPosition(0);
        result.setOpaque(false);result.add(ToolLayout.card("网页快捷翻译",ToolLayout.scrolling(guide),ToolLayout.note("译文在浏览器中显示 · 使用浏览器的网络连接")),"web");result.add(translated,"api");add(ToolLayout.columns(original,result,.5));add(ToolLayout.wrap(feedback),BorderLayout.SOUTH);
        ToolLayout.watch(()->{if(!loading)invalidateResult();},input,source,target);
        method.addActionListener(e->invalidateResult());
        ((AbstractDocument)input.getDocument()).setDocumentFilter(new DocumentFilter(){public void insertString(FilterBypass f,int at,String text,AttributeSet a)throws BadLocationException{replace(f,at,0,text,a);}public void replace(FilterBypass f,int at,int length,String text,AttributeSet a)throws BadLocationException{if(f.getDocument().getLength()-length+(text==null?0:text.length())>TranslationService.MAX_CHARACTERS*2){message("输入过长，单次最多翻译 20000 个字符，请分段粘贴");return;}super.replace(f,at,length,text,a);}});
        input.getInputMap().put(KeyStroke.getKeyStroke("control ENTER"),"translate");input.getActionMap().put("translate",new AbstractAction(){public void actionPerformed(ActionEvent e){translate();}});
        if(restore&&Files.exists(store.file))restore();updateActions();
    }
    void message(String text){feedback.setText(text);feedback.setToolTipText(text);}
    String code(JComboBox<TranslationService.Language> box){Object item=box.getSelectedItem();return item instanceof TranslationService.Language?((TranslationService.Language)item).code:"";}
    void choose(JComboBox<TranslationService.Language> box,String code){for(int i=0;i<box.getItemCount();i++)if(box.getItemAt(i).code.equalsIgnoreCase(code)){box.setSelectedIndex(i);return;}if(TranslationService.language(code)){TranslationService.Language lang=new TranslationService.Language(code,code);box.addItem(lang);box.setSelectedItem(lang);}}
    void installLanguages(List<TranslationService.Language> languages,String from,String to){boolean before=loading;loading=true;source.removeAllItems();target.removeAllItems();source.addItem(new TranslationService.Language("auto","自动识别"));for(TranslationService.Language language:languages){source.addItem(language);target.addItem(language);}choose(source,from);choose(target,to);loading=before;}
    boolean api(){return method.getSelectedIndex()==1;}
    void invalidateResult(){stopRequest(false);output.setText("");detected="";message(api()?"点击翻译后发送原文至 Google Cloud · 原文和译文仅保留在本次运行中":"点击打开网页翻译后，在浏览器中查看译文 · 无需 API Key");updateActions();}
    void updateActions(){
        String text=input.getText();int size=text.codePointCount(0,text.length());count.setText(size+" / 20000 字符"+(!api()&&size>5000?" · 网页需分段":""));count.setForeground(size>TranslationService.MAX_CHARACTERS?Desktop.RED:ToolLayout.MUTED);
        boolean busy=worker!=null,ready=!disposed&&!loadingSettings&&!saving,api=api();translate.setText(api?"翻译":"打开网页翻译");translate.setEnabled(ready&&!busy&&(!api||!text.trim().isEmpty())&&size<=TranslationService.MAX_CHARACTERS);cancel.setEnabled(busy&&api);cancel.setVisible(api);refreshLanguages.setVisible(api);refreshLanguages.setEnabled(ready&&!busy&&!config.key.isEmpty());settings.setText("API 设置");settings.setEnabled(ready);method.setEnabled(ready);copy.setEnabled(!output.getText().isEmpty());copyBoth.setEnabled(copy.isEnabled());swap.setEnabled(ready&&!busy&&(!code(source).equals("auto")||!detected.isEmpty()));
        ((CardLayout)result.getLayout()).show(result,api?"api":"web");connection.setText(loadingSettings?"正在读取翻译设置…":!api?"网页快捷翻译 · 无需 API Key · 译文在浏览器中查看":config.key.isEmpty()?"尚未配置 API Key · 点击 API 设置":(config.host.isEmpty()?"Google Cloud Translation · 本机直连":"Google Cloud Translation · HTTP 代理 "+config.host+":"+config.port));connection.setForeground(ToolLayout.MUTED);
    }
    void takeSelection(String text){
        if(text==null||text.trim().isEmpty()){message("请先在日志中选中要翻译的文本");return;}if(text.codePointCount(0,text.length())>TranslationService.MAX_CHARACTERS){message("选中文本超过 20000 个字符，请缩小选择范围");return;}
        loading=true;stopRequest(false);input.setText(text);choose(source,"auto");output.setText("");detected="";loading=false;input.setCaretPosition(0);message(api()?"已带入选中的日志 · 点击翻译后发送至 Google Cloud":"已带入选中的日志 · 点击打开网页翻译后，在浏览器查看译文");updateActions();
    }
    void translate(){
        if(disposed||loadingSettings||saving||worker!=null)return;final String text=input.getText(),from=code(source),to=code(target);final TranslationService.Config submitted=config;
        if(!api()){openWeb(text,from,to);return;}
        try{TranslationService.validateText(text,from,to);submitted.validate();}catch(IllegalArgumentException e){message(e.getMessage());if(config.key.isEmpty())settings();return;}
        output.setText("");detected="";final long revision=++generation;final TranslationService.Call task=new TranslationService.Call();call=task;message("正在翻译 "+text.codePointCount(0,text.length())+" 个字符…");
        worker=new SwingWorker<TranslationService.Reply,Void>(){
            protected TranslationService.Reply doInBackground()throws Exception{return service.translate(text,from,to,submitted,task);}
            protected void done(){if(disposed||generation!=revision)return;worker=null;call=null;try{TranslationService.Reply result=get();output.setText(result.text);output.setCaretPosition(0);detected=result.detected;message((result.cached?"已使用本次运行中的缓存":"翻译完成")+(from.equals("auto")&&!detected.isEmpty()?" · 检测到 "+languageName(detected):"")+" · "+text.codePointCount(0,text.length())+" 个原文字符");}catch(CancellationException e){message("已取消翻译");}catch(Exception e){message("翻译失败："+reason(e));}updateActions();}
        };worker.execute();updateActions();
    }
    static String webUrl(String from,String to,String text){
        try{return "https://translate.google.com/?hl=zh-CN&sl="+URLEncoder.encode(from,"UTF-8")+"&tl="+URLEncoder.encode(to,"UTF-8")+"&op=translate"+(text.isEmpty()?"":"&text="+URLEncoder.encode(text,"UTF-8"));}catch(UnsupportedEncodingException e){throw new AssertionError(e);}
    }
    void openWeb(String text,String from,String to){
        try{if(!text.trim().isEmpty())TranslationService.validateText(text,from,to);}catch(IllegalArgumentException e){message(e.getMessage());return;}
        String link=webUrl(from,to,text);final boolean paste=link.length()>MAX_WEB_URL;
        if(paste){try{clipboard.accept(text);}catch(Exception e){message("剪贴板暂不可用，未打开网页；请稍后重试，原文仍保留在这里");return;}link=webUrl(from,to,"");}
        final boolean split=text.codePointCount(0,text.length())>5000;final URI uri=URI.create(link);final long revision=++generation;message(paste?"已复制完整原文，正在打开网页…":"正在打开谷歌翻译网页…");
        worker=new SwingWorker<Void,Void>(){protected Void doInBackground()throws Exception{browser.open(uri);return null;}protected void done(){if(disposed||generation!=revision)return;worker=null;try{get();message(paste?"已打开网页，完整原文已复制 · "+(split?"网页每次最多 5000 字符，请分段 Ctrl+V 粘贴，或切换官方 API":"请在网页按 Ctrl+V 粘贴翻译"):text.trim().isEmpty()?"已打开谷歌翻译网页，可切换文字、图片、文档或网站翻译":"已打开网页并带入原文 · 译文请在浏览器中查看");}catch(Exception e){message("打开浏览器失败，请手动访问 translate.google.com；原文仍保留"+(paste?"，也已复制到剪贴板":""));}updateActions();}};worker.execute();updateActions();
    }
    String languageName(String code){for(int i=0;i<source.getItemCount();i++)if(source.getItemAt(i).code.equalsIgnoreCase(code))return source.getItemAt(i).toString();return code;}
    void refreshLanguages(){
        if(disposed||loadingSettings||saving||worker!=null||!api())return;final TranslationService.Config submitted=config;try{submitted.validate();}catch(IllegalArgumentException e){message(e.getMessage());return;}
        final long revision=++generation;final TranslationService.Call task=new TranslationService.Call();call=task;message("正在读取 Google 支持的语言列表…");
        worker=new SwingWorker<List<TranslationService.Language>,Void>(){protected List<TranslationService.Language> doInBackground()throws Exception{return service.languages(submitted,task);}protected void done(){if(disposed||generation!=revision)return;worker=null;call=null;try{List<TranslationService.Language> languages=get();installLanguages(languages,code(source),code(target));message("已更新 "+languages.size()+" 种语言 · 未发送待翻译原文");}catch(CancellationException e){message("已取消读取语言列表");}catch(Exception e){message("读取语言失败："+reason(e));}updateActions();}};worker.execute();updateActions();
    }
    void stopRequest(boolean notify){generation++;if(call!=null){call.cancel();call=null;}if(worker!=null){worker.cancel(true);worker=null;}if(notify){message("已取消等待；已发送的请求可能已被 Google 处理");updateActions();}}
    void clear(){stopRequest(false);input.setText("");output.setText("");detected="";service.clearCache();message("已清空原文、译文和本次运行中的翻译缓存");updateActions();}
    void swap(){String from=code(source),to=code(target);if(from.equals("auto"))from=detected;if(from.isEmpty())return;String translated=output.getText();if(translated.codePointCount(0,translated.length())>TranslationService.MAX_CHARACTERS){message("译文超过 20000 个字符，请分段复制到原文后再翻译");return;}loading=true;stopRequest(false);choose(source,to);choose(target,from);if(!translated.isEmpty())input.setText(translated);output.setText("");detected="";loading=false;message("语言已交换，点击翻译开始下一次请求");updateActions();}
    void copy(boolean both){if(output.getText().isEmpty())return;try{clipboard.accept(both?"原文：\n"+input.getText()+"\n\n译文：\n"+output.getText():output.getText());message(both?"已复制原文与译文":"已复制译文");}catch(Exception e){message("复制失败，剪贴板暂不可用；可在译文中手动选择复制");}}
    String reason(Throwable error){while(error.getCause()!=null)error=error.getCause();String text=Objects.toString(error.getMessage(),"请求未完成");if(!config.key.isEmpty())text=text.replace(config.key,"[Key 已隐藏]");return text.length()>400?text.substring(0,400)+"…":text;}
    void restore(){loadingSettings=true;settingsWorker=new SwingWorker<String[],Void>(){protected String[] doInBackground()throws Exception{TranslationSettings.Saved saved=store.load();String key=saved.encoded.isEmpty()?"":store.codec.unprotect(saved.encoded);return new String[]{key,saved.host,Integer.toString(saved.port),Boolean.toString(saved.remember)};}protected void done(){if(disposed)return;loadingSettings=false;settingsWorker=null;try{String[] data=get();config=new TranslationService.Config(data[0],data[1],Integer.parseInt(data[2]));remember=Boolean.parseBoolean(data[3]);message("网页翻译已就绪，无需 Key"+(config.key.isEmpty()?"；如需端内译文，可切换官方 API 并配置 Key":"；已恢复 API Key，可切换官方 API 在端内翻译"));}catch(Exception e){message("读取 API 设置失败，可继续使用网页翻译："+reason(e));}updateActions();}};settingsWorker.execute();}
    void settings(){
        if(disposed||loadingSettings||saving)return;if(settingsDialog!=null&&settingsDialog.isDisplayable()){settingsDialog.toFront();return;}lastSettingsForm=new SettingsForm();if(GraphicsEnvironment.isHeadless())return;
        settingsDialog=new JDialog(SwingUtilities.getWindowAncestor(this),"Google 翻译设置",Dialog.ModalityType.MODELESS);settingsDialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);settingsDialog.add(lastSettingsForm);settingsDialog.setSize(650,500);settingsDialog.setMinimumSize(new Dimension(450,400));settingsDialog.setLocationRelativeTo(this);settingsDialog.setVisible(true);
    }
    final class SettingsForm extends JPanel {
        final JPasswordField key=new JPasswordField(32);final JCheckBox rememberKey=new JCheckBox("在当前 Windows 账户下记住 Key（加密保存）",remember);
        final JComboBox<String> mode=new JComboBox<>(new String[]{"本机直连","HTTP 代理"});final JTextField host=new JTextField(22);final JSpinner port=new JSpinner(new SpinnerNumberModel(config.port,1,65535,1));
        final JLabel hint=ToolLayout.label("Key 仅用于访问 Google Cloud Translation Basic v2",12,false);
        final JButton save=ToolLayout.primary("保存设置",this::save),cancelForm=ToolLayout.action("取消",()->{if(settingsDialog!=null)settingsDialog.dispose();});
        SettingsForm(){super(new BorderLayout(8,8));setBorder(BorderFactory.createEmptyBorder(12,12,12,12));if(!Platform.windows()){rememberKey.setSelected(false);rememberKey.setEnabled(false);rememberKey.setText("Mac 测试版：Key 仅在本次运行使用");}key.setText(config.key);key.getAccessibleContext().setAccessibleName("Google Translation API Key");key.setEchoChar('●');host.setText(config.host.isEmpty()?"127.0.0.1":config.host);mode.setSelectedIndex(config.host.isEmpty()?0:1);
            JComponent fields=ToolLayout.form(ToolLayout.note("网页翻译无需配置。仅在端内看译文时：创建 Google Cloud 项目，启用 Cloud Translation API 和结算，再创建 API Key。"),ToolLayout.field("Google API Key",key),rememberKey,ToolLayout.field("连接方式",mode),ToolLayout.row(ToolLayout.field("HTTP 代理主机",host),ToolLayout.field("端口",port)),ToolLayout.note("连接设置仅用于官方 API；网页使用浏览器自身网络连接。原文、译文与缓存仅保留在内存中。"));add(fields);JPanel bottom=new JPanel(new BorderLayout());bottom.add(ToolLayout.wrap(hint));bottom.add(ToolLayout.footer(ToolLayout.action("官方开通说明",()->owner.openLink("https://docs.cloud.google.com/translate/docs/setup")),save,cancelForm),BorderLayout.SOUTH);add(bottom,BorderLayout.SOUTH);mode.addActionListener(e->proxyEnabled());proxyEnabled();}
        void proxyEnabled(){host.setEnabled(mode.getSelectedIndex()==1);port.setEnabled(mode.getSelectedIndex()==1);}
        void save(){
            if(saving||disposed)return;char[] chars=key.getPassword();final String secret=new String(chars).trim();Arrays.fill(chars,'\0');final String proxy=mode.getSelectedIndex()==0?"":host.getText().trim();final int number=(Integer)port.getValue();final boolean keep=rememberKey.isSelected();
            try{if(!secret.isEmpty())new TranslationService.Config(secret,proxy,number).validate();if(mode.getSelectedIndex()==1&&proxy.isEmpty())throw new IllegalArgumentException("请填写 HTTP 代理主机");}catch(IllegalArgumentException e){hint.setText(e.getMessage());return;}
            saving=true;save.setEnabled(false);cancelForm.setEnabled(false);key.setEnabled(false);mode.setEnabled(false);rememberKey.setEnabled(false);host.setEnabled(false);port.setEnabled(false);stopRequest(false);hint.setText("正在保存翻译设置…");updateActions();
            settingsWorker=new SwingWorker<Void,Void>(){protected Void doInBackground()throws Exception{store.save(secret,proxy,number,keep);return null;}protected void done(){if(disposed)return;saving=false;settingsWorker=null;save.setEnabled(true);cancelForm.setEnabled(true);key.setEnabled(true);mode.setEnabled(true);rememberKey.setEnabled(Platform.windows());proxyEnabled();try{get();config=new TranslationService.Config(secret,proxy,number);remember=keep;service.clearCache();output.setText("");detected="";hint.setText("翻译设置已保存");message(!api()?"API 设置已保存 · 当前仍使用免 Key 网页翻译":secret.isEmpty()?"设置已保存 · 请填写 API Key 后翻译":"翻译设置已保存 · 点击翻译发送原文");if(settingsDialog!=null)settingsDialog.dispose();}catch(Exception e){hint.setText("保存失败："+reason(e));}updateActions();}};settingsWorker.execute();
        }
    }
    void close(){disposed=true;stopRequest(false);if(settingsWorker!=null)settingsWorker.cancel(true);if(settingsDialog!=null)settingsDialog.dispose();service.clearCache();config=new TranslationService.Config("","",7890);if(lastSettingsForm!=null)lastSettingsForm.key.setText("");}
}
