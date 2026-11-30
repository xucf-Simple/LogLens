package com.loglens.desktop;

import com.loglens.core.Record;
import com.sun.net.httpserver.HttpServer;
import javax.swing.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicReference;

public final class LogAiTest {
    private static void check(boolean value,String message) { if(!value)throw new AssertionError(message); }

    public static void main(String[] args) {
        HttpServer server=null;
        try {
            Path dir=Paths.get(args[0]).toAbsolutePath();
            Files.createDirectories(dir);
            System.setProperty("loglens.statePath",dir.resolve("workspace.json").toString());
            Record row=new Record(1,2,3,"W","Sample","fatal failure\nAuthorization: Bearer sample-secret\npassword=x-secret");
            String preview=LogAiService.preview(row);
            check(preview.contains("fatal failure")&&!preview.contains("sample-secret")&&!preview.contains("x-secret"),"preview redacts credentials");
            AtomicReference<String> wire=new AtomicReference<>(), auth=new AtomicReference<>();
            server=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);
            server.createContext("/parse",exchange->{
                auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                wire.set(new String(PackageInfo.readBounded(exchange.getRequestBody(),65536),StandardCharsets.UTF_8));
                byte[] response="{\"choices\":[{\"message\":{\"content\":\"输出含义\"}}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200,response.length);
                try(java.io.OutputStream output=exchange.getResponseBody()){output.write(response);}
            });
            server.createContext("/redirect",exchange->{
                exchange.getResponseHeaders().set("Location","/parse");
                exchange.sendResponseHeaders(307,-1);
                exchange.close();
            });
            server.start();
            String base="http://localhost:"+server.getAddress().getPort();
            String fakeKey="fixture-credential-not-a-real-key";
            String result=new LogAiService(new URL(base+"/parse")).analyze(preview,fakeKey,new TranslationService.Call());
            check(result.equals("输出含义")&&("Bearer "+fakeKey).equals(auth.get()),"Bearer and response text handled");
            check(wire.get().contains(LogAiService.MODEL)&&wire.get().contains("fatal failure")&&!wire.get().contains("sample-secret"),"only sanitized preview reaches API");
            wire.set(null);
            try{
                new LogAiService(new URL(base+"/redirect")).analyze(preview,fakeKey,new TranslationService.Call());
                throw new AssertionError("redirect accepted");
            }catch(java.io.IOException expected){check(expected.getMessage().contains("307")&&wire.get()==null,"redirect refused");}
            SwingUtilities.invokeAndWait(()->{
                Desktop.theme();
                Desktop owner=new Desktop(true);
                DetailPane details=owner.active.chrome.details;
                details.select(row,owner.active.editor.format);
                check(details.ai!=null&&details.ai.getParent()!=null,"AI panel mounted under body");
                check(details.body.getText().equals(row.message),"original displayed log remains intact");
                details.clear();
                check(wire.get()==null&&owner.workspace.toolActivity.records.isEmpty(),"selecting or clearing details never sends");
                owner.refreshTimer.stop();
                owner.work.shutdownNow();owner.monitor.shutdownNow();
            });
            System.out.println("PASS LongCat log preview, request and redirect handling, untouched raw log and no automatic send");
            System.exit(0);
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
        finally { if(server!=null)server.stop(0); }
    }
}
