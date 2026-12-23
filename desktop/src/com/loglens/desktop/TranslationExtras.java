package com.loglens.desktop;

import com.loglens.core.Json;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.*;
import javax.imageio.ImageIO;
import javax.xml.XMLConstants;
import javax.xml.parsers.*;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

/** Offline Windows OCR, structure-preserving document translator, and webpage main-text extractor. */
final class TranslationExtras {
    static final int MAX_IMAGE_BYTES=25*1024*1024;
    static final int MAX_TEXT_DOC_BYTES=2*1024*1024;
    static final int MAX_DOCX_BYTES=10*1024*1024;
    static final int MAX_DOCX_XML_BYTES=16*1024*1024;
    static final int MAX_WEB_BYTES=2*1024*1024;
    static final int MAX_SEGMENTS=200;

    private static final Pattern CJK_GAP=Pattern.compile("(?<=[\\u4e00-\\u9fff\\u3000-\\u303f\\uff00-\\uffef]) (?=[\\u4e00-\\u9fff\\u3000-\\u303f\\uff00-\\uffef])");
    private static final Pattern PLACEHOLDER=Pattern.compile("(%\\d+\\$[+#\\-0, (]*\\d*(?:\\.\\d+)?[a-zA-Z]|%[sdfoxXeEgGaAbBcChH]|%%|\\\\[nt'\"\\\\]|\\{\\{[A-Za-z0-9_.-]+\\}\\}|\\{\\d+\\})");
    private static final Pattern SKIP_URL=Pattern.compile("^(https?://|ftp://|mailto:|file://|/|\\\\|[A-Za-z]:\\\\|#[0-9A-Fa-f]{3,8}$|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$).*",Pattern.DOTALL);
    private static final Pattern HAS_LETTER=Pattern.compile("[\\p{L}]");

    private static final String OCR_PS_SCRIPT=
        "$ProgressPreference='SilentlyContinue'\n"+
        "[Console]::OutputEncoding=[System.Text.Encoding]::UTF8\n"+
        "$ErrorActionPreference='Stop'\n"+
        "Add-Type -AssemblyName System.Runtime.WindowsRuntime\n"+
        "$asTaskGeneric=([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]\n"+
        "function Await($WinRtTask,$ResultType){\n"+
        "  $asTask=$asTaskGeneric.MakeGenericMethod($ResultType)\n"+
        "  $netTask=$asTask.Invoke($null,@($WinRtTask))\n"+
        "  $netTask.Wait(-1) | Out-Null\n"+
        "  return $netTask.Result\n"+
        "}\n"+
        "[Windows.Storage.StorageFile,Windows.Storage,ContentType=WindowsRuntime] | Out-Null\n"+
        "[Windows.Graphics.Imaging.BitmapDecoder,Windows.Graphics.Imaging,ContentType=WindowsRuntime] | Out-Null\n"+
        "[Windows.Graphics.Imaging.SoftwareBitmap,Windows.Graphics.Imaging,ContentType=WindowsRuntime] | Out-Null\n"+
        "[Windows.Media.Ocr.OcrEngine,Windows.Foundation,ContentType=WindowsRuntime] | Out-Null\n"+
        "[Windows.Media.Ocr.OcrResult,Windows.Foundation,ContentType=WindowsRuntime] | Out-Null\n"+
        "$path=$env:LOGLENS_OCR_IMAGE\n"+
        "$pref=$env:LOGLENS_OCR_LANG\n"+
        "$file=Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($path)) ([Windows.Storage.StorageFile])\n"+
        "$stream=Await ($file.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])\n"+
        "try{\n"+
        "  $decoder=Await ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])\n"+
        "  $bitmap=Await ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])\n"+
        "  try{\n"+
        "    $engine=$null\n"+
        "    if($pref){\n"+
        "      try{\n"+
        "        $langObj=New-Object Windows.Globalization.Language($pref)\n"+
        "        if([Windows.Media.Ocr.OcrEngine]::IsLanguageSupported($langObj)){ $engine=[Windows.Media.Ocr.OcrEngine]::TryCreateFromLanguage($langObj) }\n"+
        "      }catch{}\n"+
        "    }\n"+
        "    if($null -eq $engine){ $engine=[Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages() }\n"+
        "    if($null -eq $engine){\n"+
        "      $avail=[Windows.Media.Ocr.OcrEngine]::AvailableRecognizerLanguages\n"+
        "      if($avail.Count -gt 0){ $engine=[Windows.Media.Ocr.OcrEngine]::TryCreateFromLanguage($avail[0]) }\n"+
        "    }\n"+
        "    if($null -eq $engine){ throw 'NO_OCR_LANG' }\n"+
        "    $res=Await ($engine.RecognizeAsync($bitmap)) ([Windows.Media.Ocr.OcrResult])\n"+
        "    foreach($line in $res.Lines){ Write-Output $line.Text }\n"+
        "  }finally{ if($bitmap){ $bitmap.Dispose() } }\n"+
        "}finally{ if($stream){ $stream.Dispose() } }\n";

