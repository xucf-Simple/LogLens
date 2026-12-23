package com.loglens.desktop;

import com.loglens.core.Json;
import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.*;
import javax.imageio.ImageIO;

/** Multi-engine loopback fixtures; no real internet request or user credential. */
public final class TranslationTest {
    static int checks;static Desktop desktop;static NetworkWorkspace network;static TranslationWorkspace view;
    static final String KEY="AIza_fixture_translation_key_1234567890";
    static final String LIBRE_KEY="libre_secret_token_987654";
    static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    interface Throwing {void run()throws Exception;}
    static void fails(Throwing task,String expected)throws Exception{try{task.run();throw new AssertionError("expected failure: "+expected);}catch(IOException|IllegalArgumentException e){check(e.getMessage().contains(expected),"actionable error ("+expected+"): "+e.getMessage());}}
    static void edt(Runnable task)throws Exception{SwingUtilities.invokeAndWait(task);}
    static String decode(String text){try{return URLDecoder.decode(text,"UTF-8");}catch(UnsupportedEncodingException e){throw new AssertionError(e);}}
    static void settle()throws Exception{long until=System.currentTimeMillis()+15000;while(System.currentTimeMillis()<until){boolean[] idle={false};edt(()->idle[0]=view.worker==null&&view.settingsWorker==null);if(idle[0]){edt(()->{});return;}Thread.sleep(20);}throw new AssertionError("translation worker did not finish");}
    static boolean visible(Component c){Rectangle r=SwingUtilities.convertRectangle(c.getParent(),c.getBounds(),desktop.root);return c.isVisible()&&r.width>0&&r.height>0&&new Rectangle(0,0,desktop.root.getWidth(),desktop.root.getHeight()).contains(r);}

    static Map<String,String> parseQuery(String target){
        Map<String,String> out=new LinkedHashMap<>();
        int q=target.indexOf('?');if(q<0)return out;
        for(String pair:target.substring(q+1).split("&")){
            int eq=pair.indexOf('=');
            if(eq>0)out.put(decode(pair.substring(0,eq)),decode(pair.substring(eq+1)));
        }
        return out;
    }

    static final class Server implements AutoCloseable {
        final ServerSocket socket=new ServerSocket(0,32,InetAddress.getByName("127.0.0.1"));final AtomicInteger count=new AtomicInteger();volatile String headers="",body="",request="";
        volatile CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1);volatile boolean closed;
        Server()throws IOException{Thread accept=new Thread(()->{while(!closed)try{Socket client=socket.accept();Thread worker=new Thread(()->serve(client));worker.setDaemon(true);worker.start();}catch(IOException e){if(!closed)throw new RuntimeException(e);}},"translation-fixture");accept.setDaemon(true);accept.start();}
        String base(){return "http://127.0.0.1:"+socket.getLocalPort();}
        String endpoint(){return base()+"/v2";}
        String myMemoryEndpoint(){return base()+"/mymemory";}
        String libreEndpoint(){return base()+"/libre";}
        String aiEndpoint(){return base()+"/ai";}
        String webEndpoint(){return base()+"/web";}

