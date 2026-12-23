package com.loglens.desktop;
import javax.swing.*;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** UI evidence rules plus real loopback IPC. No phone, external server, CA install or firewall change. */
public final class ProxyDiagnosticsTest {
    static int checks;static Desktop d;static NetworkWorkspace n;static ProxyDiagnostics v;
    static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    static void edt(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
    static void save(BufferedImage image,Path file){try{ImageIO.write(image,"png",file.toFile());}catch(IOException error){throw new UncheckedIOException(error);}}
    static Map<String,Object> event(String code,String client){return WorkspaceState.map("event","proxyDiagnostic","code",code,"client",client,"run","fixture-run");}
    static void waitFor(java.util.function.BooleanSupplier condition)throws Exception{long end=System.nanoTime()+10_000_000_000L;boolean[] ready={false};while(System.nanoTime()<end){edt(()->{n.flushFlows();ready[0]=condition.getAsBoolean();});if(ready[0])return;Thread.sleep(20);}throw new AssertionError("timed out waiting for IPC evidence");}
    public static void main(String[] args){try{
        Path out=Paths.get(args[1]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.networkPython",args[0]);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());
        edt(()->{Desktop.theme();d=new Desktop(true);d.refreshTimer.stop();d.active.queryText.setText("tag:Retained");d.workspace.showNetwork("connect");n=d.workspace.network;n.flush.stop();v=n.diagnostics;
            check(n.bridge.process==null,"opening diagnostic page starts no network engine");check(v.summary.getText().contains("未启动"),"initial listener is unverified");
            n.setProxyStatus(WorkspaceState.map("running",true,"diagnosticRun","fixture-run","host","0.0.0.0","port",8899,"tls",true,"certificate","fixture-public.pem"));
            check(v.summary.getText().contains("CA 已生成")&&v.summary.getText().contains("设备信任待验证"),"generated CA is never treated as device trust");
            v.receive(event("CLIENT_CONNECTED","127.0.0.1"));v.receive(event("CLIENT_TLS_OK","127.0.0.1"));v.flush();check(v.summary.getText().contains("仅观察到本机来源"),"local TLS is not phone connectivity evidence");
            Map<String,Object> blocked=event("CLIENT_REJECTED","192.0.2.163");blocked.put("allowed","192.0.2.139");blocked.put("url","https://PRIVATE.invalid/?token=PRIVATE");v.receive(blocked);v.flush();check(v.advice.getText().contains("192.0.2.163")&&v.advice.getText().contains("192.0.2.139")&&v.advice.getText().contains("被允许列表拒绝"),"observed ACL rejection gives actual source and allowed IP");check(!v.text().contains("PRIVATE"),"diagnostic rows omit URL and credential payloads");
            Map<String,Object> tlsFail=event("CLIENT_TLS_FAILED","192.0.2.163");tlsFail.put("target","mtalk.google.com:443");tlsFail.put("tlsReason","cert_rejected");tlsFail.put("tlsAlert","TLSV1_ALERT_UNKNOWN_CA");
            v.receive(event("CLIENT_ALLOWED","192.0.2.163"));v.receive(tlsFail);v.flush();check(v.advice.getText().contains("不能据此认定证书未安装")&&v.text().contains("mtalk.google.com:443")&&v.text().contains("TLSV1_ALERT_UNKNOWN_CA")&&v.text().contains("客户端拒绝调试证书"),"TLS failure reports target host and structured reason while keeping overall cause unconfirmed");
            Map<String,Object> tlsOk=event("CLIENT_TLS_OK","192.0.2.163");tlsOk.put("target","api.example.test:443");tlsOk.put("alpn","h2");
            v.receive(tlsOk);v.flush();check(v.advice.getText().contains("曾有 TLS 握手失败")&&v.summary.getText().contains("曾握手失败")&&v.text().contains("api.example.test:443")&&v.text().contains("HTTP/2"),"other successful connections report target/ALPN and do not hide prior TLS failures");
            v.probeResult(WorkspaceState.map("running",true,"recentClients",WorkspaceState.map("192.0.2.163",WorkspaceState.map("https",true,"tlsVerified",true))));check(v.summary.getText().contains("曾握手失败"),"snapshot cannot overwrite more specific live failure evidence");
            v.clear.doClick();check(v.rows.getRowCount()==0&&v.running&&v.clients.containsKey("192.0.2.163"),"clear affects display only, not connection evidence or proxy");
            v.status(WorkspaceState.map("running",true,"diagnosticRun","next-run","host","0.0.0.0","port",8899,"tls",true,"certificate","fixture-public.pem"));check(v.clients.isEmpty()&&v.problem.isEmpty(),"new listener run clears old connection conclusions");v.receive(blocked);v.flush();check(v.clients.isEmpty(),"stale previous-run events ignored");
            v.probeResult(WorkspaceState.map("running",true,"recentClients",WorkspaceState.map("192.0.2.5",WorkspaceState.map("https",true,"tlsVerified",false))));check(!v.clients.get("192.0.2.5").tlsOk,"HTTPS address alone does not prove client TLS trust");
            v.note("fixture initial");v.table.setRowSelectionInterval(0,0);int selection=v.table.getSelectedRow();v.note("fixture append");check(v.table.getSelectedRow()==selection,"appending events retains selected row");v.table.clearSelection();
            for(int i=0;i<1000;i++){Map<String,Object> e=WorkspaceState.map("event","proxyDiagnostic","run","next-run","code","CLIENT_CONNECTED","client","192.0.2."+(i%254+1));v.receive(e);}check(v.incoming.size()<=256&&v.dropped.get()>0,"event queue is bounded with explicit drop count");for(int i=0;i<3;i++)v.flush();check(v.clients.size()<=64,"source evidence cache bounded");for(int i=0;i<400;i++)v.note("bounded fixture "+i);check(v.rows.getRowCount()==300,"history bound is 300 rows");
            v.operation("start","失败",Collections.emptyMap(),new IOException("address already in use PRIVATE"));check(v.advice.getText().contains("端口被占用")&&!v.text().contains("PRIVATE"),"port conflict actionable without echoing raw errors");
            for(int width:new int[]{1920,1366,800}){d.root.setSize(width,900);for(int i=0;i<8;i++){ReferencePreview.invalidate(d.root);Desktop.layout(d.root);}check(v.table.getParent().getWidth()>240&&v.table.getParent().getHeight()>60,"diagnostic viewport visible at "+width+" "+v.table.getParent().getSize());check(n.start.getWidth()>0&&n.stop.getWidth()>0,"proxy controls retained at "+width);BufferedImage image=new BufferedImage(width,900,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();d.root.paint(g);g.dispose();save(image,out.resolve("proxy-diagnostics-"+width+".png"));}
            check(d.sessions.size()==1&&d.active.queryText.getText().equals("tag:Retained"),"diagnosis leaves log session and filter untouched");
            n.setProxyStatus(WorkspaceState.map("running",false));
            n.call("start",WorkspaceState.map("host","127.0.0.1","port",0,"tls",false,"allowed",""),n::setProxyStatus);
        });waitFor(()->Boolean.TRUE.equals(n.proxyStatus.get("running")));int actual=((Number)n.proxyStatus.get("port")).intValue();
        try(Socket socket=new Socket("127.0.0.1",actual)){socket.setSoTimeout(5000);socket.getOutputStream().write("GET / HTTP/1.1\r\nHost: loglens.local\r\nAuthorization: PRIVATE\r\n\r\n".getBytes(StandardCharsets.US_ASCII));ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] data=new byte[2048];int size;while((size=socket.getInputStream().read(data))!=-1)bytes.write(data,0,size);check(new String(bytes.toByteArray(),StandardCharsets.UTF_8).contains("200"),"real proxy guide still forwards successfully");}
        waitFor(()->v.text().contains("连接引导页已返回"));edt(()->{check(v.summary.getText().contains("127.0.0.1:"+actual),"actual port comes from backend, not draft field");check(v.summary.getText().contains("仅观察到本机来源"),"real loopback request not labeled phone success");check(!v.text().contains("PRIVATE"),"real transport diagnostic omits request authorization");n.lab.probePhone();});waitFor(()->v.text().contains("接入检查完成"));
        edt(()->{check(n.page.equals("connect"),"phone probe stays in inline diagnosis page");n.call("stop",Collections.emptyMap(),n::setProxyStatus);});waitFor(()->!Boolean.TRUE.equals(n.proxyStatus.get("running")));
        Process process=n.bridge.process;edt(()->n.close());if(process!=null)check(process.waitFor(8,TimeUnit.SECONDS),"network component closed cleanly");edt(()->{for(Desktop.Session s:d.sessions){s.halt(false);s.editor.disposeQueue();}d.work.shutdownNow();d.logFilterWork.shutdownNow();d.monitor.shutdownNow();});
        Files.write(out.resolve("validation.json"),("{\"result\":\"PASS\",\"checks\":"+checks+",\"boundedMetadata\":true,\"evidenceNotGuesses\":true,\"loopbackIPC\":true,\"forwardingPreserved\":true,\"noPhoneOrSystemChanges\":true}").getBytes(StandardCharsets.UTF_8));System.out.println("PASS proxy diagnostics: "+checks+" assertions; ACL/TLS/local evidence, bounded private metadata, responsive UI and real loopback lifecycle");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
