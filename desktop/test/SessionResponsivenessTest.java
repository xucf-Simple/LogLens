package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import javax.swing.event.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Large hidden-session catch-up and horizontal view stability with real Swing queues. */
public final class SessionResponsivenessTest {
    static Desktop d;static Desktop.Session s;static LogEditor e;static Path out;static int checks,beats,documentEvents;static long initialRevision,cursor;static int startCount;static final List<Long> frames=new ArrayList<>();static javax.swing.Timer heartbeat;
    static void check(boolean v,String text){checks++;if(!v)throw new AssertionError(text);}
    static void edt(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
    static void flush()throws Exception{edt(()->{});edt(()->{});}
    static void until(BooleanSupplier condition,String message)throws Exception{long end=System.nanoTime()+35_000_000_000L;boolean[] done={false};while(System.nanoTime()<end){edt(()->done[0]=condition.getAsBoolean());if(done[0])return;Thread.sleep(15);}throw new AssertionError(message);}
    static String fields="source=DemoAds, ecpm=1.3013, is_union=false, scenario=demo, mid=demo_mid, lid=5950706, pid=shared_int_l, ";
    static Record row(int i,boolean match){Record r=new Record(1793000000000L+i,100,101,"D",match?"AS.Stats":"Noise",match?"onEvent(): AD_M_SHOW, info={"+String.join("",Collections.nCopies(8,fields))+"index="+i+"}":"unrelated device log "+i);r.app="com.example.demo";return r;}
    static void layout(){d.root.setSize(1920,1080);LightPreview.layout(d);}
    public static void main(String[] args){try{out=Paths.get(args[0]);Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toAbsolutePath().toString());
        edt(()->{Desktop.theme();d=new Desktop(true);d.refreshTimer.stop();s=d.active;e=s.editor;s.buffer.setLimit(32*1024*1024);s.queryText.setText("tag:AS.Stats");for(int i=0;i<50;i++)s.buffer.add(row(i,true));s.refresh();layout();e.follow=false;e.horizontal.jump(550);e.search.setText("demo_mid");e.scrollToResults=false;e.horizontal.jump(550);initialRevision=e.documentRevision;startCount=e.records.size();
            e.text.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent event){documentEvents++;}public void removeUpdate(DocumentEvent event){documentEvents++;}public void changedUpdate(DocumentEvent event){documentEvents++;}});
            for(int i=50;i<150000;i++)s.buffer.add(row(i,i%400==0));s.dirty=true;s.synchronousRendering=false;s.refresh(false);check(s.filtering,"hidden view starts filtering in background");check(e.documentRevision==initialRevision&&e.records.size()==50,"hidden catch-up leaves retained document intact");heartbeat=new javax.swing.Timer(5,event->beats++);heartbeat.start();});
        until(()->!s.filtering&&s.warmRows!=null,"background hidden filtering did not complete");
        edt(()->{check(s.buffer.size()==150000&&s.matchedCount==424,"full 150k cache retained with correct matching count");check(documentEvents==0&&e.documentRevision==initialRevision,"background filter performs zero styled-document work");cursor=s.filterCursor;d.newTab();d.workspace.openSession(s);long start=System.nanoTime();s.refresh(true);long switchNs=System.nanoTime()-start;check(s.filterCursor==cursor&&!s.filtering,"return uses warm result without scanning cache again");check(e.pending!=null&&e.records.size()==startCount,"return retains previous logs and queues catch-up");long begin=System.nanoTime();e.renderPending();frames.add(System.nanoTime()-begin);check(e.records.size()>startCount&&e.records.size()<424,"one render tick does not drain heavy backlog");check(e.records.get(0).message.equals(row(0,true).message),"retained prefix not replaced during append catch-up");
            ActionListener render=e.renderQueue.getActionListeners()[0];e.renderQueue.removeActionListener(render);e.renderQueue.addActionListener(event->{long before=System.nanoTime();render.actionPerformed(event);frames.add(System.nanoTime()-before);});System.out.println("Warm-session activation ms: "+switchNs/1_000_000.0);});
        until(()->e.pending==null,"bounded rendering did not finish");flush();
        edt(()->{layout();check(e.records.size()==424&&s.buffer.size()==150000,"catch-up completes without dropping cache or visible matches");check(s.queryText.getText().equals("tag:AS.Stats")&&!e.follow,"Tag and historical reading state unchanged");check(beats>10,"EDT heartbeat continues throughout catch-up");e.horizontal.jump(550);Point p=e.scroll.getViewport().getViewPosition();e.scroll.getViewport().setViewPosition(new Point(0,p.y));});flush();
        edt(()->{check(e.scroll.getViewport().getViewPosition().x==550,"layout-induced horizontal reset restored to user's chosen offset");e.search.setText("this-never-exists");e.search.setText("demo_mid");check(e.searchTask!=null,"large-document search runs off EDT");e.highlight(true);});
        until(()->e.searchTask==null,"asynchronous highlights did not settle");flush();
        edt(()->{check(!e.hits.isEmpty(),"latest search results applied after superseding stale query");String snapshot=e.documentText();boolean correct=true;for(int[] hit:e.hits)correct&=snapshot.substring(hit[0],hit[1]).equals("demo_mid");check(correct,"all async result offsets remain correct");check(e.scroll.getViewport().getViewPosition().x==550,"background highlight refresh preserves horizontal offset");e.search.setText("");e.searchRefresh.stop();e.update(new ArrayList<>(e.records.subList(0,20)),true);layout();});flush();
        edt(()->{check(e.scroll.getViewport().getViewPosition().x==550,"full document redraw preserves horizontal offset");e.update(Collections.emptyList(),true);layout();e.update(Arrays.asList(row(900001,true),row(900002,true)),true);layout();});flush();
        edt(()->{check(e.scroll.getViewport().getViewPosition().x==550,"temporary empty/narrow document does not erase horizontal intent");Object home=e.horizontal.getInputMap().get(KeyStroke.getKeyStroke("HOME"));e.horizontal.getActionMap().get(home).actionPerformed(new ActionEvent(e.horizontal,0,"home"));});flush();
        edt(()->{check(e.scroll.getViewport().getViewPosition().x==0,"explicit return-left action remains available");e.horizontal.jump(550);s.clearLocalLogs();layout();});flush();
        edt(()->{check(e.follow&&e.horizontalPosition==0&&e.scroll.getViewport().getViewPosition().x==0,"explicit clear resets position and restores latest-follow");List<Long> ordered=new ArrayList<>(frames);Collections.sort(ordered);long p95=ordered.get(Math.max(0,(int)(ordered.size()*.95)-1));String result="{\"cacheRows\":150000,\"matchedRows\":424,\"frames\":"+frames.size()+",\"p95RenderTickMs\":"+p95/1_000_000.0+",\"heartbeat\":"+beats+",\"assertions\":"+checks+"}";try{Files.write(out.resolve("performance.json"),result.getBytes(java.nio.charset.StandardCharsets.UTF_8));}catch(Exception ex){throw new RuntimeException(ex);}System.out.println(result);heartbeat.stop();d.refreshTimer.stop();for(Desktop.Session session:d.sessions)session.editor.disposeQueue();d.work.shutdownNow();d.logFilterWork.shutdownNow();d.monitor.shutdownNow();});System.out.println("PASS session responsiveness and horizontal stability: "+checks+" assertions; synthetic 150k cache, hidden filtering, retained document, bounded catch-up, async search and explicit reset");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
