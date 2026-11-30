package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import java.util.concurrent.atomic.AtomicInteger;

/** Controlled Swing event and responsive-layout checks, not an interactive installation test. */
public final class UsabilityTest {
    static Desktop desktop;static Desktop.Session session;static File output;
    static void check(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    static void on(Runnable action)throws Exception{SwingUtilities.invokeAndWait(action);}
    static void invalidateAll(Container c){c.invalidate();for(Component child:c.getComponents())if(child instanceof Container)invalidateAll((Container)child);}
    static void layout(){for(int i=0;i<4;i++){invalidateAll(desktop.root);Desktop.layout(desktop.root);}}
    static void action(JComponent component,String key){Object name=component.getInputMap().get(KeyStroke.getKeyStroke(key));Action action=component.getActionMap().get(name);check(action!=null,"missing key: "+key);action.actionPerformed(new ActionEvent(component,0,"test"));}
    static void picture(Component component,String name){try{BufferedImage image=new BufferedImage(component.getWidth(),component.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();component.paint(g);g.dispose();ImageIO.write(image,"png",new File(output,name+".png"));}catch(Exception e){throw new RuntimeException(e);}}
    static void layoutAt(int width){desktop.root.setSize(width,760);layout();}
    static void controls(Desktop.Session s){
        SessionHeader h=s.head;Rectangle device=h.device.getBounds(),query=h.query.getBounds(),controls=h.controls.getBounds();
        check(!device.intersects(query)&&!query.intersects(controls)&&!device.intersects(controls),"header controls overlap at "+h.getWidth());
        for(Rectangle bounds:new Rectangle[]{device,query,controls})check(bounds.x>=0&&bounds.y>=0&&bounds.x+bounds.width<=h.getWidth()&&bounds.y+bounds.height<=h.getHeight(),"header clips at "+h.getWidth()+": "+bounds+" height="+h.getHeight());
        check(s.queryText.getWidth()>=160,"query text became too narrow: "+s.queryText.getWidth());
        check(s.editor.search.getWidth()>=120,"find text became too narrow: "+s.editor.search.getWidth());
        JPanel bar=s.editor.searchBar;check(!bar.getComponent(0).getBounds().intersects(bar.getComponent(1).getBounds()),"find controls overlap");
        check(bar.getComponent(1).getY()+bar.getComponent(1).getHeight()<=bar.getHeight(),"find controls clipped");
    }
    public static void main(String[] args){try{
        output=new File(args.length==0?"build/usability-preview":args[0]);output.mkdirs();
        on(()->{Desktop.theme();desktop=new Desktop(true);session=desktop.active;session.refresh();layoutAt(1000);check(session.editor.emptyPanel.isVisible(),"empty buffer should explain how to begin");picture(desktop.root,"empty");
            for(int i=0;i<400;i++){Record row=new Record(1728000000123L+i*37,1234,5678,i%9==0?"E":"I",i%9==0?"Network":"GameLoadManager",i%9==0?"Request failed\njava.io.IOException: connection timed out\n    at com.example.demo.Client.run(Client.java:42)":"stage=loading sequence="+i+" url=https://example.com/api/session result=ok");row.app="com.example.demo";session.buffer.add(row);}session.dirty=true;session.refresh();session.editor.showSearch(true);session.editor.search.setText("Request");layoutAt(1834);check(!session.editor.emptyPanel.isVisible(),"received logs must replace empty state");check(!session.editor.follow,"finding a result should pause following");session.updateActions();check(session.latest.isEnabled(),"explicit latest action must be available while reading");
            desktop.globalMessage("导出完成：测试文件.json");session.editor.interact.run();check(desktop.status.isVisible()&&desktop.status.getText().contains("导出完成"),"incoming render must not erase operation feedback");desktop.status.setVisible(false);
            for(int width:new int[]{1834,1280,1000,800}){layoutAt(width);controls(session);}layoutAt(1280);picture(desktop.root,"desktop");
            int size=session.buffer.size();session.latest.doClick();check(session.editor.follow,"latest button must resume following");session.follow.doClick();check(session.editor.follow,"toolbar latest must be idempotent");check(session.buffer.size()==size,"following actions must not alter cache");
            session.editor.find(1);session.editor.find(1);action(session.editor.search,"shift ENTER");check(session.editor.selectedHit==1,"Shift+Enter must move exactly one occurrence back from the active match");
            AtomicInteger details=new AtomicInteger();session.editor.onDetails=details::incrementAndGet;session.editor.text.setCaretPosition(session.editor.marks.get(0).body);action(session.editor.text,"alt ENTER");check(details.get()==1&&!session.editor.follow,"details keyboard action and reading position");
            MouseEvent click=new MouseEvent(session.editor.text,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,10,10,2,false,MouseEvent.BUTTON1);for(MouseListener listener:session.editor.text.getMouseListeners())listener.mouseClicked(click);check(details.get()==2,"double click should open record details");
            desktop.split(session,JSplitPane.HORIZONTAL_SPLIT);Desktop.Session other=desktop.active;other.editor.showSearch(true);for(Record row:session.buffer.snapshot())other.buffer.add(row);other.refresh();layoutAt(800);((JSplitPane)desktop.tabs.getSelectedComponent()).setDividerLocation(.5);layout();controls(session);controls(other);try{LogEditor.Mark mark=session.editor.marks.get(0);check(session.editor.text.modelToView(mark.start).y==session.editor.text.modelToView(mark.body).y,"nowrap must keep metadata and body on the same visual line at split width");}catch(Exception e){throw new RuntimeException(e);}check(session.isVisible()&&other.isVisible()&&session.getWidth()>=350&&session.getWidth()<410&&other.getWidth()>=350&&other.getWidth()<410,"both split panes must be visible and sized to half the window");picture(desktop.root,"split-narrow");desktop.closeSplit(other);
            session.wrapButton.doClick();session.refresh();layout();try{LogEditor.Mark mark=session.editor.marks.get(1);String recordText=session.editor.text.getDocument().getText(mark.start,mark.end-mark.start);int firstLineEnd=mark.start+recordText.indexOf(10)-1;check(session.editor.wrap&&session.editor.text.modelToView(firstLineEnd).y>session.editor.text.modelToView(mark.start).y,"wrap must still place a long body onto following visual lines");}catch(Exception e){throw new RuntimeException(e);}
            session.wrapButton.doClick();session.refresh();layout();try{LogEditor.Mark mark=session.editor.marks.get(0);check(!session.editor.wrap&&session.editor.text.modelToView(mark.body).y==session.editor.text.modelToView(mark.start).y,"turning wrap off restores a single long line");}catch(Exception e){throw new RuntimeException(e);}
            session.buffer.clear();session.editor.clearBlankLines();session.force=true;session.dirty=true;session.refresh();layoutAt(800);check(session.editor.emptyPanel.isVisible(),"clear returns empty guidance");session.editor.appendBlankLine();check(!session.editor.emptyPanel.isVisible(),"Enter blank remains visible instead of being covered by guidance");
            Record longRow=new Record(1728000000123L,1234,5678,"E","VeryLongTagBeyondTheDisplayedWidth","<html>Raw content stays literal</html>\n{\"message\":\"你好\",\"result\":false}\n    at com.example.demo.Client.run(Client.java:42)");longRow.app="com.example.package.with.a.very.long.untruncated.name";
            LogDetails detail=new LogDetails(longRow,new com.loglens.core.LogFormat());detail.setSize(820,540);Desktop.layout(detail);check(detail.metadata.getText().contains(longRow.app)&&detail.metadata.getText().contains(longRow.tag),"details must preserve untruncated metadata");check(detail.body.getFont().canDisplayUpTo("中文日志你好")<0,"CJK body needs glyph fallback");check(detail.body.getText().equals(longRow.message)&&!detail.body.isEditable(),"details body must be complete read-only raw text");longRow.message="later change";check(!detail.fullText.contains("later change")&&!detail.body.getText().contains("later change"),"details is a stable snapshot");picture(detail,"details");
            int tabs=desktop.tabs.getTabCount();Object key=desktop.root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke("control T"));desktop.root.getActionMap().get(key).actionPerformed(new ActionEvent(desktop.root,0,""));check(desktop.tabs.getTabCount()==tabs+1,"Ctrl+T creates a tab");key=desktop.root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke("control W"));desktop.root.getActionMap().get(key).actionPerformed(new ActionEvent(desktop.root,0,""));check(desktop.tabs.getTabCount()==tabs,"Ctrl+W closes its tab");
        });
        System.out.println("PASS responsive window/split/find geometry, empty/arrival/clear/Enter states, explicit and idempotent latest actions, stable operation feedback, search pause/previous navigation, details snapshot/raw fields and keyboard/tab actions; synthetic previews written");System.exit(0);
    }catch(Throwable failure){failure.printStackTrace();System.exit(1);}}
}
