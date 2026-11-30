package com.loglens.desktop;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;

/** Supported device-side capture with timestamped USB transport and host-side muxing. */
final class PortableRecording {
    interface Factory {PortableRecording create(ScreenRecording job);}
    final ScreenRecording job;final Path bridge,recorder;final AtomicBoolean stopping=new AtomicBoolean();volatile Process process;volatile long stoppedAt;
    PortableRecording(ScreenRecording job){this(job,tool(Platform.windows()?"media/RecordingBridge.exe":"media/RecordingBridge",Platform.windows()?"build/RecordingBridge.exe":"desktop/macos/RecordingBridge"),tool(Platform.windows()?"media/capture/scrcpy.exe":"media/capture/scrcpy",Platform.windows()?"tools/scrcpy/scrcpy.exe":"tools/macos/scrcpy"));}
    PortableRecording(ScreenRecording job,Path bridge,Path recorder){this.job=job;this.bridge=bridge;this.recorder=recorder;}
    static Path tool(String installed,String development){Path root=Paths.get(System.getProperty("loglens.home",System.getProperty("user.dir")));Path path=root.resolve(installed);return Files.isRegularFile(path)?path:root.resolve(development);}
    synchronized void stop()throws IOException{if(stopping.compareAndSet(false,true))stoppedAt=System.currentTimeMillis();Process current=process;if(current!=null&&current.isAlive()){current.getOutputStream().write("STOP\n".getBytes(StandardCharsets.US_ASCII));current.getOutputStream().flush();}}
    Path run()throws IOException,InterruptedException{
        if(stopping.get()||job.stopping.get())return null;
        if(!Files.isRegularFile(bridge)||!Files.isRegularFile(recorder))throw new IOException("兼容录屏组件缺失，请重新安装完整的 LogLens 安装包。");
        Path partial=Files.createTempFile(job.destination.getParent(),".loglens-usb-recording-",".mkv");boolean saved=false;StringBuilder detail=new StringBuilder();
        try{
            List<String> args=new ArrayList<>(Arrays.asList(bridge.toString(),recorder.toString(),"--serial="+job.serial,"--no-window","--no-audio","--no-playback","--no-control","--no-clipboard-autosync","--no-power-on","--video-codec=h264","--video-bit-rate="+(job.bitrateMbps*1000000),"--max-fps=30","--time-limit="+job.limit,"--record-format=mkv","--record="+partial));
            if(job.percent!=100){String size=ScreenRecording.dimensions(job.adb.exec("-s",job.serial,"shell","wm","size"),job.percent);String[] sides=size.split("x");args.add("--max-size="+Math.max(Integer.parseInt(sides[0]),Integer.parseInt(sides[1])));}
            ProcessBuilder builder=new ProcessBuilder(args).redirectErrorStream(true);Path adbPath=Paths.get(job.adb.path);builder.environment().put("ADB",Files.isRegularFile(adbPath)?adbPath.toAbsolutePath().toString():job.adb.path);builder.environment().put("SCRCPY_SERVER_PATH",recorder.getParent().resolve("scrcpy-server").toAbsolutePath().toString());
            synchronized(this){process=builder.start();job.process=process;if(stopping.get()||job.stopping.get())stop();}
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8))){String line;while((line=reader.readLine())!=null){detail.append(line).append('\n');if(detail.length()>16384)detail.delete(0,detail.length()-16384);if(line.contains("Recording started")){job.startedAt=System.currentTimeMillis();job.notice.accept("兼容录屏已开始，画面通过 USB 直接保存到电脑。");}}}
            int code=process.waitFor();if(code!=0)throw new IOException("兼容录屏已退出（返回码 "+code+"）：\n"+detail.toString().trim());
            if(job.startedAt==0||Files.size(partial)==0){if(stopping.get()||job.stopping.get())return null;throw new IOException("设备未返回有效录像：\n"+detail.toString().trim());}
            job.notice.accept("设备已停止录制，正在保存并生成兼容视频…");double seconds=Math.max(1.0/30,((stoppedAt>0?stoppedAt:System.currentTimeMillis())-job.startedAt)/1000.0);VideoCompatibility.normalize(partial,seconds);ScreenRecording.validateMp4(partial);Files.move(partial,job.destination);saved=true;return job.destination;
        }catch(IOException error){throw new IOException(error.getMessage()+(Files.size(partial)>0?"\n尚未完成处理的本地录像已保留："+partial:""),error);}
        finally{if(process!=null&&process.isAlive())try{stop();if(!process.waitFor(12,java.util.concurrent.TimeUnit.SECONDS))process.destroyForcibly();}catch(IOException ignored){}if(saved||Files.size(partial)==0)Files.deleteIfExists(partial);}
    }
}