        void serve(Socket client){try(Socket connection=client){connection.setSoTimeout(5000);InputStream in=connection.getInputStream();ByteArrayOutputStream head=new ByteArrayOutputStream();int value;while((value=in.read())!=-1){head.write(value);byte[] raw=head.toByteArray();int n=raw.length;if(n>=4&&raw[n-4]==13&&raw[n-3]==10&&raw[n-2]==13&&raw[n-1]==10)break;if(n>16000)throw new IOException("headers too large");}headers=new String(head.toByteArray(),StandardCharsets.UTF_8);request=headers.split("\r\n",2)[0];int length=0;for(String line:headers.split("\r\n"))if(line.toLowerCase(Locale.ROOT).startsWith("content-length:"))length=Integer.parseInt(line.substring(line.indexOf(':')+1).trim());byte[] bytes=new byte[length];int at=0,n;while(at<length&&(n=in.read(bytes,at,length-at))>0)at+=n;body=new String(bytes,StandardCharsets.UTF_8);count.incrementAndGet();
            String[] parts=request.split(" ");String path=parts.length>1?parts[1]:"/";
            int status=200;String contentType="application/json; charset=utf-8";String response;String extraHeader="";
            if(path.startsWith("/mymemory")){
                Map<String,String> qp=parseQuery(path);
                String q=Objects.toString(qp.get("q"),"");
                if(q.equals("quota-limit"))response=Json.write(WorkspaceState.map("responseStatus",429,"quotaFinished",true,"responseDetails","Quota exceeded","responseData",WorkspaceState.map("translatedText","MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS")));
                else if(q.equals("warning-limit"))response=Json.write(WorkspaceState.map("responseStatus",200,"quotaFinished",false,"responseData",WorkspaceState.map("translatedText","MYMEMORY WARNING: DAILY LIMIT")));
                else response=Json.write(WorkspaceState.map("responseStatus",200,"quotaFinished",false,"responseData",WorkspaceState.map("translatedText","免费译文："+q)));
            }else if(path.startsWith("/libre")){
                Map<?,?> data=(Map<?,?>)Json.read(body);
                String q=Objects.toString(data.get("q"),"");
                if(q.equals("libre-err")){status=403;response=Json.write(WorkspaceState.map("error","Invalid key "+LIBRE_KEY));}
                else response=Json.write(WorkspaceState.map("translatedText","离线译文["+data.get("source")+"->"+data.get("target")+"]:"+q,"detectedLanguage",WorkspaceState.map("language","en","confidence",98)));
            }else if(path.startsWith("/ai")){
                Map<?,?> data=(Map<?,?>)Json.read(body);
                List<?> msgs=(List<?>)data.get("messages");
                String userText=Objects.toString(((Map<?,?>)msgs.get(msgs.size()-1)).get("content"),"");
                int idx=userText.indexOf("\n\n");
                String payload=idx>=0?userText.substring(idx+2):userText;
                response=Json.write(WorkspaceState.map("choices",Collections.singletonList(WorkspaceState.map("message",WorkspaceState.map("content","AI译文："+payload)))));
            }else if(path.startsWith("/web-redirect")){
                status=302;contentType="text/html; charset=utf-8";response="";extraHeader="Location: "+webEndpoint()+"\r\n";
            }else if(path.startsWith("/web")){
                contentType="text/html; charset=utf-8";
                response="<!doctype html><html><head><title>LogLens Guide &amp; Docs</title><style>body{color:red}</style><script>alert('hidden')</script></head>"
                    +"<body><nav>Menu Home</nav><article><h1>Welcome to LogLens</h1>"
                    +"<p>LogLens inspects Android &amp; iOS logs cleanly with zero setup.</p>"
                    +"<p>Built-in translation works directly inside the desktop workspace for text, OCR images, documents, and web articles.</p>"
                    +"</article><footer>Copyright 2026</footer></body></html>";
            }else{
                String text="";Map<?,?> data=Collections.emptyMap();if(!body.isEmpty()){data=(Map<?,?>)Json.read(body);text=Objects.toString(data.get("q"),"");}
                if(request.contains("/languages"))response=Json.write(WorkspaceState.map("data",WorkspaceState.map("languages",Arrays.asList(WorkspaceState.map("language","en","name","英语"),WorkspaceState.map("language","zh-CN","name","中文（简体）"),WorkspaceState.map("language","ja","name","日语"),WorkspaceState.map("language","sw","name","斯瓦希里语")))));
                else if(text.equals("denied")){status=403;response=Json.write(WorkspaceState.map("error",WorkspaceState.map("message","Permission denied for "+KEY)));}
                else if(text.equals("quota")){status=429;response=Json.write(WorkspaceState.map("error",WorkspaceState.map("message","Rate exceeded")));}
                else if(text.equals("redirect")){status=302;response="";extraHeader="Location: "+endpoint()+"/redirected\r\n";}
                else if(text.equals("badJSON"))response="not JSON";
                else if(text.equals("huge"))response=String.join("",Collections.nCopies(TranslationService.MAX_RESPONSE+1,"x"));
                else {if(text.startsWith("hold")){started.countDown();release.await(6,TimeUnit.SECONDS);}Map<String,Object> result=WorkspaceState.map("translatedText",text.equals("entities")?"中文 &amp; &lt;tag&gt; &#39; &#x1F600; &amp;lt;":"译文："+text);if(!data.containsKey("source"))result.put("detectedSourceLanguage","en");response=Json.write(WorkspaceState.map("data",WorkspaceState.map("translations",Collections.singletonList(result))));}
            }
            byte[] output=response.getBytes(StandardCharsets.UTF_8);OutputStream stream=connection.getOutputStream();
            stream.write(("HTTP/1.1 "+status+" Fixture\r\nContent-Type: "+contentType+"\r\nContent-Length: "+output.length+"\r\n"+extraHeader+"Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            stream.write(output);stream.flush();
        }catch(Exception ignored){}}
        void held(){started=new CountDownLatch(1);release=new CountDownLatch(1);}
        public void close()throws IOException{closed=true;release.countDown();socket.close();}
    }

    static byte[] buildSampleDocx(String... paragraphs)throws IOException{
        StringBuilder xml=new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>");
        for(String p:paragraphs)xml.append("<w:p><w:r><w:t>").append(p).append("</w:t></w:r></w:p>");
        xml.append("</w:body></w:document>");
        ByteArrayOutputStream baos=new ByteArrayOutputStream();
        try(ZipOutputStream zout=new ZipOutputStream(baos)){
            zout.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zout.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"></Types>".getBytes(StandardCharsets.UTF_8));
            zout.closeEntry();
            zout.putNextEntry(new ZipEntry("word/document.xml"));
            zout.write(xml.toString().getBytes(StandardCharsets.UTF_8));
            zout.closeEntry();
        }
        return baos.toByteArray();
    }

