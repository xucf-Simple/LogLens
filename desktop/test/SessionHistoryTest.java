package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;

public final class SessionHistoryTest {
    static int checks;static Desktop d;
    static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    static SessionHistory.Entry entry(SessionHistory view,boolean open){for(int i=0;i<view.model.size();i++){SessionHistory.Entry row=view.model.get(i);if(!row.heading()&&(row.content!=null)==open)return row;}throw new AssertionError("missing row");}
    static void click(SessionHistory view,SessionHistory.Entry entry){
        view.list.setSize(500,view.model.size()*40);int at=view.model.indexOf(entry);Rectangle row=view.list.getCellBounds(at,at);
        view.list.dispatchEvent(new MouseEvent(view.list,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,20,row.y+20,1,false,MouseEvent.BUTTON1));
    }
    public static void main(String[] args)throws Exception {
        Path out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());
        try {SwingUtilities.invokeAndWait(()->{
            Desktop.theme();d=new Desktop(true);d.refreshTimer.stop();
            for(int i=0;i<9;i++){if(i>0)d.newTab();d.tabs.setTitleAt(i,"LiveSession "+i);d.active.queryText.setText("tag:Fixture"+i);}
            d.closeTab(d.tabs.getComponentAt(1));d.workspace.refresh();
            int historyButtons=0,currentRows=0;
            for(Component c:d.workspace.lists.getComponents()){
                check(!"sidebar-sessions-more".equals(c.getName()),"separate open-session overflow removed");
                if("sidebar-session-history".equals(c.getName())){historyButtons++;check(((JButton)c).getText().equals("历史会话（4）"),"entry counts hidden open and closed sessions together");}
                if("sidebar-session".equals(c.getName()))currentRows++;
            }
            check(historyButtons==1&&currentRows==5,"exactly five sessions and one history entry");
            SessionHistory view=d.workspace.sessionHistory();check(view.open.entries.size()==3&&view.closed.size()==1&&view.model.size()==6,"both groups include all appropriate entries");
            Component original=d.tabs.getSelectedComponent();int slot=d.workspace.sessionSlots.visible.indexOf(original),count=d.tabs.getTabCount();String query=d.active.queryText.getText();
            view.select(view.model.get(0));check(d.tabs.getSelectedComponent()==original,"group header cannot switch sessions");
            view.search.setText("LIVESESSION");check(view.model.size()==6,"search ignores case across both groups");
            view.search.setText("fixture1");check(view.model.size()==2&&entry(view,false).saved.get("query").equals("tag:Fixture1"),"closed filter searchable");
            view.search.setText("no matches");check(view.model.isEmpty()&&view.status.getText().contains("没有匹配"),"empty search has explicit feedback");
            view.search.setText("");SessionHistory.Entry chosen=entry(view,true);int[] closed={0};view.close=()->closed[0]++;
            click(view,chosen);check(d.tabs.getSelectedComponent()==chosen.content&&d.tabs.getTabCount()==count&&closed[0]==1,"native click switches existing session and closes popup");
            check(d.workspace.sessionSlots.visible.get(slot)==chosen.content,"open history choice replaces current presentation slot");
            check(d.first(original).queryText.getText().equals(query),"old session filter preserved");
            d.workspace.showNetwork("api");d.workspace.network.flush.stop();List<Component> slots=new ArrayList<>(d.workspace.sessionSlots.visible);
            view=d.workspace.sessionHistory();chosen=entry(view,true);view.select(chosen);
            check(d.tabs.getSelectedComponent()==chosen.content&&!d.workspace.network.isVisible()&&d.workspace.sessionSlots.visible.get(4)==chosen.content,"tool-page history choice replaces fifth slot and returns to logs");
            for(int i=0;i<4;i++)check(d.workspace.sessionSlots.visible.get(i)==slots.get(i),"tool navigation retains earlier slot "+i);
            view=d.workspace.sessionHistory();chosen=entry(view,false);String restored=chosen.saved.get("query");view.select(chosen);
            check(d.tabs.getTabCount()==count+1&&d.active.queryText.getText().equals(restored),"closed session restores its saved query");
            view=d.workspace.sessionHistory();chosen=entry(view,true);d.closeTab(chosen.content);Component selected=d.tabs.getSelectedComponent();count=d.tabs.getTabCount();view.select(chosen);
            check(d.tabs.getTabCount()==count&&d.tabs.getSelectedComponent()==selected,"stale closed open-session row ignored");
            view=d.workspace.sessionHistory();chosen=entry(view,false);d.recentSessions.clear();view.select(chosen);check(d.tabs.getTabCount()==count,"removed recent entry cannot be reopened from stale popup");
            d.work.shutdownNow();d.logFilterWork.shutdownNow();d.monitor.shutdownNow();d.workspace.closeNetwork();
        });System.out.println("PASS unified session history: "+checks+" assertions");System.exit(0);}
        catch(Throwable error){error.printStackTrace();System.exit(1);}
    }
}
