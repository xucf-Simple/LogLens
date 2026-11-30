package com.loglens.desktop;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import java.util.regex.*;

/** One pinned-device screenrecord job; no UI or assumptions about the Android API level. */
final class ScreenRecording {
    static final String PID_MARKER="LOGLENS_SCREENRECORD_PID=";
    final Adb adb;final String serial,remote="/sdcard/loglens-recording-"+UUID.randomUUID()+".mp4";
    final int bitrateMbps,percent;final boolean showTaps;final Path destination;final Consumer<String> notice;
    final AtomicLong pid=new AtomicLong(-1);final AtomicBoolean stopping=new AtomicBoolean(),finished=new AtomicBoolean();
    volatile int limit=180;volatile long startedAt;volatile Process process;volatile PortableRecording portable;final PortableRecording.Factory portableFactory;
    ScreenRecording(Adb adb,String serial,int bitrate,int percent,boolean taps,Path destination,Consumer<String> notice){this(adb,serial,bitrate,percent,taps,destination,notice,PortableRecording::new);}
    ScreenRecording(Adb adb,String serial,int bitrate,int percent,boolean taps,Path destination,Consumer<String> notice,PortableRecording.Factory factory){this.adb=adb;this.serial=serial;bitrateMbps=bitrate;this.percent=percent;showTaps=taps;this.destination=destination.toAbsolutePath();this.notice=notice;portableFactory=factory;}
    static int timeLimit(String help){
        String text=help.toLowerCase(Locale.ROOT);int start=text.indexOf("--time-limit");if(start<0)return 180;text=text.substring(start);int end=text.indexOf("\n--",2);if(end>0)text=text.substring(0,end);
        if(text.contains("remove the time limit")||text.contains("unlimited")||text.contains("no time limit"))return 1800;
        Matcher maximum=Pattern.compile("(?:maximum|max)[^\\d\\n]{0,48}(\\d+)").matcher(text);if(maximum.find())try{return Math.max(1,Math.min(1800,Integer.parseInt(maximum.group(1))));}catch(NumberFormatException ignored){}return 180;
    }
    static String dimensions(String output,int percent)throws IOException{Matcher matches=Pattern.compile("(\\d+)x(\\d+)").matcher(output);int width=0,height=0;while(matches.find()){width=Integer.parseInt(matches.group(1));height=Integer.parseInt(matches.group(2));}if(width==0||height==0)throw new IOException("无法获取设备屏幕尺寸");return Math.max(16,(width*percent/100+8)/16*16)+"x"+Math.max(16,(height*percent/100+8)/16*16);}
    void stop()throws IOException{
        if(!stopping.compareAndSet(false,true))return;
        try{while(pid.get()<0&&portable==null&&!finished.get())Thread.sleep(25);PortableRecording direct=portable;if(direct!=null){direct.stop();return;}Process current=process;if(pid.get()>0&&!finished.get()&&current!=null&&current.isAlive())adb.exec("-s",serial,"shell","kill","-2",String.valueOf(pid.get()));}
        catch(InterruptedException error){Thread.currentThread().interrupt();throw new IOException("停止录屏已取消",error);}catch(IOException error){stopping.set(false);throw error;}
    }
    Path run()throws IOException{
        String previous=null;boolean changedTaps=false,saved=false;Path partial=null;
        try{
            Files.createDirectories(destination.getParent());if(Files.exists(destination))throw new IOException("保存位置已有同名文件，请更换文件名："+destination);
            try{limit=timeLimit(adb.exec("-s",serial,"shell","screenrecord","--help"));}catch(IOException error){notice.accept("无法读取录屏时长限制，使用兼容设置（180 秒）。");}
            try{previous=adb.exec("-s",serial,"shell","settings","get","system","show_touches").trim();String desired=showTaps?"1":"0";if(!previous.equals(desired)){adb.exec("-s",serial,"shell","settings","put","system","show_touches",desired);changedTaps=true;}}
            catch(IOException error){notice.accept("设备不允许更改触摸显示，将保留当前设置继续录屏。");}
            if(stopping.get())return null;
            String size=percent==100?"":" --size "+dimensions(adb.exec("-s",serial,"shell","wm","size"),percent);
            String command="echo "+PID_MARKER+"$$; exec screenrecord --bit-rate "+(bitrateMbps*1000000)+" --time-limit "+limit+size+" "+remote;
            process=adb.start("-s",serial,"shell","sh","-c",DeviceTools.shellQuote(command));StringBuilder output=new StringBuilder();
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8))){String line;while((line=reader.readLine())!=null){String value=line.trim();if(value.startsWith(PID_MARKER)&&pid.get()<0){try{long parsed=Long.parseLong(value.substring(PID_MARKER.length()).trim());if(parsed>0){pid.set(parsed);startedAt=System.currentTimeMillis();continue;}}catch(NumberFormatException ignored){}}
                output.append(line).append('\n');if(output.length()>16384)output.delete(0,output.length()-16384);
            }}
            int code=process.waitFor();String detail=output.toString().trim();if(pid.get()<=0)throw new IOException("未能启动设备录屏"+(detail.isEmpty()?"（未收到设备进程信息）":"：\n"+detail));
            if(code!=0&&detail.contains("Unable to open")&&detail.contains("Permission denied")&&!stopping.get()){
                notice.accept("设备限制了临时视频写入，正在切换 USB 直传兼容录屏…");startedAt=0;portable=portableFactory.create(this);Path result=portable.run();saved=result!=null;return result;
            }
            if(code!=0&&!(stopping.get()&&(code==130||code==143)))throw new IOException("设备录屏已退出（返回码 "+code+"）"+(detail.isEmpty()?"":"：\n"+detail));
            notice.accept("设备已停止录制，正在保存并生成兼容视频…");partial=Files.createTempFile(destination.getParent(),".loglens-recording-",".mp4");
            adb.exec(120000L,"-s",serial,"pull",remote,partial.toString());validateMp4(partial);VideoCompatibility.normalize(partial);Files.move(partial,destination);partial=null;saved=true;return destination;
        }catch(InterruptedException error){Thread.currentThread().interrupt();throw new IOException("录屏已中断",error);}
        catch(IOException error){throw new IOException(error.getMessage()+(pid.get()>0&&portable==null?"\n设备端临时路径："+remote+"\n尚未确认保存成功，设备端文件予以保留。":""),error);}
        finally{
            finished.set(true);Process current=process;if(portable==null&&current!=null&&current.isAlive()){current.destroy();try{if(!current.waitFor(3,TimeUnit.SECONDS))current.destroyForcibly();}catch(InterruptedException error){Thread.currentThread().interrupt();}}
            if(changedTaps&&previous!=null)try{if(previous.equals("null"))adb.exec("-s",serial,"shell","settings","delete","system","show_touches");else adb.exec("-s",serial,"shell","settings","put","system","show_touches",previous);}catch(IOException error){notice.accept("视频任务已结束，但恢复触摸显示设置失败："+error.getMessage());}
            if(saved||pid.get()<0)try{adb.exec("-s",serial,"shell","rm","-f",remote);}catch(IOException ignored){}
            if(partial!=null)try{Files.deleteIfExists(partial);}catch(IOException ignored){}
        }
    }
    static final class Box{final long at,size,header;final String type;Box(long at,long size,long header,String type){this.at=at;this.size=size;this.header=header;this.type=type;}}
    static List<Box> boxes(RandomAccessFile file,long start,long end)throws IOException{List<Box> boxes=new ArrayList<>();for(long at=start;at<end;){if(end-at<8)throw new IOException("视频容器不完整（截断的 MP4 数据块）");file.seek(at);long size=Integer.toUnsignedLong(file.readInt());byte[] type=new byte[4];file.readFully(type);long header=8;if(size==1){size=file.readLong();header=16;}else if(size==0)size=end-at;if(size<header||size>end-at)throw new IOException("视频容器不完整（MP4 数据块长度无效）");boxes.add(new Box(at,size,header,new String(type,StandardCharsets.US_ASCII)));at+=size;}return boxes;}
    static void validateMp4(Path path)throws IOException{try(RandomAccessFile file=new RandomAccessFile(path.toFile(),"r")){boolean format=false,movie=false,media=false;for(Box box:boxes(file,0,file.length())){format|=box.type.equals("ftyp");movie|=box.type.equals("moov");media|=box.type.equals("mdat")&&box.size>box.header;}if(!format||!movie||!media)throw new IOException("设备返回的视频尚未完成封装或没有有效画面数据，请重新录制后点击“停止录制”保存。");}}
}
