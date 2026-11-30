package com.loglens.desktop;
import com.loglens.core.Record;
import javax.swing.*;import java.io.*;import java.nio.charset.StandardCharsets;import java.util.*;

/** Reuses each session's cancellation generation, buffer, filter and rendering queue. */
final class IosCapture {
    static void begin(Desktop owner,Desktop.Session s,Desktop.DeviceInfo selected,boolean reset){
        owner.remember(s.queryText.getText());s.halt(true);s.file=false;s.wanted=true;s.paused=false;s.connecting=true;s.serial=selected.serial;s.api=0;s.editor.ios=true;s.jdwp=Collections.emptySet();s.recordSupported=false;s.names=Collections.emptyMap();s.pause.setIcon(new StudioIcon("pause"));s.pause.setToolTipText("暂停采集");
        if(reset){s.editor.clearBlankLines();s.buffer.clear();s.force=true;s.dirty=true;s.iosLegacy=false;}final ReplayGuard replay=new ReplayGuard(reset?Collections.emptyList():s.buffer.snapshot(),selected.serial);final long epoch=s.generation;final String udid=selected.serial.substring(4);s.message("正在连接 iPhone · "+selected.label+"…");
        owner.work.submit(()->{Process process=null;try{
            Map<?,?> info=owner.ios.info(udid);Map<String,Object> source=new LinkedHashMap<>();source.put("platform","iOS");source.put("udid",udid);source.put("name",IosBridge.string(info,"DeviceName"));source.put("version",IosBridge.string(info,"ProductVersion"));source.put("transport","USB");
            SwingUtilities.invokeLater(()->{if(epoch==s.generation)s.sourceDevice=source;});
            for(int attempt=s.iosLegacy?1:0;attempt<2&&epoch==s.generation;attempt++){
                boolean legacy=attempt==1||owner.ios.legacyService();String channel=legacy?"传统日志":"结构化日志";long received=0;String error="";
                synchronized(s){if(epoch!=s.generation)return;process=owner.ios.stream(udid,legacy);s.process=process;s.captureStarted=true;}
                try(BufferedReader reader=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8))){String line;while((line=readLine(reader))!=null&&epoch==s.generation){Record row=IosBridge.parse(line,System.currentTimeMillis());if(row==null){if(!line.trim().isEmpty())error=line.length()>8192?line.substring(line.length()-8192):line;continue;}row.source=selected.serial;received++;if(received==1){s.connecting=false;s.iosLegacy=legacy;s.message("已连接 · "+selected.label+" · "+channel);}if(replay.consume(row))continue;s.appendCaptured(row,epoch);}}
                if(epoch!=s.generation)return;int exit=process.waitFor();if(received==0&&!legacy&&IosBridge.fallback(error)){s.message("结构化日志服务不可用，正在尝试传统日志通道…");continue;}
                if(received==0)throw new IOException(error.isEmpty()?"日志服务退出（"+exit+"）":error);s.message("iOS 日志连接已断开，设备可用后自动重连");break;
            }
        }catch(Exception error){if(epoch==s.generation)s.message(IosBridge.explain(error.getMessage()));}finally{if(process!=null)process.destroyForcibly();synchronized(s){if(epoch==s.generation){s.process=null;s.connecting=false;}}}});
    }
    static String readLine(BufferedReader reader)throws IOException{StringBuilder line=new StringBuilder();int ch;while((ch=reader.read())!=-1){if(ch=='\n')return line.toString();if(line.length()>=1048576)throw new IOException("iOS 单条日志超过 1MB，请检查设备输出");line.append((char)ch);}return line.length()==0?null:line.toString();}
}
