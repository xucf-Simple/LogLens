package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.nio.file.*;

/** Click the real sidebar favorite and verify navigation never rewrites another session. */
public final class FavoriteSessionTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static void click(Desktop desktop,String query){desktop.workspace.refresh();boolean entry=false;for(Component c:desktop.workspace.lists.getComponents())if("sidebar-favorites-history".equals(c.getName()))entry=true;check(entry,"single favorites entry is available");FavoriteFilters chooser=desktop.workspace.favoriteFilters();chooser.list.setSize(500,Math.max(40,chooser.model.size()*40));int at=chooser.model.indexOf(query);check(at>=0,"favorite missing from chooser: "+query);Rectangle bounds=chooser.list.getCellBounds(at,at);chooser.list.dispatchEvent(new java.awt.event.MouseEvent(chooser.list,java.awt.event.MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,20,bounds.y+20,1,false,java.awt.event.MouseEvent.BUTTON1));}
    static void device(Desktop.Session session,String serial){session.updating=true;session.device.removeAllItems();session.device.addItem(new Desktop.DeviceInfo(serial,"Fixture phone",false,"offline"));session.serial=serial;session.updating=false;session.wanted=true;}
    public static void main(String[] args)throws Exception{
        System.setProperty("loglens.statePath",Files.createTempDirectory("loglens-favorites").resolve("workspace.json").toString());
        try{SwingUtilities.invokeAndWait(()->{try{
            Desktop.theme();Desktop desktop=new Desktop(true);Desktop.Session original=desktop.active;device(original,"phone-a");original.queryText.setText("tag:Original");desktop.tabs.setTitleAt(0,"工作会话");original.buffer.add(new Record(1,1,1,"I","Original","keep original"));original.buffer.add(new Record(2,1,1,"I","Favorite","favorite log"));original.filter();original.refresh();original.editor.stopFollowing();
            desktop.newTab();Desktop.Session existing=desktop.active;device(existing,"phone-a");existing.queryText.setText("tag:Favorite");desktop.favorites.add("tag:Favorite");desktop.tabs.setSelectedComponent(original);desktop.activate(original);click(desktop,"tag:Favorite");
            check(desktop.active==existing&&desktop.tabs.getTabCount()==2,"favorite activates existing matching session without adding duplicates");
            check(original.queryText.getText().equals("tag:Original")&&original.buffer.size()==2&&!original.editor.follow&&desktop.tabs.getTitleAt(0).equals("工作会话"),"original filter, cache, reading state and title survive favorite navigation");
            desktop.tabs.setSelectedComponent(original);desktop.activate(original);desktop.favorites.add("tag:Favorite | tag:Other");click(desktop,"tag:Favorite | tag:Other");Desktop.Session created=desktop.active;created.refresh();
            check(created!=original&&created!=existing&&desktop.tabs.getTabCount()==3,"unopened favorite creates its own session");
            check(created.serial.equals("phone-a")&&created.queryText.getText().equals("tag:Favorite | tag:Other")&&created.buffer.size()==2&&created.editor.records.size()==1,"favorite inherits current source/cache and filters immediately");
            check(!created.queryText.undo.canUndo()&&original.queryText.getText().equals("tag:Original"),"new favorite has independent filter editing history");created.buffer.clear();check(original.buffer.size()==2,"favorite cache can be cleared independently");
            desktop.tabs.setSelectedComponent(original);desktop.activate(original);click(desktop,"tag:Favorite | tag:Other");check(desktop.active==created&&desktop.tabs.getTabCount()==3,"repeated favorite clicks reuse its session");
            WorkspaceState.save(desktop);Desktop restored=new Desktop(true);restored.sessions.clear();restored.tabs.removeAll();check(WorkspaceState.load(restored),"favorite sessions restore");Desktop.Session restoredOriginal=restored.sessions.get(0),restoredFavorite=restored.sessions.get(2);restored.tabs.setSelectedComponent(restoredOriginal);restored.activate(restoredOriginal);click(restored,"tag:Favorite | tag:Other");check(restored.active==restoredFavorite&&restored.tabs.getTabCount()==3&&restoredOriginal.queryText.getText().equals("tag:Original"),"restored favorites navigate without replacing saved filters");
            desktop.tabs.setSelectedComponent(original);desktop.activate(original);device(original,"phone-b");click(desktop,"tag:Favorite");check(desktop.active!=existing&&desktop.active.serial.equals("phone-b")&&desktop.tabs.getTabCount()==4,"same favorite on another phone keeps source context");
            Desktop split=new Desktop(true);Desktop.Session first=split.active;first.queryText.setText("tag:First");split.split(first,JSplitPane.HORIZONTAL_SPLIT);Desktop.Session second=split.active;second.queryText.setText("tag:Second");split.favorites.add("tag:Second");split.activate(first);click(split,"tag:Second");check(split.active==second&&split.tabs.getTabCount()==1&&first.queryText.getText().equals("tag:First"),"favorite targets correct split pane without changing the other filter");
            Desktop imported=new Desktop(true);Desktop.Session file=imported.active;file.file=true;file.filePath="fixture.log";file.fileName="fixture.log";file.queryText.setText("tag:Original");file.buffer.add(new Record(3,1,1,"I","Favorite","from file"));imported.favorites.add("tag:Favorite");click(imported,"tag:Favorite");imported.active.refresh();check(imported.active.file&&imported.active.filePath.equals("fixture.log")&&imported.active.editor.records.size()==1&&!imported.active.wanted&&file.queryText.getText().equals("tag:Original"),"file favorite keeps imported source and original filter without starting capture");
        }catch(Exception error){throw new RuntimeException(error);}});System.out.println("PASS sidebar favorite existing/new/repeat/restore/split/device/file navigation; original query, title, cache and reading state preserved");System.exit(0);}catch(Throwable error){error.printStackTrace();System.exit(1);}
    }
}