    // ==================== Windows Offline OCR ====================

    static String ocrImage(BufferedImage image,String preferredLang,TranslationService.Call call)throws IOException{
        if(image==null)throw new IOException("请先选择或粘贴一张图片");
        Path temp=Files.createTempFile("loglens-ocr-",".png");
        try{
            if(!ImageIO.write(image,"png",temp.toFile()))throw new IOException("无法导出待识别图片");
            return ocrImage(temp,preferredLang,call);
        }finally{
            try{Files.deleteIfExists(temp);}catch(IOException ignored){}
        }
    }

    static String ocrImage(Path file,String preferredLang,TranslationService.Call call)throws IOException{
        if(call!=null)call.check();
        if(!Platform.windows())throw new IOException("内置离线图片 OCR 仅支持 Windows 10/11；其他平台可手动粘贴文字或切换网页翻译");
        if(file==null||!Files.isRegularFile(file))throw new IOException("找不到图片文件，请重新选择");
        long size=Files.size(file);
        if(size<=0||size>MAX_IMAGE_BYTES)throw new IOException("图片文件为空或超过 25 MiB 限制");
        String encoded=Base64.getEncoder().encodeToString(OCR_PS_SCRIPT.getBytes(StandardCharsets.UTF_16LE));
        ProcessBuilder pb=new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-OutputFormat","Text","-WindowStyle","Hidden","-ExecutionPolicy","Bypass","-EncodedCommand",encoded);
        pb.environment().put("LOGLENS_OCR_IMAGE",file.toAbsolutePath().toString());
        pb.environment().put("LOGLENS_OCR_LANG",mapOcrLang(preferredLang));
        Process process=pb.start();
        if(call!=null)call.attach(process);
        try{
            ByteArrayOutputStream outBuf=new ByteArrayOutputStream(),errBuf=new ByteArrayOutputStream();
            Thread outReader=drain(process.getInputStream(),outBuf,2*1024*1024);
            Thread errReader=drain(process.getErrorStream(),errBuf,256*1024);
            boolean finished=process.waitFor(30,TimeUnit.SECONDS);
            if(!finished){
                process.destroyForcibly();
                throw new IOException("Windows 离线 OCR 识别超时，请尝试更小或更清晰的图片");
            }
            outReader.join(2000);errReader.join(2000);
            if(call!=null)call.check();
            int code=process.exitValue();
            String stdout=new String(outBuf.toByteArray(),StandardCharsets.UTF_8);
            String stderr=new String(errBuf.toByteArray(),StandardCharsets.UTF_8);
            if(code!=0){
                if(stderr.contains("NO_OCR_LANG"))
                    throw new IOException("当前 Windows 系统未安装任何 OCR 语言包，请在 Windows 设置 -> 时间和语言 -> 语言 中添加中文或英文语言包");
                throw new IOException("Windows 离线 OCR 识别失败："+TranslationService.trimError(stderr.isEmpty()?"退出码 "+code:stderr));
            }
            StringBuilder cleaned=new StringBuilder();
            for(String rawLine:stdout.replace("\r\n","\n").replace('\r','\n').split("\n")){
                String line=normalizeOcrLine(rawLine);
                if(!line.isEmpty()){
                    if(cleaned.length()>0)cleaned.append('\n');
                    cleaned.append(line);
                }
            }
            String text=cleaned.toString().trim();
            if(text.isEmpty())throw new IOException("未在图片中识别到文字，请确认图片清晰或尝试放大截取区域");
            return text;
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("OCR 识别已取消");
        }finally{
            process.destroyForcibly();
        }
    }

    static String normalizeOcrLine(String line){
        if(line==null)return "";
        String trimmed=line.trim();
        if(trimmed.isEmpty())return "";
        return CJK_GAP.matcher(trimmed).replaceAll("");
    }

    private static String mapOcrLang(String code){
        if(code==null||code.isEmpty()||"auto".equalsIgnoreCase(code))return "";
        if("zh-CN".equalsIgnoreCase(code)||"zh".equalsIgnoreCase(code))return "zh-Hans-CN";
        if("zh-TW".equalsIgnoreCase(code))return "zh-Hant-TW";
        if("en".equalsIgnoreCase(code))return "en-US";
        return code;
    }

    private static Thread drain(InputStream in,ByteArrayOutputStream out,int maxBytes){
        Thread t=new Thread(()->{
            try(InputStream s=in){
                byte[] buf=new byte[4096];int n;
                while((n=s.read(buf))!=-1){
                    int room=maxBytes-out.size();
                    if(room>0)out.write(buf,0,Math.min(n,room));
                }
            }catch(IOException ignored){}
        },"loglens-ocr-drain");
        t.setDaemon(true);t.start();return t;
    }

    // ==================== Structure-Preserving Document Translation ====================

