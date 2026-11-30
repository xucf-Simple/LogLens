package com.loglens.desktop;
import javax.swing.*;import java.awt.*;import java.nio.file.*;import java.util.*;import java.util.List;

/** Synthetic fixtures test native accessibility, responsive panels and retained editor values. */
public final class ToolLayoutTest {
    static Desktop d;static NetworkWorkspace n;static int checks;
    static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
    static void edt(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
    static JPanel current(){for(Component c:n.pages.getComponents())if(c.isVisible())return c.getName().equals("tool-page-network")?(JPanel)n.networkTabs.getSelectedComponent():(JPanel)c;throw new AssertionError("no tool page");}
    static boolean visible(Component c){if(c==null||c.getParent()==null)return false;Rectangle r=SwingUtilities.convertRectangle(c.getParent(),c.getBounds(),d.root);return r.width>0&&r.height>0&&new Rectangle(0,0,d.root.getWidth(),d.root.getHeight()).contains(r);}
    static void layout(int w){d.root.setSize(w,w==1920?1080:900);NetworkToolsTest.d=d;for(int i=0;i<10;i++)NetworkToolsTest.layout();}
    static void auxiliaries(Container p,List<ToolLayout.Auxiliary> result){for(Component c:p.getComponents()){if(c instanceof ToolLayout.Auxiliary)result.add((ToolLayout.Auxiliary)c);if(c instanceof Container)auxiliaries((Container)c,result);}}
    public static void main(String[] args){try{Path out=Paths.get(args[0]);Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toAbsolutePath().toString());edt(()->{Desktop.theme();d=new Desktop(true);d.workspace.showNetwork("capture");n=d.workspace.network;n.flush.stop();n.lab.issueLive.setSelected(false);n.lab.eventLive.setSelected(false);
        n.local.name.setText("首页信息 · 测试响应");n.local.file.setText("D:\\fixture\\responses\\home.json");n.remote.target.setText("https://staging.example.test/v2/*");
        for(int i=0;i<14;i++)n.flows.add(WorkspaceState.map("id","synthetic-"+i,"time",1792700000+i*.5,"method",i%3==0?"POST":"GET","url","https://api.example.test/v1/"+(i%3==0?"events":"products")+"?request="+i,"status",i==4?503:i==8?404:200,"elapsedMs",i==4?1240:80+i*14,"client","192.0.2.20","rule",i==4?"模拟异常":"","requestBody","{\"event_name\":\"page_view\",\"properties\":{\"page\":\"home\"}}","responseBody","{\"code\":0,\"data\":{\"id\":\"demo-"+i+"\",\"title\":\"中文测试结果\"}}"));n.captureConnection.setText("代理未启动 · 虚构示例 14 条");n.flowModel.fireTableDataChanged();n.flowTable.setRowSelectionInterval(4,4);
        n.url.setText("https://api.example.test/v1/products");n.body.setText("{\n  \"page\": 1,\n  \"event_name\": \"AD_M_SHOW\",\n  \"properties\": {\"source\": \"DemoAds\"}\n}");n.apiResponse.setText("{\n  \"code\": 0,\n  \"data\": {\"id\": \"demo-01\", \"title\": \"仅用于界面验证\"}\n}");n.responseInfo.setText("示例响应 · 未发送请求");
        for(int i=0;i<4;i++)n.collections.add(WorkspaceState.map("name",new String[]{"登录与会话","获取首页数据","提交示例事件","退出与清理"}[i],"request",WorkspaceState.map("url","https://api.example.test/demo/"+i,"method","GET")));n.refreshLists();
        n.lab.wsRows.add(WorkspaceState.map("time",1792700000,"direction","接收","kind","text","connection","demo-01","bytes",52,"finished",true,"data","{\"type\":\"ping\",\"message\":\"虚构消息\"}"),512);n.lab.wsTable.setRowSelectionInterval(0,0);
    });
    Set<String> sidebarIds=new HashSet<>();
    for(String[] entry:LightWorkspace.TOOLS)sidebarIds.add(entry[0]);
    check(sidebarIds.contains("capture")&&sidebarIds.contains("terminal")&&Collections.disjoint(sidebarIds,
        Arrays.asList("connect","throttle","local","remote","breakpoints","compare","batch")),
        "network subpages share one named navigation entry and terminal remains independent");
    final String[] ids={"capture","local","remote","throttle","api","connect","exceptions","scenarios","breakpoints","compare","batch","websocket"};
    final String[] actions={"编辑并重发","保存并应用","保存并应用","应用弱网设置","发送","启动代理","定位来源","应用故障场景","修改并放行","开始对比","运行选中请求","发送消息"};
    for(int k=0;k<ids.length;k++){final int at=k;edt(()->{try{n.showPage(ids[at]);n.message("原生界面验证 · 虚构设备与示例数据 · 没有发送测试请求");for(int w:new int[]{1920,1366,800}){layout(w);check(current().getName().equals("tool-page-"+ids[at]),"new native page "+ids[at]);boolean api=ids[at].equals("api");check(api?visible(n.api.more)&&Arrays.stream(n.api.moreMenuContent().getComponents()).anyMatch(c->c instanceof JMenuItem&&((JMenuItem)c).getText().equals("使用说明")):visible(n.analyticsHelp),"help reachable "+ids[at]+" "+w);JButton action=DebugLabTest.button(current(),actions[at]);check(action!=null&&visible(action),"primary action reachable "+ids[at]+" "+w);check(ToolHelp.text(ids[at]).length()>150,"offline instructions "+ids[at]);if(ids[at].equals("capture")){
                check(n.proxyFilter.getHeight()<=46,"capture filter remains a compact single row "+w);
                NetworkCaptureView view=n.captureView;
                check(view.split.getOrientation()==JSplitPane.VERTICAL_SPLIT
                    &&view.split.getTopComponent().getY()<view.split.getBottomComponent().getY(),
                    "requests above details at "+w);
                check(visible(view.address)&&view.address.getText().endsWith("request=4")
                    &&view.status.getText().equals("503")&&view.elapsed.getText().equals("1240 ms"),
                    "selected request summary and full URL at "+w);
            }if(ids[at].equals("local")||ids[at].equals("remote")){List<ToolLayout.Auxiliary> aux=new ArrayList<>();auxiliaries(current(),aux);check(aux.size()==1,"one supplementary rule preview");check(aux.get(0).compact==(w!=1920),"rule preview responsive at "+w);if(w!=1920)check(visible(aux.get(0).open),"compact preview entry reachable");}NetworkToolsTest.picture(out.resolve(ids[at]+"-"+w+".png"));}}catch(Exception e){throw new RuntimeException(e);}});}
    edt(()->{
        n.showPage("capture");layout(1366);
        int originalHeight=n.captureView.split.getDividerLocation();
        n.captureView.split.setDividerLocation(originalHeight-40);layout(1366);
        check(n.captureView.split.getDividerLocation()<originalHeight,"capture divider can be moved");
        n.proxyFilter.setText("no matching request");
        check(n.selectedFlow()==null&&n.captureView.address.getText().isEmpty()&&n.responseText.getText().isEmpty(),
            "excluded request clears the capture summary and body rather than displaying stale data");
        n.proxyFilter.setText("");
    });
    edt(()->{String original=n.local.pattern.getText();n.showPage("local");n.local.testUrl.setText("https://api.example.com/products");n.local.test();check(n.local.matchResult.getText().startsWith("URL 命中"),"URL preview still uses existing matcher");check(n.local.pattern.getText().equals(original),"preview does not mutate rule");n.showPage("api");for(int w:new int[]{1920,1366,800}){layout(w);check(visible(n.send)&&visible(n.cancel),"both send and cancel reachable "+w);check(!SwingUtilities.convertRectangle(n.send.getParent(),n.send.getBounds(),d.root).intersects(SwingUtilities.convertRectangle(n.cancel.getParent(),n.cancel.getBounds(),d.root)),"send/cancel do not overlap "+w);}check(n.body.getText().contains("AD_M_SHOW"),"page changes retain actual draft");check(n.send.getActionListeners().length==1&&n.start.getActionListeners().length==1,"transport actions bound once");for(String id:ids)n.showPage(id);check(n.send.getActionListeners().length==1,"navigation never duplicates sending handler");n.showPage("analytics");check(n.lab.analyticsView!=null&&n.analyticsHelp.isVisible(),"analytics keeps its dedicated layout and help");d.work.shutdownNow();d.monitor.shutdownNow();});
    System.out.println("PASS native tool redesign: "+checks+" assertions; 12 pages at 1920/1366/800, reachable actions, compact previews, help and retained drafts");System.exit(0);
    }catch(Throwable e){e.printStackTrace();if(n!=null&&n.bridge.process!=null)n.bridge.process.destroyForcibly();System.exit(1);}}
}
