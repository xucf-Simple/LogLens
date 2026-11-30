package com.loglens.desktop;

import com.loglens.core.Record;
import com.loglens.core.LogBuffer;
import com.loglens.core.Json;
import javax.swing.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileTime;
import java.util.*;

/** Identical 12-session workloads in separate JVMs; no device data or phone operations. */
public final class MemorySharingTest {
    static int checks;static Desktop desktop;static List<Desktop.Session> views=new ArrayList<>();
    static void check(boolean condition,String reason){checks++;if(!condition)throw new AssertionError(reason);}
    static String fresh(String text){return new String(text.getBytes(StandardCharsets.UTF_8),StandardCharsets.UTF_8);}
    static Record row(int i){Record r=new Record(1793000000000L+i,100,101,fresh("D"),fresh("AS.Stats"),"onEvent(): AD_M_SHOW, info={scenario=home, source=DemoNetwork, ecpm=1.3013, is_union=false, mid=demo_123456, lid=5950706, pid=shared_int_l, mediation=topon, type=Inter, sequence="+i+"}");r.app=fresh("com.example.demo");r.process=fresh("com.example.demo");r.source=fresh("fixture-device");return r;}
    static void equivalentBuffers(){
        Random random=new Random(37281);LogBuffer actual=new LogBuffer(1000);List<Record> expected=new ArrayList<>();int chars=0,limit=1000;long next=0,dropped=0;
        for(int step=0;step<8000;step++){
            int operation=random.nextInt(20);
            if(operation==0){actual.clear();expected.clear();chars=0;dropped=0;}
            else if(operation==1){limit=1+random.nextInt(3000);actual.setLimit(limit);}
            else{Record r=row(step);if(step%19==0)r.message="";expected.add(r);chars+=r.message.length();actual.add(r);next++;}
            while(chars>limit&&!expected.isEmpty()){chars-=expected.remove(0).message.length();dropped++;}
            check(actual.size()==expected.size()&&actual.dropped==dropped,"ring count/trim differs from original character budget at "+step);
            if(step%41==0){check(actual.snapshot().equals(expected),"ring snapshot order or identities changed");long cursor=next-random.nextInt(25);LogBuffer.Delta delta=actual.since(cursor);long first=next-expected.size(),start=Math.max(first,Math.min(cursor,next));check(delta.first==first&&delta.start==start&&delta.next==next&&delta.total==expected.size()&&delta.rows.equals(expected.subList((int)(start-first),expected.size())),"clear/trim cursor delta changed");}
        }
    }
    static void smallCases(Path out)throws Exception{
        SharedLogStore pool=new SharedLogStore(4);long a=pool.register(),b=pool.register();Record first=pool.canonical(row(1),a);check(pool.canonical(row(1),b)==first,"same device/content should share raw object");
        Record second=pool.canonical(row(1),a);check(second!=first&&pool.canonical(row(1),b)==second,"duplicate events retain separate per-session identities and multiplicity");
        Record original=row(2);original.message="Aa";Record collision=row(2);collision.message="BB";check(original.message.hashCode()==collision.message.hashCode(),"collision fixture");Record canonical=pool.canonical(original,a);check(pool.canonical(collision,b)!=canonical,"hash collisions must compare full content");
        Record different=row(1);different.source="second-phone";check(pool.canonical(different,b)!=first,"device identity must stay separate");different=row(1);different.nanoPart++;check(pool.canonical(different,b)!=first,"full timestamp precision is preserved");
        different=row(1);different.app="resolved.differently";check(pool.canonical(different,b)!=first,"different enrichment is preserved");
        LogBuffer left=new LogBuffer(100000),right=new LogBuffer(100000);left.add(first);right.add(first);for(int i=3;i<30;i++)left.add(pool.canonical(row(i),a));check(pool.entries<=pool.maxEntries,"weak lookup index obeys its budget");pool.releaseIndex();check(left.size()==28&&right.size()==1,"index pressure cannot delete session history");left.clear();check(right.snapshot().get(0)==first,"clearing one session does not modify another");
        ReplayGuard guard=new ReplayGuard(Arrays.asList(first,second));check(guard.consume(row(1))&&guard.consume(row(1))&&!guard.consume(row(1)),"resume suppresses exactly the original number of repeats");Record identity=row(4),changed=row(4);changed.app="new.package";changed.source="new.transport";check(new ReplayGuard(Arrays.asList(identity)).consume(changed),"replay identity keeps original metadata-independent semantics");
        ReplayGuard hashGuard=new ReplayGuard(Arrays.asList(original));check(!hashGuard.consume(collision)&&hashGuard.consume(original),"replay collision cannot remove another log");
        Path map=out.resolve("memory-fixture.map");Files.write(map,"com.example.One -> a:\n    1:1:void run():12:12 -> b\n".getBytes(StandardCharsets.UTF_8));ProguardSupport one=ProguardSupport.open(map);check(ProguardSupport.open(map)==one,"unchanged mapping shares the parsed engine");String raw="java.lang.RuntimeException\n    at a.b(SourceFile:1)\n";check(one.rewrite(raw).contains("com.example.One.run"),"shared mapping restores the same stack");Files.setLastModifiedTime(map,FileTime.fromMillis(System.currentTimeMillis()+2000));ProguardSupport refreshed=ProguardSupport.open(map);check(refreshed!=one&&refreshed.rewrite(raw).contains("com.example.One.run"),"changed file revision invalidates the cached parse");Path secondMap=out.resolve("memory-second.map");Files.write(secondMap,"com.example.Two -> a:\n    1:1:void run():22:22 -> b\n".getBytes(StandardCharsets.UTF_8));ProguardSupport two=ProguardSupport.open(secondMap);check(two!=one&&two.rewrite(raw).contains("com.example.Two.run"),"different mapping never reuses the previous engine");
        equivalentBuffers();
    }
    public static void main(String[] args){try{
        boolean shared=args[0].equals("shared");Path out=Paths.get(args[1]);Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toAbsolutePath().toString());
        if(shared)smallCases(out);
        SwingUtilities.invokeAndWait(()->{Desktop.theme();desktop=new Desktop(true);desktop.refreshTimer.stop();for(int i=0;i<12;i++){if(i>0)desktop.newTab();Desktop.Session session=desktop.active;session.serial="fixture-device";session.wanted=true;views.add(session);}});
        int rows=60000;
        for(int i=0;i<rows;i++)for(Desktop.Session session:views){Record r=row(i);if(shared)check(session.appendCaptured(r,session.generation),"published event accepted");else session.buffer.add(r);}
        if(shared)for(int i=0;i<views.size();i++){Desktop.Session view=views.get(i);check(view.buffer.size()==rows,"sharing must retain all 60000 rows per session");List<Record> snapshot=view.buffer.snapshot();check(snapshot.get(0).message.equals(row(0).message)&&snapshot.get(rows-1).message.equals(row(rows-1).message),"complete body/order preserved");if(i>0)check(snapshot.get(321)==views.get(0).buffer.snapshot().get(321),"independent buffers reference the same published data");}
        for(int i=0;i<3;i++){System.gc();Thread.sleep(80);}
        long used=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        Map<String,Object> result=new LinkedHashMap<>();result.put("mode",shared?"shared":"baseline");result.put("sessions",12);result.put("recordsPerSession",rows);result.put("totalLogicalRecords",rows*12);result.put("usedHeapBytes",used);result.put("assertions",checks);result.put("sharedHits",desktop.sharedLogs.shared);result.put("indexEntries",desktop.sharedLogs.entries);result.put("result","PASS");
        if(shared){Map<?,?> baseline=(Map<?,?>)Json.read(new String(Files.readAllBytes(out.resolve("baseline.json")),StandardCharsets.UTF_8));long before=((Number)baseline.get("usedHeapBytes")).longValue();double ratio=(double)used/before;result.put("baselineUsedHeapBytes",before);result.put("heapReductionPercent",Math.round((1-ratio)*1000)/10.0);check(ratio<.70,"same-workload sharing should save at least 30% live heap; ratio="+ratio);
            SwingUtilities.invokeAndWait(()->{Desktop.Session a=views.get(0),b=views.get(1);a.clearLocalLogs();check(a.buffer.size()==0&&b.buffer.size()==rows,"actual session clear retains other session's history");a.paused=true;check(!a.appendCaptured(row(rows),a.generation)&&b.appendCaptured(row(rows),b.generation),"manual pause affects only the selected session");check(b.buffer.size()==rows+1,"background view still receives new events");});}
        result.put("assertions",checks);Files.write(out.resolve(shared?"shared.json":"baseline.json"),Json.write(result).getBytes(StandardCharsets.UTF_8));System.out.println(Json.write(result));
        SwingUtilities.invokeAndWait(()->{for(Desktop.Session s:views){s.closed=true;s.halt(false);s.editor.disposeQueue();s.footer.dispose();}desktop.work.shutdownNow();desktop.logFilterWork.shutdownNow();desktop.monitor.shutdownNow();});System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
