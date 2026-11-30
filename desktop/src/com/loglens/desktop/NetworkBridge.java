package com.loglens.desktop;

import com.loglens.core.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Private JSON-lines child-process bridge. No management server or system proxy changes. */
final class NetworkBridge {
    final Desktop owner;final AtomicLong sequence=new AtomicLong();final Map<String,CompletableFuture<Map<String,Object>>> pending=new ConcurrentHashMap<>();
    volatile Process process;BufferedWriter input;Consumer<Map<String,Object>> flow=ignored->{},events=ignored->{};volatile String diagnostic="";
    NetworkBridge(Desktop owner){this.owner=owner;}
    static Path folder(){return StoragePaths.network();}
    synchronized void ensure()throws IOException{
        if(process!=null&&process.isAlive())return;for(CompletableFuture<?> old:pending.values())old.completeExceptionally(new IOException("网络组件已重启"));pending.clear();
        File home=new File(System.getProperty("loglens.home",System.getProperty("user.dir")));File engine=new File(home,"network/engine.py");if(!engine.isFile())engine=new File("network/engine.py").getAbsoluteFile();
        String python=System.getProperty("loglens.networkPython",new File(home,Platform.windows()?"network/runtime/python.exe":"network/runtime/bin/python3").getAbsolutePath());if(!new File(python).isFile())throw new IOException("网络运行组件缺失，请安装完整的 0.8.0 或更高版本。");
        Files.createDirectories(folder());Process child=new ProcessBuilder(python,"-B","-u",engine.getAbsolutePath(),"--state",folder().toString()).start();process=child;input=new BufferedWriter(new OutputStreamWriter(child.getOutputStream(),StandardCharsets.UTF_8));
        Thread errors=new Thread(()->{try(BufferedReader in=new BufferedReader(new InputStreamReader(child.getErrorStream(),StandardCharsets.UTF_8))){String line;StringBuilder tail=new StringBuilder();while((line=in.readLine())!=null){tail.append(line).append('\n');if(tail.length()>8192)tail.delete(0,tail.length()-8192);diagnostic=tail.toString();}}catch(IOException ignored){}},"loglens-network-errors");errors.setDaemon(true);errors.start();
        Thread reader=new Thread(()->{try(BufferedReader in=new BufferedReader(new InputStreamReader(child.getInputStream(),StandardCharsets.UTF_8))){String line;while((line=in.readLine())!=null){if(line.length()>4*1024*1024)throw new IOException("网络组件返回的消息过大");Object parsed=Json.read(line);if(!(parsed instanceof Map))continue;Map<String,Object> value=(Map<String,Object>)parsed;if("flow".equals(value.get("event"))&&value.get("flow") instanceof Map)flow.accept((Map<String,Object>)value.get("flow"));else if(!"reply".equals(value.get("event")))events.accept(value);else if("reply".equals(value.get("event"))){CompletableFuture<Map<String,Object>> task=pending.remove(String.valueOf(value.get("id")));if(task==null)continue;if(Boolean.TRUE.equals(value.get("ok")))task.complete(value.get("result") instanceof Map?(Map<String,Object>)value.get("result"):new LinkedHashMap<>());else task.completeExceptionally(new IOException(Objects.toString(value.get("error"),"网络操作失败")));}}}catch(Exception e){diagnostic=e.toString();}finally{if(process==child){process=null;events.accept(WorkspaceState.map("event","proxyDiagnostic","code","ENGINE_EXIT"));for(CompletableFuture<?> task:pending.values())task.completeExceptionally(new IOException("网络后台已退出："+diagnostic));pending.clear();}}},"loglens-network-events");reader.setDaemon(true);reader.start();
    }
    static final class Call {final String id;final CompletableFuture<Map<String,Object>> future;Call(String id,CompletableFuture<Map<String,Object>> future){this.id=id;this.future=future;}}
    Call call(String action,Map<String,Object> values){String id=Long.toString(sequence.incrementAndGet());CompletableFuture<Map<String,Object>> result=new CompletableFuture<>();try{synchronized(this){ensure();Map<String,Object> message=new LinkedHashMap<>(values);message.put("id",id);message.put("action",action);pending.put(id,result);input.write(Json.write(message));input.newLine();input.flush();}}catch(Exception e){pending.remove(id);result.completeExceptionally(e);}return new Call(id,result);}
    Call call(String action){return call(action,Collections.emptyMap());}
    void cancel(String id){call("cancel",WorkspaceState.map("target",id));}
    void close(){Process child=process;if(child==null)return;Call stop=call("shutdown");owner.work.submit(()->{try{stop.future.get(5,TimeUnit.SECONDS);child.waitFor(5,TimeUnit.SECONDS);}catch(Exception ignored){}finally{if(child.isAlive())child.destroyForcibly();}});}
    static String error(Throwable error){while(error.getCause()!=null)error=error.getCause();return Objects.toString(error.getMessage(),error.toString());}
}
