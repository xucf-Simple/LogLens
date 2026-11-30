package com.loglens.desktop;

import com.loglens.core.*;
import com.loglens.core.Record;
import java.awt.Point;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Fixed local snapshot, explicit sections, sanitized text only, and atomic ZIP replacement. */
final class DiagnosticBundle {
    static final int MAX_ROWS=5000,MAX_CHARS=2*1024*1024;
    static final class Options {
        final boolean environment,session,proxy,operations,logs,screenshot;
        Options(boolean e,boolean s,boolean p,boolean o,boolean l,boolean image){environment=e;session=s;proxy=p;operations=o;logs=l;screenshot=image;}
    }
    static final class Snapshot {
        final Map<String,Object> environment,session,proxy;final List<Map<String,Object>> operations;final long capturedAt=System.currentTimeMillis();
        final LogArchive archive;final ApplicationService.Target target;final int total;final boolean clipped;final Set<String> identifiers=new HashSet<>();
        Snapshot(Map<String,Object> e,Map<String,Object> s,Map<String,Object> p,List<Map<String,Object>> o,LogArchive a,ApplicationService.Target t,int total,boolean clipped){environment=e;session=s;proxy=p;operations=o;archive=a;target=t;this.total=total;this.clipped=clipped;if(t!=null)identifier(t.device.serial);}
        void identifier(String id){if(id!=null&&!id.isEmpty()&&!id.equals("file"))identifiers.add(id);}
    }
    static String identity(String value){if(value==null||value.isEmpty()||value.equals("file"))return value;try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder s=new StringBuilder("device#");for(int i=0;i<6;i++)s.append(String.format(Locale.ROOT,"%02x",bytes[i]&255));return s.toString();}catch(Exception e){throw new IllegalStateException(e);}}
    static String version(){try(InputStream in=DiagnosticBundle.class.getResourceAsStream("/META-INF/loglens-version.txt")){if(in!=null){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] v=new byte[128];int size=in.read(v);if(size>0)b.write(v,0,size);return new String(b.toByteArray(),StandardCharsets.UTF_8).trim();}}catch(IOException ignored){}return "unversioned-source";}
    static Snapshot capture(Desktop.Session s){
        if(!javax.swing.SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Capture UI state on EDT");
        Desktop d=s.getOwner();Desktop.DeviceInfo device=(Desktop.DeviceInfo)s.device.getSelectedItem();ApplicationBar bar=s.applications;
        Map<String,Object> env=WorkspaceState.map("loglensVersion",version(),"os",System.getProperty("os.name"),"osVersion",System.getProperty("os.version"),"architecture",System.getProperty("os.arch"),"javaVersion",System.getProperty("java.version"),"javaVendor",System.getProperty("java.vendor"),"device",device==null?Collections.emptyMap():WorkspaceState.map("id",identity(device.serial),"label",device.label,"online",device.online,"platform",s.file?"imported-file":device.ios()?"iOS":"Android"));
        if(bar.selected!=null&&device!=null&&device.serial.equals(bar.selectedDevice))env.put("application",WorkspaceState.map("id",bar.selected.id,"version",bar.selected.versionText(),"verified",bar.verified&&device!=null&&device.serial.equals(bar.selectedDevice)));
        Point at=s.editor.scroll.getViewport().getViewPosition();Map<String,Object> state=WorkspaceState.map("filter",s.queryText.getText(),"source",s.file?"imported-file":"device","cacheDevice",identity(s.cacheDevice),"paused",s.paused,"wanted",s.wanted,"connecting",s.connecting,"transportAlive",s.process!=null&&s.process.isAlive(),"generation",s.generation,"filtering",s.filtering,"pendingRender",s.editor.pending!=null,"followLatest",s.editor.follow,"wrap",s.editor.wrap,"displayLimit",s.displayLimit,"cacheRows",s.buffer.size(),"cacheCharacterLimit",s.buffer.limit,"evictedRows",s.buffer.dropped,"matchedRows",s.matchedCount,"visibleRows",s.editor.records.size(),"documentRevision",s.editor.documentRevision,"viewportX",at.x,"viewportY",at.y,"openSessions",d.sessions.size(),"captureState",s.state.getText());
        Map<String,Object> proxy=new LinkedHashMap<>();NetworkWorkspace n=d.workspace==null?null:d.workspace.network;
        proxy.put("workspaceOpened",n!=null);
        if(n!=null){for(String key:Arrays.asList("running","host","port","tls","fingerprint","diagnosticRun"))if(n.proxyStatus.containsKey(key))proxy.put(key,n.proxyStatus.get(key));proxy.put("observedAt",System.currentTimeMillis());proxy.put("summary",n.diagnostics.summary.getText());proxy.put("advice",n.diagnostics.advice.getText());proxy.put("recentEvents",n.diagnostics.text());proxy.put("draft",WorkspaceState.map("bind",n.bind.getSelectedIndex()==0?"127.0.0.1":"0.0.0.0","port",n.port.getValue(),"allowed",n.allowed.getText(),"decryptHttps",n.decrypt.isSelected()));proxy.put("draftIsNotAppliedState",true);}
        List<Record> source=s.buffer.snapshot(),rows=new ArrayList<>();int chars=0;boolean clipped=false;
        for(int i=source.size()-1;i>=0&&rows.size()<MAX_ROWS;i--){Record r=source.get(i);int room=MAX_CHARS-chars;if(room<=0)break;String body=r.message;if(body.length()>room){body=body.substring(0,room)+"\n[诊断包日志正文已截断]";clipped=true;}Record copy=new Record(r.time,r.pid,r.tid,r.level,r.tag,body);copy.nanoPart=r.nanoPart;copy.app=r.app;copy.process=r.process;copy.platform=r.platform;copy.subsystem=r.subsystem;copy.category=r.category;copy.system=r.system;copy.source=r.source;rows.add(copy);chars+=body.length();}
        Collections.reverse(rows);ApplicationService.Target target=bar.target();Snapshot snapshot=new Snapshot(env,state,proxy,s.diagnosticEvents.snapshot(),new LogArchive(rows,s.queryText.getText(),new HashSet<>(s.mine),Collections.emptyMap()),target,source.size(),clipped||rows.size()<source.size());if(device!=null)snapshot.identifier(device.serial);snapshot.identifier(s.serial);snapshot.identifier(s.cacheDevice);snapshot.identifier(bar.selectedDevice);return snapshot;
    }
    static final class Prepared {
        final LinkedHashMap<String,byte[]> files;final Snapshot snapshot;final Options options;
        Prepared(LinkedHashMap<String,byte[]> files,Snapshot s,Options o){this.files=files;snapshot=s;options=o;}
        String preview(){StringBuilder b=new StringBuilder("固定快照 · "+new Date()+"\n关键词脱敏已启用；请检查仍需隐藏的业务信息。\n截图不参与文字脱敏，仅在导出时按已选设备采集。\n");for(Map.Entry<String,byte[]> e:files.entrySet()){b.append("\n—— ").append(e.getKey()).append(" · ").append(e.getValue().length).append(" bytes ——\n");String text=new String(e.getValue(),StandardCharsets.UTF_8);b.append(text,0,Math.min(200000,text.length()));if(text.length()>200000)b.append("\n[此文件预览只显示前 200000 字符；ZIP 保留本次快照的完整脱敏文件]");}return b.toString();}
        void write(Path output,ApplicationService service)throws Exception{
            byte[] image=null;if(options.screenshot){if(snapshot.target==null||snapshot.target.device.ios())throw new IOException("此快照没有可截图的 Android 设备");image=service.owner.adb.bytes(20*1024*1024,15000,"-s",snapshot.target.device.serial,"exec-out","screencap","-p");if(image.length<8||image[0]!=(byte)137||image[1]!=80||image[2]!=78||image[3]!=71)throw new IOException("设备未返回有效 PNG，诊断包未写入");}
            Path stage=Files.createTempFile(output.toAbsolutePath().getParent(),"loglens-diagnostics-",".zip.tmp");try{try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(stage))){for(Map.Entry<String,byte[]> e:files.entrySet())entry(zip,e.getKey(),e.getValue());if(image!=null)entry(zip,"screenshot.png",image);}try{Files.move(stage,output,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(stage,output,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(stage);}
        }
    }
    static void entry(ZipOutputStream zip,String name,byte[] data)throws IOException{zip.putNextEntry(new ZipEntry(name));zip.write(data);zip.closeEntry();}
    static void json(Map<String,byte[]> files,String name,Object v){files.put(name,Json.write(DiagnosticRedactor.value(v)).getBytes(StandardCharsets.UTF_8));}
    static Object anonymize(Object value,List<String> ids){
        if(value instanceof String){String text=(String)value;for(String id:ids)if(text.equals(id)||id.length()>=6)text=text.replace(id,identity(id));return text;}
        if(value instanceof Map){Map<String,Object> out=new LinkedHashMap<>();for(Map.Entry<?,?> e:((Map<?,?>)value).entrySet())out.put(String.valueOf(e.getKey()),anonymize(e.getValue(),ids));return out;}
        if(value instanceof Collection){List<Object> out=new ArrayList<>();for(Object item:(Collection<?>)value)out.add(anonymize(item,ids));return out;}return value;
    }
    static Prepared prepare(Snapshot s,Options o)throws IOException{
        LinkedHashMap<String,byte[]> files=new LinkedHashMap<>();
        // Keep logs first so the existing ZIP log importer finds the compatible archive first.
        if(o.logs){List<Record> rows=new ArrayList<>();for(Record r:s.archive.records){Record c=new Record(r.time,r.pid,r.tid,r.level,DiagnosticRedactor.text(r.tag),DiagnosticRedactor.text(r.message));c.nanoPart=r.nanoPart;c.app=DiagnosticRedactor.text(r.app);c.process=DiagnosticRedactor.text(r.process);c.platform=r.platform;c.subsystem=DiagnosticRedactor.text(r.subsystem);c.category=DiagnosticRedactor.text(r.category);c.system=r.system;rows.add(c);}Set<String> mine=new HashSet<>();for(String id:s.archive.mine)mine.add(DiagnosticRedactor.text(id));ByteArrayOutputStream bytes=new ByteArrayOutputStream();new LogArchive(rows,DiagnosticRedactor.text(s.archive.filter),mine,Collections.emptyMap()).write(bytes);files.put("logs.json",bytes.toByteArray());}
        if(o.environment){json(files,"environment.json",s.environment);files.put("environment.txt",files.get("environment.json"));}if(o.session)json(files,"session.json",s.session);if(o.proxy)json(files,"proxy.json",s.proxy);if(o.operations)json(files,"operations.json",s.operations);
        List<String> entries=new ArrayList<>(files.keySet());if(o.screenshot)entries.add("screenshot.png");
        json(files,"manifest.json",WorkspaceState.map("format","LogLens diagnostics v2","capturedAt",s.capturedAt,"files",entries,"logCacheRows",s.total,"includedLogRows",o.logs?s.archive.records.size():0,"logsTruncated",o.logs&&s.clipped,"maxRows",MAX_ROWS,"maxMessageCharacters",MAX_CHARS,"keywordRedaction",true,"screenshotTextRedacted",false,"deviceIdentifiers","sha256-prefix","scope","Local snapshot; no automatic system changes or network upload. CA generated does not prove device trust."));
        files.put("README.txt",("LogLens 诊断包 v2\n由用户显式导出，仅保存到本机。包含内容以 manifest.json 为准。\n日志取当前会话最近最多 5000 条、正文合计 2Mi 字符；截断在清单中标记。logs.json 可重新导入 LogLens。\n密码、Token、Cookie、API Key、私钥与 URL 凭据按关键词脱敏；任意业务文本仍须手动检查。截图为显式选择，不能自动脱敏，导出时采集。\n运行状态来自快照；代理草稿与实际监听分开。TLS 成功只证明对应连接；未收到连接无法判定具体网络阻断原因。\n").getBytes(StandardCharsets.UTF_8));
        List<String> ids=new ArrayList<>(s.identifiers);ids.sort((a,b)->Integer.compare(b.length(),a.length()));for(Map.Entry<String,byte[]> entry:files.entrySet()){String text=new String(entry.getValue(),StandardCharsets.UTF_8);if(entry.getKey().endsWith(".json")||entry.getKey().equals("environment.txt"))text=NetworkWorkspace.pretty(Json.write(anonymize(Json.read(text),ids)));else text=String.valueOf(anonymize(text,ids));entry.setValue(text.getBytes(StandardCharsets.UTF_8));}return new Prepared(files,s,o);
    }
}
