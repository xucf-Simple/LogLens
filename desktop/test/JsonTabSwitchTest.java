package com.loglens.desktop;

import com.loglens.core.Json;
import java.awt.*;
import java.awt.event.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;

/** Dispatch actual label/header mouse events; programmatic selection cannot catch this regression. */
public final class JsonTabSwitchTest {
    static int checks;static Desktop desktop;static JsonWorkspace workspace;static Path out;
    static void check(boolean yes,String why){checks++;if(!yes)throw new AssertionError(why);}
    static void layout(){workspace.setSize(1200,760);for(int i=0;i<6;i++){ReferencePreview.invalidate(workspace);Desktop.layout(workspace);}}
    static Component header(JsonWorkspace.Document d){return workspace.tabs.getTabComponentAt(workspace.tabs.indexOfComponent(d.editor));}
    static void click(Component c,int button){int x=Math.max(0,c.getWidth()/2),y=Math.max(0,c.getHeight()/2);long time=System.currentTimeMillis();c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_PRESSED,time,0,x,y,1,false,button));c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_RELEASED,time+1,0,x,y,1,false,button));c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_CLICKED,time+2,0,x,y,1,false,button));}
    static Component titleTarget(JsonWorkspace.Document d){layout();Point p=SwingUtilities.convertPoint(d.title,d.title.getWidth()/2,d.title.getHeight()/2,workspace);Component hit=SwingUtilities.getDeepestComponentAt(workspace,p.x,p.y);check(hit==d.title,"actual tab-name hit reaches custom label");return hit;}
    static void stop(JsonWorkspace w){for(JsonWorkspace.Document d:w.documents){d.editor.restyle.stop();d.editor.features.analysis.stop();if(d.editor.features.worker!=null)d.editor.features.worker.cancel(true);}}
    public static void main(String[] args){try{
        out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());
        SwingUtilities.invokeAndWait(()->{try{
            Desktop.theme();desktop=new Desktop(true);desktop.refreshTimer.stop();desktop.workspace.showNetwork("api");NetworkWorkspace network=desktop.workspace.network;network.flush.stop();String api=network.body.getText();Object logs=desktop.active.editor.text.getDocument();workspace=new JsonWorkspace(desktop,new DataPreferences(out.resolve("preferences.json")));
            JsonWorkspace.Document first=workspace.current();first.editor.text.replaceSelection("1");JsonWorkspace.Document second=workspace.newDocument("",null);second.editor.text.replaceSelection("2");Object firstText=first.editor.text.getDocument(),secondText=second.editor.text.getDocument();first.editor.text.select(0,1);
            click(titleTarget(first),MouseEvent.BUTTON1);check(workspace.current()==first&&first.editor.isVisible()&&!second.editor.isVisible(),"clicking first name selects first JSON document");check(first.source.getText().equals("1")&&second.source.getText().equals("2")&&first.dirty()&&second.dirty(),"switch retains independent unsaved content");
            click(header(second),MouseEvent.BUTTON1);check(workspace.current()==second,"clicking custom header background selects its JSON");
            click(first.title,MouseEvent.BUTTON3);check(workspace.current()==second,"right click does not switch documents");click(first.title,MouseEvent.BUTTON2);check(workspace.current()==second,"middle click does not switch documents");
            workspace.tabs.setEnabledAt(workspace.tabs.indexOfComponent(first.editor),false);click(first.title,MouseEvent.BUTTON1);check(workspace.current()==second,"disabled tab cannot be selected through label");workspace.tabs.setEnabledAt(workspace.tabs.indexOfComponent(first.editor),true);
            for(int i=0;i<8;i++){click(first.title,MouseEvent.BUTTON1);check(workspace.current()==first,"repeated first name selects corresponding document");click(second.title,MouseEvent.BUTTON1);check(workspace.current()==second,"repeated second name selects corresponding document");}
            check(first.editor.text.getDocument()==firstText&&second.editor.text.getDocument()==secondText&&first.editor.text.getSelectionStart()==0&&first.editor.text.getSelectionEnd()==1,"switches retain editor objects and text selection");check(first.editor.undo.canUndo()&&second.editor.undo.canUndo(),"switches retain each undo stack");
            click(first.title,MouseEvent.BUTTON1);first.editor.undo.undo();check(first.source.getText().isEmpty()&&second.source.getText().equals("2"),"undo after name switch changes only selected JSON");first.editor.undo.redo();check(first.source.getText().equals("1")&&second.source.getText().equals("2"),"redo remains document-specific");
            Path file=out.resolve("保存后的中文文档.json");workspace.saveTo(first,file);click(second.title,MouseEvent.BUTTON1);click(titleTarget(first),MouseEvent.BUTTON1);check(workspace.current()==first&&workspace.location.getText().startsWith(file.toString()),"renamed file label still switches and updates current location");
            first.editor.features.view("tree");click(second.title,MouseEvent.BUTTON1);click(first.title,MouseEvent.BUTTON1);check(first.editor.features.mode.equals("tree")&&first.editor.text.getDocument()==firstText,"switch preserves chosen tree view and editor content");first.editor.features.view("text");
            JsonWorkspace.Document clean=workspace.newDocument("{\"clean\":true}",null);Component cleanHeader=header(clean);JButton close=null;for(Component c:((Container)cleanHeader).getComponents())if(c instanceof JButton)close=(JButton)c;check(close!=null,"custom header retains close button");click(first.title,MouseEvent.BUTTON1);java.util.List<Component> seen=new ArrayList<>();workspace.tabs.addChangeListener(e->seen.add(workspace.tabs.getSelectedComponent()));layout();click(close,MouseEvent.BUTTON1);check(!workspace.documents.contains(clean)&&workspace.current()==first,"close icon removes only its target without switching current document");check(!seen.contains(clean.editor),"close icon does not trigger name/header selection");
            JLabel stale=first.title;workspace.close(first,false);JsonWorkspace.Document remaining=workspace.current();click(stale,MouseEvent.BUTTON1);check(workspace.current()==remaining&&workspace.documents.size()==1,"detached label cannot select another tab at an old index");
            for(int i=0;i<10;i++)workspace.newDocument("{}",null);JsonWorkspace.Document far=workspace.current();layout();click(header(second),MouseEvent.BUTTON1);check(workspace.current()==second,"scroll-tab header selects correct identity after tab removal and insertion");click(far.title,MouseEvent.BUTTON1);check(workspace.current()==far,"last overflow tab name selects its own document");
            check(network.body.getText().equals(api)&&network.bridge.process==null&&desktop.active.editor.text.getDocument()==logs,"JSON switching leaves API, logs and network unchanged");stop(workspace);stop(network.jsonEditor);desktop.monitor.shutdownNow();desktop.work.shutdownNow();
        }catch(Exception error){throw new RuntimeException(error);}});
        Map<String,Object> receipt=new LinkedHashMap<>();receipt.put("result","PASS");receipt.put("assertions",checks);for(String key:new String[]{"labelMouseSelection","headerMouseSelection","closeHitRegionIndependent","unsavedContentPreserved","independentUndo","staleHeaderSafety","fixturesOnly"})receipt.put(key,true);Files.write(out.resolve("validation.json"),Json.write(receipt).getBytes(StandardCharsets.UTF_8));System.out.println("PASS JSON tab switching: "+checks+" assertions; real label/header/close mouse events, retained documents, undo and stale safety");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
