package com.loglens.desktop;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Convert sparse device frames to a portable, video-only, constant-rate MP4. */
final class VideoCompatibility {
    private static final ScheduledExecutorService WATCH=Executors.newSingleThreadScheduledExecutor(r->{Thread thread=new Thread(r,"recording-encode-watch");thread.setDaemon(true);return thread;});
    static Path encoder()throws IOException{Path root=Paths.get(System.getProperty("loglens.home",System.getProperty("user.dir")));Path file=root.resolve(Platform.windows()?"media/ffmpeg.exe":"media/ffmpeg");if(!Files.isRegularFile(file))file=root.resolve(Platform.windows()?"tools/ffmpeg/ffmpeg.exe":"tools/macos/ffmpeg");if(!Files.isRegularFile(file))throw new IOException("录屏视频处理组件缺失，请重新安装完整的 LogLens 安装包。");return file;}
    static void normalize(Path source)throws IOException{normalize(source,0);}
    static void normalize(Path source,double seconds)throws IOException{
        Path output=Files.createTempFile(source.toAbsolutePath().getParent(),".loglens-compatible-",".mp4");Process process=null;ScheduledFuture<?> timeout=null;AtomicBoolean expired=new AtomicBoolean();
        try{
            String duration=String.format(Locale.ROOT,"%.3f",seconds);String filter="fps=30:start_time=0,setsar=1"+(seconds>0?",tpad=stop_mode=clone:stop_duration="+duration:"");
            List<String> command=new ArrayList<>(Arrays.asList(encoder().toString(),"-hide_banner","-loglevel","error","-nostdin","-y","-i",source.toString(),"-map","0:v:0","-an","-vf",filter,"-fps_mode","cfr","-c:v","libx264","-preset","veryfast","-crf","20","-profile:v","baseline","-pix_fmt","yuv420p","-threads","2","-movflags","+faststart"));if(seconds>0){command.add("-t");command.add(duration);}command.add(output.toString());process=new ProcessBuilder(command).redirectErrorStream(true).start();
            Process encoding=process;timeout=WATCH.schedule(()->{expired.set(true);encoding.destroyForcibly();},30,TimeUnit.MINUTES);StringBuilder errors=new StringBuilder();try(Reader reader=new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8)){char[] block=new char[2048];int size;while((size=reader.read(block))>=0){errors.append(block,0,size);if(errors.length()>16384)errors.delete(0,errors.length()-16384);}}
            int code=process.waitFor();if(expired.get())throw new IOException("生成兼容视频超时，设备端原视频已保留。");if(code!=0)throw new IOException("生成兼容视频失败（返回码 "+code+"）："+errors.toString().trim());
            ScreenRecording.validateMp4(output);Files.move(output,source,StandardCopyOption.REPLACE_EXISTING);
        }catch(InterruptedException error){Thread.currentThread().interrupt();throw new IOException("生成兼容视频已中断",error);}finally{if(timeout!=null)timeout.cancel(false);if(process!=null&&process.isAlive())process.destroyForcibly();Files.deleteIfExists(output);}
    }
}
