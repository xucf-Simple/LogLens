package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import com.loglens.core.Json;

/** Comment lexer plus native standalone toolbar, undo, isolation and async guards. */
public final class JsonCommentsTest {
    static int checks;static Desktop desktop;static JsonWorkspace workspace;static Path out;
    static final String RAW="{\r\n  \"url\": \"https://example.test/x//y\", // 网址说明\r\n  \"big\": 9223372036854775807123, /* 多行\r\n注释 */\r\n  \"dup\": 1, \"dup\": 2, \"inner\": \"{\\\"x\\\":\\\"/*keep*/\\\"}\"\r\n} // 结束";
    static final String EXPECTED="{\"url\":\"https://example.test/x//y\",\"big\":9223372036854775807123,\"dup\":1,\"dup\":2,\"inner\":\"{\\\"x\\\":\\\"/*keep*/\\\"}\"}";
    static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    static void on(Runnable run)throws Exception{SwingUtilities.invokeAndWait(run);}
    static void await(JsonWorkspace.Document doc)throws Exception{long until=System.nanoTime()+5_000_000_000L;while(System.nanoTime()<until){boolean[] done={false};on(()->done[0]=doc.commentWorker==null);if(done[0])return;Thread.sleep(15);}throw new AssertionError("cleanup did not finish");}
    static void deny(String input,String why){try{JsonComments.clean(input);throw new AssertionError(why);}catch(JsonStructure.Invalid expected){check(true,why);}}
    static void key(ApiJsonEditor editor,String binding){Object action=editor.text.getInputMap().get(KeyStroke.getKeyStroke(binding));editor.text.getActionMap().get(action).actionPerformed(null);}
    static void layout(int width){desktop.root.setSize(width,960);for(int i=0;i<6;i++){ReferencePreview.invalidate(desktop.root);Desktop.layout(desktop.root);}}
    public static void main(String[] args){try{
        out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());
        JsonComments.Result cleaned=JsonComments.clean(RAW);check(cleaned.comments==3,"both line and multiline comments counted");check(JsonStructure.format(cleaned.text,false).equals(EXPECTED),"URLs, nested JSON strings, huge numbers and duplicate keys preserved");
        check(cleaned.text.contains("\n  \"url\""),"successful cleanup automatically formats");
        String literal="{\"a\":\"//keep\",\"b\":\"/*keep*/\",\"q\":\"escaped \\\" // /* */\",\"slash\":\"\\\\\"}";
        check(JsonComments.clean(literal).comments==0&&JsonComments.clean(literal).text.equals(literal),"comment-like strings and escaped quotes/backslashes unchanged");
        for(String input:new String[]{"//前置\n{\"x\":true}","/*前置*/[1,/*mid*/2]//尾部","{\"x\":null}//没有末尾换行","{\"x\":1}//CR结束\r","{\"x\":1}//CRLF结束\r\n","{\"x\":/* \"quotes\" // */false}","1/*end*/"})check(JsonComments.clean(input).comments>0,"supported comment location and line endings");
        deny("{\"x\":1/*missing}","unclosed block rejected");deny("{\"x\":1/*gap*/2}","comment removal never joins numeric tokens");deny("[true/*gap*/false]","comment removal never joins literals");deny("{\"x\":1,//末尾逗号\n}","trailing comma is not silently repaired");deny("//comment only","comment-only document is not erased");deny("//comment\n{\"x\":\"unterminated}","unterminated strings preserve original");deny(new String(new char[JsonStructure.MAX_TEXT+1]).replace('\0',' '),"oversized input rejected before processing");
        try{JsonComments.clean("{\r\n\"x\":1,\r\n/*broken");throw new AssertionError("missing error");}catch(JsonStructure.Invalid error){int[] point=JsonEditorFeatures.lineColumn("{\r\n\"x\":1,\r\n/*broken",error.offset);check(point[0]==3&&point[1]==1,"unclosed comment error maps to original CRLF line and column");}
        Path file=out.resolve("带注释.jsonc");Files.write(file,RAW.getBytes(StandardCharsets.UTF_8));
        final JsonWorkspace.Document[] doc={null};final String[] api={null};
        on(()->{Desktop.theme();desktop=new Desktop(true);desktop.refreshTimer.stop();desktop.active.queryText.setText("tag:Original");desktop.workspace.showNetwork("api");desktop.workspace.network.flush.stop();desktop.workspace.network.body.setText("{\"api\":true}");api[0]=desktop.workspace.network.body.getText();desktop.workspace.showNetwork("jsoneditor");workspace=desktop.workspace.network.jsonEditor;doc[0]=workspace.openText(file,RAW);workspace.removeComments.doClick(0);check(!workspace.removeComments.isEnabled(),"native button prevents duplicate in-flight operation");});
        await(doc[0]);on(()->{
            check(JsonStructure.format(doc[0].source.getText(),false).equals(EXPECTED),"toolbar cleans current standalone document");check(doc[0].dirty()&&workspace.notice.getText().contains("3 处"),"cleanup marks dirty and reports count");check(workspace.removeComments.isEnabled(),"button restored after completion");
            key(doc[0].editor,"control Z");check(doc[0].source.getText().equals(RAW),"one Ctrl+Z restores exact original comments and CRLF");key(doc[0].editor,"control Y");check(JsonStructure.format(doc[0].source.getText(),false).equals(EXPECTED),"Ctrl+Y reapplies entire operation");
            check(desktop.workspace.network.body.getText().equals(api[0])&&desktop.active.queryText.getText().equals("tag:Original")&&desktop.workspace.network.bridge.process==null,"API draft, log filter and network untouched");
            doc[0].editor.features.readOnly=true;String before=doc[0].source.getText();workspace.removeComments.doClick(0);check(doc[0].commentWorker==null&&before.equals(doc[0].source.getText())&&workspace.notice.getText().contains("只读"),"read-only operation blocked without edits");doc[0].editor.features.readOnly=false;
        });
        check(new String(Files.readAllBytes(file),StandardCharsets.UTF_8).equals(RAW),"cleanup never auto-saves file");
        on(()->{try{workspace.saveTo(doc[0],file);}catch(Exception ex){throw new RuntimeException(ex);}});check(JsonStructure.format(new String(Files.readAllBytes(file),StandardCharsets.UTF_8),false).equals(EXPECTED),"explicit save writes cleaned content");
        on(()->{doc[0]=workspace.newDocument("{\"broken\":1/*gap*/2}",null);workspace.removeComments.doClick(0);});await(doc[0]);on(()->{check(doc[0].source.getText().equals("{\"broken\":1/*gap*/2}")&&!doc[0].editor.undo.canUndo()&&workspace.notice.getText().contains("原文未修改"),"syntax error retains source and undo history");check(workspace.notice.getText().contains("第 1 行"),"error location shown in operation feedback");});
        on(()->{doc[0].source.setText("{ /* broken");workspace.removeComments.doClick(0);});await(doc[0]);on(()->check(doc[0].source.getText().equals("{ /* broken")&&workspace.notice.getText().contains("未闭合"),"unclosed block failure shown without modifying source"));
        on(()->{doc[0].source.setText("{\"url\":\"http://x/*y*/\"}");workspace.removeComments.doClick(0);});await(doc[0]);on(()->check(!doc[0].editor.undo.canUndo()&&workspace.notice.getText().contains("未发现"),"no-comment operation makes no undo entry"));
        on(()->{doc[0].source.setText(RAW);workspace.removeComments.doClick(0);doc[0].source.setText("{\"newEdit\":true}");});await(doc[0]);on(()->check(doc[0].source.getText().equals("{\"newEdit\":true}")&&workspace.notice.getText().contains("已变化"),"late result cannot overwrite a new edit"));
        final JsonWorkspace.Document[] other={null};on(()->{doc[0].source.setText(RAW);workspace.removeComments.doClick(0);other[0]=workspace.newDocument("{\"other\":true}",null);});await(doc[0]);on(()->check(doc[0].source.getText().equals(RAW)&&other[0].source.getText().equals("{\"other\":true}"),"switching documents discards pending result and preserves both documents"));
        on(()->{workspace.tabs.setSelectedComponent(doc[0].editor);workspace.removeComments.doClick(0);workspace.close(doc[0],false);check(doc[0].commentWorker==null,"closing document cancels worker");});Thread.sleep(60);on(()->{
            check(!workspace.documents.contains(doc[0])&&other[0].source.getText().equals("{\"other\":true}"),"closed document never receives late edits");
            for(int width:new int[]{1920,1366,800}){layout(width);Rectangle bounds=SwingUtilities.convertRectangle(workspace.removeComments.getParent(),workspace.removeComments.getBounds(),desktop.root);check(new Rectangle(0,0,width,960).contains(bounds)&&bounds.width>0,"cleanup button reachable at width "+width);}
            check(ToolHelp.text("jsoneditor").contains("清除注释"),"offline help includes operation");desktop.workspace.closeNetwork();desktop.work.shutdownNow();desktop.logFilterWork.shutdownNow();desktop.monitor.shutdownNow();
        });
        Map<String,Object> result=new LinkedHashMap<>();result.put("result","PASS");result.put("assertions",checks);result.put("commentsOnly",true);result.put("exactStringsNumbersAndDuplicates",true);result.put("singleStepUndo",true);result.put("asyncGuards",true);result.put("explicitFileSavesOnly",true);result.put("fixturesOnly",true);Files.write(out.resolve("validation.json"),Json.write(result).getBytes(StandardCharsets.UTF_8));System.out.println("PASS JSON comment cleanup: "+checks+" assertions");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
