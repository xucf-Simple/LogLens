package com.loglens.desktop;

import com.loglens.core.*;
import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;

/** Reported AS.Stats|Onevent regression plus common Logcat operators and old-session migration. */
public final class FilterCasePolicyTest {
    static int checks;static Desktop d,restored;static Desktop.Session s;static HistoryEntry entry;
    static void check(boolean pass,String why){checks++;if(!pass)throw new AssertionError(why);}
    static Record row(int id,String tag,String body,String app){Record r=new Record(1793000000000L+id,1,2,id==3?"W":id==4?"E":"D",tag,body);r.app=app;r.process=id<=2?"Worker":"Process";r.source="fixture-device";return r;}
    static Record event(int id){return row(id,"SK.Stats","onEvent(): AD_M_CLICK, info={source=Fixture, sequence="+id+"}","com.sharekaro.app");}
    static void expect(String query,int... ids){s.queryText.setText(query);s.filter();s.refresh();List<Integer> actual=new ArrayList<>();for(Record r:s.editor.records)actual.add((int)(r.time-1793000000000L));List<Integer> expected=new ArrayList<>();for(int id:ids)expected.add(id);check(actual.equals(expected),query+" expected "+expected+" got "+actual);}
    static boolean hasCaseControl(Component component){if(component instanceof AbstractButton&&((AbstractButton)component).getText().equals("区分"))return true;if(component instanceof Container)for(Component child:((Container)component).getComponents())if(hasCaseControl(child))return true;return false;}
    static void legacy(Map<?,?> panel){if("session".equals(panel.get("type"))){((Map)panel).put("case",true);return;}legacy((Map<?,?>)panel.get("first"));legacy((Map<?,?>)panel.get("second"));}
    static void insensitive(Map<?,?> panel){if("session".equals(panel.get("type"))){check(Boolean.FALSE.equals(panel.get("case")),"persisted case flag is disabled");return;}insensitive((Map<?,?>)panel.get("first"));insensitive((Map<?,?>)panel.get("second"));}
    public static void main(String[] args){try{
        Path out=Paths.get(args[0]);Files.createDirectories(out);Path state=out.resolve("workspace.json");System.setProperty("loglens.statePath",state.toAbsolutePath().toString());
        SwingUtilities.invokeAndWait(()->{try{
            Desktop.theme();d=new Desktop(true);d.refreshTimer.stop();s=d.active;
            s.buffer.add(event(1));s.buffer.add(row(2,"sk.stats","ONEVENT(): AD_M_SHOW","com.sharekaro.app"));s.buffer.add(row(3,"Net","timeout AD_M_CLICK","com.example.network"));s.buffer.add(row(4,"AndroidRuntime","FATAL EXCEPTION: main\n    at Demo.run(Demo.java:1)","com.example.crash"));s.buffer.add(row(5,"GameLoad","loaded successfully","com.example.game"));s.buffer.add(row(6,"Transport","onevent event:9,action:1","system_server"));s.buffer.add(row(7,"Literal","MESSAGE~:[","com.example.fixture"));
            expect("AS.Stats | Onevent",1,2,6);expect("as.stats | ONEVENT",1,2,6);expect("AS.Stats | onevent | AS.AD.Adcs.Stats",1,2,6);
            expect("tag:SK.Stats",1,2);expect("tag=:sk.stats",1,2);expect("tag~:^sk\\.stats$",1,2);expect("-tag:sk.stats",3,4,5,6,7);
            expect("tag:sk.stats tag:Net package:COM.SHAREKARO.APP",1,2);expect("(tag:sk.stats | tag:Net) & -message:TIMEOUT",1,2);
            expect("message:AD_M_CLICK | message:AD_M_SHOW & level:WARN",1,3);expect("tag:SK.Stats & (message:ad_m_click | message:ad_m_show)",1,2);
            expect("process:WORKER",1,2);expect("package:COM.SHAREKARO.APP",1,2);expect("line:ONEVENT",1,2,6);expect("onEvent ad_m_click",1);
            expect("level:warn",3,4);expect("name:\"广告埋点\" tag:sk.stats",1,2);expect("message~:[",7);check(!s.query.valid,"invalid regex remains literal fallback");
            check(!hasCaseControl(s.head.query),"filter no longer exposes a case toggle");check(s.queryText.getToolTipText().contains("忽略大小写"),"filter communicates its matching policy");
            s.queryText.setText("");s.refresh();s.editor.showSearch(true);s.editor.search.setText("onevent");s.editor.matchCase.setSelected(false);s.editor.highlight(false);check(s.editor.hits.size()==3,"find defaults remain independent");s.editor.matchCase.setSelected(true);s.editor.highlight(false);check(s.editor.hits.size()==1,"find's explicit case option is preserved");
            d.favorites.add("AS.Stats | Onevent");s.historyButton.doClick(0);for(Component item:s.historyPopup.getComponents())if(item instanceof HistoryEntry&&((HistoryEntry)item).query.equals("AS.Stats | Onevent"))entry=(HistoryEntry)item;check(entry!=null,"history entry exists");
        }catch(Exception error){throw new RuntimeException(error);}});
        long end=System.currentTimeMillis()+5000;while(entry.count<0&&System.currentTimeMillis()<end){Thread.sleep(20);SwingUtilities.invokeAndWait(()->{});}SwingUtilities.invokeAndWait(()->check(entry.count==3,"history hit counts use same insensitive policy"));
        SwingUtilities.invokeAndWait(()->{try{
            s.wanted=true;s.serial="fixture-device";s.appendCaptured(event(9),s.generation);Record previous=s.buffer.snapshot().get(7);s.queryText.setText("tag:sk.stats");d.openFavorite("tag:SK.Stats");Desktop.Session favorite=d.active;favorite.refresh();check(favorite!=s&&favorite.editor.records.size()==3,"favorites match case-insensitively in their own session");favorite.appendCaptured(event(9),favorite.generation);List<Record> copied=favorite.buffer.snapshot();check(copied.size()==9&&copied.get(7)==previous&&copied.get(8)!=previous,"favorite's newly received repeat remains a distinct occurrence");check(s.buffer.size()==8,"favorite changes do not affect source cache");
            d.split(favorite,JSplitPane.HORIZONTAL_SPLIT);d.active.queryText.setText("AS.Stats | Onevent");WorkspaceState.save(d);
            Map<?,?> old=(Map<?,?>)Json.read(new String(Files.readAllBytes(state),StandardCharsets.UTF_8));for(Object tab:(List<?>)old.get("tabs"))legacy((Map<?,?>)((Map<?,?>)tab).get("panel"));Files.write(state,Json.write(old).getBytes(StandardCharsets.UTF_8));
            restored=new Desktop(true);restored.refreshTimer.stop();restored.sessions.clear();restored.tabs.removeAll();check(WorkspaceState.load(restored),"legacy sessions restore");
            for(Desktop.Session current:restored.sessions){current.buffer.add(event(1));current.queryText.setText("AS.Stats | Onevent");current.refresh();check(current.editor.records.size()==1&&!hasCaseControl(current.head.query),"saved true flags cannot re-enable sensitive filtering, including split panes");}
            WorkspaceState.save(restored);Map<?,?> migrated=(Map<?,?>)Json.read(new String(Files.readAllBytes(state),StandardCharsets.UTF_8));for(Object tab:(List<?>)migrated.get("tabs"))insensitive((Map<?,?>)((Map<?,?>)tab).get("panel"));
            // Evicting weak lookup metadata must not make an inherited old record alias a new repeat.
            d.sharedLogs.releaseIndex();d.activate(s);d.tabs.setSelectedComponent(s);d.openFavorite("tag:SK.Stats | tag:Other");Desktop.Session next=d.active;next.appendCaptured(event(9),next.generation);List<Record> after=next.buffer.snapshot();check(after.get(after.size()-1)!=previous,"index eviction preserves repeat identities in cloned sessions");
            for(Desktop owner:Arrays.asList(d,restored)){for(Desktop.Session current:owner.sessions){current.closed=true;current.halt(false);current.footer.dispose();current.editor.disposeQueue();}owner.work.shutdownNow();owner.logFilterWork.shutdownNow();owner.monitor.shutdownNow();}
        }catch(Exception error){throw new RuntimeException(error);}});
        Map<String,Object> result=new LinkedHashMap<>();result.put("result","PASS");result.put("assertions",checks);result.put("filterAlwaysIgnoresCase",true);result.put("legacySessionAndSplitMigration",true);result.put("historyAndFavorites",true);result.put("findCaseOptionPreserved",true);result.put("fixturesOnly",true);Files.write(out.resolve("validation.json"),Json.write(result).getBytes(StandardCharsets.UTF_8));System.out.println(Json.write(result));System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
