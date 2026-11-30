package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import javax.swing.event.*;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Real primary restart action with fake phone commands and paced live rendering. */
public final class AppRestartViewTest {
    static Desktop desktop;static Desktop.Session session;static int checks,removedData,minRows;static String prefix;static Object document;static Point position;
    static final int ROWS=1800;
    static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    static void on(Runnable task)throws Exception{SwingUtilities.invokeAndWait(task);}
    static void settle()throws Exception{long end=System.currentTimeMillis()+12000;while(System.currentTimeMillis()<end){boolean[] ready={false};on(()->{session.refresh();minRows=Math.min(minRows,session.editor.records.size());ready[0]=!desktop.applications.busy("fixture-one")&&session.applications.resultText.contains("重启应用完成")&&!session.filtering&&session.editor.pending==null&&!session.dirty;});if(ready[0]){on(()->{});return;}Thread.sleep(20);}String[] why={""};on(()->why[0]="busy="+desktop.applications.busy("fixture-one")+" filtering="+session.filtering+" dirty="+session.dirty+" rows="+session.editor.records.size()+" min="+minRows+" pending="+(session.editor.pending==null?0:session.editor.pending.size())+" result="+session.applications.resultText);throw new AssertionError("restart/render did not settle: "+why[0]);}
    public static void main(String[] args){try{
        Path fake=Paths.get(args[0]).toAbsolutePath(),out=Paths.get(args[1]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());
        Path trace=fake.getParent().resolve("application-commands.txt");Files.write(trace,new byte[0]);
        on(()->{
            Desktop.theme();desktop=new Desktop(true,new Adb(fake.toString(),serial->Collections.emptySet()));desktop.refreshTimer.stop();session=desktop.active;session.queryText.setText("tag:RestartFixture");
            session.updating=true;Desktop.DeviceInfo phone=new Desktop.DeviceInfo("fixture-one","模拟手机",true,"device");session.device.addItem(phone);session.updating=false;session.serial=phone.serial;
            session.applications.update();session.applications.select(new ApplicationService.Target(phone,null),new AppInfo("com.example.fixture","Fixture","2.4","24",""));
            for(int i=0;i<ROWS;i++){Record row=new Record(1794480000000L+i,123,124,"D","RestartFixture","history row "+i+" "+String.join("",Collections.nCopies(12,"field=value ")));row.source=phone.serial;session.buffer.add(row);}
            session.refresh();desktop.root.setSize(1400,960);LightPreview.layout(desktop);session.editor.stopFollowing();session.editor.horizontal.jump(180);session.editor.scroll.getViewport().setViewPosition(new Point(180,1600));
            position=session.editor.scroll.getViewport().getViewPosition();prefix=session.editor.documentText();document=session.editor.text.getDocument();minRows=ROWS;
            session.editor.text.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){}public void changedUpdate(DocumentEvent e){}public void removeUpdate(DocumentEvent e){if(e.getOffset()<prefix.length())removedData++;}});
            session.synchronousRendering=false;check(session.applications.restart.isEnabled(),"verified fake app enables the native restart action");session.applications.restart.doClick(0);
        });
        settle();on(()->{
            check(removedData==0,"application restart removed already displayed log text: "+removedData+" removal events");
            check(minRows==ROWS,"application restart replayed old rows from the beginning; minimum visible count="+minRows);
            check(session.editor.text.getDocument()==document&&session.editor.documentText().startsWith(prefix),"existing document and all original log text retained");
            check(session.editor.records.size()==ROWS&&session.buffer.size()==ROWS,"restart does not reload, duplicate or clear logs");
            check(session.editor.scroll.getViewport().getViewPosition().equals(position)&&!session.editor.follow,"historical vertical/horizontal reading position retained");
            check(session.editor.documentText().contains("重启应用完成"),"operation marker remains visible");
        });
        String commands=new String(Files.readAllBytes(trace),StandardCharsets.UTF_8);check(commands.contains("force-stop")&&commands.contains("am\tstart"),"primary action really stopped and launched pinned fake app");check(!commands.contains("logcat")&&!commands.contains("clear")&&!commands.contains("uninstall"),"restart neither restarts logcat nor clears app/log data");
        on(()->{session.editor.end();session.applications.restart.doClick(0);});settle();on(()->{
            check(session.editor.follow&&session.editor.records.size()==ROWS&&minRows==ROWS,"follow-latest survives repeated native app restart without row replay");
            check(session.editor.scroll.getViewport().getViewPosition().x==position.x,"following restart preserves horizontal position");
            check(session.editor.documentText().split("重启应用完成",-1).length==2,"repeated restart replaces only the previous visual mark on the same last record");
        });
        final String[] selection={null},held={null};on(()->{session.editor.stopFollowing();session.editor.text.select(100,240);session.editor.selectionHeld=true;selection[0]=session.editor.text.getSelectedText();held[0]=session.editor.documentText();session.applications.restart.doClick(0);});settle();on(()->{
            check(session.editor.documentText().equals(held[0])&&session.editor.text.getSelectedText().equals(selection[0]),"restart never interrupts an active selection/copy gesture");
            check(session.editor.pendingOperationMarks.size()==1,"visual mark waits for selection release");
            session.editor.text.setCaretPosition(0);session.editor.selectionHeld=false;session.editor.resumePendingRender();check(session.editor.pendingOperationMarks.isEmpty()&&session.editor.records.size()==ROWS,"selection release applies only the pending decoration");
            session.editor.appendBlankLine();session.applications.mark("在已有操作标记后保留空白分隔行");check(session.editor.documentText().endsWith("\n\n"),"updating a mark preserves a blank separator added after it");
            Record early=session.editor.records.get(4);session.editor.setOperationMark(early,"第一次局部标记");session.editor.setOperationMark(early,"较长的第二次局部标记，用于检查后续字段偏移");
            check(!session.editor.documentText().contains("第一次局部标记")&&session.editor.documentText().contains("较长的第二次局部标记"),"interior decoration replaced rather than duplicated");
            boolean intact=true;for(LogEditor.Mark mark:session.editor.marks)try{if(!session.editor.text.getDocument().getText(mark.body,mark.end-mark.body).equals(mark.r.message+"\n"))intact=false;}catch(Exception error){throw new RuntimeException(error);}check(intact,"all 1800 record bodies and field offsets remain intact after middle insertion/replacement");
            LogEditor small=new LogEditor();small.owner=desktop;Record first=new Record(1,1,1,"I","Fixture","first"),second=new Record(2,1,1,"I","Fixture","needle");small.update(Arrays.asList(first,second),true);small.search.setText("needle");small.highlight(false);small.find(1);small.inSelection=true;small.selectionFrom=small.marks.get(1).start;small.selectionTo=small.marks.get(1).end;small.setOperationMark(first,"在当前查找项前添加标记");small.highlight(true);
            check(small.hits.size()==1&&!small.currentMatchMissing&&small.selectedHit==0,"current search hit and selection-scoped search survive marker insertion before the hit");small.disposeQueue();
            Record fresh=new Record(1794480100000L,223,224,"D","RestartFixture","new log after app restart");fresh.source="fixture-one";session.buffer.add(fresh);session.dirty=true;
        });
        settle();on(()->{
            check(session.editor.records.size()==ROWS+1&&session.buffer.size()==ROWS+1&&session.editor.records.get(ROWS).message.equals("new log after app restart"),"new logs append normally after all marker updates");
            check(session.buffer.snapshot().stream().noneMatch(row->row.message.contains("重启应用完成")||row.message.contains("局部标记")),"operation decorations never enter captured logs or raw export");
            session.editor.update(new ArrayList<>(session.editor.records.subList(2,session.editor.records.size())),false);boolean intact=true;for(LogEditor.Mark mark:session.editor.marks)try{if(!session.editor.text.getDocument().getText(mark.body,mark.end-mark.body).equals(mark.r.message+"\n"))intact=false;}catch(Exception error){throw new RuntimeException(error);}check(intact,"marker offsets and bodies survive incremental head eviction");
            session.editor.selectionHeld=true;session.editor.text.select(100,220);session.applications.mark("清空前延迟的标记");session.clearLocalLogs();check(session.editor.pendingOperationMarks.isEmpty()&&session.editor.documentText().isEmpty()&&session.editor.follow,"clear discards deferred marks and retains clear-to-latest behavior");
        });
        on(()->{session.closed=true;session.halt(false);session.editor.disposeQueue();desktop.work.shutdownNow();desktop.logFilterWork.shutdownNow();desktop.monitor.shutdownNow();});
        Files.write(out.resolve("validation.json"),("{\"result\":\"PASS\",\"assertions\":"+checks+",\"fixturesOnly\":true,\"oldRowsNeverReplayed\":true}").getBytes(StandardCharsets.UTF_8));System.out.println("PASS app restart view: "+checks+" assertions");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
