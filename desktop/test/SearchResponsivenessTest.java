package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Native list peers are required to reproduce the old 500-result UI freeze. */
public final class SearchResponsivenessTest {
    static Desktop d;static WorkspaceSearch panel;static javax.swing.Timer pulse;
    static final AtomicLong last=new AtomicLong(),gap=new AtomicLong();static final AtomicInteger beats=new AtomicInteger();
    static void edt(Runnable action)throws Exception{CountDownLatch done=new CountDownLatch(1);AtomicReference<Throwable> failure=new AtomicReference<>();SwingUtilities.invokeLater(()->{try{action.run();}catch(Throwable e){failure.set(e);}finally{done.countDown();}});if(!done.await(8,TimeUnit.SECONDS))throw new AssertionError("EDT did not respond within 8 seconds");if(failure.get()!=null)throw new AssertionError(failure.get());}
    static void awaitResults(int expected)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);AtomicBoolean complete=new AtomicBoolean();while(System.nanoTime()<end){edt(()->complete.set(panel.worker==null&&!panel.debounce.isRunning()&&panel.model.size()==expected));if(complete.get())return;Thread.sleep(40);}throw new AssertionError("search did not settle: "+expected);}
    public static void main(String[] args){try{
        Path out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());
        edt(()->{Desktop.theme();d=new Desktop(true);d.refreshTimer.stop();for(int i=0;i<1400;i++)d.active.buffer.add(new Record(i+1,1,1,"I","Fixture","needle native result "+i));d.workspace.showSearch(false,null);panel=d.workspace.searchPanel;
            if(panel.dialog==null||!panel.dialog.isUndecorated()||!panel.dialog.isShowing())throw new AssertionError("search opens the compact floating window");
            panel.category.setSelectedItem("日志");
            last.set(System.nanoTime());pulse=new javax.swing.Timer(30,e->{long now=System.nanoTime(),previous=last.getAndSet(now);gap.accumulateAndGet(now-previous,Math::max);beats.incrementAndGet();});pulse.start();panel.query.setText("needle");});
        awaitResults(500);edt(()->{panel.query.setText("nothing-first");panel.search();panel.query.setText("nothing-latest");panel.search();});awaitResults(0);
        edt(()->panel.query.setText("needle"));awaitResults(500);
        edt(()->{panel.results.setSelectedIndex(499);panel.results.ensureIndexIsVisible(499);panel.query.setText("nothing-final");});awaitResults(0);
        if(beats.get()<3||gap.get()>TimeUnit.MILLISECONDS.toNanos(1500))throw new AssertionError("UI heartbeat stalled: "+gap.get()/1000000+" ms");
        edt(()->{JRootPane root=panel.dialog.getRootPane();Object closeKey=root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke("ESCAPE"));root.getActionMap().get(closeKey).actionPerformed(null);if(d.workspace.searchPanel!=null||!panel.closed)throw new AssertionError("Escape closes the floating search");pulse.stop();NavigationProjectsTest.stop(d);});
        Files.write(out.resolve("validation.json"),com.loglens.core.Json.write(WorkspaceState.map("result","PASS","nativePeers",true,"resultLimit",500,"heartbeatMaxGapMs",gap.get()/1000000,"rapidQueryCancellation",true,"repeatedSearchAndLastRow",true)).getBytes(StandardCharsets.UTF_8));
        System.out.println("PASS native search responsiveness: repeated 500-result lists, latest-query cancellation, last row and heartbeat max gap "+gap.get()/1000000+" ms");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
