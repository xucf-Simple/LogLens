package com.loglens.desktop;
import javax.swing.*;import java.nio.file.*;import java.util.*;import com.loglens.core.Json;
public final class ToolActivityTest {
 static int checks;static void check(boolean b,String message){checks++;if(!b)throw new AssertionError(message);}
 public static void main(String[] args)throws Exception{Path out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());try{SwingUtilities.invokeAndWait(()->{try{
 Desktop.theme();Desktop d=new Desktop(true);d.refreshTimer.stop();d.workspace.showNetwork("api");NetworkWorkspace n=d.workspace.network;LightWorkspace w=d.workspace;int tabs=d.tabs.getTabCount();Object document=d.active.editor.text.getDocument();
 check(w.toolActivity.records.isEmpty(),"opening tools never creates operations");n.body.setText("{\"token\":\"secret-932\"}");n.showPage("jsoneditor");n.showPage("api");check(w.toolActivity.records.isEmpty(),"typing and tab switches stay out of activity");
 n.deepLink.message("解析失败：secret-932 https://user:password@example.test/?token=secret-932");check(w.toolActivity.records.size()==1,"real Deep Link terminal feedback recorded");check(!Json.write(w.toolActivity.snapshot()).contains("secret-932")&&!Json.write(w.toolActivity.snapshot()).contains("password"),"raw URLs, credentials, errors and bodies not persisted");
 w.toolActivity.command("throttle","configure",true);w.toolActivity.command("api","cancel",true);w.toolActivity.command("api","status",true);check(w.toolActivity.records.size()==3,"explicit network completion/cancel included, polling excluded");
 w.toolActivity.failed("api","发送请求",new java.io.IOException("timeout token=secret-932"));check(Json.write(w.toolActivity.snapshot()).contains("请求超时")&&!Json.write(w.toolActivity.snapshot()).contains("secret-932"),"failure classification retains useful cause without error secrets");List<WorkspaceIndex.Hit> hits=new WorkspaceIndex(w,true).find("取消请求","工具活动",true,null,()->false);check(hits.size()==1&&hits.get(0).context.contains("已取消"),"operation and outcome searchable");long seq=n.bridge.sequence.get();hits.get(0).action.run();check(n.selectedTool().equals("api")&&n.bridge.sequence.get()==seq,"opening activity navigates without replaying action");
 w.setSize(900,700);w.showSearch(true,null);WorkspaceSearch view=w.activityPanel;
 check(view!=null&&view.dialog==null&&view.getParent()==w.sidebarBody&&w.sidebar.isVisible()&&!w.listScroll.isVisible(),"activity replaces the navigation body, including in a narrow window");
 check(n.isVisible()&&n.selectedTool().equals("api")&&view.category.getItemCount()==3,"opening activity keeps the current tool and filters");
 view.model.addElement(hits.get(0));view.results.setSelectedIndex(0);view.openSelected();check(w.activityPanel==view&&n.bridge.sequence.get()==seq,"opening a record keeps activity open without replay");
 w.showSearch(false,null);WorkspaceSearch search=w.searchPanel;check(search!=null&&w.activityPanel==view,"search is separate from activity sidebar");search.close();
 w.showSearch(true,null);check(w.activityPanel==null&&w.apiCollections.isVisible()&&!w.listScroll.isVisible()&&view.closed,"closing activity returns to the API collection and closes its worker");
 Path apk=out.resolve("测试包 1.apk");
 w.toolActivity.application("安装测试包","完成","com.example.fixture",apk,String.join("",Collections.nCopies(64,"1")));
 w.toolActivity.application("复制包名","完成","com.example.fixture",null,"");
 List<WorkspaceIndex.Hit> appHits=new WorkspaceIndex(w,true).find("com.example.fixture","工具活动",true,null,()->false);
 check(appHits.size()==2,"activity searches both install and copy by package ID");
 List<WorkspaceIndex.Hit> fileHits=new WorkspaceIndex(w,true).find("测试包 1.apk","工具活动",false,null,()->false);
 check(fileHits.size()==1&&w.toolActivity.canReinstall(fileHits.get(0).operation),"global search finds APK and retains reinstall action");
 java.util.concurrent.atomic.AtomicReference<String> copied=new java.util.concurrent.atomic.AtomicReference<>();
 w.toolActivity.clipboard=copied::set;
 appHits.get(0).action.run();
 check("com.example.fixture".equals(copied.get()),"clicking a recorded copy restores the clipboard value");
 WorkspaceSearch activityView=new WorkspaceSearch(w,true,null);
 JPopupMenu actions=activityView.resultMenu(fileHits.get(0));
 check(actions.getComponentCount()==2&&((JMenuItem)actions.getComponent(0)).getText().contains("重新安装")&&((JMenuItem)actions.getComponent(1)).getText().equals("复制包名"),"install results offer reinstall and copy");
 activityView.close();
 w.toolActivity.application("读取测试包","失败","",apk,"");
 List<Map<String,Object>> savedOps=w.toolActivity.snapshot();
 w.toolActivity.restore(savedOps);
 check(w.toolActivity.snapshot().stream().anyMatch(op->"读取测试包".equals(op.get("action"))&&"测试包 1.apk".equals(op.get("packageName"))),"file name survives restore without a fingerprint");
 check(w.toolActivity.snapshot().stream().anyMatch(op->w.toolActivity.canReinstall(op)),"install metadata survives activity restoration");
 for(int i=0;i<305;i++)w.toolActivity.add("qrcode","生成二维码","完成");check(w.toolActivity.records.size()==300,"history bounded to last 300 operations");WorkspaceState.save(d);Desktop restored=new Desktop(true);restored.refreshTimer.stop();restored.sessions.clear();restored.tabs.removeAll();check(WorkspaceState.load(restored)&&restored.workspace.toolActivity.records.size()==300,"history survives restart");
 String copiedLog="copied-body-needle 中文\nsecond line";
 restored.workspace.toolActivity.logCopied(ToolActivity.COPY_BODY,copiedLog);
 WorkspaceState.save(restored);
 Desktop reload=new Desktop(true);
 reload.refreshTimer.stop();reload.sessions.clear();reload.tabs.removeAll();
 check(WorkspaceState.load(reload),"copied log survives real workspace save and reload");
 List<WorkspaceIndex.Hit> logHits=new WorkspaceIndex(reload.workspace,true).find("second line","日志",false,null,()->false);
 check(logHits.size()==1&&logHits.get(0).preview.contains("copied-body-needle"),"copied log is searchable by its second line and includes a preview");
 List<WorkspaceIndex.Hit> activityHits=new WorkspaceIndex(reload.workspace,true).find("copied-body-needle","全部",true,null,()->false);
 check(activityHits.size()==1&&ToolActivity.COPY_BODY.equals(activityHits.get(0).title),"copy is visible in Activity");
 reload.workspace.toolActivity.clipboard=copied::set;
 activityHits.get(0).action.run();
 check(copiedLog.equals(copied.get()),"re-copy uses exact text including newline");
 reload.workspace.toolActivity.logCopied(ToolActivity.COPY_BODY,"");
 check(reload.workspace.toolActivity.snapshot().stream().filter(op->!ToolActivity.copiedLog(op).isEmpty()).count()==1,"empty clipboard payload adds no record");
 String oversized=String.join("",Collections.nCopies(64*1024-1,"x"))+"🎱tail";
 for(int i=0;i<20;i++)reload.workspace.toolActivity.logCopied(ToolActivity.COPY_BODY,oversized);
 List<Map<String,Object>> history=reload.workspace.toolActivity.snapshot();
 Map<String,Object> latest=history.get(history.size()-1);
 check(ToolActivity.copyExcerpt(latest)&&ToolActivity.copiedLog(latest).length()==64*1024-1,"oversized copy keeps an explicit excerpt without splitting a surrogate pair");
 check(history.stream().mapToInt(op->ToolActivity.copiedLog(op).length()).sum()<=1024*1024,"cumulative clipboard history stays bounded");
 NavigationProjectsTest.stop(reload);
 check(d.tabs.getTabCount()==tabs&&d.active.editor.text.getDocument()==document,"activity leaves sessions and log document intact");NavigationProjectsTest.stop(restored);NavigationProjectsTest.stop(d);
 }catch(Exception e){throw new RuntimeException(e);}});System.out.println("PASS tool activity: "+checks+" checks, actual hooks, privacy, bounded persistence, filtering and navigation without replay");System.exit(0);}catch(Throwable e){e.printStackTrace();System.exit(1);}}
}

