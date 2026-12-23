package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.Collections;

/** Exercises the funnel button and actual menu actions without a real device or user preferences. */
public final class FilterHistoryTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static JMenuItem entry(JPopupMenu menu,String query){for(Component item:menu.getComponents())if(item instanceof JMenuItem&&query.equals(((JMenuItem)item).getActionCommand()))return (JMenuItem)item;throw new AssertionError("Missing history: "+query);}
    public static void main(String[] args){try{
        Path state=Files.createTempDirectory("loglens-history-test-").resolve("workspace.json");System.setProperty("loglens.statePath",state.toString());
        SwingUtilities.invokeAndWait(()->{try{
            Desktop.theme();Desktop d=new Desktop(true);Desktop.Session s=d.active;d.history.clear();d.favorites.clear();s.queryText.setText("");s.historyButton.doClick();check(s.historyPopup!=null,"funnel click must create the history menu");check(s.historyPopup.getComponentCount()==1&&!s.historyPopup.getComponent(0).isEnabled(),"empty history has an explanatory disabled entry");
            d.remember("tag:Network");d.remember("tag:GameLoad");d.favorites.add("level:ERROR");s.queryText.setText("tag:Current");s.historyButton.doClick();JPopupMenu menu=s.historyPopup;check(d.history.get(0).equals("tag:Current"),"opening the menu must remember unsubmitted current input");check(((JMenuItem)menu.getComponent(0)).getActionCommand().equals("level:ERROR"),"favorites should appear first");
            s.buffer.add(new Record(1,1,2,"I","Network","kept"));s.buffer.add(new Record(2,1,2,"I","GameLoad","excluded"));entry(menu,"tag:Network").doClick();s.refresh();check(s.queryText.getText().equals("tag:Network")&&s.editor.records.size()==1&&s.editor.records.get(0).tag.equals("Network"),"selecting a history item must apply its filter");check(d.history.get(0).equals("tag:Network")&&Collections.frequency(d.history,"tag:Network")==1,"selected history becomes most recent without duplicates");
            Object action=s.queryText.getInputMap().get(KeyStroke.getKeyStroke("alt DOWN"));s.queryText.getActionMap().get(action).actionPerformed(new ActionEvent(s.queryText,0,"history"));check(s.historyPopup!=menu&&entry(s.historyPopup,"tag:Network")!=null,"Alt+Down uses the same history menu");
            WorkspaceState.save(d);Desktop restored=new Desktop(true);restored.sessions.clear();restored.tabs.removeAll();check(WorkspaceState.load(restored)&&restored.history.contains("tag:Current")&&restored.history.get(0).equals("tag:Network")&&restored.favorites.contains("level:ERROR"),"history order and favorites survive workspace restoration");
            JMenuItem remove=entry(s.historyPopup,"删除当前筛选历史");remove.doClick();check(!d.history.contains("tag:Network"),"delete removes current saved history");d.remember("   ");check(!d.history.contains("   "),"blank inputs must not pollute history");
        }catch(Exception e){throw new RuntimeException(e);}});
        Files.deleteIfExists(state);Files.deleteIfExists(state.resolveSibling("activity.json"));Files.deleteIfExists(state.getParent());System.out.println("PASS funnel click/empty history, favorites order, current input preservation, actual filter selection/MRU deduplication, Alt+Down, workspace restore and deletion");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