    static final class Segment {
        final String key,source;
        String translated="";
        Segment(String key,String source){this.key=key;this.source=source;}
    }

    static final class PlaceholderState {
        final String masked;final List<String> tokens;
        PlaceholderState(String masked,List<String> tokens){this.masked=masked;this.tokens=tokens;}
    }

    static PlaceholderState protectPlaceholders(String text){
        List<String> tokens=new ArrayList<>();
        Matcher m=PLACEHOLDER.matcher(text);
        StringBuffer sb=new StringBuffer();
        while(m.find()){
            String token="LLPH"+tokens.size()+"X";
            tokens.add(m.group());
            m.appendReplacement(sb,Matcher.quoteReplacement(token));
        }
        m.appendTail(sb);
        return new PlaceholderState(sb.toString(),tokens);
    }

    static String restorePlaceholders(String translated,PlaceholderState state){
        String out=translated;
        for(int i=0;i<state.tokens.size();i++){
            String token="LLPH"+i+"X";
            out=out.replace(token,state.tokens.get(i));
            out=out.replace(token.toLowerCase(Locale.ROOT),state.tokens.get(i));
        }
        return out;
    }

    static final class DocumentModel {
        final String fileName,format,summary;
        final List<Segment> segments=new ArrayList<>();
        final boolean truncated;
        // Internal format-specific state for faithful reconstruction:
        private Object jsonRoot;
        private List<Runnable> jsonAppliers;
        private Document xmlDoc;
        private List<Element> xmlTargets;
        private List<String[]> textLines; // [prefix, content, mode: "raw"|"tr"]
        private byte[] docxBytes;
        private Document docxXml;
        private List<List<Element>> docxParagraphRuns;

        DocumentModel(String fileName,String format,String summary,boolean truncated){
            this.fileName=fileName;this.format=format;this.summary=summary;this.truncated=truncated;
        }

        String defaultExportExtension(){
            return format;
        }

        String rebuildText()throws IOException{
            switch(format){
                case "json":
                    if(jsonAppliers!=null)for(Runnable r:jsonAppliers)r.run();
                    return prettyJson(jsonRoot,0)+"\n";
                case "xml":
                    for(int i=0;i<xmlTargets.size()&&i<segments.size();i++){
                        String tr=segments.get(i).translated;
                        if(!tr.isEmpty())xmlTargets.get(i).setTextContent(tr);
                    }
                    return serializeXml(xmlDoc);
                case "md":
                case "txt":
                    StringBuilder sb=new StringBuilder();
                    int segIdx=0;
                    for(int i=0;i<textLines.size();i++){
                        if(i>0)sb.append('\n');
                        String[] row=textLines.get(i);
                        if("tr".equals(row[2])&&segIdx<segments.size()){
                            String tr=segments.get(segIdx++).translated;
                            sb.append(row[0]).append(tr.isEmpty()?row[1]:tr);
                        }else{
                            sb.append(row[0]).append(row[1]);
                        }
                    }
                    return sb.toString();
                case "docx":
                    StringBuilder out=new StringBuilder();
                    for(Segment s:segments){
                        if(out.length()>0)out.append("\n\n");
                        out.append(s.translated.isEmpty()?s.source:s.translated);
                    }
                    return out.toString();
                default:
                    throw new IOException("不支持的文档格式："+format);
            }
        }

        void exportTo(Path target)throws IOException{
            if("docx".equals(format)&&target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".docx")){
                exportDocx(target);
            }else{
                Files.write(target,rebuildText().getBytes(StandardCharsets.UTF_8));
            }
        }

        void exportDocx(Path target)throws IOException{
            if(docxBytes==null||docxXml==null)throw new IOException("当前文档不是 DOCX 格式");
            for(int i=0;i<docxParagraphRuns.size()&&i<segments.size();i++){
                String tr=segments.get(i).translated;
                if(tr.isEmpty())continue;
                List<Element> runs=docxParagraphRuns.get(i);
                if(!runs.isEmpty()){
                    runs.get(0).setAttribute("xml:space","preserve");
                    runs.get(0).setTextContent(tr);
                    for(int j=1;j<runs.size();j++)runs.get(j).setTextContent("");
                }
            }
            byte[] updatedXml=serializeXml(docxXml).getBytes(StandardCharsets.UTF_8);
            try(ZipInputStream zin=new ZipInputStream(new ByteArrayInputStream(docxBytes));
                ZipOutputStream zout=new ZipOutputStream(Files.newOutputStream(target))){
                ZipEntry entry;
                byte[] buf=new byte[8192];
                while((entry=zin.getNextEntry())!=null){
                    ZipEntry outEntry=new ZipEntry(entry.getName());
                    zout.putNextEntry(outEntry);
                    if("word/document.xml".equals(entry.getName())){
                        zout.write(updatedXml);
                    }else if(!entry.isDirectory()){
                        int n;while((n=zin.read(buf))!=-1)zout.write(buf,0,n);
                    }
                    zout.closeEntry();
                }
            }
        }

