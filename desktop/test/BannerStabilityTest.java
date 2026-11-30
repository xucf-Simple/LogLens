package com.loglens.desktop;
import com.loglens.core.Record;import javax.swing.*;import java.awt.*;import java.awt.event.*;import java.util.concurrent.atomic.AtomicInteger;
/** Exercises the asynchronous live refresh phases that used to hide/recreate the empty-result banner. */
public final class BannerStabilityTest {
 static Desktop desktop;static Desktop.Session session;static Component notice;static final AtomicInteger changes=new AtomicInteger();
 static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 static void on(Runnable task)throws Exception{SwingUtilities.invokeAndWait(task);}
 static void settle()throws Exception{long deadline=System.nanoTime()+5_000_000_000L;final boolean[] ready={false};while(!ready[0]&&System.nanoTime()<deadline){Thread.sleep(10);on(()->{session.refresh();ready[0]=!session.dirty&&!session.filtering&&session.editor.pending==null;});}check(ready[0],"asynchronous refresh did not settle");}
 static void add(String tag,int index){session.buffer.add(new Record(System.currentTimeMillis(),100,200,"I",tag,"synthetic log "+index));session.dirty=true;}
 public static void main(String[] args){try{on(()->{Desktop.theme();desktop=new Desktop(true);session=desktop.active;session.synchronousRendering=false;session.queryText.setText("AS.GameCdnPreload | AS.GamePlayStatsStore | AS.GameFeedLoadManager");add("OtherTag",0);session.refresh();});settle();
 on(()->{check(session.editor.banners.getComponentCount()==1,"empty result should show one notice");notice=session.editor.banners.getComponent(0);session.editor.banners.addContainerListener(new ContainerAdapter(){public void componentAdded(ContainerEvent event){changes.incrementAndGet();}public void componentRemoved(ContainerEvent event){changes.incrementAndGet();}});});
 for(int i=1;i<=30;i++){final int index=i;on(()->{add("OtherTag",index);session.refresh();check(session.filtering,"test must cover in-flight background filtering");check(session.editor.banners.getComponentCount()==1&&session.editor.banners.getComponent(0)==notice,"unmatched incoming logs must not hide/recreate the notice while filtering");});settle();on(()->check(session.editor.banners.getComponentCount()==1&&session.editor.banners.getComponent(0)==notice,"same empty result must preserve the existing notice"));}
 on(()->{check(changes.get()==0,"steady unmatched capture must not relayout the banner");add("AS.GameCdnPreload",31);session.refresh();});settle();
 on(()->{check(session.matchedCount==1&&session.editor.banners.getComponentCount()==0,"a committed matching result must hide the notice");check(changes.get()==1,"matching result should remove the notice once");session.queryText.setText("tag:Missing");session.refresh();});settle();
 on(()->{check(session.editor.banners.getComponentCount()==1,"new genuinely empty query should show notice");session.queryText.setText("");session.updateActions();check(session.editor.banners.getComponentCount()==0,"clearing query must hide stale notice immediately");});settle();
 on(()->{session.queryText.setText("tag:Missing");session.refresh();});settle();on(()->{session.buffer.clear();session.force=true;session.dirty=true;session.refresh();check(session.editor.banners.getComponentCount()==0,"empty buffer must not claim logs are hidden");});settle();
 on(()->{session.paused=true;session.updateActions();check(session.editor.banners.getComponentCount()==1,"pause notice must still work");Component paused=session.editor.banners.getComponent(0);session.dirty=true;session.filtering=true;session.updateActions();check(session.editor.banners.getComponent(0)==paused,"temporary refresh phases must not recreate pause notice");});
 System.out.println("PASS 30 asynchronous unmatched live updates retain the same banner with zero relayouts; matching/new query/clear/empty buffer/pause transitions verified");System.exit(0);
 }catch(Throwable failure){failure.printStackTrace();System.exit(1);}}
}
