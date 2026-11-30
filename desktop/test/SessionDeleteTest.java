package com.loglens.desktop;

import com.loglens.core.Record;
import com.loglens.core.Json;
import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Exercise the real sidebar action against owned sessions, never user data. */
public final class SessionDeleteTest {
    static int checks;
    static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    static final class OwnedProcess extends Process {
        boolean destroyed;
        public OutputStream getOutputStream(){return new ByteArrayOutputStream();}
        public InputStream getInputStream(){return new ByteArrayInputStream(new byte[0]);}
        public InputStream getErrorStream(){return getInputStream();}
        public int waitFor(){return 0;}
        public int exitValue(){if(!destroyed)throw new IllegalThreadStateException();return 0;}
        public void destroy(){destroyed=true;}
        public Process destroyForcibly(){destroy();return this;}
        public boolean isAlive(){return !destroyed;}
    }
    static JMenuItem item(JPopupMenu menu,String text){for(Component c:menu.getComponents())if(c instanceof JMenuItem&&text.equals(((JMenuItem)c).getText()))return (JMenuItem)c;throw new AssertionError("missing action: "+text);}
    static JButton row(Desktop owner,Component target){owner.workspace.refresh();String title=owner.workspace.sessionName(target);for(Component c:owner.workspace.lists.getComponents())if(c instanceof JButton&&"sidebar-session".equals(c.getName())&&title.equals(((JButton)c).getText()))return (JButton)c;throw new AssertionError("missing sidebar session: "+title);}
    static OwnedProcess capture(Desktop.Session session){OwnedProcess p=new OwnedProcess();session.process=p;session.wanted=true;session.captureStarted=true;return p;}
    static void stop(Desktop owner){owner.refreshTimer.stop();for(Desktop.Session s:new ArrayList<>(owner.sessions)){s.closed=true;s.halt(false);s.editor.disposeQueue();}owner.work.shutdownNow();owner.logFilterWork.shutdownNow();owner.monitor.shutdownNow();}
    static void run(Path out)throws Exception {
        Desktop.theme();Desktop d=new Desktop(true);d.refreshTimer.stop();
        Desktop.Session target=d.active;d.tabs.setTitleAt(0,"待删除会话");target.queryText.setText("tag:Remove");target.buffer.add(new Record(1,1,1,"D","Remove","owned cached row"));target.refresh();OwnedProcess targetProcess=capture(target);long generation=target.generation;
        d.favorites.add("tag:Remove");Map<String,String> earlier=new LinkedHashMap<>();earlier.put("title","已有历史");earlier.put("query","tag:Earlier");earlier.put("file","");d.recentSessions.add(earlier);
        d.newTab();Desktop.Session kept=d.active;d.tabs.setTitleAt(1,"继续采集");kept.queryText.setText("tag:Keep");kept.buffer.add(new Record(2,2,2,"I","Keep","retained raw body"));kept.refresh();kept.editor.stopFollowing();kept.editor.text.select(kept.editor.marks.get(0).body,kept.editor.marks.get(0).end-1);OwnedProcess keptProcess=capture(kept);
        String text=kept.editor.documentText(),selection=kept.editor.text.getSelectedText();Object document=kept.editor.text.getDocument();int cache=kept.buffer.size();List<Map<String,String>> history=new ArrayList<>(d.recentSessions);
        JPopupMenu menu=row(d,target).getComponentPopupMenu();JMenuItem remove=item(menu,"删除会话");check(remove.getName().equals("sidebar-delete-session")&&remove.getForeground().equals(Desktop.RED),"real current-session row exposes distinct delete action");check(item(menu,"关闭会话")!=remove,"close/restore action remains separate");
        final int[] confirmations={0};d.workspace.deleteConfirmation=content->{confirmations[0]++;check(content==target,"confirmation is bound to right-clicked target");return false;};remove.doClick(0);
        check(confirmations[0]==1&&d.tabs.getTabCount()==2&&d.active==kept,"cancel leaves both sessions and selection unchanged");check(!target.closed&&targetProcess.isAlive()&&target.process==targetProcess&&d.recentSessions.equals(history),"cancel leaves capture and history intact");
        d.workspace.deleteConfirmation=content->{confirmations[0]++;return true;};remove.doClick(0);
        check(target.closed&&!d.sessions.contains(target)&&d.tabs.indexOfComponent(target)<0,"confirmed background target removed from model and tabs");check(targetProcess.destroyed&&target.process==null&&!target.wanted&&target.generation>generation,"delete stops only target capture and invalidates stale workers");check(d.active==kept&&kept.process==keptProcess&&keptProcess.isAlive()&&kept.wanted,"background delete preserves selected session and capture");
        check(kept.editor.text.getDocument()==document&&kept.editor.documentText().equals(text)&&Objects.equals(kept.editor.text.getSelectedText(),selection)&&!kept.editor.follow&&kept.buffer.size()==cache&&kept.queryText.getText().equals("tag:Keep"),"retained log document, selection, filter, reading and cache unchanged");check(d.recentSessions.equals(history),"deletion does not create a closed-history entry");check(d.favorites.contains("tag:Remove"),"deleting a session preserves its saved favorite");check(!d.workspace.sessionSlots.visible.contains(target)&&!d.workspace.allSessions().contains(target),"sidebar slots and flyout source discard deleted target");
        int prompts=confirmations[0];remove.doClick(0);check(d.tabs.getTabCount()==1&&confirmations[0]==prompts&&d.active==kept,"stale delete menu cannot prompt or delete replacement session");
        WorkspaceState.save(d);Desktop restored=new Desktop(true);restored.refreshTimer.stop();restored.sessions.clear();restored.tabs.removeAll();check(WorkspaceState.load(restored),"workspace restores after deletion");check(restored.tabs.getTabCount()==1&&restored.active.queryText.getText().equals("tag:Keep")&&restored.recentSessions.equals(history)&&restored.favorites.contains("tag:Remove"),"restart keeps removal without losing history or favorites");stop(restored);
        d.newTab();Desktop.Session current=d.active;d.tabs.setTitleAt(d.tabs.getSelectedIndex(),"删除当前");OwnedProcess currentProcess=capture(current);d.workspace.sessionMenu(current);d.workspace.requestSessionDelete(current);check(current.closed&&currentProcess.destroyed&&d.active==kept&&d.tabs.getTabCount()==1,"deleting current session selects surviving session");
        d.newTab();Desktop.Session duplicate=d.active;d.tabs.setTitleAt(d.tabs.getSelectedIndex(),d.workspace.sessionName(kept));OwnedProcess duplicateProcess=capture(duplicate);JMenuItem duplicateMenu=item(d.workspace.sessionMenu(duplicate),"删除会话");d.tabs.setSelectedComponent(kept);duplicateMenu.doClick(0);check(duplicate.closed&&duplicateProcess.destroyed&&!kept.closed&&keptProcess.isAlive()&&d.active==kept,"same-name menu still targets the captured object after selection changes");
        d.newTab();Desktop.Session file=d.active;Path source=out.resolve("original-fixture.log");byte[] body="owned imported source\n中文".getBytes(StandardCharsets.UTF_8);Files.write(source,body);file.file=true;file.filePath=source.toString();file.fileName=source.getFileName().toString();d.workspace.requestSessionDelete(file);check(file.closed&&Arrays.equals(Files.readAllBytes(source),body),"session deletion never deletes or rewrites original log files");
        d.newTab();Desktop.Session left=d.active;d.split(left,JSplitPane.HORIZONTAL_SPLIT);Desktop.Session right=d.active;Component split=d.tabs.getSelectedComponent();OwnedProcess leftProcess=capture(left),rightProcess=capture(right);d.workspace.requestSessionDelete(split);check(left.closed&&right.closed&&leftProcess.destroyed&&rightProcess.destroyed&&!d.sessions.contains(left)&&!d.sessions.contains(right),"deleting split session cleans both child captures");check(d.active==kept&&keptProcess.isAlive()&&d.recentSessions.equals(history),"split deletion retains other capture and recent-history entries");
        d.newTab();Desktop.Session ordinary=d.active;ordinary.queryText.setText("tag:Closed");d.closeTab(ordinary);check(d.recentSessions.size()==history.size()+1&&d.recentSessions.get(0).get("query").equals("tag:Closed"),"ordinary close still records its restorable configuration");
        int historyCount=d.recentSessions.size();JMenuItem last=item(row(d,kept).getComponentPopupMenu(),"删除会话");last.doClick(0);Desktop.Session blank=d.active;check(kept.closed&&keptProcess.destroyed&&d.tabs.getTabCount()==1&&d.sessions.size()==1&&blank!=kept&&!blank.closed&&blank.buffer.size()==0&&!blank.wanted,"deleting final session leaves one usable empty session");check(d.recentSessions.size()==historyCount,"last deletion does not enter history");prompts=confirmations[0];last.doClick(0);check(d.active==blank&&confirmations[0]==prompts,"stale last-session action cannot remove new blank session");
        d.workspace.openSession(target);check(d.active==blank&&d.tabs.getTabCount()==1,"stale navigation cannot revive deleted session");
        Files.write(out.resolve("validation.json"),Json.write(WorkspaceState.map("result","PASS","assertions",checks,"nativeContextAction",true,"cancelAndStaleSafety",true,"captureCleanup",true,"otherLogsPreserved",true,"noRecentInsertion",true,"splitAndLastSession",true,"workspaceRestart",true,"filesAndFavoritesPreserved",true,"fixturesOnly",true)).getBytes(StandardCharsets.UTF_8));stop(d);
    }
    public static void main(String[] args){try{Path out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());SwingUtilities.invokeAndWait(()->{try{run(out);}catch(Exception e){throw new RuntimeException(e);}});System.out.println("PASS session deletion: "+checks+" assertions; native context/cancel, target capture cleanup, retained other logs, no recent insertion, split/final/stale and restart safety");System.exit(0);}catch(Throwable e){e.printStackTrace();System.exit(1);}}
}
