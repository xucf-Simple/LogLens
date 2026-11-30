package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Real sidebar controls, metadata round trips, content search and log-view isolation. */
public final class NavigationProjectsTest {
    static int checks;static Path out;
    static void check(boolean condition,String why){checks++;if(!condition)throw new AssertionError(why);}
    static Component named(Component c,String name){if(name.equals(c.getName()))return c;if(c instanceof Container)for(Component child:((Container)c).getComponents()){Component match=named(child,name);if(match!=null)return match;}return null;}
    static List<WorkspaceIndex.Hit> search(LightWorkspace w,String text,String category){return new WorkspaceIndex(w,false).find(text,category,false,null,()->false);}
    static boolean has(List<WorkspaceIndex.Hit> hits,String kind){for(WorkspaceIndex.Hit hit:hits)if(hit.kind.equals(kind))return true;return false;}
    static void stop(Desktop d){if(d.workspace.searchPanel!=null)d.workspace.searchPanel.close();d.workspace.closeNetwork();d.refreshTimer.stop();for(Desktop.Session s:d.sessions){s.closed=true;s.halt(false);s.editor.disposeQueue();}d.work.shutdownNow();d.logFilterWork.shutdownNow();d.monitor.shutdownNow();}
    static void run()throws Exception {
        Desktop.theme();Desktop d=LightPreview.fixture();d.refreshTimer.stop();LightWorkspace w=d.workspace;d.root.setSize(1440,900);LightPreview.layout(d);
        check(w.platform.equals("Android")&&w.platformButton.getText().equals("Android"),"Android is the initial platform");JPopupMenu platforms=w.platformMenu();check(platforms.getComponentCount()==2&&((JMenuItem)platforms.getComponent(0)).getText().equals("Android")&&((JMenuItem)platforms.getComponent(1)).getText().equals("iPhone/iPad"),"ordered platform dropdown");
        Desktop.Session original=d.active;Object document=original.editor.text.getDocument();String body=original.editor.documentText(),filter=original.queryText.getText();int cache=original.buffer.size();boolean following=original.editor.follow;
        ((JMenuItem)platforms.getComponent(1)).doClick(0);check(w.platform.equals("iPhone/iPad"),"platform menu applies iOS");check(d.active==original&&original.editor.text.getDocument()==document&&original.editor.documentText().equals(body)&&original.queryText.getText().equals(filter)&&original.buffer.size()==cache&&original.editor.follow==following,"platform discovery leaves current capture/filter/document untouched");
        check(named(w.sidebar,"sidebar-new-session")==null,"top new-session entry removed");Component heading=named(w.lists,"sidebar-current-heading");JButton add=(JButton)named(heading,"sidebar-current-add");check(add!=null&&!add.isVisible(),"current-section plus initially hidden");LightPreview.layout(d);Rectangle beforeHover=heading.getBounds();Dimension beforeHeight=heading.getPreferredSize();heading.dispatchEvent(new MouseEvent(heading,MouseEvent.MOUSE_ENTERED,1,0,4,4,0,false));LightPreview.layout(d);check(add.isVisible()&&heading.getBounds().equals(beforeHover)&&heading.getPreferredSize().equals(beforeHeight),"hover reveals plus without shifting heading or rows");check(named(w.lists,"sidebar-devices-header")==null,"left duplicate device list removed");int tabs=d.tabs.getTabCount();add.doClick(0);check(d.tabs.getTabCount()==tabs+1&&d.active!=original,"hover plus creates a new independent session");check(original.editor.text.getDocument()==document&&original.editor.documentText().equals(body),"creation retains original log view");check(d.active.device.getSelectedItem()==null&&d.active.platformPreference.equals("iPhone/iPad"),"iOS new session never silently selects an Android device");d.active.devices(new ArrayList<>(d.available));check(d.active.device.getSelectedItem()==null,"device polling respects new session platform");
        Component created=d.tabs.getSelectedComponent();d.tabs.setTitleAt(d.tabs.getSelectedIndex(),"同名会话");SessionLibrary.Entry entry=w.library.entry(created);SessionLibrary.Project p=w.library.create("广告测试"),second=w.library.create("网络排查");w.library.assign(entry,p.id);check(entry.project.equals(p.id)&&w.library.open(entry.id)==created,"assign existing session without cloning");
        d.newTab();Component duplicate=d.tabs.getSelectedComponent();d.tabs.setTitleAt(d.tabs.getSelectedIndex(),"同名会话");SessionLibrary.Entry other=w.library.entry(duplicate);w.library.assign(other,second.id);check(!entry.id.equals(other.id)&&!entry.project.equals(other.project),"duplicate names remain independently grouped");
        w.openSession(created);d.split(d.active,JSplitPane.HORIZONTAL_SPLIT);Component split=d.tabs.getSelectedComponent();check(w.library.entry(split).id.equals(entry.id)&&w.library.entry(split).project.equals(p.id),"split preserves session project identity");d.closeSplit(d.active);created=d.tabs.getSelectedComponent();check(w.library.entry(created).id.equals(entry.id),"closing split preserves identity");
        d.closeTab(created);check(w.library.entries.containsKey(entry.id)&&w.library.open(entry.id)==null,"closed session remains in activity and project");d.reopen(d.recentSessions.get(0));created=d.tabs.getSelectedComponent();check(w.library.open(entry.id)==created&&w.library.entry(created).project.equals(p.id),"closed project session reopens in place in catalog");
        for(int i=0;i<24;i++){d.newTab();d.tabs.setTitleAt(d.tabs.getSelectedIndex(),"历史验收 "+i);d.closeTab(d.tabs.getSelectedComponent());}check(d.recentSessions.size()==20,"legacy recent list stays compatible");List<WorkspaceIndex.Hit> all=new WorkspaceIndex(w,true).find("历史验收","会话",true,null,()->false);check(all.size()==24,"activity retains sessions beyond old recent-20 boundary");
        WorkspaceState.save(d);Desktop restored=new Desktop(true);restored.refreshTimer.stop();restored.sessions.clear();restored.tabs.removeAll();check(WorkspaceState.load(restored),"workspace round trip");SessionLibrary.Entry restoredEntry=restored.workspace.library.entries.get(entry.id);check(restoredEntry!=null&&restoredEntry.project.equals(p.id)&&restored.workspace.library.projects.get(p.id).name.equals("广告测试"),"project and stable session links survive restart");check(restored.workspace.platform.equals("iPhone/iPad"),"platform persists after selection");check(new WorkspaceIndex(restored.workspace,true).find("历史验收","会话",true,null,()->false).size()==24,"activity survives restart beyond 20");stop(restored);
        w.library.rename(p.id,"广告项目新名称");check(has(search(w,"广告项目新名称","全部"),"项目")&&has(search(w,"广告项目新名称","会话"),"会话"),"project name searchable with member sessions");
        w.openSession(original);original.queryText.setText("");Record needle=new Record(1792045425010L,22,44,"D","SearchFixture","unique-global-log-needle raw body");needle.app="com.fixture.global";original.buffer.add(needle);original.refresh();original.editor.stopFollowing();Object beforeDoc=original.editor.text.getDocument();String beforeText=original.editor.documentText();int beforeCache=original.buffer.size();String beforeFilter=original.queryText.getText();
        List<WorkspaceIndex.Hit> hits=search(w,"unique-global-log-needle","日志");check(hits.size()==1&&hits.get(0).kind.equals("日志"),"search all session cache bodies");check(original.editor.text.getDocument()==beforeDoc&&original.editor.documentText().equals(beforeText)&&original.buffer.size()==beforeCache&&original.queryText.getText().equals(beforeFilter)&&!original.editor.follow,"search alone never repaints, clears, refilters or follows logs");hits.get(0).action.run();check(original.editor.text.getSelectedText().contains("unique-global-log-needle"),"result jumps to exact visible log occurrence");
        NetworkState.save(WorkspaceState.map("collections",Arrays.asList(WorkspaceState.map("name","saved-request-needle","url","https://example.test/saved","method","GET")),"config",WorkspaceState.map("rules",Arrays.asList(WorkspaceState.map("kind","remote","name","saved-mapping-needle","pattern","*"))),"lab",WorkspaceState.map("batchAssertions","saved-batch-needle")));check(w.network==null&&has(search(w,"saved-request-needle","网络"),"网络")&&w.network==null,"saved requests searchable without initializing proxy/tools");check(has(search(w,"saved-mapping-needle","网络"),"网络")&&has(search(w,"saved-batch-needle","网络"),"网络")&&w.network==null,"saved mappings and debug content searchable before network page opens");w.showNetwork("jsoneditor");NetworkWorkspace n=w.network;n.jsonEditor.saveFolder=out.resolve("Json");Files.createDirectories(n.jsonEditor.saveFolder);JsonWorkspace.Document json=n.jsonEditor.newDocument("{\"hello\":\"json-unsaved-needle\"}",null);check(has(search(w,"json-unsaved-needle","JSON"),"JSON"),"unsaved JSON searchable");Path saved=n.jsonEditor.saveFolder.resolve("saved-fixture.json");Files.write(saved,"{\"value\":\"json-disk-needle\"}".getBytes(StandardCharsets.UTF_8));check(has(search(w,"json-disk-needle","JSON"),"JSON"),"saved JSON directory searchable");
        List<WorkspaceIndex.Hit> jsonHits=search(w,"json-unsaved-needle","JSON");jsonHits.get(0).action.run();check(n.jsonEditor.current()==json,"JSON hit activates existing document without duplicates");
        n.qr.input.setText("https://example.test/qr-search-needle");check(has(search(w,"qr-search-needle","工具"),"工具内容"),"tool input searched across inactive pages");
        n.flows.add(WorkspaceState.map("id","fixture-flow","method","GET","url","https://example.test/api","responseBody","network-body-needle"));check(has(search(w,"network-body-needle","网络"),"网络"),"network body searchable");n.credential.setText("secret-password-not-indexed-932");check(search(w,"secret-password-not-indexed-932","全部").isEmpty(),"dedicated password fields excluded");
        w.openSession(duplicate);d.deleteTab(duplicate);check(!w.library.entries.containsKey(other.id),"explicit delete removes catalog entry");w.library.removeProject(p.id);check(entry.project.isEmpty()&&w.library.entries.containsKey(entry.id),"remove project retains member sessions");
        SessionLibrary.Project preview=w.library.create("广告调试");w.library.assign(entry,preview.id);w.selectPlatform("Android");w.openSession(original);w.refresh();d.root.setSize(1440,900);LightPreview.layout(d);LightPreview.paint(d.root,out.resolve("navigation-preview.png").toFile(),null);
        w.showSearch(true,null);WorkspaceSearch activity=w.activityPanel;
        activity.cancel();
        check(!activity.query.isShowing()&&!activity.query.getParent().isVisible()&&!w.sidebarNote.isVisible(),"activity keyword and sidebar footer are collapsed");
        JPopupMenu activityFilters=activity.activityFilterMenu();
        ((JRadioButtonMenuItem)activityFilters.getComponent(2)).doClick(0);
        check(activity.category.getSelectedItem().equals("工具活动"),"top filter selects tool activity");
        ((JMenuItem)activityFilters.getComponent(activityFilters.getComponentCount()-1)).doClick(0);
        check(activity.query.getParent().isVisible(),"keyword filter can be opened from the menu");
        activity.query.getParent().setVisible(false);
        ((JRadioButtonMenuItem)activityFilters.getComponent(0)).doClick(0);
        activity.cancel();
        List<WorkspaceIndex.Hit> activityHits=new WorkspaceIndex(w,true).find("","会话",true,null,()->false);
        for(int i=0;i<activityHits.size();i++){
            int days=i<3?0:i<7?1:3;
            activityHits.get(i).time=activity.activityToday.minusDays(days).atStartOfDay(activity.activityZone).toInstant().toEpochMilli();
        }
        activity.model.replace(activityHits);activity.results.setSelectedIndex(0);
        WorkspaceSearch.ActivityRenderer renderer=(WorkspaceSearch.ActivityRenderer)activity.results.getCellRenderer();
        renderer.getListCellRendererComponent(activity.results,activityHits.get(0),0,true,false);
        check(renderer.day.isVisible()&&renderer.day.getText().equals("今天"),"today group appears on its first row");
        renderer.getListCellRendererComponent(activity.results,activityHits.get(1),1,false,false);
        check(!renderer.day.isVisible(),"same-day activities do not repeat the date heading");
        renderer.getListCellRendererComponent(activity.results,activityHits.get(3),3,false,false);
        check(renderer.day.isVisible()&&renderer.day.getText().equals("昨天"),"yesterday group appears on a new date");
        check(w.sidebar.getBackground().equals(LightWorkspace.CHROME_BACKGROUND)&&w.rail.getBackground().equals(w.sidebar.getBackground()),"chrome and sidebar share the sampled background");
        LightPreview.layout(d);LightPreview.paint(d.root,out.resolve("activity-preview.png").toFile(),null);w.closeActivity();
        check(w.sidebarNote.isVisible(),"navigation footer returns when closing activity");
        WorkspaceSearch searching=new WorkspaceSearch(w,false,null);searching.query.setText("needle");searching.model.replace(searching.organize(search(w,"needle","全部")));searching.results.setSelectedIndex(0);searching.setSize(840,610);ReferencePreview.invalidate(searching);Desktop.layout(searching);LightPreview.paint(searching,out.resolve("search-preview.png").toFile(),null);searching.close();
        for(int width:new int[]{1440,1100,1000,800}){d.root.setSize(width,800);LightPreview.layout(d);check(d.tabs.getBounds().x>=w.rail.getWidth()&&d.tabs.getWidth()>400,"rounded frame and responsive content fit at "+width);}
        Files.write(out.resolve("validation.json"),com.loglens.core.Json.write(WorkspaceState.map("result","PASS","assertions",checks,"platformDropdown",true,"hoverSessionCreation",true,"persistentProjectsAndActivity",true,"globalContentSearch",true,"logStatePreserved",true,"passwordFieldsExcluded",true,"nativeWindowAndPhoneTested",false)).getBytes(StandardCharsets.UTF_8));stop(d);
    }
    public static void main(String[] args){try{out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());SwingUtilities.invokeAndWait(()->{try{run();}catch(Exception e){throw new RuntimeException(e);}});System.out.println("PASS navigation projects/activity/search: "+checks+" assertions");System.exit(0);}catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
