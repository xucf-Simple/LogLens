package com.loglens.desktop;
import com.loglens.core.*;import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Layout, restored configuration and real control actions for the light workspace. */
public final class LightWorkspaceTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void roundedContent(Desktop d,Component content){
        Rectangle bounds=content.getBounds();
        BufferedImage image=new BufferedImage(d.workspace.getWidth(),d.workspace.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();d.workspace.paint(g);g.dispose();
        int chrome=LightWorkspace.CHROME_BACKGROUND.getRGB();
        for(int x:new int[]{bounds.x,bounds.x+bounds.width-1})for(int y:new int[]{bounds.y,bounds.y+bounds.height-1}){
            check(image.getRGB(x,y)==chrome,"rounded content corner reveals the workspace background");
        }
        int center=bounds.x+bounds.width/2;
        check(image.getRGB(center,bounds.y+2)!=chrome&&image.getRGB(center,bounds.y+bounds.height-3)!=chrome,"only the corners reveal the workspace background");
    }
    static void headersAbsent(Desktop d){for(int i=0;i<d.tabs.getTabCount();i++)check(d.tabs.getTabComponentAt(i)==null,"legacy tab header leaked above session: "+i);}
    static void toolsAnchored(Desktop.Session s){s.chrome.toolButton.doClick();JPopupMenu popup=s.chrome.toolPopup;check(popup!=null&&popup.getInvoker()==s.chrome.toolButton,"tools popup must belong to its visible trigger, not toolbar edge");check(s.chrome.toolButton.getParent()==s.head.controls,"tools trigger is in current session toolbar");JMenu format=null,mappings=null;for(Component item:popup.getComponents())if(item instanceof JMenu){JMenu menu=(JMenu)item;if(menu.getText().equals("日志显示格式"))format=menu;if(menu.getText().equals("加载混淆映射，还原堆栈"))mappings=menu;}check(format!=null&&format.getItemCount()>4,"format options must be a real submenu, not a hidden toolbar-button click");check(mappings!=null&&mappings.getItemCount()==2&&mappings.getItem(0).getText().equals("选择本地文件…")&&"mapping.local".equals(mappings.getItem(0).getActionCommand())&&mappings.getItem(1).getText().equals("输入下载链接…")&&"mapping.download".equals(mappings.getItem(1).getActionCommand()),"R8 mapping menu must expose working local-file and download actions from visible tools menu");String before=s.editor.format.mode;format.getItem(before.equals("Compact")?0:1).doClick();check(!s.editor.format.mode.equals(before),"format submenu applies without showing a popup on a detached control");}
    public static void main(String[] args)throws Exception{Path path=Files.createTempDirectory("loglens-light-test").resolve("workspace.json");System.setProperty("loglens.statePath",path.toString());try{SwingUtilities.invokeAndWait(()->{try{
        Desktop.theme();Desktop d=LightPreview.fixture();Desktop.Session s=d.active;d.root.setSize(1920,1080);LightPreview.layout(d);
        roundedContent(d,d.tabs);
        check(d.workspace.rail.getWidth()==52&&d.workspace.sidebar.getWidth()==248,"navigation matches approved dimensions");check(!s.chrome.details.isVisible(),"unselected empty details collapse by default");s.editor.text.setCaretPosition(s.editor.marks.get(15).body);LightPreview.layout(d);check(s.chrome.details.isVisible()&&s.chrome.details.getWidth()==320,"selected detail panel width");check(Desktop.BG.equals(Color.WHITE)&&s.editor.text.getBackground().equals(Color.WHITE),"light editor background");
        int narrow=s.editor.getWidth();s.chrome.toggle.doClick();LightPreview.layout(d);check(!s.chrome.details.isVisible()&&s.editor.getWidth()==narrow+320,"collapse returns 320 pixels to log viewer");s.chrome.toggle.doClick();LightPreview.layout(d);
        Record original=s.editor.records.get(15);s.editor.text.setCaretPosition(s.editor.marks.get(15).body);check(s.chrome.details.raw.equals(original.message)&&s.chrome.details.metadata.getText().contains(original.app),"caret selection updates full metadata/body");String snapshot=s.chrome.details.raw;original.message="changed after selection";check(s.chrome.details.raw.equals(snapshot),"details keeps a stable snapshot");original.message=snapshot;
        String query=s.queryText.getText();s.queryText.setText("");Object undo=s.queryText.getInputMap().get(KeyStroke.getKeyStroke("control Z"));s.queryText.getActionMap().get(undo).actionPerformed(new java.awt.event.ActionEvent(s.queryText,0,""));check(s.queryText.getText().equals(query),"query undo survives moved controls");
        JPopupMenu menu=s.createHistoryMenu();for(Component item:menu.getComponents())if(item instanceof HistoryEntry){check(item.getPreferredSize().width<=660,"long history is bounded");check(((JMenuItem)item).getToolTipText().equals(((JMenuItem)item).getActionCommand()),"full query remains accessible");}
        s.chrome.showDetails=false;d.tabs.setTitleAt(0,"配置保留测试");d.closeTab(d.tabs.getSelectedComponent());check(d.recentSessions.size()==1,"closed session saved in recent list");d.reopen(d.recentSessions.get(0));check(d.active.queryText.getText().equals(query),"recent reopens query configuration");s=d.active;s.chrome.showDetails=false;d.levelColors[2]=new Color(20,80,90);WorkspaceState.save(d);
        Desktop restored=new Desktop(true);restored.sessions.clear();restored.tabs.removeAll();check(WorkspaceState.load(restored),"new workspace restores");check(!restored.active.chrome.showDetails&&restored.recentSessions.size()==1&&restored.levelColors[2].equals(d.levelColors[2]),"detail preference/recent/custom light palette persist");
        Map<String,Object> legacy=(Map<String,Object>)Json.read(new String(Files.readAllBytes(path),StandardCharsets.UTF_8));legacy.remove("themeVersion");Map<String,Object> colors=(Map<String,Object>)legacy.get("colors");colors.put("I",Color.YELLOW.getRGB());Files.write(path,Json.write(legacy).getBytes(StandardCharsets.UTF_8));Desktop migrated=new Desktop(true);migrated.sessions.clear();migrated.tabs.removeAll();check(WorkspaceState.load(migrated)&&!migrated.levelColors[2].equals(Color.YELLOW),"old dark palette is migrated once");
        for(int width:new int[]{1920,1366,1000,800}){d.root.setSize(width,900);LightPreview.layout(d);Desktop.Session current=d.active;check(current.queryText.getWidth()>160,"filter usable at "+width);for(Component c:current.head.controls.getComponents())check(c.getY()+c.getHeight()<=current.head.controls.getHeight(),"toolbar action not clipped at "+width);if(width<1100)check(!d.workspace.sidebar.isVisible(),"responsive sidebar collapses");toolsAnchored(current);}
        roundedContent(d,d.tabs);
        d.workspace.showNetwork("jsoneditor");LightPreview.layout(d);roundedContent(d,d.workspace.network);d.workspace.showLogs();
        d.split(d.active,JSplitPane.HORIZONTAL_SPLIT);d.root.setSize(800,900);LightPreview.layout(d);((JSplitPane)d.tabs.getSelectedComponent()).setDividerLocation(.5);LightPreview.layout(d);for(Desktop.Session pane:d.sessions)if(pane.isVisible())check(!pane.chrome.details.isVisible(),"details hidden in narrow split");
        for(Desktop.Session pane:d.sessions)if(pane.isVisible())toolsAnchored(pane);
        Desktop multi=new Desktop(true);multi.tabs.setTitleAt(0,"LocalPush");multi.installTabHeader(0);multi.newTab();multi.tabs.setTitleAt(1,"CMD_");multi.installTabHeader(1);multi.newTab();multi.tabs.setTitleAt(2,"AS.Stats | onevent");multi.installTabHeader(2);multi.root.setSize(1920,1080);LightPreview.layout(multi);headersAbsent(multi);
        for(int i=0;i<3;i++){multi.tabs.setSelectedIndex(i);LightPreview.layout(multi);check(multi.active.head.title.getText().equals(multi.tabs.getTitleAt(i)),"sidebar selection updates sole session heading");headersAbsent(multi);}WorkspaceState.save(multi);Desktop manyRestored=new Desktop(true);manyRestored.sessions.clear();manyRestored.tabs.removeAll();check(WorkspaceState.load(manyRestored)&&manyRestored.tabs.getTabCount()==3,"restore multiple sessions");headersAbsent(manyRestored);manyRestored.moveTab(manyRestored.tabs.getSelectedComponent(),-1);headersAbsent(manyRestored);manyRestored.split(manyRestored.active,JSplitPane.HORIZONTAL_SPLIT);headersAbsent(manyRestored);manyRestored.closeSplit(manyRestored.active);headersAbsent(manyRestored);
    }catch(Exception e){throw new RuntimeException(e);}});System.out.println("PASS light workspace geometry, collapsible details, full snapshot selection, query undo, bounded history, recent reopen, palette migration, persistence, narrow toolbar and split");System.exit(0);}catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
