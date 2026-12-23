package com.loglens.desktop;
import com.loglens.core.*;import javax.swing.*;import java.awt.*;import java.awt.image.BufferedImage;import javax.imageio.ImageIO;import java.io.*;import java.net.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;import java.util.*;import java.util.List;import java.util.concurrent.*;

public final class NetworkToolsTest {
    static int checks;static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}static Desktop d;static NetworkWorkspace n;
    static void on(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}static Map<String,Object> wait(NetworkBridge.Call c)throws Exception{return c.future.get(12,TimeUnit.SECONDS);}
    static void layout(){for(int i=0;i<6;i++){ReferencePreview.invalidate(d.root);Desktop.layout(d.root);}}
    static void picture(Path file)throws Exception{BufferedImage image=new BufferedImage(d.root.getWidth(),d.root.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();d.root.paint(g);g.dispose();ImageIO.write(image,"png",file.toFile());}
    static JButton sidebarButton(String text){for(Component child:d.workspace.lists.getComponents())if(child instanceof JButton&&text.equals(((JButton)child).getText()))return (JButton)child;for(JButton child:d.workspace.toolRows.buttons())if(text.equals(child.getText()))return child;throw new AssertionError("missing sidebar entry "+text);}
    public static void main(String[] args){try{Path out=Paths.get(args[1]);Files.createDirectories(out);System.setProperty("loglens.networkPython",args[0]);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());
        on(()->{Desktop.theme();d=new Desktop(true);d.workspace.showNetwork("capture");n=d.workspace.network;});
        on(()->{
            d.root.setSize(1920,1080);layout();check(d.workspace.sidebar.isVisible()&&d.workspace.sidebar.getWidth()==248,"network pages keep the original shared sidebar");check(!n.sidebar.isVisible()&&n.main.getX()==0,"duplicate network sidebar is hidden");
            boolean group=false,oldGroup=false;for(Component child:d.workspace.lists.getComponents())if(child instanceof JLabel){group|="调试工具".equals(((JLabel)child).getText());oldGroup|="最近会话".equals(((JLabel)child).getText());}check(group&&!oldGroup,"old recent group is now debug tools");
            for(String[] tool:LightWorkspace.TOOLS){sidebarButton(tool[1]).doClick();layout();check(tool[0].equals(n.page)&&n.isVisible(),"shared sidebar opens "+tool[1]);check(sidebarButton(tool[1]).isContentAreaFilled(),"active shared tool is selected");}
            check(!d.workspace.networkNav.isVisible()&&!d.workspace.requestNav.isVisible(),"expanded sidebar uses named tool rows rather than duplicate rail buttons");
            String session=d.tabs.getTitleAt(d.tabs.getSelectedIndex());sidebarButton(session).doClick();layout();check(d.tabs.isVisible()&&!n.isVisible(),"session row returns from tools to the same log viewer");
            Map<String,String> recent=new LinkedHashMap<>();recent.put("title","恢复会话");recent.put("query","tag:Fixture");d.recentSessions.add(recent);d.workspace.refresh();check(d.workspace.sessionHistory().closed.size()==1,"closed sessions remain accessible from history menu");
            n.collections.add(WorkspaceState.map("name","已保存请求","request",WorkspaceState.map("url","https://example.test/saved")));((JMenuItem)n.collectionMenu().getComponent(0)).doClick();check(n.url.getText().equals("https://example.test/saved")&&n.page.equals("api"),"saved request opens through API collection menu");
            n.collections.clear();n.newRequest();d.workspace.showNetwork("capture");
        });
        on(()->{
            check(n.networkTabs.getTabCount()==8,"one network workspace contains eight tabs");
            String[] labels={"网络会话","代理连接与证书","弱网模拟","本地映射","远程映射","请求与响应断点","接口结果对比","批量接口回归"};
            for(int i=0;i<labels.length;i++)check(labels[i].equals(n.networkTabs.getTitleAt(i)),"network tab label "+i);
            check(!d.workspace.toolOrder.catalog.containsKey("connect")&&!d.workspace.toolOrder.catalog.containsKey("throttle")&&!d.workspace.toolOrder.catalog.containsKey("breakpoints")&&!d.workspace.toolOrder.catalog.containsKey("compare")&&!d.workspace.toolOrder.catalog.containsKey("batch")&&!d.workspace.toolOrder.catalog.containsKey("local")&&!d.workspace.toolOrder.catalog.containsKey("remote"),"seven network subpages removed from standalone tools");
            check(!n.nav.containsKey("connect")&&!n.nav.containsKey("throttle")&&!n.nav.containsKey("local")&&!n.nav.containsKey("remote"),"fallback sidebar also has one network entry");
            check(n.bridge.process==null,"switching network pages does not start the proxy");
            n.allowed.setText("192.0.2.20");n.down.setValue(256);n.throttleHost.setText("*.example.test");n.proxyFilter.setText("test");
            n.local.pattern.setText("http://example.test/local/*");n.local.file.setText("D:\\fixture\\local.json");n.remote.target.setText("https://example.test/remote/*");
            Object log=d.active;String logQuery=d.active.queryText.getText();
            for(int i:new int[]{1,2,3,4,5,6,7,0,2,1,0}){n.networkTabs.setSelectedIndex(i);layout();check(n.page.equals(NetworkWorkspace.NETWORK_PAGES[i])&&n.title.getText().equals("网络会话"),"native tab selection stays in network workspace "+i);check(sidebarButton("网络会话").isContentAreaFilled(),"one network entry remains selected "+i);}
            check(n.allowed.getText().equals("192.0.2.20")&&n.down.getValue().equals(256)&&n.throttleHost.getText().equals("*.example.test")&&n.proxyFilter.getText().equals("test"),"tab switching retains connection/throttle/filter drafts");
            check(n.local.pattern.getText().equals("http://example.test/local/*")&&n.local.file.getText().equals("D:\\fixture\\local.json")&&n.remote.target.getText().equals("https://example.test/remote/*"),"mapping drafts retain original controls and values across all eight tabs");
            check(n.rules.isEmpty(),"visiting mapping tabs never commits or applies draft rules");
            check(n.start.getActionListeners().length==1&&n.stop.getActionListeners().length==1,"tabs reuse existing single transport handlers");
            check(d.active==log&&d.active.queryText.getText().equals(logQuery),"network tabs preserve active log session and filter");
            check(n.bridge.process==null,"tab changes never apply or launch network configuration");
            n.throttleHost.setText("*");n.down.setValue(512);
        });
        Map<String,Object> state=wait(n.bridge.call("start",WorkspaceState.map("port",0,"tls",true)));int proxy=((Number)state.get("port")).intValue();check(proxy>0&&Files.isRegularFile(Paths.get(state.get("certificate").toString())),"real child creates local CA and binds ephemeral loopback port");
        Process originalNetworkProcess=n.bridge.process;
        on(()->{
            for(int index:new int[]{1,2,3,4,5,6,7,0}){n.networkTabs.setSelectedIndex(index);layout();check(n.bridge.process==originalNetworkProcess&&originalNetworkProcess.isAlive(),"switching tabs keeps running transport "+index);}
            n.upstreamCA.setText("fixture-ca.pem");check("fixture-ca.pem".equals(n.config().get("upstreamCA")),"proxy upstream CA is part of applied configuration");n.upstreamCA.setText("");
            check(n.captureConnection.getParent()!=null&&n.captureConnection.getParent()!=n.connection.getParent(),"capture and connection pages retain separate status labels");
            n.credential.setText("previous-password");n.clientKeyPassword.setText("previous-key-password");n.variables.setText("previous=value");n.loadDraft(WorkspaceState.map("url","https://example.test"));
            check(n.credential.getPassword().length==0&&n.clientKeyPassword.getPassword().length==0,"loading a draft clears previous secret inputs");check(n.variables.getText().isEmpty(),"loading a draft clears previous variables");
            n.requestFile.setText("previous-file.bin");n.bodyKind.setSelectedIndex(3);n.viaProxy.setSelected(true);n.customCA.setText("previous-ca.pem");n.newRequest();
            check(n.requestFile.getText().isEmpty()&&n.bodyKind.getSelectedIndex()==0,"new request clears upload file and resets body format");check(!n.viaProxy.isSelected()&&n.customCA.getText().isEmpty(),"new request resets previous transport settings");
        });
        try(ServerSocket server=new ServerSocket(0,10,InetAddress.getByName("127.0.0.1"))){Thread origin=new Thread(()->{while(!server.isClosed())try{Socket socket=server.accept();try{InputStream in=socket.getInputStream();int count=0;StringBuilder request=new StringBuilder();while(count<4){int ch=in.read();if(ch<0)break;request.append((char)ch);String s=request.toString();count=s.endsWith("\r\n\r\n")?4:0;}byte[] body="{\"message\":\"本机测试成功\",\"request_id\":\"fixture-network\"}".getBytes(StandardCharsets.UTF_8);OutputStream stream=socket.getOutputStream();stream.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));stream.write(body);stream.flush();}finally{socket.close();}}catch(IOException ignored){}},"fixture-http-origin");origin.setDaemon(true);origin.start();String address="http://127.0.0.1:"+server.getLocalPort()+"/test";
            wait(n.bridge.call("configure",WorkspaceState.map("config",WorkspaceState.map("rules",Collections.emptyList(),"throttle",Collections.emptyMap()))));Map<String,Object> reply=wait(n.bridge.call("request",WorkspaceState.map("request",WorkspaceState.map("url",address,"method","GET","proxy",true))));check(((Number)reply.get("status")).intValue()==200&&reply.get("body").toString().contains("本机测试成功"),"actual IPC -> proxy -> loopback origin -> UTF8 response");Thread.sleep(80);
            on(()->{n.showPage("connect");n.setProxyStatus(state);n.flushFlows();check(!n.flows.isEmpty()&&n.page.equals("connect"),"network requests continue arriving while connection tab is open");n.networkTabs.setSelectedIndex(2);check(n.bridge.process==originalNetworkProcess&&n.start.isEnabled()==false&&n.stop.isEnabled(),"running proxy status retained on throttle tab");n.networkTabs.setSelectedIndex(0);check(n.flowTable.getRowCount()>0,"return to capture retains received requests");});
            Map<String,Object> afterTabs=wait(n.bridge.call("status"));check(Boolean.TRUE.equals(afterTabs.get("running"))&&((Number)afterTabs.get("port")).intValue()==proxy&&n.bridge.process==originalNetworkProcess,"proxy port and process unchanged across tabs");
            on(()->{n.setProxyStatus(state);n.flushFlows();check(!n.flows.isEmpty(),"real completed flow reaches JTable cache");n.flowTable.setRowSelectionInterval(0,0);check(n.responseText.getText().contains("本机测试成功"),"selected response visible");Map<String,Object> extra=new LinkedHashMap<>(n.flows.get(0));extra.put("id","selection-fixture");Object selected=n.selectedFlow().get("id");n.incoming.offer(extra);n.flushFlows();check(Objects.equals(selected,n.selectedFlow().get("id")),"new captured traffic keeps selected row and readable details");n.replay();check(n.url.getText().equals(address)&&n.page.equals("api"),"editing request copies draft without sending");n.url.setText(address);n.method.setSelectedItem("GET");n.viaProxy.setSelected(false);n.send.doClick();});
            long until=System.currentTimeMillis()+6000;final boolean[] done={false};while(System.currentTimeMillis()<until){on(()->done[0]=n.send.isEnabled()&&n.responseInfo.getText().startsWith("200"));if(done[0])break;Thread.sleep(30);}check(done[0],"actual Send button completes asynchronously");on(()->{check(n.apiResponse.getText().contains("本机测试成功"),"actual API response rendered");check(!n.responseFile.isEmpty(),"complete response cached outside text preview");});
            on(()->{
                Map<String,Object> getFlow=WorkspaceState.map("id","replay-get-query","time",1794300000,"method","GET",
                    "url","https://api.example.test/drama/v5/detail?drama_id=msK4LV&api_version=1&lang=zh",
                    "status",200,"elapsedMs",672,"client","192.168.6.163",
                    "requestHeaders",Arrays.asList(Arrays.asList(":authority","api.example.test"),Arrays.asList("Host","api.example.test"),Arrays.asList("X-Token","tok-123"),Arrays.asList("Content-Length","0")),
                    "requestBody","",
                    "responseHeaders",Arrays.asList(Arrays.asList("Content-Type","application/json")),
                    "responseBody","{\"drama_id\":\"msK4LV\",\"result_code\":200}");
                n.flows.add(0,getFlow);n.flowModel.fireTableDataChanged();n.showPage("capture");
                // Default descending order places newest flow at view row 0, and toggle chip flips cleanly to ascending
                int getFlowView=n.flowTable.convertRowIndexToView(0);
                check(n.captureView.sortOrderChip.isSelected()&&getFlowView>0,"default network capture order puts newest flow at top (older fixture sorted below)");
                n.captureView.sortOrderChip.doClick();
                check(!n.captureView.sortOrderChip.isSelected()&&n.flowTable.convertRowIndexToView(0)==0,"toggling sort chip switches cleanly to chronological ascending order");
                n.captureView.sortOrderChip.doClick();
                check(n.captureView.sortOrderChip.isSelected(),"toggling sort chip again restores newest-first descending order");
                getFlowView=n.flowTable.convertRowIndexToView(0);
                n.flowTable.setRowSelectionInterval(getFlowView,getFlowView);
                n.replay();
                check(n.page.equals("api"),"replay switches to API page");
                check(n.url.getText().equals("https://api.example.test/drama/v5/detail"),"replay splits base URL cleanly");
                check(n.requestName.getText().equals("/drama/v5/detail"),"replay names request from URL path");
                check(n.params.getText().contains("drama_id=msK4LV")&&n.params.getText().contains("lang=zh"),"replay populates editable query parameters");
                check(n.headers.getText().contains("X-Token: tok-123")&&!n.headers.getText().contains(":authority")&&!n.headers.getText().contains("Content-Length"),"replay retains real headers and strips pseudo/hop-by-hop headers");
                check(n.api.requestTabs.getSelectedIndex()==1,"GET replay with query params auto-selects 查询参数 tab instead of empty body");
                check(n.apiResponse.getText().contains("\"result_code\": 200")&&n.responseInfo.getText().contains("原抓包响应"),"replay carries over original captured response for reference");
                check(n.draft(false).get("url").equals("https://api.example.test/drama/v5/detail"),"replayed draft parses cleanly without header errors");
            });
        }
        check(NetworkWorkspace.ruleAddress("https://API.EXAMPLE.TEST:443/a?copy=1",false).equals("https://api.example.test/a"),"rule preview normalizes authority and ignores query like the actual proxy");
        Map<String,Object> parsed=wait(n.bridge.call("importCurl",WorkspaceState.map("text","curl -X POST 'https://example.test/a' -H 'Content-Type: application/json' --data-raw '{\"x\":1}'")));check(parsed.get("method").equals("POST"),"cURL parsed by backend without shell");
        Map<String,Object> safe=NetworkState.safeDraft(WorkspaceState.map("headers",Arrays.asList(Arrays.asList("Authorization","secret-value"),Arrays.asList("Content-Type","application/json")),"body","{\"password\":\"secret-value\",\"ok\":true}","clientKeyPassword","secret-value","variables",WorkspaceState.map("access_token","secret-value","base_url","https://example.test")));check(!Json.write(safe).contains("secret-value"),"common credential fields removed from saved state");check(!NetworkState.safeUrl("https://example.test/?access_token=secret-value").contains("secret-value"),"export URL query secrets removed");
        on(()->{try{for(String page:new String[]{"capture","local","remote","throttle","api","connect"}){d.root.setSize(1920,1080);n.showPage(page);layout();picture(out.resolve("network-"+page+".png"));check(n.main.getWidth()>900,"main retains readable desktop width");}for(int width:new int[]{1366,1000,800}){d.root.setSize(width,900);for(String page:new String[]{"capture","local","remote","throttle","api","connect"}){n.showPage(page);layout();check(n.main.getX()+n.main.getWidth()<=n.getWidth(),"network main fits "+width);check(n.pages.getWidth()>400,"workspace usable at "+width);}picture(out.resolve("network-narrow-"+width+".png"));}d.workspace.showLogs();layout();check(d.tabs.isVisible()&&!n.isVisible(),"switching back preserves log sessions");d.workspace.showNetwork("api");layout();check(d.sessions.size()==1,"network switching never creates or closes log sessions");}catch(Exception e){throw new RuntimeException(e);}});
        on(()->{for(int i=0;i<300;i++)n.bridge.flow.accept(WorkspaceState.map("id","pressure-"+i));check(n.incoming.size()==128&&n.droppedFlows.get()>0,"UI queue stays bounded during capture bursts");n.clearFlows();check(n.incoming.isEmpty()&&n.flows.isEmpty()&&n.responseText.getText().isEmpty(),"clear removes queued rows and stale details without stopping proxy");});
        wait(n.bridge.call("stop"));check(!Boolean.TRUE.equals(wait(n.bridge.call("status")).get("running")),"stop releases listener");Process child=n.bridge.process;wait(n.bridge.call("shutdown"));check(child.waitFor(5,TimeUnit.SECONDS),"child exits and releases sockets on shutdown");on(()->{n.flush.stop();d.work.shutdownNow();d.monitor.shutdownNow();});System.out.println("PASS network UI/IPC: "+checks+" assertions; real loopback Send, captured response, cURL, redacted persistence, six responsive workspaces, process shutdown");Files.write(out.resolve("network-tabs-validation.json"),Json.write(WorkspaceState.map("result","PASS","assertions",checks,"eightNetworkTabs",true,"mappingDraftsPreserved",true,"singleSidebarEntry",true,"retainedDraftsAndFlows",true,"transportPreserved",true,"loopbackOnly",true)).getBytes(StandardCharsets.UTF_8));System.exit(0);
    }catch(Throwable e){e.printStackTrace();if(n!=null&&n.bridge.process!=null)n.bridge.process.destroyForcibly();System.exit(1);}}
}
