package com.loglens.desktop;

import com.loglens.core.Json;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

/** Real Swing presentation plus one loopback POST through the bundled request engine. */
public final class ApiWorkbenchTest {
    static Desktop d;static NetworkWorkspace n;static Path out;static int checks;
    static final String RAW="{\"request_id\":\"demo_notify_001\",\"big\":9007199254740993,\"ratio\":1.3013,\"enabled\":true,\"absent\":null,\"message\":\"中文 \\\"quoted\\\" \\n \\u4f60\",\"nested\":{\"value\":[1,2,3]}}";
    static final String SAMPLE="{\n  \"request_id\": \"demo_notify_001\",\n  \"recipient_id\": \"demo_device_01\",\n  \"expires_in\": 300,\n  \"trace_enabled\": true,\n  \"notification\": {\n    \"title\": \"一条演示通知\",\n    \"content\": \"仅用于 LogLens 界面验证\",\n    \"target\": {\n      \"type\": \"internal\",\n      \"path\": \"/demo/home\"\n    }\n  },\n  \"metadata\": {\n    \"scene\": \"qa_sandbox\",\n    \"tags\": [\"demo\", \"notification\"],\n    \"retry\": false,\n    \"extra\": null\n  }\n}";
    static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    static void edt(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
    static void layout(int width){d.root.setSize(width,width==1920?1080:900);LightPreview.layout(d);}
    static boolean visible(Component c){if(c.getParent()==null||!c.isVisible())return false;for(Component p=c;p!=null&&p!=d.root;p=p.getParent())if(!p.isVisible())return false;Rectangle r=SwingUtilities.convertRectangle(c.getParent(),c.getBounds(),d.root);return r.width>0&&r.height>0&&new Rectangle(0,0,d.root.getWidth(),d.root.getHeight()).contains(r);}
    static Color color(String part){int at=n.api.requestEditor.text.getText().indexOf(part);return StyleConstants.getForeground(n.api.requestEditor.text.getStyledDocument().getCharacterElement(at).getAttributes());}
    static Map<String,Object> draft(String name,String url,String body){return WorkspaceState.map("name",name,"url",url,"method","POST","headers",Arrays.asList(Arrays.asList("Content-Type","application/json")),"body",body,"editorJson",true,"variables",Collections.emptyMap());}
    static void picture(String name)throws Exception{layout(1920);LightPreview.paint(d.root,out.resolve(name+".png").toFile(),null);}
    static void checkLongJsonWrap()throws Exception{
        StringBuilder token=new StringBuilder();
        for(int i=0;i<360;i++)token.append("Ab7_9x");
        String tail="VISIBLE_JSON_TAIL";
        String nested=Json.write(WorkspaceState.map("items",token+tail));
        String body=Json.write(WorkspaceState.map("push_message",nested));
        n.loadDraft(draft("长 JSON 换行", "https://example.test/wrap",body));
        n.apiResponse.setText(body);
        n.responseInfo.setText("200 OK");
        ApiJsonEditor request=n.api.requestEditor,response=n.api.responseEditor;
        check(request.wrap&&response.wrap,"request and response wrap by default");
        for(int width:new int[]{1366,800}){
            layout(width);
            checkWrapped(request,tail);
            checkWrapped(response,tail);
        }
        request.wrapButton.doClick(0);layout(800);
        JScrollBar horizontal=request.scroll.getHorizontalScrollBar();
        check(!request.wrap&&horizontal.isVisible()&&horizontal.getMaximum()>horizontal.getVisibleAmount(),"turning wrap off allows horizontal scrolling");
        Map<String,Object> explicit=n.api.uiState();
        n.api.restoreUi(WorkspaceState.map("requestWrap",false,"responseWrap",false));
        check(request.wrap&&response.wrap,"legacy defaults migrate to wrap");
        n.api.restoreUi(explicit);check(!request.wrap&&response.wrap,"new explicit wrap choice is restored");
        request.wrapButton.doClick(0);layout(800);checkWrapped(request,tail);
        check(n.body.getText().equals(body)&&n.draft(true).get("body").equals(body)&&n.apiResponse.getText().equals(body)&&!n.api.isDirty(),"wrapping preserves editable and transport bodies");
    }
    static void checkWrapped(ApiJsonEditor editor,String marker)throws Exception{
        String text=editor.text.getText();
        Rectangle before=editor.text.modelToView(text.indexOf("Ab7_9x"));
        Rectangle tail=editor.text.modelToView(text.indexOf(marker)+marker.length()-1);
        int extent=editor.scroll.getViewport().getExtentSize().width;
        check(before!=null&&tail!=null&&tail.y>before.y,"the end of the long string is on a continuation row");
        check(tail.x>=0&&tail.x<extent&&editor.text.getWidth()<=extent,"the continuation is within the viewport");
        check(!editor.scroll.getHorizontalScrollBar().isVisible(),"soft wrap needs no horizontal scrollbar");
        editor.text.scrollRectToVisible(tail);
        check(editor.scroll.getViewport().getViewRect().contains(tail.x,tail.y),"the last characters can be reached with vertical scrolling");
    }
    static void checkCollectionProjects() throws Exception {
        LightWorkspace workspace=d.workspace;
        ApiCollectionSidebar sidebar=workspace.apiCollections;
        check(sidebar!=null&&visible(sidebar)&&workspace.sidebar.isVisible()&&workspace.listScroll.isVisible(),"API keeps main navigation sidebar visible alongside inner collection tree");
        n.api.collectionsToggle.doClick(0);layout(1366);check(!visible(sidebar)&&workspace.sidebar.isVisible(),"API collection panel can collapse independently without hiding main navigation");
        n.api.collectionsToggle.doClick(0);layout(1366);check(visible(sidebar)&&workspace.sidebar.isVisible(),"API collection panel reopens inside workbench");
        Map<String,Object> old=n.collections.get(0);
        check(n.projectOf(old).isEmpty(),"legacy collection remains ungrouped");
        String first=n.createCollectionProject("通知服务");
        String second=n.createCollectionProject("回归测试");
        sidebar.newRequest(first);
        n.requestName.setText("项目请求");
        n.url.setText("https://example.test/project-request");
        check(n.saveRequest(),"new request saves under the selected project");
        Map<String,Object> created=n.findCollection(first,"项目请求");
        check(created!=null&&n.findCollection("","项目请求")==null,"project membership scopes saved names");
        check(n.moveCollectionRequest(old,first,created)&&n.findCollection(first,old.get("name").toString())==old,
            "moving a legacy request assigns its project");
        check(n.collectionIndex(old)<n.collectionIndex(created),"drop before a request preserves project ordering");
        check(n.moveCollectionRequest(created,second,null)&&second.equals(n.draftProject),"moving open request keeps its draft attached");
        check(n.moveCollectionRequest(created,"",null)&&n.draftProject.isEmpty(),"can move back to ungrouped");
        check(n.moveCollectionRequest(created,second,null),"can move into an empty project");
        sidebar.newRequest(second);
        n.requestName.setText("项目请求");
        check(!n.saveRequest(),"a new request cannot overwrite a same-name project request");
        ApiRequestTabs.Tab otherDraft=n.api.openTabs.active;
        long sequence=n.bridge.sequence.get();
        check(n.openCollectionRequest(created,sidebar)&&n.bridge.sequence.get()==sequence&&second.equals(n.draftProject),
            "opening a project request restores its group without sending");
        check(n.api.openTabs.active!=otherDraft&&otherDraft.dirty&&n.requestName.getText().equals("项目请求"),
            "switching saved requests preserves the separate untitled draft");
        checkSidebarRows(sidebar,created);
        sidebar.search.setText("project-request");
        check(sidebar.tree.getRowCount()==2,"collection search matches request addresses across projects");
        sidebar.search.setText("");
        Map<String,Object> state=WorkspaceState.map("collectionProjects",n.collectionProjects,
            "collections",n.collections,"draft",n.draft(false),"draftProject",n.draftProject,
            "draftCollectionName",created.get("name"));
        NetworkState.save(state);
        NetworkWorkspace restored=new NetworkWorkspace(d);
        restored.flush.stop();
        restored.restore(NetworkState.load());
        check(restored.collectionProjects.equals(n.collectionProjects)
            &&restored.loadedCollection==restored.findCollection(second,"项目请求")
            &&restored.loadedCollection!=null&&restored.draftProject.equals(second),
            "projects, collection membership and current request association survive storage");
        checkCollectionActions(sidebar,created,first,restored);
        workspace.showLogs();
        check(workspace.listScroll.isVisible()&&!visible(sidebar),"leaving API keeps session navigation and hides API collection panel");
        workspace.showNetwork("api");layout(1366);
        check(workspace.apiCollections==sidebar&&visible(sidebar)&&workspace.sidebar.isVisible()&&workspace.listScroll.isVisible(),"returning reuses the collection tree while keeping main navigation open");
    }
    static int requestRow(JTree tree, Map<String,Object> request){
        for(int row=0;row<tree.getRowCount();row++)
            if(((DefaultMutableTreeNode)tree.getPathForRow(row).getLastPathComponent()).getUserObject()==request)return row;
        throw new AssertionError("request row not visible");
    }
    static MouseEvent hover(JTree tree,int row){
        Rectangle bounds=tree.getRowBounds(row);
        return new MouseEvent(tree,MouseEvent.MOUSE_MOVED,System.currentTimeMillis(),0,40,bounds.y+bounds.height/2,0,false);
    }
    static boolean containsColor(BufferedImage image,Rectangle row,Color color){
        for(int y=row.y;y<Math.min(image.getHeight(),row.y+row.height);y++)
            for(int x=0;x<image.getWidth();x++)if(image.getRGB(x,y)==color.getRGB())return true;
        return false;
    }
    static BufferedImage paintedTree(JTree tree){
        BufferedImage image=new BufferedImage(tree.getWidth(),tree.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics=image.createGraphics();
        graphics.setColor(LightWorkspace.CHROME_BACKGROUND);graphics.fillRect(0,0,image.getWidth(),image.getHeight());
        tree.paint(graphics);graphics.dispose();return image;
    }
    static void checkSidebarRows(ApiCollectionSidebar sidebar,Map<String,Object> request)throws Exception{
        layout(1366);
        JTree tree=sidebar.tree;
        JButton action=null;
        for(Component child:tree.getComponents())if("api-collection-row-action".equals(child.getName()))action=(JButton)child;
        check(action!=null&&!action.isVisible(),"row action initially hidden");
        int row=requestRow(tree,request);
        TreePath folder=tree.getPathForRow(row).getParentPath();
        tree.setSelectionPath(folder);
        Rectangle bounds=tree.getRowBounds(row);
        check(containsColor(paintedTree(tree),bounds,LightWorkspace.NAV_SELECTION),"loaded request stays highlighted when a folder is selected");
        n.body.setText("{\"sidebar\":true}");
        check(tree.getToolTipText(hover(tree,row)).endsWith("有未保存修改")&&containsColor(paintedTree(tree),bounds,new Color(0xAD731F)),
            "editing marks only the current request");
        check(n.saveRequest(),"saving edited request from the workbench");
        layout(1366);row=requestRow(tree,request);bounds=tree.getRowBounds(row);
        check(tree.getToolTipText(hover(tree,row)).endsWith("当前请求")&&!containsColor(paintedTree(tree),bounds,new Color(0xAD731F)),
            "saving clears the unsaved marker");
        int projectRow=tree.getRowForPath(tree.getPathForRow(row).getParentPath());
        Rectangle folderBounds=tree.getRowBounds(projectRow);
        int iconX=tree.getWidth()-19, iconY=folderBounds.y+folderBounds.height/2;
        MouseEvent create=new MouseEvent(tree,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,
            iconX,iconY,1,false,MouseEvent.BUTTON1);
        BufferedImage idle=paintedTree(tree);
        boolean hasInk=false;
        for(int y=iconY-8;y<iconY+8;y++)for(int x=iconX-8;x<iconX+8;x++)
            if(idle.getRGB(x,y)!=LightWorkspace.CHROME_BACKGROUND.getRGB())hasInk=true;
        check(hasInk&&!action.isVisible()&&tree.getToolTipText(create).contains("新建请求"),
            "project compose icon is painted and has a fixed hit target without hovering");
        tree.dispatchEvent(hover(tree,row));
        check(action.isVisible()&&action.getToolTipText().equals("请求操作")&&tree.getRowBounds(row).equals(bounds),
            "request hover exposes actions without changing row bounds");
        tree.dispatchEvent(create);
        check(n.loadedCollection==null&&n.draftProject.equals(n.projectOf(request))&&n.url.getText().isEmpty(),
            "project compose icon starts a fresh draft in that project");
        check(n.openCollectionRequest(request,sidebar),"reopen saved request");
        tree.dispatchEvent(new MouseEvent(tree,MouseEvent.MOUSE_EXITED,System.currentTimeMillis(),0,-10,-10,0,false));
        check(!action.isVisible(),"row action hides when pointer leaves");
    }
    static void checkCollectionActions(ApiCollectionSidebar sidebar,Map<String,Object> item,
                                       String otherProject,NetworkWorkspace restored) throws Exception {
        JPopupMenu menu=sidebar.requestMenu(item);
        JMenu copy=(JMenu)menu.getComponent(1);
        check(((JMenuItem)menu.getComponent(0)).getText().equals("重命名")
            &&((JMenuItem)menu.getComponent(menu.getComponentCount()-1)).getText().equals("永久删除")
            &&copy.getItemCount()==4&&copy.getItem(0).getText().equals("复制深度链接")
            &&copy.getItem(1).getText().equals("复制为 Markdown")&&copy.getItem(2).getText().equals("复制为 cURL")
            &&copy.getItem(3).getText().equals("复制工作目录"),
            "saved request menu has rename, four copy choices including cURL and permanent deletion");
        String link=n.collectionLink(item);
        n.renameCollectionRequest(item,"请求改名");
        check(!n.api.isDirty()&&n.requestName.getText().equals("请求改名"),"active clean rename keeps draft clean");
        n.body.setText("{\"draft\":true}");
        n.renameCollectionRequest(item,"请求再改名");
        check(n.api.isDirty()&&n.body.getText().contains("draft"),"renaming retains unsaved request edits");
        check(ApiCollections.request(item).get("name").equals("请求再改名"),"rename updates both stored labels");
        check(n.moveCollectionRequest(item,otherProject,null)&&n.collectionLink(item).equals(link),
            "move and rename preserve the same request link");
        String markdown=ApiCollectionSidebar.requestMarkdown(item);
        check(markdown.contains("请求再改名")&&markdown.contains("GET https://example.test/project-request")
            &&!markdown.contains("draft"),"Markdown uses the saved request");
        NetworkState.save(WorkspaceState.map("collectionProjects",n.collectionProjects,"collections",n.collections));
        restored.collections.clear();restored.collectionProjects.clear();restored.restore(NetworkState.load());
        check(restored.openCollectionLink(link,sidebar)&&restored.requestName.getText().equals("请求再改名"),
            "copied link locates the request after loading disk state");
        ApiRequestTabs.Tab deleting=n.api.openTabs.active;
        deleting.sending=true;
        try{n.deleteCollectionRequest(item);throw new AssertionError("delete during send accepted");}
        catch(IllegalStateException expected){}
        deleting.sending=false;
        n.deleteCollectionRequest(item);
        check(n.collectionIndex(item)<0&&n.loadedCollection!=item&&n.api.openTabs.active!=deleting,
            "permanent deletion removes the saved item and its open tab");
        try{n.openCollectionLink(link,sidebar);throw new AssertionError("deleted request link still resolves");}
        catch(IllegalArgumentException expected){}
    }
    static void reply(HttpExchange exchange,String json)throws IOException{
        byte[] bytes=json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type","application/json");
        exchange.sendResponseHeaders(200,bytes.length);
        try(OutputStream body=exchange.getResponseBody()){body.write(bytes);}
    }
    static void waitForResponse(ApiRequestTabs.Tab tab)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        boolean[] done={false};
        while(System.nanoTime()<deadline){
            edt(()->done[0]=!tab.sending);
            if(done[0])return;
            Thread.sleep(25);
        }
        throw new AssertionError("request did not finish");
    }
    static void checkMultiRequest()throws Exception{
        ExecutorService executor=Executors.newCachedThreadPool();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.setExecutor(executor);
        CountDownLatch started=new CountDownLatch(1), release=new CountDownLatch(1);
        CompletableFuture<String> seen=new CompletableFuture<>();
        java.util.concurrent.atomic.AtomicInteger runs=new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/slow",exchange->{
            started.countDown();
            try{if(!release.await(10,TimeUnit.SECONDS))throw new IOException("fixture timed out");}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
            reply(exchange,"{\"tab\":\"slow\"}");
        });
        server.createContext("/fast",exchange->{
            byte[] content=new byte[128];int count=exchange.getRequestBody().read(content);
            seen.complete(exchange.getRequestURI().getRawQuery()+"|"+new String(content,0,count,StandardCharsets.UTF_8));
            reply(exchange,runs.getAndIncrement()==0?"{\"first\":true,\"value\":1}":"{\"second\":true,\"value\":2}");
        });
        server.start();
        ApiRequestTabs.Tab[] pair=new ApiRequestTabs.Tab[2];
        String[] project=new String[1];
        String address="http://127.0.0.1:"+server.getAddress().getPort();
        try{
            edt(()->{
                try{
                    project[0]=n.createCollectionProject("多标签测试");
                    n.environments.put(project[0],"预发",WorkspaceState.map("base_url","https://staging.example.test"));
                    n.environments.put(project[0],"测试",WorkspaceState.map("base_url",address,"word","from environment","api_token","only-in-memory"));
                    check(!Json.write(n.environments.state()).contains("only-in-memory"),"environment secrets are excluded from disk");
                    n.newRequest(project[0]);n.requestName.setText("慢接口");n.url.setText("{{base_url}}/slow");
                    n.credential.setText("fixture-local-only");n.params.setText("scope={{word}}");
                    check(n.api.targetPreview.getText().endsWith(address),"resolved target shown before sending");
                    pair[0]=n.api.openTabs.active;n.sendRequest();
                }catch(Exception e){throw new RuntimeException(e);}
            });
            check(started.await(10,TimeUnit.SECONDS),"first request actually running before switching");
            edt(()->{
                n.newRequest(project[0]);n.requestName.setText("快接口");n.url.setText("{{base_url}}/fast?original=1");
                n.method.setSelectedItem("POST");n.bodyKind.setSelectedIndex(1);n.body.setText("name={{word}}");
                n.variables.setText("word=local & value");n.params.setText("search={{word}}");
                pair[1]=n.api.openTabs.active;
                check(pair[0].sending&&n.send.isEnabled(),"second tab has its own send state");
                n.sendRequest();
            });
            waitForResponse(pair[1]);
            check(seen.get(5,TimeUnit.SECONDS).equals("original=1&search=local+%26+value|name=local+%26+value"),
                "project URL and request-local override resolve in form/query with one encoding pass");
            edt(()->check(n.apiResponse.getText().contains("first")&&pair[0].sending,"fast response appears independently"));
            release.countDown();
            waitForResponse(pair[0]);
            edt(()->{
                check(n.apiResponse.getText().contains("first")&&!n.apiResponse.getText().contains("slow"),"background reply does not overwrite active response");
                n.api.openTabs.tabs.setSelectedComponent(pair[0].page);
                check(n.apiResponse.getText().contains("slow")&&n.params.getText().equals("scope={{word}}")
                    &&Arrays.equals(n.credential.getPassword(),"fixture-local-only".toCharArray())&&n.api.isDirty(),
                    "returning restores the original request fields, response and dirty state");
                n.api.openTabs.tabs.setSelectedComponent(pair[1].page);n.sendRequest();
            });
            waitForResponse(pair[1]);
            Map<String,Object> difference=n.bridge.call("compare",WorkspaceState.map("left",pair[1].previous,"right",pair[1].latest))
                .future.get(6,TimeUnit.SECONDS);
            Set<String> kinds=new HashSet<>();
            for(Map<String,Object> change:LabWorkspace.maps(difference.get("changes")))kinds.add(change.get("kind").toString());
            check(kinds.equals(new HashSet<>(Arrays.asList("新增","缺失","值变化"))),"tab keeps two responses for structured comparison");
            edt(()->{
                try{
                    check(n.api.compare.isEnabled()&&n.apiResponse.getText().contains("second"),"comparison available after the second response");
                    check(n.saveRequest(),"save environment-based request");
                    Map<String,Object> fast=n.loadedCollection;
                    n.newRequest(project[0]);n.requestName.setText("常用接口");n.url.setText("{{base_url}}/slow");
                    check(n.saveRequest(),"save favorite fixture");
                    Map<String,Object> favorite=n.loadedCollection;
                    n.toggleFavorite(favorite);
                    check(requestRow(d.workspace.apiCollections.tree,favorite)<requestRow(d.workspace.apiCollections.tree,fast),
                        "favorited request moves above regular entries in its own project");
                    n.openCollectionRequest(fast,d.root);
                    n.copyCollectionRequest(fast);
                    check(n.loadedCollection==null&&n.draftProject.equals(project[0])&&n.requestName.getText().endsWith("副本")
                        &&n.api.isDirty()&&n.apiResponse.getText().isEmpty(),"duplicate creates a new unsaved tab without copying its response");
                    check(ApiCollections.request(fast).get("url").equals("{{base_url}}/fast?original=1"),"saved request retains templates");
                    n.openCollectionRequest(fast,d.root);
                    check(n.api.openTabs.active==pair[1]&&n.apiResponse.getText().contains("second"),"reopening selects the existing tab");
                    n.environments.select(project[0],"预发");
                    check(n.api.targetPreview.getText().endsWith("https://staging.example.test"),"changing project environment refreshes target");
                    picture("api-multi-request");
                }catch(Exception e){throw new RuntimeException(e);}
            });
        }finally{release.countDown();server.stop(0);executor.shutdownNow();}
    }
    public static void main(String[] args){try{
        out=Paths.get(args[1]);Files.createDirectories(out);System.setProperty("loglens.networkPython",args[0]);System.setProperty("loglens.statePath",out.resolve("workspace.json").toAbsolutePath().toString());
        edt(()->{try{Desktop.theme();d=new Desktop(true);d.workspace.showNetwork("api");n=d.workspace.network;n.flush.stop();n.lab.eventLive.setSelected(false);n.lab.issueLive.setSelected(false);n.loadDraft(draft("原始正文验证","https://api.example.test/test",RAW));ApiJsonEditor e=n.api.requestEditor;
            check(n.bodyKind.getSelectedIndex()==0,"saved JSON selects JSON editor");check(n.api.split.getOrientation()==JSplitPane.VERTICAL_SPLIT,"default request above response");String before=n.body.getText();e.mode(true);e.mode(false);e.mode(true);n.api.palette.put("key",Color.MAGENTA);e.styleNow();check(n.body.getText().equals(before)&&n.draft(true).get("body").equals(RAW),"format, raw and colors preserve exact transport body and large number lexemes");check(color("request_id").equals(Color.MAGENTA),"configured key palette visible");check(!color("9007199254740993").equals(color("request_id")),"numbers and keys independently colored");check(!color("true").equals(color("中文")),"booleans and strings independently colored");check(!n.api.isDirty(),"style-only changes do not dirty request");
            String comments="{\n // request notes\n \"url\":\"https://example.test/a//b\", /* block */ \"big\":9007199254740993123}";n.body.setText(comments);e.features.analyze();check(e.features.ensure()&&n.draft(false).get("body").equals(comments)&&n.draft(true).get("body").equals(comments),"JSONC validates with original offsets and draft keeps comments and number lexemes");e.styleNow();check(ApiJsonEditor.tokens(comments).stream().anyMatch(token->token.kind.equals("comment")),"comments have their own syntax token instead of changing bracket depth");check(NetworkWorkspace.parsePairs("// disabled: value\n# notes\nX-Url: https://example.test/a//b",':').size()==1,"header comments ignored while URL slashes remain values");n.body.setText(RAW);e.mode(true);n.api.markClean();
            Map<String,Object> settings=n.api.uiState();n.api.palette.clear();n.api.palette.putAll(ApiJsonEditor.defaults());n.api.restoreUi(settings);check(n.api.palette.get("key").equals(Color.MAGENTA),"palette roundtrips in separate UI state");n.api.restoreUi(WorkspaceState.map("colors",WorkspaceState.map("key","invalid")));check(n.api.palette.get("key").equals(Color.MAGENTA),"invalid stored colors ignored");
            e.mode(false);e.text.setCaretPosition(e.text.getDocument().getLength());e.text.replaceSelection("\n");check(n.body.getText().equals(RAW+"\n")&&n.api.isDirty(),"editing styled text updates backing draft");e.text.getActionMap().get("undo").actionPerformed(new ActionEvent(e.text,0,"undo"));check(n.body.getText().equals(RAW),"Ctrl+Z restores source through styled editor");e.text.getActionMap().get("redo").actionPerformed(new ActionEvent(e.text,0,"redo"));check(n.body.getText().equals(RAW+"\n"),"Ctrl+Y redoes source edit");e.mode(true);check(n.body.getText().equals(RAW+"\n"),"pretty toggle never silently reserializes draft");e.showFind();e.findText.setText("request_id");e.find(true);check(e.text.getSelectedText().equals("request_id"),"find selects content in styled body");e.findBar.setVisible(false);
            n.body.setText("{\"incomplete\": ");e.styleNow();check(n.body.getText().equals("{\"incomplete\": "),"incomplete JSON remains editable without repair");n.loadDraft(draft("发送演示通知","https://api.example.test/v1/notifications/send",SAMPLE));n.api.palette.clear();n.api.palette.putAll(ApiJsonEditor.defaults());e.styleNow();
            checkLongJsonWrap();
            n.loadDraft(draft("发送演示通知","https://api.example.test/v1/notifications/send",SAMPLE));
            for(int width:new int[]{1920,1366,800}){layout(width);check(visible(n.send)&&visible(n.cancel)&&visible(n.api.more)&&!visible(n.title),"main actions visible at "+width);check(visible(n.api.requestEditor.text),"editor viewport visible at "+width);Rectangle a=SwingUtilities.convertRectangle(n.url.getParent(),n.url.getBounds(),d.root),b=SwingUtilities.convertRectangle(n.send.getParent(),n.send.getBounds(),d.root);check(!a.intersects(b),"address/send do not overlap at "+width);}
            layout(1920);check(visible(n.bodyKind),"body selector visible in text mode");n.bodyKind.setSelectedIndex(3);layout(1920);check(visible(n.bodyKind)&&visible(n.requestFile),"file mode exposes upload but retains body selector");n.bodyKind.setSelectedIndex(0);layout(1920);check(!visible(n.requestFile)&&visible(e.text),"JSON mode releases upload area");n.api.route.setSelectedIndex(1);check(n.viaProxy.isSelected(),"route dropdown uses existing proxy setting");n.viaProxy.setSelected(false);check(n.api.route.getSelectedIndex()==0,"existing proxy state updates dropdown");
            n.api.setFocused(true);layout(1920);check(n.api.requestPanel.getParent()==n.api.editorHost&&visible(n.api.restoreResponse),"focus expands request with reachable restore");n.api.setFocused(false);n.api.setHorizontal(true);layout(1920);check(n.api.split.getOrientation()==JSplitPane.HORIZONTAL_SPLIT&&visible(e.text),"left/right mode retains editor");n.api.setHorizontal(false);
            for(int i=0;i<12;i++){String title=i==10?"长名称验证 · 批量通知 · 复杂转义字段与中文内容 · 完整请求参数":"演示请求 "+(i+1);Map<String,Object> req=draft(title,"https://api.example.test/v1/"+(i==5?"find-this-path":"requests/"+i),SAMPLE);req.put("method",i%3==0?"GET":"POST");n.collections.add(WorkspaceState.map("name",title,"request",req));}n.collections.set(0,WorkspaceState.map("name","发送演示通知","request",draft("发送演示通知","https://api.example.test/v1/notifications/send",SAMPLE)));n.history.add(draft("历史演示请求","https://api.example.test/history",RAW));
            ApiCollections c=new ApiCollections(n,false);check(c.model.size()==12&&c.name.getText().equals("发送演示通知"),"collection opens with matching preview");String unchanged=n.body.getText();c.list.setSelectedIndex(2);check(n.body.getText().equals(unchanged)&&c.name.getText().equals("演示请求 3"),"single selection only previews without modifying current request");c.search.setText("find-this-path");check(c.model.size()==1&&c.address.getText().contains("find-this-path"),"search finds URL paths and updates selection preview");c.search.setText("not-present");check(c.model.isEmpty()&&!c.open.isEnabled(),"empty collection results cannot open stale selection");c.search.setText("");c.method.setSelectedItem("GET");check(c.model.size()==3,"method filtering uses selected method");c.method.setSelectedIndex(0);c.search.setText("复杂转义");check(c.model.size()==1&&c.name.getText().endsWith("完整请求参数"),"long full names searchable and previewed");
            n.apiResponse.setText("previous response");n.apiHeaders.setText("old: header");n.responseFile="previous.bin";long sequence=n.bridge.sequence.get();c.openSelected();check(n.requestName.getText().contains("复杂转义")&&n.body.getText().equals(SAMPLE),"opening loads selected draft");check(n.apiResponse.getText().isEmpty()&&n.apiHeaders.getText().isEmpty()&&n.responseFile.isEmpty(),"opening clears stale response and file");check(n.bridge.sequence.get()==sequence&&!n.api.isDirty(),"opening never sends and establishes clean draft");
            n.loadDraft(draft("保存验证","https://api.example.test/save",RAW));check(n.saveRequest(),"saving still uses existing collection persistence");Map<String,Object> saved=n.collections.get(n.collections.size()-1);check(((Map<?,?>)saved.get("request")).get("body").toString().contains("9007199254740993"),"saved body preserves exact large integer");n.timeout.setValue(45);n.saveRequest();n.loadDraft(ApiCollections.request(n.collections.get(n.collections.size()-1)));check(n.timeout.getValue().equals(45),"saved timeout restored");
            ApiCollections h=new ApiCollections(n,true);check(h.model.size()==1&&h.address.getText().contains("history"),"history shares preview manager");
            checkCollectionProjects();
            n.loadDraft(draft("发送演示通知","https://api.example.test/v1/notifications/send",SAMPLE));n.api.requestEditor.mode(true);n.apiResponse.setText("{\"code\":0,\"message_id\":\"demo_message_001\",\"data\":{\"accepted\":true,\"request_id\":\"demo_notify_001\"}}");n.responseInfo.setText("200 OK · 128 ms · 236 字节（虚构示例）");n.api.markClean();picture("api-workbench");
            c=new ApiCollections(n,false);c.setSize(1210,790);for(int i=0;i<6;i++){ReferencePreview.invalidate(c);Desktop.layout(c);}check(c.open.getY()+c.open.getHeight()<c.getHeight(),"collection confirmation fits modal");LightPreview.paint(c,out.resolve("api-collections.png").toFile(),null);
            c.setSize(720,620);for(int i=0;i<6;i++){ReferencePreview.invalidate(c);Desktop.layout(c);}Rectangle open=SwingUtilities.convertRectangle(c.open.getParent(),c.open.getBounds(),c);check(new Rectangle(0,0,720,620).contains(open),"compact collection open remains reachable");
            JPopupMenu palette=n.api.paletteMenu();palette.setSize(palette.getPreferredSize());Desktop.layout(palette);LightPreview.paint(palette,out.resolve("api-palette.png").toFile(),null);
            n.api.setFocused(true);picture("api-focus");n.api.setFocused(false);n.api.setHorizontal(true);picture("api-horizontal");n.api.setHorizontal(false);
        }catch(Exception e){throw new RuntimeException(e);}});
        CompletableFuture<String> received=new CompletableFuture<>();
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){Thread origin=new Thread(()->{try(Socket socket=server.accept()){InputStream input=socket.getInputStream();ByteArrayOutputStream header=new ByteArrayOutputStream();int ch;while((ch=input.read())>=0){header.write(ch);if(header.toString("US-ASCII").endsWith("\r\n\r\n"))break;}String hs=header.toString("US-ASCII");int length=0;for(String line:hs.split("\r\n"))if(line.toLowerCase(Locale.ROOT).startsWith("content-length:"))length=Integer.parseInt(line.substring(line.indexOf(':')+1).trim());byte[] data=new byte[length];int at=0;while(at<length){int read=input.read(data,at,length-at);if(read<0)throw new EOFException();at+=read;}received.complete(new String(data,StandardCharsets.UTF_8));byte[] reply="{\"ok\":true,\"message\":\"仅本机受控测试\"}".getBytes(StandardCharsets.UTF_8);OutputStream stream=socket.getOutputStream();stream.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "+reply.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));stream.write(reply);stream.flush();}catch(Exception e){received.completeExceptionally(e);}},"api-raw-post-fixture");origin.setDaemon(true);origin.start();
            edt(()->{n.loadDraft(draft("本机正文校验","http://127.0.0.1:"+server.getLocalPort()+"/raw",RAW));n.api.requestEditor.mode(true);n.api.palette.put("number",Color.BLUE);n.api.requestEditor.styleNow();n.send.doClick();});check(received.get(12,TimeUnit.SECONDS).equals(RAW),"real Send posts byte-exact UTF-8 body after pretty/color changes");
            long until=System.currentTimeMillis()+6000;boolean[] done={false};while(System.currentTimeMillis()<until){edt(()->done[0]=n.send.isEnabled()&&n.responseInfo.getText().startsWith("200"));if(done[0])break;Thread.sleep(25);}check(done[0],"native send completion updates response state");edt(()->{check(n.api.responseEditor.text.getText().contains("仅本机受控测试"),"real response arrives in styled response view");check(!n.responseFile.isEmpty(),"complete response preservation still active");check(d.workspace.toolActivity.snapshot().stream().anyMatch(row->row.get("action").toString().startsWith("发送请求 · HTTP 200")),"real Send completion appears in global activity");});
        }
        checkMultiRequest();
        n.bridge.call("shutdown").future.get(6,TimeUnit.SECONDS);edt(()->{n.api.requestEditor.restyle.stop();n.api.responseEditor.restyle.stop();n.flush.stop();d.work.shutdownNow();d.monitor.shutdownNow();});System.out.println("PASS API workbench: "+checks+" assertions; source-preserving syntax colors/undo/find, collection search/preview/load, layout, persistence and actual loopback POST");System.exit(0);
    }catch(Throwable e){e.printStackTrace();if(n!=null&&n.bridge.process!=null)n.bridge.process.destroyForcibly();System.exit(1);}}
}
