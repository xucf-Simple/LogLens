package com.loglens.desktop;

import javax.swing.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.awt.image.BufferedImage;
import com.loglens.core.Json;

/** Explicit opt-in, read-only hardware probe. Never run by the package builder. */
public final class LiveReadProbe {
    static Desktop desktop;static Desktop.Session session;
    static void on(Runnable work)throws Exception{SwingUtilities.invokeAndWait(work);}
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args){try{
        if(args.length!=3)throw new IllegalArgumentException("Requires ADB executable, authorized serial and report path");
        System.setProperty("java.awt.headless","true");
        Adb adb=new Adb(args[0]);String serial=args[1];
        on(()->{Desktop.theme();desktop=new Desktop(true,adb);session=desktop.active;session.device.addItem(new Desktop.DeviceInfo(serial,"Read-only live probe",true,"device"));session.begin(true);});
        long until=System.currentTimeMillis()+20000;
        boolean retried=false;while(session.buffer.size()==0&&System.currentTimeMillis()<until){Thread.sleep(100);if(session.protoDisabled&&session.process==null&&!session.connecting&&!retried){on(()->session.begin(false));retried=true;}}
        on(()->session.refresh());check(session.buffer.size()>0,"Live capture returned no records: "+session.state.getText());
        boolean protobuf=session.api>=36&&!session.protoDisabled;int initial=session.buffer.size();
        BufferedImage screenshot=desktop.deviceTools.capture(serial);check(screenshot.getWidth()>0&&screenshot.getHeight()>0,"Live PNG decode failed");
        Process capture=session.process;check(capture!=null,"No live capture process");
        on(()->session.togglePause());long stopUntil=System.currentTimeMillis()+5000;while(capture.isAlive()&&System.currentTimeMillis()<stopUntil)Thread.sleep(50);check(!capture.isAlive(),"Pause did not stop live ADB process");
        int paused=session.buffer.size();Thread.sleep(500);check(paused==session.buffer.size(),"Paused capture kept changing");
        on(()->session.togglePause());Thread.sleep(2500);on(()->{session.refresh();session.halt(false);});
        Set<String> seen=new HashSet<>();int duplicateCount=0;for(com.loglens.core.Record r:session.buffer.snapshot())if(!r.system&&!seen.add(session.identity(r)))duplicateCount++;
        Map<String,Object> report=new LinkedHashMap<>();report.put("kind","explicit read-only hardware probe");report.put("api",session.api);report.put("protobuf",protobuf&&!session.protoDisabled);report.put("initialRecords",initial);report.put("pausedRecords",paused);report.put("finalRecords",session.buffer.size());report.put("duplicateRecordIdentities",duplicateCount);report.put("pauseStopsCapture",true);report.put("pausedBufferStable",true);report.put("pngWidth",screenshot.getWidth());report.put("pngHeight",screenshot.getHeight());report.put("capturedLogContentSaved",false);report.put("unverified",Arrays.asList("GUI interaction","Shizuku / Android APK","clear / terminate / crash","recording and touch settings","wireless pairing","source navigation"));
        Files.write(Paths.get(args[2]),Json.write(report).getBytes(StandardCharsets.UTF_8));System.out.println(Json.write(report));System.exit(0);
    }catch(Throwable failure){if(session!=null)session.halt(false);failure.printStackTrace();System.exit(1);}}
}