        String exportBilingualMarkdown(){
            StringBuilder md=new StringBuilder();
            md.append("# 双语对照 · ").append(fileName).append("\n\n");
            md.append("| 位置 / 键 | 原文 | 译文 |\n| --- | --- | --- |\n");
            for(Segment s:segments){
                md.append("| ").append(escapeMdCell(s.key))
                  .append(" | ").append(escapeMdCell(s.source))
                  .append(" | ").append(escapeMdCell(s.translated.isEmpty()?"（未翻译）":s.translated))
                  .append(" |\n");
            }
            return md.toString();
        }
    }

    static DocumentModel parseDocument(Path file)throws IOException{
        if(file==null||!Files.isRegularFile(file))throw new IOException("找不到所选文档");
        String name=file.getFileName().toString();
        String ext=extension(name);
        long size=Files.size(file);
        int limit="docx".equals(ext)?MAX_DOCX_BYTES:MAX_TEXT_DOC_BYTES;
        if(size<=0||size>limit)throw new IOException("文档为空或超出大小限制（"+(limit/(1024*1024))+" MiB）");
        return parseDocument(name,Files.readAllBytes(file));
    }

    static DocumentModel parseDocument(String fileName,byte[] bytes)throws IOException{
        String ext=extension(fileName);
        switch(ext){
            case "json":return parseJsonDocument(fileName,new String(bytes,StandardCharsets.UTF_8));
            case "xml":return parseXmlDocument(fileName,bytes);
            case "md":return parseMarkdownDocument(fileName,new String(bytes,StandardCharsets.UTF_8));
            case "txt":return parseTextDocument(fileName,new String(bytes,StandardCharsets.UTF_8));
            case "docx":return parseDocxDocument(fileName,bytes);
            default:throw new IOException("暂不支持该文档类型，支持 .txt、.md、.json、.xml、.docx");
        }
    }

    private static DocumentModel parseJsonDocument(String fileName,String content)throws IOException{
        Object root;
        try{root=Json.read(stripBom(content));}
        catch(IllegalArgumentException e){throw new IOException("JSON 解析失败："+e.getMessage());}
        List<Segment> collected=new ArrayList<>();
        List<Runnable> appliers=new ArrayList<>();
        boolean[] truncated={false};
        walkJson("$",root,collected,appliers,truncated);
        DocumentModel model=new DocumentModel(fileName,"json",
            "JSON 结构保真 · 仅翻译文本值，保留键名与数据类型 · 共 "+collected.size()+" 项"+(truncated[0]?"（已截断前 "+MAX_SEGMENTS+" 项）":""),
            truncated[0]);
        model.segments.addAll(collected);
        model.jsonRoot=root;
        model.jsonAppliers=appliers;
        return model;
    }

    @SuppressWarnings("unchecked")
    private static void walkJson(String path,Object node,List<Segment> out,List<Runnable> appliers,boolean[] truncated){
        if(node instanceof Map){
            Map<Object,Object> map=(Map<Object,Object>)node;
            for(Map.Entry<Object,Object> e:map.entrySet()){
                String k=Objects.toString(e.getKey(),"");
                String childPath="$".equals(path)?k:path+"."+k;
                Object v=e.getValue();
                if(v instanceof String){
                    String s=(String)v;
                    if(shouldTranslateString(s)){
                        if(out.size()>=MAX_SEGMENTS){truncated[0]=true;return;}
                        Segment seg=new Segment(childPath,s);
                        out.add(seg);
                        final Object mapKey=e.getKey();
                        appliers.add(()->{if(!seg.translated.isEmpty())map.put(mapKey,seg.translated);});
                    }
                }else{
                    walkJson(childPath,v,out,appliers,truncated);
                }
            }
        }else if(node instanceof List){
            List<Object> list=(List<Object>)node;
            for(int i=0;i<list.size();i++){
                String childPath=path+"["+i+"]";
                Object v=list.get(i);
                if(v instanceof String){
                    String s=(String)v;
                    if(shouldTranslateString(s)){
                        if(out.size()>=MAX_SEGMENTS){truncated[0]=true;return;}
                        Segment seg=new Segment(childPath,s);
                        out.add(seg);
                        final int idx=i;
                        appliers.add(()->{if(!seg.translated.isEmpty())list.set(idx,seg.translated);});
                    }
                }else{
                    walkJson(childPath,v,out,appliers,truncated);
                }
            }
        }
    }

    private static DocumentModel parseXmlDocument(String fileName,byte[] bytes)throws IOException{
        Document doc=parseXmlSecure(bytes);
        Element root=doc.getDocumentElement();
        boolean androidResources="resources".equalsIgnoreCase(root.getTagName());
        List<Segment> segs=new ArrayList<>();
        List<Element> targets=new ArrayList<>();
        boolean[] truncated={false};
        collectXmlElements(root,androidResources,segs,targets,truncated);
        DocumentModel model=new DocumentModel(fileName,"xml",
            (androidResources?"Android strings.xml · 自动跳过 translatable=\"false\"，保留占位符":"XML 结构保真 · 保留标签与属性")
                +" · 共 "+segs.size()+" 条"+(truncated[0]?"（已截断前 "+MAX_SEGMENTS+" 条）":""),
            truncated[0]);
        model.segments.addAll(segs);
        model.xmlDoc=doc;
        model.xmlTargets=targets;
        return model;
    }

    private static void collectXmlElements(Element el,boolean androidResources,List<Segment> segs,List<Element> targets,boolean[] truncated){
        if("false".equalsIgnoreCase(el.getAttribute("translatable")))return;
        NodeList children=el.getChildNodes();
        boolean hasChildElement=false;
        for(int i=0;i<children.getLength();i++){
            if(children.item(i).getNodeType()==Node.ELEMENT_NODE){hasChildElement=true;break;}
        }
        if(!hasChildElement){
            String text=el.getTextContent();
            String tag=el.getTagName();
            boolean eligible=!androidResources||"string".equals(tag)||"item".equals(tag);
            if(eligible&&shouldTranslateString(text)){
                if(segs.size()>=MAX_SEGMENTS){truncated[0]=true;return;}
                String nameAttr=el.getAttribute("name");
                String label=nameAttr!=null&&!nameAttr.isEmpty()?tag+"[@name="+nameAttr+"]":tag+"#"+(segs.size()+1);
                segs.add(new Segment(label,text));
                targets.add(el);
            }
            return;
        }
        for(int i=0;i<children.getLength();i++){
            Node child=children.item(i);
            if(child.getNodeType()==Node.ELEMENT_NODE){
                collectXmlElements((Element)child,androidResources,segs,targets,truncated);
                if(truncated[0])return;
            }
        }
    }

    private static DocumentModel parseMarkdownDocument(String fileName,String content){
        String[] lines=stripBom(content).replace("\r\n","\n").replace('\r','\n').split("\n",-1);
        List<String[]> rows=new ArrayList<>(lines.length);
        List<Segment> segs=new ArrayList<>();
        boolean inFence=false,truncated=false;
        String fenceChar="";
        Pattern mdPrefix=Pattern.compile("^(\\s*(?:#{1,6}\\s+|[-*+]\\s+|\\d+\\.\\s+|>\\s*))(.*)$");
        for(int i=0;i<lines.length;i++){
            String line=lines[i];
            String trimmed=line.trim();
            if(trimmed.startsWith("```")||trimmed.startsWith("~~~")){
                String marker=trimmed.substring(0,3);
                if(!inFence){inFence=true;fenceChar=marker;}
                else if(marker.equals(fenceChar)){inFence=false;fenceChar="";}
                rows.add(new String[]{"",line,"raw"});
                continue;
            }
            if(inFence||trimmed.isEmpty()||trimmed.matches("^[-*_]{3,}$")){
                rows.add(new String[]{"",line,"raw"});
                continue;
            }
            String prefix="",body=line;
            Matcher m=mdPrefix.matcher(line);
            if(m.matches()){prefix=m.group(1);body=m.group(2);}
            if(!shouldTranslateString(body)){
                rows.add(new String[]{"",line,"raw"});
                continue;
            }
            if(segs.size()>=MAX_SEGMENTS){
                truncated=true;
                rows.add(new String[]{"",line,"raw"});
                continue;
            }
            segs.add(new Segment("第 "+(i+1)+" 行",body));
            rows.add(new String[]{prefix,body,"tr"});
        }
        DocumentModel model=new DocumentModel(fileName,"md",
            "Markdown 保真 · 保留代码块与标题列表格式 · 共 "+segs.size()+" 段"+(truncated?"（已截断前 "+MAX_SEGMENTS+" 段）":""),
            truncated);
        model.segments.addAll(segs);
        model.textLines=rows;
        return model;
    }

    private static DocumentModel parseTextDocument(String fileName,String content){
        String[] lines=stripBom(content).replace("\r\n","\n").replace('\r','\n').split("\n",-1);
        List<String[]> rows=new ArrayList<>(lines.length);
        List<Segment> segs=new ArrayList<>();
        boolean truncated=false;
        for(int i=0;i<lines.length;i++){
            String line=lines[i];
            int lead=0;while(lead<line.length()&&(line.charAt(lead)==' '||line.charAt(lead)=='\t'))lead++;
            String prefix=line.substring(0,lead);
            String body=line.substring(lead);
            if(body.trim().isEmpty()||!HAS_LETTER.matcher(body).find()){
                rows.add(new String[]{"",line,"raw"});
                continue;
            }
            if(segs.size()>=MAX_SEGMENTS){
                truncated=true;
                rows.add(new String[]{"",line,"raw"});
                continue;
            }
            segs.add(new Segment("第 "+(i+1)+" 行",body));
            rows.add(new String[]{prefix,body,"tr"});
        }
        DocumentModel model=new DocumentModel(fileName,"txt",
            "纯文本文档 · 保留空行与缩进 · 共 "+segs.size()+" 行"+(truncated?"（已截断前 "+MAX_SEGMENTS+" 行）":""),
            truncated);
        model.segments.addAll(segs);
        model.textLines=rows;
        return model;
    }

    private static DocumentModel parseDocxDocument(String fileName,byte[] bytes)throws IOException{
        byte[] xmlBytes=null;
        try(ZipInputStream zin=new ZipInputStream(new ByteArrayInputStream(bytes))){
            ZipEntry entry;
            while((entry=zin.getNextEntry())!=null){
                if("word/document.xml".equals(entry.getName())){
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    byte[] buf=new byte[8192];int n;
                    while((n=zin.read(buf))!=-1){
                        if(out.size()+n>MAX_DOCX_XML_BYTES)throw new IOException("DOCX 正文 XML 过大，已停止读取");
                        out.write(buf,0,n);
                    }
                    xmlBytes=out.toByteArray();
                    break;
                }
            }
        }
        if(xmlBytes==null)throw new IOException("无效的 DOCX 文件（缺少 word/document.xml）");
        Document doc=parseXmlSecure(xmlBytes);
        NodeList paragraphs=doc.getElementsByTagName("w:p");
        List<Segment> segs=new ArrayList<>();
        List<List<Element>> runsPerPara=new ArrayList<>();
        boolean truncated=false;
        for(int i=0;i<paragraphs.getLength();i++){
            Element p=(Element)paragraphs.item(i);
            NodeList ts=p.getElementsByTagName("w:t");
            if(ts.getLength()==0)continue;
            StringBuilder text=new StringBuilder();
            List<Element> runElems=new ArrayList<>();
            for(int j=0;j<ts.getLength();j++){
                Element t=(Element)ts.item(j);
                runElems.add(t);
                text.append(t.getTextContent());
            }
            String joined=text.toString();
            if(joined.trim().isEmpty())continue;
            if(segs.size()>=MAX_SEGMENTS){truncated=true;break;}
            segs.add(new Segment("第 "+(segs.size()+1)+" 段",joined));
            runsPerPara.add(runElems);
        }
        DocumentModel model=new DocumentModel(fileName,"docx",
            "Word DOCX 文档 · 支持导出译文 .docx（保留排版）· 共 "+segs.size()+" 段"+(truncated?"（已截断前 "+MAX_SEGMENTS+" 段）":""),
            truncated);
        model.segments.addAll(segs);
        model.docxBytes=bytes;
        model.docxXml=doc;
        model.docxParagraphRuns=runsPerPara;
        return model;
    }

    static void translateDocument(DocumentModel doc,TranslationService service,TranslationService.Engine engine,
            String source,String target,TranslationService.Config config,LogAiService ai,
            TranslationService.Call call,BiConsumer<Integer,Integer> onProgress)throws IOException{
        if(doc==null||doc.segments.isEmpty())throw new IOException("文档中没有可翻译的文本内容");
        int total=doc.segments.size();
        for(int i=0;i<total;i++){
            if(call!=null)call.check();
            if(onProgress!=null)onProgress.accept(i+1,total);
            Segment seg=doc.segments.get(i);
            PlaceholderState ph=protectPlaceholders(seg.source);
            if(ph.masked.trim().isEmpty()){
                seg.translated=seg.source;
                continue;
            }
            TranslationService.Reply reply=service.translate(engine,ph.masked,source,target,config,ai,call);
            seg.translated=restorePlaceholders(reply.text,ph);
        }
    }

    static boolean shouldTranslateString(String text){
        if(text==null)return false;
        String trimmed=text.trim();
        if(trimmed.isEmpty())return false;
        if(SKIP_URL.matcher(trimmed).matches())return false;
        return HAS_LETTER.matcher(trimmed).find();
    }

    private static Document parseXmlSecure(byte[] bytes)throws IOException{
        try{
            DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
            f.setFeature("http://xml.org/sax/features/external-general-entities",false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
            f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd",false);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            f.setNamespaceAware(false);
            return f.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
        }catch(Exception e){
            throw new IOException("XML 解析失败："+TranslationService.trimError(e.getMessage()));
        }
    }

    private static String serializeXml(Document doc)throws IOException{
        try{
            TransformerFactory tf=TransformerFactory.newInstance();
            tf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
            Transformer t=tf.newTransformer();
            t.setOutputProperty(OutputKeys.ENCODING,"UTF-8");
            StringWriter sw=new StringWriter();
            t.transform(new DOMSource(doc),new StreamResult(sw));
            return sw.toString();
        }catch(Exception e){
            throw new IOException("生成 XML 失败："+TranslationService.trimError(e.getMessage()));
        }
    }

    static String prettyJson(Object value,int indent){
        if(value==null||value instanceof Number||value instanceof Boolean||value instanceof String)return Json.write(value);
        String pad=repeat("  ",indent),inner=repeat("  ",indent+1);
        if(value instanceof Map){
            Map<?,?> m=(Map<?,?>)value;
            if(m.isEmpty())return "{}";
            StringBuilder b=new StringBuilder("{\n");
            int i=0;
            for(Map.Entry<?,?> e:m.entrySet()){
                if(i++>0)b.append(",\n");
                b.append(inner).append(Json.write(Objects.toString(e.getKey(),""))).append(": ").append(prettyJson(e.getValue(),indent+1));
            }
            return b.append('\n').append(pad).append('}').toString();
        }
        if(value instanceof List){
            List<?> list=(List<?>)value;
            if(list.isEmpty())return "[]";
            StringBuilder b=new StringBuilder("[\n");
            for(int i=0;i<list.size();i++){
                if(i>0)b.append(",\n");
                b.append(inner).append(prettyJson(list.get(i),indent+1));
            }
            return b.append('\n').append(pad).append(']').toString();
        }
        return Json.write(value.toString());
    }

    private static String repeat(String s,int n){
        StringBuilder b=new StringBuilder(s.length()*n);
        for(int i=0;i<n;i++)b.append(s);
        return b.toString();
    }

    private static String stripBom(String s){return s!=null&&!s.isEmpty()&&s.charAt(0)=='\uFEFF'?s.substring(1):s;}
    private static String extension(String name){int dot=name.lastIndexOf('.');return dot>=0?name.substring(dot+1).toLowerCase(Locale.ROOT):"";}
    private static String escapeMdCell(String s){return s==null?"":s.replace("|","\\|").replace("\r\n"," ").replace("\n"," <br> ");}

    // ==================== Webpage Main-Text Extraction ====================

    static final class WebArticle {
        final String url,title,text;
        final List<String> paragraphs;
        WebArticle(String url,String title,List<String> paragraphs){
            this.url=url;this.title=title;this.paragraphs=paragraphs;
            StringBuilder sb=new StringBuilder();
            if(title!=null&&!title.isEmpty())sb.append(title);
            for(String p:paragraphs){
                if(sb.length()>0)sb.append("\n\n");
                sb.append(p);
            }
            this.text=sb.toString();
        }
    }

    static String normalizeWebUrl(String raw)throws IOException{
        String value=raw==null?"":raw.trim();
        if(value.isEmpty())throw new IOException("请输入要翻译的网页地址（http:// 或 https://）");
        if(!value.contains("://"))value="https://"+value;
        if(!TranslationSettings.validUrl(value))throw new IOException("网页地址无效，须为 http:// 或 https:// 且不能包含账号密码");
        return value;
    }

    static WebArticle fetchWebpage(String rawUrl,String proxyHost,int proxyPort,TranslationService.Call call)throws IOException{
        if(call!=null)call.check();
        String current=normalizeWebUrl(rawUrl);
        for(int hop=0;hop<6;hop++){
            if(call!=null)call.check();
            URL url=new URL(current);
            boolean localHost=TranslationService.isLoopbackHost(url.getHost());
            Proxy proxy=localHost||proxyHost==null||proxyHost.trim().isEmpty()?Proxy.NO_PROXY
                :new Proxy(Proxy.Type.HTTP,InetSocketAddress.createUnresolved(proxyHost.trim(),proxyPort));
            HttpURLConnection conn=(HttpURLConnection)url.openConnection(proxy);
            if(call!=null)call.attach(conn);
            try{
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(20000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent","Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) LogLens/1.0");
                conn.setRequestProperty("Accept","text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.5");
                conn.setRequestProperty("Accept-Language","zh-CN,zh;q=0.9,en;q=0.8");
                int status=conn.getResponseCode();
                if(call!=null)call.check();
                if(status>=300&&status<400){
                    String loc=conn.getHeaderField("Location");
                    if(loc==null||loc.trim().isEmpty())throw new IOException("网页返回空重定向（HTTP "+status+"）");
                    URL next=new URL(url,loc.trim());
                    String resolved=next.toString();
                    if(!TranslationSettings.validUrl(resolved))throw new IOException("网页重定向到了不支持的地址，已停止抓取");
                    current=resolved;
                    continue;
                }
                if(status<200||status>=300)throw new IOException("网页请求失败（HTTP "+status+"），部分站点需要登录或反爬验证，可点击「浏览器打开」查看");
                String contentType=Objects.toString(conn.getContentType(),"");
                byte[] body;
                try(InputStream in=conn.getInputStream();ByteArrayOutputStream buf=new ByteArrayOutputStream()){
                    byte[] chunk=new byte[8192];int n;
                    while((n=in.read(chunk))!=-1){
                        if(call!=null)call.check();
                        if(buf.size()+n>MAX_WEB_BYTES)throw new IOException("网页内容超过 2 MiB 限制，已停止读取");
                        buf.write(chunk,0,n);
                    }
                    body=buf.toByteArray();
                }
                Charset cs=detectCharset(contentType,body);
                String raw=new String(body,cs);
                if(contentType.toLowerCase(Locale.ROOT).startsWith("text/plain")){
                    List<String> paras=new ArrayList<>();
                    for(String line:raw.replace("\r\n","\n").split("\n\n+")){
                        String t=line.trim();
                        if(!t.isEmpty())paras.add(t);
                    }
                    return new WebArticle(current,"",paras);
                }
                return extractHtml(current,raw);
            }catch(SocketTimeoutException e){
                throw new IOException("抓取网页超时，请检查网络或 HTTP 代理设置");
            }catch(IOException e){
                if(call!=null)call.check();
                if(e instanceof UnknownHostException||e instanceof ConnectException||e instanceof javax.net.ssl.SSLException)
                    throw new IOException("无法连接该网页，请检查网络、代理或网址是否正确");
                throw e;
            }finally{
                conn.disconnect();
            }
        }
        throw new IOException("网页重定向次数过多，已停止抓取");
    }

    static WebArticle extractHtml(String url,String html)throws IOException{
        if(html==null||html.trim().isEmpty())throw new IOException("网页返回为空，未能提取正文");
        String title="";
        Matcher tm=Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(html);
        if(tm.find())title=cleanInline(tm.group(1));
        String cleaned=html
            .replaceAll("(?is)<!--.*?-->","")
            .replaceAll("(?is)<(script|style|noscript|svg|template|iframe|canvas)[^>]*>.*?</\\1>"," ");
        String scope=extractTagBlock(cleaned,"article");
        if(scope==null||stripTags(scope).length()<180)scope=extractTagBlock(cleaned,"main");
        if(scope==null||stripTags(scope).length()<180){
            scope=extractTagBlock(cleaned,"body");
            if(scope==null)scope=cleaned;
            scope=scope.replaceAll("(?is)<(nav|footer|aside)[^>]*>.*?</\\1>"," ");
        }
        String withBreaks=scope
            .replaceAll("(?i)<br\\s*/?>","\n")
            .replaceAll("(?i)</(p|div|h[1-6]|li|tr|blockquote|section|article|pre|dd|dt)>","\n\n")
            .replaceAll("(?i)<(p|h[1-6]|li|blockquote|pre)[^>]*>","\n");
        String plain=TranslationService.entities(withBreaks.replaceAll("(?s)<[^>]+>"," "));
        List<String> paragraphs=new ArrayList<>();
        int totalChars=title.length();
        for(String block:plain.replace("\r\n","\n").replace('\r','\n').split("\n+")){
            String p=block.replaceAll("[ \\t\\u00A0]+"," ").trim();
            if(p.isEmpty()||p.equals(title))continue;
            if(totalChars+p.length()>TranslationService.MAX_CHARACTERS-100)break;
            paragraphs.add(p);
            totalChars+=p.length()+2;
            if(paragraphs.size()>=120)break;
        }
        if(title.isEmpty()&&paragraphs.isEmpty()){
            throw new IOException("未从该网页提取到可读正文（该页面可能是纯前端 JS 渲染或需要登录），可点击「浏览器打开」查看");
        }
        return new WebArticle(url,title,paragraphs);
    }

    private static String extractTagBlock(String html,String tag){
        Matcher m=Pattern.compile("(?is)<"+tag+"(?:\\s[^>]*)?>(.*?)</"+tag+">").matcher(html);
        String best=null;
        while(m.find()){
            String candidate=m.group(1);
            if(best==null||candidate.length()>best.length())best=candidate;
        }
        return best;
    }

    private static String stripTags(String html){
        return html.replaceAll("(?s)<[^>]+>"," ").replaceAll("\\s+"," ").trim();
    }

    private static String cleanInline(String raw){
        return TranslationService.entities(raw.replaceAll("(?s)<[^>]+>","")).replaceAll("\\s+"," ").trim();
    }

    private static Charset detectCharset(String contentType,byte[] bytes){
        Matcher hm=Pattern.compile("(?i)charset=([A-Za-z0-9_\\-]+)").matcher(contentType);
        if(hm.find()){
            try{return Charset.forName(hm.group(1));}catch(Exception ignored){}
        }
        String head=new String(bytes,0,Math.min(bytes.length,4096),StandardCharsets.ISO_8859_1);
        Matcher mm=Pattern.compile("(?i)charset\\s*=\\s*[\"']?([A-Za-z0-9_\\-]+)").matcher(head);
        if(mm.find()){
            try{return Charset.forName(mm.group(1));}catch(Exception ignored){}
        }
        return StandardCharsets.UTF_8;
    }
}
