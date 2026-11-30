package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import javax.swing.event.*;
import java.awt.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;

/** Wrap reflows the retained document without replaying it from the beginning. */
public final class WrapAnchorTest {
    static Desktop d;static Desktop.Session s;static LogEditor e;static int checks,changes;static LogEditor.ViewAnchor anchor;static long revision;static String raw;static Object document;static List<LogEditor.Mark> marks;static Path out;
    static void check(boolean pass,String message){checks++;if(!pass)throw new AssertionError(message);}
    static void on(Runnable body)throws Exception{SwingUtilities.invokeAndWait(body);}
    static void flush()throws Exception{for(int i=0;i<4;i++)on(()->{});}
    static void layout(){d.root.setSize(1366,850);LightPreview.layout(d);}
    static Record row(int index){Record r=new Record(1793000000000L+index,123,124,"D","Demo", "index="+index+" "+String.join("",Collections.nCopies(8,"key=value source=DemoAds 中文字段 "))+(index%11==0?"\n    at com.example.Demo.run(Demo.java:12)\n    at com.example.Main.main(Main.java:30)":""));r.app="com.example.demo";return r;}
    static void place(int index,int relative){try{LogEditor.Mark mark=e.marks.get(index);int offset=Math.min(mark.end-1,mark.body+relative);Rectangle rectangle=e.text.modelToView(offset);e.scroll.getViewport().setViewPosition(new Point(e.wrap?0:120,rectangle.y+3));anchor=e.new ViewAnchor(e.scroll.getViewport().getViewPosition());}catch(Exception error){throw new RuntimeException(error);}}
    static void fixed(String stage){Point expected=anchor.point(),actual=e.scroll.getViewport().getViewPosition();check(Math.abs(expected.y-actual.y)<=1,stage+" keeps the same character/record at its vertical pixel offset: "+expected+" / "+actual);check(!e.follow,stage+" remains in historical reading mode");check(e.records.size()==1500&&e.marks.size()==1500,stage+" retains all already-rendered records");check(e.text.getDocument()==document&&e.documentRevision==revision&&changes==0,stage+" performs zero document mutations or replay");check(e.marks.equals(marks),stage+" retains original record marks");}
    public static void main(String[] args){try{out=Paths.get(args[0]);Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toAbsolutePath().toString());
        on(()->{Desktop.theme();d=new Desktop(true);d.refreshTimer.stop();s=d.active;e=s.editor;s.buffer.setLimit(16*1024*1024);for(int i=0;i<1500;i++)s.buffer.add(row(i));s.refresh();layout();e.follow=false;place(1045,0);e.rememberHorizontal();e.text.setCaretPosition(e.marks.get(1045).body+4);e.scroll.getViewport().setViewPosition(new Point(120,anchor.point().y));raw=e.documentText();document=e.text.getDocument();marks=new ArrayList<>(e.marks);revision=e.documentRevision;
            e.text.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent event){changes++;}public void removeUpdate(DocumentEvent event){changes++;}public void changedUpdate(DocumentEvent event){changes++;}});
            check(!s.force&&!s.dirty,"settled session starts without pending filter resets");s.wrapButton.doClick();check(e.wrap,"toolbar enables wrapping");check(!s.force&&!s.dirty&&e.pending==null,"toolbar does not request filtering or a force rebuild");fixed("immediate enable");layout();});flush();
        on(()->{fixed("settled enable");check(s.latest.isEnabled()&&s.displayMode.getText().contains("阅读历史"),"toolbar status shows historical reading");s.refresh();fixed("next refresh");check(e.text.getSelectedText()==null&&e.text.getCaretPosition()==e.marks.get(1045).body+4,"caret position survives reflow");
            // Start on a wrapped continuation line, then restore the same source row when unwrapped.
            place(1100,150);s.wrapButton.doClick();check(!e.wrap,"toolbar disables wrapping");fixed("immediate disable");layout();});flush();
        on(()->{fixed("settled disable");check(e.scroll.getViewport().getViewPosition().x==120,"unwrapping restores the previous horizontal offset");check(raw.equals(e.documentText()),"wrap does not alter captured/rendered log text");
            e.end();e.follow=true;place(1490,0);s.wrapButton.doClick();check(!e.follow&&!e.autoScroll.isRunning(),"wrap pauses both immediate and queued latest following");fixed("follow pause");layout();});flush();
        on(()->{fixed("queued follow cancelled");JPopupMenu menu=s.createFormatMenu();for(Component child:menu.getComponents())if(child instanceof JMenuItem&&((JMenuItem)child).getText().equals("自动换行")){((JMenuItem)child).doClick();break;}check(!e.wrap&&!s.force&&!s.dirty,"format-menu wrap uses the same no-rebuild path");fixed("format menu");
            // A later explicit navigation must win over the deferred wrap anchor.
            place(500,0);s.wrapButton.doClick();e.end();layout();});flush();
        on(()->{check(e.follow&&e.vertical.getValue()==e.vertical.maximum(),"explicit return-latest supersedes deferred reflow restoration");e.stopFollowing();place(800,0);s.wrapButton.doClick();e.clearAndFollowLatest();layout();});flush();
        on(()->{check(e.follow&&e.records.isEmpty()&&e.vertical.getValue()==0,"clear supersedes deferred reflow anchor");
            List<Record> live=new ArrayList<>();for(int i=0;i<300;i++)live.add(row(2000+i));e.update(live,true);layout();e.stopFollowing();place(120,0);for(int i=300;i<320;i++)live.add(row(2000+i));e.offer(live,false);List<Record> pending=e.pending;long before=e.documentRevision;e.setWrap(!e.wrap);check(e.pending==pending&&!e.pendingForce,"wrap retains an existing incremental render queue without forcing replay");check(e.records.size()==300&&e.documentRevision==before,"wrap does not reset the rendered prefix during catch-up");for(int i=0;i<100&&e.pending!=null;i++)e.renderPending();layout();check(e.pending==null&&e.records.size()==320,"incremental append still completes after reflow");check(!e.follow&&Math.abs(anchor.point().y-e.scroll.getViewport().getViewPosition().y)<=1,"new logs keep the reflowed historical anchor");
            e.setWrap(!e.wrap);e.vertical.move(-60);e.vertical.advance(.016);int manual=e.vertical.getValue();e.vertical.cancelMotion();anchor=e.new ViewAnchor(e.scroll.getViewport().getViewPosition());check(manual>0,"manual navigation after reflow moves within history");});flush();
        on(()->{check(Math.abs(anchor.point().y-e.scroll.getViewport().getViewPosition().y)<=1,"deferred wrap restoration cannot override later manual input");e.disposeQueue();d.work.shutdownNow();d.logFilterWork.shutdownNow();d.monitor.shutdownNow();});
        Files.write(out.resolve("validation.json"),("{\"assertions\":"+checks+",\"rows\":1500,\"noReplay\":true,\"stableAnchor\":true,\"latestGuard\":true}").getBytes(StandardCharsets.UTF_8));System.out.println("PASS wrap anchoring: "+checks+" assertions; native toolbar/menu, retained document/marks, wrapped continuation, horizontal intent, follow pause and explicit-navigation guards");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
