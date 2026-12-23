package com.loglens.desktop;

import com.loglens.core.Json;import com.loglens.core.Record;
import java.awt.*;import java.awt.image.BufferedImage;import java.nio.file.*;import java.nio.charset.StandardCharsets;import java.util.*;
import javax.swing.*;import javax.imageio.ImageIO;

/** Standalone navigation, document isolation and explicit local-file persistence. */
public final class JsonWorkspaceTest {
    static int checks;static Desktop d;static NetworkWorkspace n;static JsonWorkspace w;static Path out;
    static final String RAW="{\"id\":9223372036854775807123,\"items\":[{\"name\":\"中文\",\"payload\":\"{\\\"nested\\\":[1,{\\\"ok\\\":true}]}\"}],\"dup\":1,\"dup\":2}";
    static void check(boolean v,String why){checks++;if(!v)throw new AssertionError(why);}
    static void on(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
    static JButton entry(){for(JButton b:d.workspace.toolRows.buttons())if(b.getText().equals("JSON 编辑器"))return b;throw new AssertionError("no standalone sidebar entry");}
    static void layout(int width){d.root.setSize(width,900);for(int i=0;i<5;i++){ReferencePreview.invalidate(d.root);Desktop.layout(d.root);}}
    static boolean visible(Component c){Rectangle r=SwingUtilities.convertRectangle(c.getParent(),c.getBounds(),d.root);return c.isVisible()&&r.width>0&&r.height>0&&new Rectangle(0,0,d.root.getWidth(),d.root.getHeight()).contains(r);}
    public static void main(String[] args){try{out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());Path file=out.resolve("多层测试.json");Files.write(file,RAW.getBytes(StandardCharsets.UTF_8));check(JsonWorkspace.read(file).equals(RAW),"UTF-8 read retains original content");Path bom=out.resolve("bom.json");Files.write(bom,("\ufeff"+RAW).getBytes(StandardCharsets.UTF_8));check(JsonWorkspace.read(bom).equals(RAW),"BOM accepted");Path bad=out.resolve("invalid-utf8.json");Files.write(bad,new byte[]{(byte)0xc3});boolean denied=false;try{JsonWorkspace.read(bad);}catch(Exception ex){denied=true;}check(denied,"invalid UTF-8 rejected instead of silently replacing bytes");
        on(()->{try{
            Desktop.theme();d=new Desktop(true);d.refreshTimer.stop();Desktop.Session session=d.active;session.queryText.setText("tag:Original");session.buffer.add(new Record(1794300000000L,1,1,"D","Original","日志保留"));d.workspace.showNetwork("api");n=d.workspace.network;n.flush.stop();n.body.setText("{\"api\":\"unchanged\"}");n.url.setText("https://example.test/do-not-send");String body=n.body.getText();Object logDocument=session.editor.text.getDocument();
            entry().doClick(0);w=n.jsonEditor;check(n.page.equals("jsoneditor")&&n.title.getText().equals("JSON 编辑器"),"named standalone tool opens directly");check(!n.status.isVisible(),"standalone JSON has no proxy status");check(n.bridge.process==null,"opening standalone JSON starts no network engine");check(w.tabs.getTabCount()==1&&w.current().source.getText().isEmpty(),"independent blank document");
            layout(1366);check(d.workspace.sidebar.isVisible()&&d.workspace.listScroll.isVisible()&&d.workspace.expanded,"opening JSON keeps the main navigation sidebar visible");
            d.workspace.navigation.doClick(0);layout(1366);check(!d.workspace.sidebar.isVisible(),"navigation can manually collapse the sidebar in JSON");
            d.workspace.navigation.doClick(0);layout(1366);check(d.workspace.sidebar.isVisible(),"navigation can reopen the sidebar in JSON");
            entry().doClick(0);layout(1366);check(d.workspace.sidebar.isVisible(),"re-entering JSON does not auto-collapse the sidebar");
            check(!w.validate.isVisible()&&w.folderPath.getTopLevelAncestor()==null,"secondary actions and directory are outside the initial main view");
            JsonWorkspace.Document first=w.current();first.editor.text.replaceSelection(RAW);check(first.dirty()&&first.title.getText().endsWith(" *"),"native paste marks document dirty");check(first.source.getText().equals(RAW),"pasted JSON stored in independent document");check(first.editor.info.getText().startsWith("JSON 文档"),"editor labeled as a document rather than an API request body");check(n.body.getText().equals(body)&&n.url.getText().contains("do-not-send"),"JSON editing never changes API draft");
            first.editor.features.ensure();JsonStructure.Node inner=first.editor.features.model.query("$.items[0].payload").get(0);check(first.editor.features.nested(inner),"embedded JSON supported in standalone editor");first.editor.features.view("tree");check(first.editor.features.tree.getRowCount()>1,"standalone tree view");first.editor.features.view("table");check(first.editor.features.rows.getRowCount()==4,"standalone table retains duplicate fields");first.editor.features.view("text");
            w.pretty.doClick(0);check(JsonStructure.format(first.source.getText(),false).equals(RAW),"standalone pretty preserves huge numbers and duplicate keys");w.getActionMap().get("json-undo").actionPerformed(null);check(first.source.getText().equals(RAW),"floating action is undoable even from workspace controls");Object firstDocument=first.editor.text.getDocument();
            JsonWorkspace.Document second=w.newDocument("{\"second\":true}",null);check(w.tabs.getTabCount()==2&&w.current()==second,"multiple independent JSON tabs");second.editor.mode(false);second.editor.text.selectAll();second.editor.text.replaceSelection("{\"second\":false}");check(first.source.getText().equals(RAW),"editing second tab retains first document");second.editor.undo.undo();check(second.source.getText().equals("{\"second\":true}"),"second tab has independent undo stack");
            w.tabs.setSelectedComponent(first.editor);d.workspace.showLogs();layout(1366);check(d.workspace.sidebar.isVisible(),"returning to logs restores the ordinary sidebar");check(d.active==session&&session.queryText.getText().equals("tag:Original")&&session.buffer.size()==1,"returning to logs keeps session/filter/cache");entry().doClick(0);check(w.current()==first&&first.editor.text.getDocument()==firstDocument&&first.source.getText().equals(RAW),"returning to JSON retains document, content and undo state");check(session.editor.text.getDocument()==logDocument,"JSON navigation never replaces log document");
            Path saved=out.resolve("saved.json");w.saveTo(first,saved);check(!first.dirty()&&!first.title.getText().endsWith(" *"),"explicit save marks clean and names tab");check(new String(Files.readAllBytes(saved),StandardCharsets.UTF_8).equals(RAW),"explicit save is byte-exact UTF-8");first.editor.text.setCaretPosition(first.editor.text.getDocument().getLength());first.editor.text.replaceSelection(" ");check(first.dirty(),"edit after save marks dirty again");check(new String(Files.readAllBytes(saved),StandardCharsets.UTF_8).equals(RAW),"no implicit disk writes while editing");int logsBefore=d.tabs.getTabCount(),docsBefore=w.documents.size();String newKey=(String)w.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke("control T"));w.getActionMap().get(newKey).actionPerformed(null);check(w.documents.size()==docsBefore+1&&d.tabs.getTabCount()==logsBefore,"Ctrl+T creates JSON document rather than a log session");String closeKey=(String)w.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke("control W"));w.getActionMap().get(closeKey).actionPerformed(null);check(w.documents.size()==docsBefore&&d.tabs.getTabCount()==logsBefore,"Ctrl+W closes clean JSON tab without closing a log session");d.root.getActionMap().get("new-tab").actionPerformed(null);check(w.documents.size()==docsBefore+1&&d.tabs.getTabCount()==logsBefore,"global new-tab shortcut also respects active standalone page");d.root.getActionMap().get("close-tab").actionPerformed(null);check(w.documents.size()==docsBefore&&d.tabs.getTabCount()==logsBefore,"global close shortcut never closes logs from JSON page header");w.tabs.setSelectedComponent(first.editor);String saveKey=(String)w.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke("control S"));w.getActionMap().get(saveKey).actionPerformed(null);check(!first.dirty()&&n.collections.isEmpty(),"Ctrl+S saves JSON file without saving API collection");
            JsonWorkspace.Document opened=w.openText(file,JsonWorkspace.read(file));check(!opened.dirty()&&opened.file.equals(file),"open local file in a clean standalone tab");int count=w.documents.size();check(w.openText(file,"ignored") == opened&&w.documents.size()==count&&opened.source.getText().equals(RAW),"opening same path focuses tab without replacing its contents");
            JsonWorkspace.Document invalid=w.openText(out.resolve("needs-repair.json"),"{\"broken\":");check(invalid.source.getText().equals("{\"broken\":"),"invalid JSON can be opened and repaired without losing its text");check(!invalid.editor.features.ensure(),"invalid local document receives syntax diagnostics");w.close(invalid,false);
            w.tabs.setSelectedComponent(first.editor);first.editor.features.transform(true);first.editor.features.ensure();first.editor.styleNow();check(first.editor.text.getText().equals(first.editor.text.getDocument().getText(0,first.editor.text.getDocument().getLength())),"Windows newline serialization never drifts document offsets");JsonStructure.Node scope=first.editor.features.model.query("$.items[0]").get(0);check(first.editor.text.getDocument().getText(scope.start,1).equals("{")&&first.editor.text.getDocument().getText(scope.end-1,1).equals("}"),"scope brackets align to actual document after native multiline transforms");first.editor.text.setCaretPosition(scope.start+2);
            for(int width:new int[]{1920,1366,800}){layout(width);check(visible(w.pretty)&&visible(w.compact)&&visible(w.removeComments)&&visible(w.copy)&&visible(w.more),"docked toolbar controls visible "+width);
                check(!first.editor.tools.isVisible(),"legacy editor toolbar stays hidden");
                Rectangle bar=SwingUtilities.convertRectangle(w.toolbar.getParent(),w.toolbar.getBounds(),w);
                check(bar.y>=20&&bar.y<=60&&bar.height==JsonWorkspace.TOOLBAR_HEIGHT&&bar.width==w.getWidth(),"docked toolbar sits cleanly below tabs at "+width);
                if(width>=1366){
                    check(visible(w.viewText)&&visible(w.viewTree)&&visible(w.viewTable)&&visible(w.compare)&&visible(w.convert)&&visible(w.outlineToggle),"full desktop toolbar controls visible "+width);
                    check(visible(w.outlinePanel)&&w.outlineModel.size()>0,"outline drawer visible and populated at "+width);
                }
                BufferedImage image=new BufferedImage(width,900,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();d.root.paint(g);g.dispose();ImageIO.write(image,"png",out.resolve("json-workspace-"+width+".png").toFile());}
            layout(1366);
            int widthWithOutline=first.editor.getWidth();
            JsonWorkspace.OutlineItem targetItem=w.outlineModel.get(0);
            w.jumpToOutlineItem(targetItem);
            check(first.editor.text.getCaretPosition()==targetItem.node.start,"outline click jumps to node start");
            w.outlineToggle.doClick(0);layout(1366);
            check(!w.outlinePanel.isVisible(),"outline toggle hides right drawer");
            w.outlineToggle.doClick(0);layout(1366);
            check(w.outlinePanel.isVisible()&&first.editor.getWidth()==widthWithOutline,"outline toggle restores right drawer");
            StringBuilder dense=new StringBuilder("[\n");
            for(int i=0;i<100;i++)dense.append("  ").append(i).append(i==99?"\n":" ,\n");
            dense.append(']');
            JsonWorkspace.Document longDoc=w.newDocument(dense.toString(),null);layout(800);
            JViewport viewport=longDoc.editor.scroll.getViewport();
            viewport.setViewPosition(new Point(0,Math.max(0,viewport.getViewSize().height-viewport.getExtentSize().height)));
            Rectangle lastLine=longDoc.editor.text.modelToView(longDoc.editor.text.getDocument().getLength());
            Rectangle lastInWorkspace=SwingUtilities.convertRectangle(longDoc.editor.text,lastLine,w);
            Rectangle statusInWorkspace=SwingUtilities.convertRectangle(longDoc.editor.features.bottom.getParent(),longDoc.editor.features.bottom.getBounds(),w);
            check(viewport.getViewPosition().y>0&&lastInWorkspace.y+lastInWorkspace.height<=statusInWorkspace.y+4,"long document scrolls cleanly to last line with zero bottom overlay obstruction");
            w.close(longDoc,false);
            w.tabs.setSelectedComponent(first.editor);first.editor.features.ensure();
            AppTheme.apply(d,AppTheme.byId("dracula"),false,false);layout(1366);
            BufferedImage darkImg=new BufferedImage(1366,900,BufferedImage.TYPE_INT_RGB);Graphics2D dg=darkImg.createGraphics();d.root.paint(dg);dg.dispose();ImageIO.write(darkImg,"png",out.resolve("json-workspace-dark-1366.png").toFile());
            AppTheme.apply(d,AppTheme.defaultTheme(),false,false);layout(1366);
            check(ToolHelp.text("jsoneditor").contains("独立"),"standalone help describes correct context");check(n.body.getText().equals(body)&&n.bridge.process==null,"all standalone operations leave API and network unchanged");
            // Key-value fragment auto-wrap on paste (Scheme 2A), Ctrl+Z undo back to raw fragment, beautify auto-wrap, and copy inner fields
            String kvSingle="\"inter_ad_url\": {\"default_url\": \"https://example.test\", \"id\": 9223372036854775807123},";
            String kvMulti="\"ad_open\": true,\n\"inter_day_show_count\": 30,";
            String kvUnquoted="inter_ad_url: {\"ok\": true},";
            String kvAssign="info = {\"trigger_activity\": \"ShareHomeActivity\", \"ecpm\": 0.0};";
            check(JsonFragment.detect(kvSingle)!=null&&JsonFragment.detect(kvMulti)!=null&&JsonFragment.detect(kvUnquoted)!=null&&JsonFragment.detect(kvAssign)!=null,"JsonFragment detects quoted, multi-entry, unquoted colon and equals fragments");
            check(JsonFragment.detect("{\"valid\":1}")==null&&JsonFragment.detect("{\"broken\":1,}")==null,"JsonFragment never intercepts valid JSON or broken brace objects");
            JsonWorkspace.Document fragDoc=w.newDocument("",null);
            check(fragDoc.editor.features.pasteFragment(kvSingle),"pasting key-value fragment into blank document auto-wraps and beautifies");
            check(fragDoc.source.getText().startsWith("{")&&fragDoc.source.getText().contains("\"inter_ad_url\"")&&fragDoc.source.getText().contains("9223372036854775807123"),"wrapped fragment preserves key and huge integer losslessly");
            check(fragDoc.editor.features.model!=null,"wrapped fragment is valid JSON with parsed structure");
            String innerExtracted=JsonFragment.extractInnerFields(fragDoc.source.getText());
            check(innerExtracted.startsWith("\"inter_ad_url\": {")&&innerExtracted.endsWith("}")&&!innerExtracted.startsWith("{"),"extractInnerFields strips outer braces and unindents one level");
            w.getActionMap().get("json-undo").actionPerformed(null);
            check(fragDoc.source.getText().equals(kvSingle),"single Ctrl+Z restores exact raw pasted fragment");
            w.pretty.doClick(0);
            check(fragDoc.source.getText().startsWith("{")&&fragDoc.editor.features.model!=null,"clicking Beautify on a fragment auto-wraps and formats cleanly");
            w.close(fragDoc,false);
            // Auto-beautify compressed JSON on paste into blank document + Ctrl+Z undo to original minified JSON
            String compactJson="{\"a\":1,\"nested\":{\"id\":9223372036854775807123,\"ok\":true}}";
            JsonWorkspace.Document pasteDoc=w.newDocument("",null);
            check(pasteDoc.editor.features.pasteFragment(compactJson),"pasting minified JSON into blank document auto-beautifies");
            check(pasteDoc.source.getText().contains("\n")&&pasteDoc.source.getText().contains("9223372036854775807123"),"auto-beautified JSON is multi-line and lossless");
            w.getActionMap().get("json-undo").actionPerformed(null);
            check(pasteDoc.source.getText().equals(compactJson),"single Ctrl+Z restores exact raw minified pasted JSON");
            w.close(pasteDoc,false);
            for(JsonWorkspace.Document doc:new ArrayList<>(w.documents))w.close(doc,false);check(w.documents.size()==1&&w.current().source.getText().isEmpty(),"closing last document leaves a fresh usable editor");for(JsonWorkspace.Document doc:w.documents){doc.editor.restyle.stop();doc.editor.features.analysis.stop();}d.monitor.shutdownNow();d.work.shutdownNow();
        }catch(Exception ex){throw new RuntimeException(ex);}});
        Map<String,Object> result=new LinkedHashMap<>();result.put("result","PASS");result.put("assertions",checks);result.put("standaloneSidebarEntry",true);result.put("multipleDocuments",true);result.put("apiAndLogsUnchanged",true);result.put("explicitFileSavesOnly",true);result.put("fixturesOnly",true);Files.write(out.resolve("validation.json"),Json.write(result).getBytes(StandardCharsets.UTF_8));System.out.println("PASS standalone JSON workspace: "+checks+" assertions; direct sidebar, document tabs, independent undo, local save/open, nesting and API/log/network isolation");System.exit(0);
    }catch(Throwable ex){ex.printStackTrace();System.exit(1);}}
}