    static void snap(Path file)throws Exception{
        BufferedImage image=new BufferedImage(desktop.root.getWidth(),desktop.root.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics=image.createGraphics();desktop.root.paint(graphics);graphics.dispose();
        ImageIO.write(image,"png",file.toFile());
    }

    public static void main(String[] args){try(Server server=new Server()){
        Path out=Paths.get(args[0]).toAbsolutePath(),helper=Paths.get(args[1]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());

        // 1. Windows DPAPI & settings persistence
        TranslationSettings.WindowsCodec codec=new TranslationSettings.WindowsCodec(helper);String encrypted=codec.protect(KEY);check(!encrypted.contains(KEY)&&codec.unprotect(encrypted).equals(KEY),"actual Windows current-user credential encryption round trip");fails(()->codec.unprotect("corrupt-cipher"),"当前 Windows 账户");
        TranslationSettings store=new TranslationSettings(out.resolve("translation-settings.json"),codec);
        store.save(KEY,"127.0.0.1",7890,true,"libre",server.libreEndpoint(),LIBRE_KEY,"dev@example.com");
        String saved=new String(Files.readAllBytes(store.file),StandardCharsets.UTF_8);
        check(!saved.contains(KEY)&&!saved.contains(LIBRE_KEY)&&!saved.contains("原文"),"only encrypted Keys and connection settings persist");
        TranslationSettings.Saved loaded=store.load();
        check(codec.unprotect(loaded.encoded).equals(KEY)&&codec.unprotect(loaded.libreEncoded).equals(LIBRE_KEY)&&loaded.host.equals("127.0.0.1")&&loaded.port==7890&&loaded.engine.equals("libre")&&loaded.libreUrl.equals(server.libreEndpoint())&&loaded.myMemoryEmail.equals("dev@example.com"),"restart restores encrypted multi-engine settings");
        store.save(KEY,"",7890,false);check(store.load().encoded.isEmpty()&&!new String(Files.readAllBytes(store.file),StandardCharsets.UTF_8).contains(KEY),"session-only Key is never persisted");
        byte[] good=Files.readAllBytes(store.file);Files.write(store.file,"{bad".getBytes(StandardCharsets.UTF_8));fails(store::load,"设置文件无效");check(Arrays.equals(Files.readAllBytes(store.file),"{bad".getBytes(StandardCharsets.UTF_8)),"bad settings retained rather than reset automatically");Files.write(store.file,good);

        // 2. Google Cloud API engine checks
        TranslationService service=new TranslationService(new TranslationService.HttpTransport(server.endpoint(),1000,1000));
        service.myMemoryEndpoint=server.myMemoryEndpoint();
        service.httpConnectTimeout=1000;service.httpReadTimeout=1500;
        TranslationService.Config config=new TranslationService.Config(KEY,"",7890,TranslationService.Engine.FREE,server.libreEndpoint(),LIBRE_KEY,"dev@example.com");
        String raw="Fatal exception <tag> & \"quote\"\n中文 😀  ";
        TranslationService.Reply result=service.translate(raw,"auto","zh-CN",config,new TranslationService.Call());Map<?,?> sent=(Map<?,?>)Json.read(server.body);
        check(sent.get("q").equals(raw)&&sent.get("format").equals("text")&&sent.get("model").equals("nmt")&&sent.get("target").equals("zh-CN")&&!sent.containsKey("source"),"exact UTF-8 source, plain text NMT and automatic detection request");
        check(server.headers.toLowerCase(Locale.ROOT).contains("x-goog-api-key: "+KEY.toLowerCase(Locale.ROOT))&&!server.request.contains(KEY)&&!server.body.contains(KEY),"Key sent only in authentication header");check(result.text.equals("译文："+raw)&&result.detected.equals("en")&&!result.cached,"normal REST response and detected language");
        int before=server.count.get();check(service.translate(raw,"auto","zh-CN",config,new TranslationService.Call()).cached&&server.count.get()==before,"repeated text uses bounded memory cache without another request");
        service.translate(raw,"en","ja",config,new TranslationService.Call());check(((Map<?,?>)Json.read(server.body)).get("source").equals("en")&&server.count.get()==before+1,"explicit source and language pair have independent cache");
        check(service.translate("entities","auto","zh-CN",config,new TranslationService.Call()).text.equals("中文 & <tag> ' 😀 &lt;"),"HTML entities decoded once while literal text survives");
        List<TranslationService.Language> languages=service.languages(config,new TranslationService.Call());check(languages.size()==4&&languages.get(3).code.equals("sw")&&server.request.startsWith("GET ")&&server.body.isEmpty(),"official language-list shape, Chinese names and no source text");
        fails(()->service.translate("denied","auto","zh-CN",config,new TranslationService.Call()),"API Key");try{service.translate("denied","auto","zh-CN",config,new TranslationService.Call());throw new AssertionError();}catch(IOException e){check(!e.getMessage().contains(KEY)&&e.getMessage().contains("[Key 已隐藏]"),"credential redaction even if remote error echoes Key");}
        before=server.count.get();fails(()->service.translate("quota","auto","zh-CN",config,new TranslationService.Call()),"配额");check(server.count.get()==before+1,"no automatic retry or duplicate billed requests");
        fails(()->service.translate("badJSON","auto","zh-CN",config,new TranslationService.Call()),"返回内容无效");before=server.count.get();fails(()->service.translate("redirect","auto","zh-CN",config,new TranslationService.Call()),"重定向");check(server.count.get()==before+1,"redirect never forwards authentication credentials");fails(()->service.translate("huge","auto","zh-CN",config,new TranslationService.Call()),"响应过大");
        before=server.count.get();fails(()->service.translate("x","en","en",config,new TranslationService.Call()),"相同");fails(()->service.translate("x","auto","zh-CN",new TranslationService.Config("","",0),new TranslationService.Call()),"填写");fails(()->service.translate("x","auto","zh-CN",new TranslationService.Config(KEY+"\r\nBad","",0),new TranslationService.Call()),"格式");fails(()->service.translate(String.join("",Collections.nCopies(20001,"x")),"auto","zh-CN",config,new TranslationService.Call()),"20000");check(server.count.get()==before,"local invalid inputs send nothing");
        TranslationService proxy=new TranslationService(new TranslationService.HttpTransport("http://translation-fixture.invalid/v2",1000,1000));check(proxy.translate("proxy","auto","zh-CN",new TranslationService.Config(KEY,"127.0.0.1",server.socket.getLocalPort()),new TranslationService.Call()).text.equals("译文：proxy")&&server.request.contains("http://translation-fixture.invalid/v2"),"custom HTTP proxy routes only the translation request");
        TranslationService cheap=new TranslationService((method,path,body,c,call)->Json.write(WorkspaceState.map("data",WorkspaceState.map("translations",Collections.singletonList(WorkspaceState.map("translatedText",body.get("q")))))));
        for(int i=0;i<80;i++)cheap.translate("cache "+i,"en","zh-CN",config,new TranslationService.Call());check(cheap.cache.size()==64&&cheap.cacheBytes<=TranslationService.CACHE_BYTES,"cache evicts old entries at both bounded limits");check(cheap.translate(String.join("",Collections.nCopies(20000,"😀")),"auto","zh-CN",config,new TranslationService.Call()).text.length()==40000,"character limit counts supplementary Unicode as one character");
        server.held();TranslationService quickTimeout=new TranslationService(new TranslationService.HttpTransport(server.endpoint(),1000,150));fails(()->quickTimeout.translate("hold-timeout","auto","zh-CN",config,new TranslationService.Call()),"超时");server.release.countDown();

        // 3. Free MyMemory engine (auto-detect, chunking >420B, quota warnings, cache)
        TranslationService.Reply freeReply=service.translate(TranslationService.Engine.FREE,"Connection reset by peer","auto","zh-CN",config,null,new TranslationService.Call());
        check(freeReply.text.equals("免费译文：Connection reset by peer")&&freeReply.detected.equals("en")&&!freeReply.cached,"MyMemory free in-app translation works with auto-detect");
        int freeBefore=server.count.get();
        check(service.translate(TranslationService.Engine.FREE,"Connection reset by peer","auto","zh-CN",config,null,new TranslationService.Call()).cached&&server.count.get()==freeBefore,"MyMemory free engine uses cache");
        String longEn=String.join(". ",Collections.nCopies(30,"Network socket timeout while waiting for response"));
        int chunkStart=server.count.get();
        TranslationService.Reply chunked=service.translate(TranslationService.Engine.FREE,longEn,"en","zh-CN",config,null,new TranslationService.Call());
        check(server.count.get()-chunkStart>=3&&chunked.text.contains("免费译文："),"MyMemory automatically splits long input into UTF-8 bounded chunks");
        fails(()->service.translate(TranslationService.Engine.FREE,"quota-limit","en","zh-CN",config,null,new TranslationService.Call()),"免费额度");
        fails(()->service.translate(TranslationService.Engine.FREE,"warning-limit","en","zh-CN",config,null,new TranslationService.Call()),"每日限额");

        // 4. Local LibreTranslate engine (code mapping, loopback proxy bypass, key redaction)
        TranslationService.Config libreWithProxy=new TranslationService.Config("","127.0.0.1",1,TranslationService.Engine.LIBRE,server.libreEndpoint(),LIBRE_KEY,"");
        TranslationService.Reply libreReply=service.translate(TranslationService.Engine.LIBRE,"Hello offline","auto","zh-CN",libreWithProxy,null,new TranslationService.Call());
        check(libreReply.text.equals("离线译文[auto->zh]:Hello offline")&&libreReply.detected.equals("en"),"LibreTranslate maps zh-CN->zh and bypasses HTTP proxy for localhost");
        try{service.translate(TranslationService.Engine.LIBRE,"libre-err","en","zh-CN",libreWithProxy,null,new TranslationService.Call());throw new AssertionError();}
        catch(IOException e){check(!e.getMessage().contains(LIBRE_KEY)&&e.getMessage().contains("[Key 已隐藏]"),"LibreTranslate redacts API key in errors");}

        // 5. AI Translation engine reusing LogAiService
        LogAiService fixtureAi=new LogAiService(new URL(server.aiEndpoint()));
        fixtureAi.saveKey("sk_fixture_ai_key_12345678",false);
        TranslationService.Reply aiReply=service.translate(TranslationService.Engine.AI,"NullPointerException at Main.java","auto","zh-CN",config,fixtureAi,new TranslationService.Call());
        check(aiReply.text.equals("AI译文：NullPointerException at Main.java"),"AI translation engine reuses LogAiService cleanly");

        // 6. Structure-preserving document translation (.json, .xml, .md, .docx) + XXE blocking
        TranslationExtras.DocumentModel jsonDoc=TranslationExtras.parseDocument("sample.json",
            "{\"appName\":\"LogLens Studio\",\"url\":\"https://example.com\",\"count\":42,\"messages\":[\"Connection lost\",\"Retry now\"]}".getBytes(StandardCharsets.UTF_8));
        check(jsonDoc.segments.size()==3,"JSON parser skips numbers & URLs and collects only translatable text values");
        TranslationExtras.translateDocument(jsonDoc,service,TranslationService.Engine.FREE,"en","zh-CN",config,null,new TranslationService.Call(),null);
        String rebuiltJson=jsonDoc.rebuildText();
        Map<?,?> parsedJson=(Map<?,?>)Json.read(rebuiltJson);
        check(parsedJson.get("url").equals("https://example.com")&&((Number)parsedJson.get("count")).intValue()==42&&parsedJson.get("appName").toString().contains("免费译文："),"JSON export preserves keys, URLs, and numeric types");

        String androidXml="<?xml version=\"1.0\" encoding=\"utf-8\"?><resources><string name=\"app\" translatable=\"false\">LogLens</string><string name=\"greet\">Hello %1$s, count %d\\nDone</string></resources>";
        TranslationExtras.DocumentModel xmlDoc=TranslationExtras.parseDocument("strings.xml",androidXml.getBytes(StandardCharsets.UTF_8));
        check(xmlDoc.segments.size()==1&&xmlDoc.segments.get(0).key.equals("string[@name=greet]"),"Android strings.xml skips translatable=false");
        TranslationExtras.translateDocument(xmlDoc,service,TranslationService.Engine.FREE,"en","zh-CN",config,null,new TranslationService.Call(),null);
        String rebuiltXml=xmlDoc.rebuildText();
        check(rebuiltXml.contains("translatable=\"false\">LogLens<")&&rebuiltXml.contains("%1$s")&&rebuiltXml.contains("%d")&&rebuiltXml.contains("\\n"),"Android strings.xml preserves attributes and format placeholders");
        fails(()->TranslationExtras.parseDocument("xxe.xml","<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><resources><string name=\"a\">&xxe;</string></resources>".getBytes(StandardCharsets.UTF_8)),"XML 解析失败");

        String md="# Title\n\n```java\nint count = 1;\n```\n\n- First bullet";
        TranslationExtras.DocumentModel mdDoc=TranslationExtras.parseDocument("readme.md",md.getBytes(StandardCharsets.UTF_8));
        TranslationExtras.translateDocument(mdDoc,service,TranslationService.Engine.FREE,"en","zh-CN",config,null,new TranslationService.Call(),null);
        String rebuiltMd=mdDoc.rebuildText();
        check(rebuiltMd.contains("```java\nint count = 1;\n```")&&rebuiltMd.contains("# 免费译文：Title")&&rebuiltMd.contains("- 免费译文：First bullet"),"Markdown preserves fenced code blocks and prefixes");

        byte[] sampleDocx=buildSampleDocx("Hello Word","Second paragraph");
        TranslationExtras.DocumentModel docxDoc=TranslationExtras.parseDocument("notes.docx",sampleDocx);
        check(docxDoc.segments.size()==2,"DOCX parser extracts paragraphs");
        TranslationExtras.translateDocument(docxDoc,service,TranslationService.Engine.FREE,"en","zh-CN",config,null,new TranslationService.Call(),null);
        Path exportedDocx=out.resolve("translated.docx");
        docxDoc.exportTo(exportedDocx);
        TranslationExtras.DocumentModel reReadDocx=TranslationExtras.parseDocument(exportedDocx);
        check(reReadDocx.segments.size()==2&&reReadDocx.segments.get(0).source.equals("免费译文：Hello Word"),"exported DOCX preserves structure and translated text");

        // 7. Webpage extractor (safe redirects, script/style/nav stripping, HTML entities)
        TranslationExtras.WebArticle article=TranslationExtras.fetchWebpage(server.base()+"/web-redirect","",7890,new TranslationService.Call());
        check(article.title.equals("LogLens Guide & Docs")&&article.text.contains("Welcome to LogLens")&&!article.text.contains("alert")&&!article.text.contains("Menu Home"),"webpage extractor follows safe redirect, decodes entities, strips scripts/nav");
        fails(()->TranslationExtras.normalizeWebUrl("file:///C:/Windows/win.ini"),"网页地址无效");

        // 8. Windows OCR normalization & smoke check
        check(TranslationExtras.normalizeOcrLine("连 接 超 时 测 试 2026").equals("连接超时测试 2026"),"OCR CJK gap normalization keeps spacing clean");
        check(TranslationExtras.normalizeOcrLine("Hello LogLens OCR").equals("Hello LogLens OCR"),"OCR normalization preserves English word spaces");
        if(Platform.windows()){
            BufferedImage ocrImg=new BufferedImage(600,150,BufferedImage.TYPE_INT_RGB);
            Graphics2D g=ocrImg.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,600,150);
            g.setColor(Color.BLACK);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(new Font("Microsoft YaHei",Font.PLAIN,36));g.drawString("连接超时测试 2026",30,90);g.dispose();
            try{
                String ocrText=TranslationExtras.ocrImage(ocrImg,"zh-CN",new TranslationService.Call());
                check(ocrText.contains("连接")||ocrText.contains("2026"),"Windows offline OCR extracts Chinese/digits from rendered image: "+ocrText);
            }catch(IOException e){
                if(!e.getMessage().contains("未安装任何 OCR 语言包"))throw e;
            }
        }

        // 9. Native multi-modal UI tests
        final List<URI> opened=Collections.synchronizedList(new ArrayList<URI>());final String[] copied={""};
        edt(()->{
            Desktop.theme();desktop=new Desktop(true);desktop.refreshTimer.stop();
            desktop.workspace.network=new NetworkWorkspace(desktop,service,store);
            desktop.workspace.add(desktop.workspace.network);desktop.workspace.showNetwork("translate");
            network=desktop.workspace.network;network.flush.stop();view=network.translation;
            check(network.title.getText().equals("翻译工具")&&!network.status.isVisible()&&network.bridge.process==null,"standalone native tool starts no capture proxy engine");
            view.browser=opened::add;view.clipboard=text->copied[0]=text;
            check(view.engine()==TranslationService.Engine.FREE&&view.inAppEngine()&&view.connection.getText().contains("免 Key"),"free in-app engine is default and requires no API key");
            int reqBefore=server.count.get();
            view.input.setText("Socket closed unexpectedly");
            check(opened.isEmpty()&&server.count.get()==reqBefore&&view.lastSettingsForm==null,"editing sends nothing automatically");
            view.translate.doClick(0);
        });settle();
        edt(()->{
            check(view.output.getText().equals("免费译文：Socket closed unexpectedly")&&opened.isEmpty(),"default engine translates directly inside app without browser");
            // Switch to Web mode & test full web handoff invariants
            view.selectEngine(TranslationService.Engine.WEB);
            check(view.webMode()&&view.output.getText().isEmpty(),"switching to web mode clears native output");
            view.input.setText(raw);
            view.translate.doClick(0);
        });settle();
        edt(()->{
            check(opened.size()==1&&opened.get(0).getHost().equals("translate.google.com")&&opened.get(0).getScheme().equals("https"),"manual web button opens only official HTTPS page");
            check(decode(opened.get(0).getRawQuery()).endsWith("text="+raw)&&!opened.get(0).toString().contains(KEY),"web link carries exact Unicode without Key");
            view.input.setText(String.join("",Collections.nCopies(2000,"中文😀")));view.translate.doClick(0);
        });settle();
        edt(()->{
            check(opened.size()==2&&opened.get(1).toString().length()<=TranslationWorkspace.MAX_WEB_URL&&!opened.get(1).getQuery().contains("text="),"long text falls back to short browser URL");
            check(copied[0].equals(view.input.getText())&&view.feedback.getText().contains("Ctrl+V")&&view.feedback.getText().contains("5000")&&view.count.getText().contains("分段"),"long text copied cleanly with explicit limit note");
            view.clipboard=text->{throw new IllegalStateException("clipboard busy");};view.translate.doClick(0);
            check(opened.size()==2&&view.worker==null&&view.feedback.getText().contains("剪贴板"),"clipboard failure blocks incomplete handoff");
            view.clipboard=text->copied[0]=text;view.browser=uri->{throw new IOException("no browser");};view.input.setText("retry me");view.translate.doClick(0);
        });settle();
        edt(()->{
            check(view.feedback.getText().contains("打开浏览器失败")&&view.input.getText().equals("retry me"),"browser failure preserves draft");
            view.browser=opened::add;view.input.setText("");check(view.translate.isEnabled(),"empty web button remains available");view.translate.doClick(0);
        });settle();
        edt(()->{
            check(opened.size()==3&&!opened.get(2).getQuery().contains("text="),"empty web button opens homepage");
            view.choose(view.source,"en");view.choose(view.target,"ja");view.input.setText("language pair");view.translate.doClick(0);
        });settle();
        edt(()->{
            check(opened.get(3).getQuery().contains("sl=en&tl=ja"),"selected web language pair reaches link");
            // Switch to Google Cloud API mode
            view.choose(view.source,"auto");view.choose(view.target,"zh-CN");
            view.selectEngine(TranslationService.Engine.GOOGLE_API);
            view.input.setText("need key");view.translate.doClick(0);
            check(view.lastSettingsForm!=null&&view.feedback.getText().contains("填写"),"missing Google API key opens native settings form");
            view.lastSettingsForm.key.setText(KEY);
            view.lastSettingsForm.defaultEngine.setSelectedItem(TranslationService.Engine.GOOGLE_API);
            view.lastSettingsForm.libreUrl.setText(server.libreEndpoint());
            view.lastSettingsForm.libreKey.setText(LIBRE_KEY);
            view.lastSettingsForm.mode.setSelectedIndex(0);
            view.lastSettingsForm.save.doClick(0);
        });settle();
        edt(()->{
            check(view.config.key.equals(KEY)&&view.feedback.getText().contains("已保存"),"native settings save applies configuration asynchronously");
            view.input.setText(raw);view.translate.doClick(0);
            check(view.worker!=null&&!view.translate.isEnabled()&&view.cancel.isEnabled(),"one background request and duplicate-click guard");
        });settle();
        edt(()->{
            check(view.output.getText().equals("译文："+raw)&&view.feedback.getText().contains("翻译完成"),"Google API displays response with original intact");
            view.clipboard=text->copied[0]=text;view.copy.doClick(0);check(copied[0].equals(view.output.getText()),"copy translated text");
            view.copyBoth.doClick(0);check(copied[0].contains(raw)&&copied[0].contains("译文："),"copy original and translation");
            view.input.append("edit");check(view.output.getText().isEmpty()&&!view.copy.isEnabled(),"editing invalidates stale output");
            view.refreshLanguages.doClick(0);
        });settle();
        edt(()->check(view.target.getItemCount()==4&&view.code(view.target).equals("zh-CN")&&view.code(view.source).equals("auto"),"refresh languages preserves selected codes"));

        // Stale-edit, cancel, and mode-switch races
        server.held();edt(()->{view.input.setText("hold-stale");view.translate.doClick(0);});check(server.started.await(3,TimeUnit.SECONDS),"delayed request reached fixture");edt(()->{desktop.active.buffer.add(new Record(1,1,1,"I","Fixture","log capture during translation"));desktop.active.refresh();check(desktop.active.editor.records.size()==1,"log refresh remains responsive during translation");view.input.setText("new draft");check(view.worker==null&&view.output.getText().isEmpty(),"edit cancels pending work immediately");});server.release.countDown();Thread.sleep(150);edt(()->check(view.input.getText().equals("new draft")&&view.output.getText().isEmpty(),"stale reply never overwrites edited draft"));
        server.held();edt(()->{view.input.setText("hold-cancel");view.translate.doClick(0);});check(server.started.await(3,TimeUnit.SECONDS),"cancel fixture started");edt(()->{view.cancel.doClick(0);check(view.worker==null&&!view.cancel.isEnabled()&&view.feedback.getText().contains("已取消"),"explicit native cancellation remains responsive");});server.release.countDown();Thread.sleep(100);
        server.held();edt(()->{view.input.setText("hold-switch");view.translate.doClick(0);});check(server.started.await(3,TimeUnit.SECONDS),"mode-switch fixture started");edt(()->{view.selectEngine(TranslationService.Engine.FREE);check(view.worker==null&&view.engine()==TranslationService.Engine.FREE&&view.output.getText().isEmpty(),"switching engine cancels stale result without losing draft");});server.release.countDown();Thread.sleep(150);edt(()->check(view.output.getText().isEmpty()&&view.input.getText().equals("hold-switch"),"late response cannot overwrite switched engine"));

        // Document & Webpage UI tabs end-to-end
        edt(()->{
            view.selectEngine(TranslationService.Engine.FREE);
            view.modes.setSelectedIndex(2);
            try{view.setLoadedDocument(TranslationExtras.parseDocument("demo.json","{\"title\":\"Hello World\",\"subtitle\":\"Fast log analysis\"}".getBytes(StandardCharsets.UTF_8)));}
            catch(IOException e){throw new RuntimeException(e);}
            view.translateDocBtn.doClick(0);
        });settle();
        edt(()->{
            check(view.docModel.getRowCount()==2&&view.docModel.getValueAt(0,2).toString().contains("免费译文：")&&view.docPreview.getText().contains("\"title\""),"document tab translates and shows structured preview");
            view.modes.setSelectedIndex(3);
            view.webUrlField.setText(server.webEndpoint());
            view.webFetchTranslateBtn.doClick(0);
        });settle();
        edt(()->{
            check(view.webSource.getText().contains("Welcome to LogLens")&&view.webOutput.getText().contains("免费译文："),"webpage tab extracts clean article and translates in-app");
        });

        // Log context handoff + multi-width visual snapshots
        final String[] selection={""},document={""};
        edt(()->{
            Desktop.Session session=desktop.active;desktop.workspace.showLogs();
            session.editor.text.select(session.editor.marks.get(0).body,session.editor.marks.get(0).end-1);
            selection[0]=session.editor.text.getSelectedText();document[0]=session.editor.documentText();
            JPopupMenu menu=session.editor.text.getComponentPopupMenu();JMenuItem item=null;
            for(Component component:menu.getComponents())if(component instanceof JMenuItem&&((JMenuItem)component).getText().equals("翻译选中文本…"))item=(JMenuItem)component;
            check(item!=null,"real log context has translation entry");item.doClick(0);
            check(network.page.equals("translate")&&view.modes.getSelectedIndex()==0&&view.input.getText().equals(selection[0])&&view.worker==null,"context transfers exact selection to Text tab without translating automatically");
            check(session.editor.documentText().equals(document[0])&&session.editor.text.getSelectedText().equals(selection[0])&&session.buffer.size()==1,"context preserves log document, selection and buffer");

            view.input.setText("Fatal exception: connection timed out.\nUnable to load the requested resource.");
            view.output.setText("致命异常：连接超时。\n无法加载请求的资源。");
            for(int width:new int[]{1920,1366,800}){
                desktop.root.setSize(width,900);for(int i=0;i<12;i++)Desktop.layout(desktop.root);
                check(visible(view.method)&&visible(view.translate)&&visible(view.cancel)&&visible(view.settings)&&visible(view.copy),"translation controls reachable at "+width);
                check(view.input.getHeight()>100&&view.output.getHeight()>100,"both reading panes usable at "+width);
                try{snap(out.resolve("translation-"+width+".png"));}catch(Exception e){throw new RuntimeException(e);}
            }
            desktop.root.setSize(1366,900);
            view.modes.setSelectedIndex(1);for(int i=0;i<8;i++)Desktop.layout(desktop.root);
            try{snap(out.resolve("translation-ocr-1366.png"));}catch(Exception e){throw new RuntimeException(e);}
            view.modes.setSelectedIndex(2);for(int i=0;i<8;i++)Desktop.layout(desktop.root);
            try{snap(out.resolve("translation-doc-1366.png"));}catch(Exception e){throw new RuntimeException(e);}
            view.modes.setSelectedIndex(3);for(int i=0;i<8;i++)Desktop.layout(desktop.root);
            try{snap(out.resolve("translation-webpage-1366.png"));}catch(Exception e){throw new RuntimeException(e);}
            view.modes.setSelectedIndex(0);

            view.selectEngine(TranslationService.Engine.GOOGLE_API);view.settings();
            TranslationWorkspace.SettingsForm form=view.lastSettingsForm;form.setSize(660,560);for(int i=0;i<5;i++)Desktop.layout(form);
            check(form.key.getEchoChar()!='\0'&&form.key.getPassword().length==KEY.length(),"native Key field is masked");
            check(ToolHelp.text("translate").contains("20000")&&ToolHelp.text("translate").contains("加密")&&ToolHelp.text("translate").contains("MyMemory")&&ToolHelp.text("translate").contains("OCR"),"offline help covers engines, modes, limits and credential scope");
            view.clear.doClick(0);check(view.input.getText().isEmpty()&&view.output.getText().isEmpty()&&service.cache.isEmpty(),"clear discards text, translation and in-memory cache");
        });

        // Close & restore lifecycle + migration checks
        server.held();edt(()->{view.input.setText("hold-close");view.translate.doClick(0);});check(server.started.await(3,TimeUnit.SECONDS),"close fixture started");
        edt(()->{network.close();check(view.disposed&&view.worker==null&&view.config.key.isEmpty()&&service.cache.isEmpty(),"close cancels request and releases credentials/cache");for(Desktop.Session session:desktop.sessions){session.halt(false);session.editor.disposeQueue();}desktop.work.shutdownNow();desktop.logFilterWork.shutdownNow();desktop.monitor.shutdownNow();});server.release.countDown();

        final TranslationWorkspace[] restored={null};int restoreRequests=server.count.get();
        edt(()->restored[0]=new TranslationWorkspace(desktop,service,store,true));
        long restoreUntil=System.currentTimeMillis()+5000;while(System.currentTimeMillis()<restoreUntil){boolean[] ready={false};edt(()->ready[0]=!restored[0].loadingSettings);if(ready[0])break;Thread.sleep(20);}
        edt(()->{
            check(restored[0].config.key.equals(KEY)&&restored[0].config.libreKey.equals(LIBRE_KEY)&&!restored[0].loadingSettings,"native restart restores remembered Keys without user reentry");
            check(restored[0].engine()==TranslationService.Engine.GOOGLE_API,"restart restores saved default engine");
            check(server.count.get()==restoreRequests,"loading saved credentials sends no network requests");
            restored[0].close();
        });

        Path moved=Files.createTempDirectory(out.getParent(),"translation-move-");StoragePaths.migrate(out,false,moved,new LinkedHashMap<String,String>());check(Arrays.equals(Files.readAllBytes(store.file),Files.readAllBytes(moved.resolve("Data/translation-settings.json"))),"legacy-to-central migration retains encrypted translation settings");
        Path movedAgain=Files.createTempDirectory(out.getParent(),"translation-move-again-");StoragePaths.migrate(moved,true,movedAgain,new LinkedHashMap<String,String>());check(Arrays.equals(Files.readAllBytes(store.file),Files.readAllBytes(movedAgain.resolve("Data/translation-settings.json"))),"moving centralized data retains translation settings");
        check(new TranslationSettings(movedAgain.resolve("Data/translation-settings.json"),codec).codec.unprotect(new TranslationSettings(movedAgain.resolve("Data/translation-settings.json"),codec).load().encoded).equals(KEY)&&Files.exists(store.file),"migrated Key decrypts in same Windows account and original is retained");
        saved=new String(Files.readAllBytes(store.file),StandardCharsets.UTF_8);check(!saved.contains(KEY)&&!saved.contains(LIBRE_KEY)&&!saved.contains("hold-close")&&!saved.contains(raw),"configuration contains no credentials in plain text or translated draft content");
        Files.write(out.resolve("validation.json"),("{\"result\":\"PASS\",\"assertions\":"+checks+",\"fixturesOnly\":true,\"realExternalRequest\":false,\"windowsDpapiVerified\":true}").getBytes(StandardCharsets.UTF_8));
        System.out.println("PASS multi-engine translation: "+checks+" assertions; MyMemory/AI/Libre/Google/Web, OCR, JSON/XML/MD/DOCX, Webpage extractor, DPAPI, proxy, cancel/cache and layout");
        System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
