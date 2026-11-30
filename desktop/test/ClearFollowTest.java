package com.loglens.desktop;
import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.util.*;

/** User clears while reading history: verify state, queued rendering and subsequent log arrival. */
public final class ClearFollowTest {
    static Desktop desktop; static Desktop.Session session, other; static int checks;
    static void check(boolean condition,String text){checks++;if(!condition)throw new AssertionError(text);}
    static void edt(Runnable task)throws Exception{SwingUtilities.invokeAndWait(task);}
    static void select(String serial,boolean online){session.updating=true;session.device.removeAllItems();if(serial!=null)session.device.addItem(new Desktop.DeviceInfo(serial,"Fixture",online,online?"device":"offline"));session.updating=false;session.serial=serial==null?"":serial;}
    static Record row(int i){return new Record(1700000000000L+i,1,1,"I","ClearFixture","clear sample "+i);}
    static void layout(){for(int i=0;i<4;i++)Desktop.layout(desktop.root);LogEditor e=session.editor;e.text.setSize(Math.max(e.scroll.getViewport().getWidth(),e.text.getPreferredSize().width),e.text.getPreferredSize().height);Desktop.layout(e);}
    static void seed(){session.queryText.setText("tag:ClearFixture");session.setDisplayLimit(100);session.buffer.clear();for(int i=0;i<260;i++)session.buffer.add(row(i));session.force=true;session.dirty=true;session.refresh();desktop.root.setSize(1200,700);for(int i=0;i<3;i++)Desktop.layout(desktop.root);session.editor.stopFollowing();session.editor.setAutoScrollRate(4);session.editor.offer(new ArrayList<>(session.editor.records),true);check(!session.editor.follow&&session.displayMode.getText().contains("阅读历史"),"fixture begins in historical reading mode");}
    static void cleared(String kind){check(session.editor.follow&&session.wasFollowing,kind+" restores follow state");check(session.displayMode.getText().contains("跟随最新")&&!session.latest.isEnabled()&&session.follow.isContentAreaFilled(),kind+" updates status and toolbar immediately");check(session.editor.pending==null&&!session.editor.renderQueue.isRunning()&&session.editor.records.isEmpty(),kind+" discards old render work and visible rows");check(session.queryText.getText().equals("tag:ClearFixture")&&session.displayLimit==100&&session.editor.autoScrollRate==4,kind+" preserves query, visible range and scroll rate");}
    static void awaitClear(boolean failure)throws Exception{long until=System.currentTimeMillis()+12000;boolean[] ready={false};while(System.currentTimeMillis()<until){edt(()->ready[0]=session.editor.follow&&(failure?session.buffer.size()==1&&session.buffer.snapshot().get(0).message.contains("fixture clear denied"):session.buffer.size()==0));if(ready[0])return;Thread.sleep(20);}throw new AssertionError("async clear did not complete");}
    public static void main(String[] args){try{
        System.setProperty("loglens.statePath",Paths.get("build/clear-follow-state/workspace.json").toAbsolutePath().toString());
        edt(()->{Desktop.theme();desktop=new Desktop(true,new Adb(args[0],s->new HashSet<>()));session=desktop.active;
            for(String kind:new String[]{"no-device","offline","file","ios","api26"}){
                session.file=kind.equals("file");session.paused=true;session.wanted=false;session.api=kind.equals("api26")?26:35;
                select(kind.equals("no-device")?null:kind.equals("ios")?"ios:fixture":"fixture",kind.equals("ios")||kind.equals("api26"));
                seed();session.clear();cleared(kind);check(session.paused&&!session.wanted,kind+" does not resume paused capture");session.refresh();
            }
            session.file=false;session.paused=false;session.wanted=false;session.api=35;select(null,false);seed();session.clear();cleared("arrival");session.editor.setAutoScrollRate(0);
            for(int i=1000;i<1260;i++)session.buffer.add(row(i));session.dirty=true;session.refresh();layout();check(session.editor.records.size()==100&&session.editor.records.get(99).message.equals("clear sample 1259"),"new logs display the current tail after clear");
        });
        edt(()->{});edt(()->{JScrollBar bar=session.editor.scroll.getVerticalScrollBar();check(session.editor.follow&&bar.getValue()==bar.getMaximum()-bar.getVisibleAmount(),"new rows actually scroll to latest after clear");session.paused=true;session.wanted=false;session.file=false;session.api=35;select("fixture",true);seed();session.clear();desktop.split(session,JSplitPane.HORIZONTAL_SPLIT);other=desktop.active;});
        awaitClear(false);
        edt(()->{cleared("online Android");check(desktop.active==other,"asynchronous clear does not switch away from the user's current session");check(session.paused,"Android success keeps capture paused");desktop.activate(session);select("clear-failure",true);session.api=35;seed();session.clear();});
        awaitClear(true);
        edt(()->{check(session.editor.follow&&session.displayMode.getText().contains("跟随最新"),"device-clear failure also restores following when local data is cleared");session.refresh();check(session.editor.text.getText().contains("fixture clear denied"),"failure diagnostic remains visible");for(Desktop.Session s:desktop.sessions)s.editor.disposeQueue();desktop.work.shutdownNow();desktop.monitor.shutdownNow();});
        System.out.println("PASS clear-follow: "+checks+" assertions; local/file/iOS/API26/Android success and failure, queued pre-clear rows, incoming tail, capture pause and active-session preservation");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
