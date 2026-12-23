package com.loglens.desktop;

import com.loglens.core.Json;
import com.loglens.core.Record;
import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/** Short-lived search snapshot. No persistent index, network calls or duplicate log bodies. */
final class WorkspaceIndex {
    static final int MAX_RESULTS=500;
    static final class Pages extends JPanel {
        Pages(){super(new CardLayout());}
        protected void addImpl(Component c,Object constraints,int index){if(c instanceof JComponent&&constraints instanceof String)((JComponent)c).putClientProperty("loglens.search.page",constraints);super.addImpl(c,constraints,index);}
    }
    static final class Hit {
        long time;Map<String,Object> operation;final String kind,title,context,preview;final Runnable action;final SessionLibrary.Entry session;
        Hit(String kind,String title,String context,String preview,Runnable action,SessionLibrary.Entry session){this.kind=kind;this.title=title;this.context=context;this.preview=preview;this.action=action;this.session=session;}
        public String toString(){return title;}
    }
    static final class Text {
        final String kind,title,context,body;final Runnable action;
        Text(String kind,String title,String context,String body,Runnable action){this.kind=kind;this.title=title;this.context=context;this.body=body;this.action=action;}
    }
    static final class Logs {final Component content;final Desktop.Session session;final String title;Logs(Component c,Desktop.Session s,String title){content=c;session=s;this.title=title;}}
    final LightWorkspace workspace;final List<Text> texts=new ArrayList<>();final List<Logs> logs=new ArrayList<>();final List<SessionLibrary.Entry> entries;
    final Map<SessionLibrary.Entry,String> entryTexts=new IdentityHashMap<>();
    final Path jsonFolder;final boolean savedNetwork;final Set<Path> openJsonFiles=new HashSet<>();
    final List<Map<String,Object>> operations;
    final Map<SessionLibrary.Entry,String> contexts=new IdentityHashMap<>();
    WorkspaceIndex(LightWorkspace w,boolean activity){
        workspace=w;operations=w.toolActivity.snapshot();w.library.sync();entries=w.library.sorted();for(SessionLibrary.Entry e:entries){entryTexts.put(e,e.title+"\n"+e.query+"\n"+e.file+"\n"+w.library.projectName(e)+"\n"+e.platform+"\n"+e.deviceLabel);contexts.put(e,e.platform+" · "+w.library.projectName(e));}
        NetworkWorkspace n=w.network;savedNetwork=n==null;Path folder=JsonWorkspace.defaultFolder();if(n==null)try{String saved=w.owner.prefs.get(JsonWorkspace.SAVE_FOLDER,"");if(!saved.isEmpty()&&Paths.get(saved).isAbsolute())folder=Paths.get(saved).normalize();}catch(Exception ignored){}else folder=n.jsonEditor.saveFolder;jsonFolder=folder;
        if(activity)return;
        for(Component content:w.allSessions())for(Desktop.Session s:w.owner.sessions)if(s==content||content instanceof Container&&SwingUtilities.isDescendingFrom(s,(Container)content))logs.add(new Logs(content,s,w.sessionName(content)));
        for(SessionLibrary.Project project:w.library.projects.values())texts.add(new Text("项目",project.name,"项目会话",project.name,()->w.showSearch(true,project.id)));
        for(String[] tool:LightWorkspace.TOOLS){String id=tool[0],name=tool[1];texts.add(new Text("工具",name,"调试工具",name+"\n"+Arrays.toString(ToolHelp.meta(id)),()->w.showNetwork(id)));}
        for(String q:w.owner.favorites)texts.add(new Text("收藏",q,"收藏筛选",q,()->{w.showLogs();w.owner.openFavorite(q);}));
        if(n==null)return;
        for(JsonWorkspace.Document d:n.jsonEditor.documents){if(d.file!=null)openJsonFiles.add(d.file.toAbsolutePath().normalize());String title=d.file==null?d.untitled:d.file.getFileName().toString();texts.add(new Text("JSON",title,d.file==null?"未保存的 JSON":d.file.toString(),d.source.getText(),()->{if(!n.jsonEditor.documents.contains(d)){w.owner.globalMessage("该 JSON 文档已关闭，请重新搜索");return;}w.showNetwork("jsoneditor");n.jsonEditor.tabs.setSelectedComponent(d.editor);}));}
        Set<javax.swing.text.Document> visited=Collections.newSetFromMap(new IdentityHashMap<javax.swing.text.Document,Boolean>());
        for(JsonWorkspace.Document d:n.jsonEditor.documents){visited.add(d.source.getDocument());visited.add(d.editor.text.getDocument());}
        collect(n.pages,n,visited);
        for(Map<String,Object> flow:n.flows){String id=Objects.toString(flow.get("id"),""),url=Objects.toString(flow.get("url"),"");Map<String,Object> frozen=new LinkedHashMap<>(flow);texts.add(new Text("网络",Objects.toString(flow.get("method"),"")+" "+url,"网络会话",Json.write(frozen),()->{w.showNetwork("capture");int row=n.flows.indexOf(flow);if(row<0){w.owner.globalMessage("该网络记录已移出缓存，请重新搜索");return;}int view=n.flowTable.convertRowIndexToView(row);if(view>=0){n.flowTable.setRowSelectionInterval(view,view);n.flowTable.scrollRectToVisible(n.flowTable.getCellRect(view,0,true));}}));}
        for(Map<String,Object> item:n.collections)addRequest(item,n,true);
        for(Map<String,Object> item:n.history)addRequest(item,n,false);
        for(Map<String,Object> item:n.rules){Map<String,Object> frozen=new LinkedHashMap<>(item);String type=Objects.toString(item.get("kind"),Objects.toString(item.get("type"),"local"));texts.add(new Text("网络",Objects.toString(item.get("name"),"映射规则"),"网络规则",Json.write(frozen),()->w.showNetwork(type.equals("remote")?"remote":"local")));}
    }
    void addRequest(Map<String,Object> item,NetworkWorkspace n,boolean collection){
        Map<String,Object> request=new LinkedHashMap<>(ApiCollections.request(item));
        String name=Objects.toString(request.get("name"),Objects.toString(request.get("url"),"接口请求"));
        texts.add(new Text("网络",name,collection?"接口集合":"接口历史",Json.write(request),()->{
            if(!collection){wApi(n,request);return;}
            workspace.showNetwork("api");
            if(n.collectionIndex(item)>=0)n.openCollectionRequest(item,workspace.owner.root);
            else workspace.owner.globalMessage("请求已从集合移除");
        }));
    }
    void wApi(NetworkWorkspace n,Map<String,Object> request){workspace.showNetwork("api");if(n.api.isDirty()&&JOptionPane.showConfirmDialog(workspace.owner.root,"打开搜索结果将替换当前请求草稿。是否继续？","打开接口请求",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;n.api.openDraft(request);}
    void collect(Component c,NetworkWorkspace n,Set<javax.swing.text.Document> visited){
        if(c instanceof JTextComponent&&!(c instanceof JPasswordField)){
            JTextComponent field=(JTextComponent)c;if(!visited.add(field.getDocument()))return;String value=field.getText();if(value.trim().isEmpty())return;
            String page=page(field,n),label=field.getAccessibleContext().getAccessibleName();if(label==null||label.trim().isEmpty())label=field.getToolTipText();if(label==null||label.trim().isEmpty())label=toolName(page)+" · 内容";
            final String targetPage=page;texts.add(new Text("工具内容",label,toolName(page),value,()->{workspace.showNetwork(targetPage);field.requestFocusInWindow();}));return;
        }
        if(c instanceof Container)for(Component child:((Container)c).getComponents())collect(child,n,visited);
    }
    static String page(Component c,NetworkWorkspace n){
        for(int i=0;i<n.networkTabs.getTabCount();i++)if(SwingUtilities.isDescendingFrom(c,n.networkTabs.getComponentAt(i)))return NetworkWorkspace.NETWORK_PAGES[i];
        for(Component p=c;p!=null&&p!=n;p=p.getParent())if(p instanceof JComponent){Object page=((JComponent)p).getClientProperty("loglens.search.page");if(page!=null)return page.equals("network")?"capture":page.toString();}
        return n.page;
    }
    static String toolName(String page){if("application".equals(page))return "应用操作";if("logs".equals(page))return "日志";if("settings".equals(page))return "设置";for(String[] tool:LightWorkspace.TOOLS)if(tool[0].equals(page))return tool[1];for(String[] tool:new String[][]{{"connect","代理连接与证书"},{"throttle","弱网模拟"},{"local","本地映射"},{"remote","远程映射"},{"breakpoints","请求与响应断点"},{"compare","接口结果对比"},{"batch","批量接口回归"}})if(tool[0].equals(page))return tool[1];return "调试工具";}
    List<Hit> find(String needle,String category,boolean activity,String project,BooleanSupplier cancelled){
        String q=needle.trim().toLowerCase(Locale.ROOT);List<Hit> result=new ArrayList<>();
        if(project==null&&(category.equals("全部")||category.equals("工具活动")||category.equals("日志"))){
            for(int i=operations.size()-1;i>=0;i--){
                if(cancelled.getAsBoolean())return result;
                Map<String,Object> row=operations.get(i);
                String copied=ToolActivity.copiedLog(row);
                String operationDetails=Objects.toString(row.get("operationDetails"),"");
                if(category.equals("日志")&&copied.isEmpty())continue;
                String title=row.get("action").toString(),context=workspace.toolActivity.context(row);
                if(!matches(q,title,context,copied,operationDetails))continue;
                String detailsPreview=ToolActivity.detailsPreview(row,q);
                String preview=!copied.isEmpty()?(ToolActivity.copyExcerpt(row)?"节选 · ":"")+snippet(copied,q)
                    :!detailsPreview.isEmpty()?detailsPreview
                    :(activity?workspace.toolActivity.summary(row):"点击进入对应工具查看详情");
                Hit hit=new Hit("工具活动",title,context,preview,()->workspace.toolActivity.open(row),null);
                hit.operation=row;hit.time=((Number)row.get("time")).longValue();result.add(hit);
                if(result.size()>=MAX_RESULTS)return result;
            }
        }
        if(category.equals("全部")||category.equals("会话"))for(SessionLibrary.Entry e:entries){if(cancelled.getAsBoolean())return result;if(project!=null&&!project.equals(e.project))continue;if(matches(q,entryTexts.get(e))){String preview=snippet(e.query.trim(),q);if(activity&&preview.isEmpty())preview=!e.deviceLabel.isEmpty()?e.platform+" · "+e.deviceLabel:e.project.isEmpty()?e.platform+" · 日志会话":contexts.get(e);Hit hit=new Hit("会话",e.title,contexts.get(e),preview,()->workspace.library.activate(e),e);hit.time=e.updated;result.add(hit);if(result.size()>=MAX_RESULTS){if(activity)result.sort((a,b)->Long.compare(b.time,a.time));return result;}}}
        if(activity){result.sort((a,b)->Long.compare(b.time,a.time));return result;}if(q.isEmpty())return result;
        for(Text t:texts){if(cancelled.getAsBoolean())return result;if(!category.equals("全部")&&!category.equals(t.kind)&&!(category.equals("工具")&&t.kind.equals("工具内容")))continue;if(matches(q,t.title,t.context,t.body)){result.add(new Hit(t.kind,t.title,t.context,snippet(t.body,q),t.action,null));if(result.size()>=MAX_RESULTS)return result;}}
        if(category.equals("全部")||category.equals("日志"))for(Logs group:logs)for(Record row:group.session.buffer.snapshot()){if(cancelled.getAsBoolean())return result;if(matches(q,row.message,row.tag,row.app,row.process,group.title)){result.add(new Hit("日志",group.title+" · "+row.tag,row.app,snippet(row.message,q),()->openLog(group,row),null));if(result.size()>=MAX_RESULTS)return result;}}
        if(savedNetwork&&(category.equals("全部")||category.equals("网络")))searchSavedNetwork(q,result,cancelled);
        if(category.equals("全部")||category.equals("JSON"))searchFiles(q,result,cancelled);
        return result;
    }
    void searchSavedNetwork(String q,List<Hit> result,BooleanSupplier cancelled){
        Map<String,Object> state=NetworkState.load();for(String key:new String[]{"collections","history","draft"}){
            Object raw=state.get(key);List<?> values=raw instanceof List?(List<?>)raw:raw instanceof Map?Arrays.asList(raw):Collections.emptyList();
            for(Object value:values){if(cancelled.getAsBoolean()||result.size()>=MAX_RESULTS)return;if(!(value instanceof Map))continue;Map<String,Object> request=new LinkedHashMap<>(ApiCollections.request((Map<String,Object>)value));String body=Json.write(request),name=Objects.toString(request.get("name"),Objects.toString(request.get("url"),"接口请求"));if(matches(q,name,body))result.add(new Hit("网络",name,key.equals("collections")?"接口集合":key.equals("history")?"接口历史":"已保存的请求草稿",snippet(body,q),()->{
                workspace.showNetwork("api");
                NetworkWorkspace n=workspace.network;
                Map<?,?> entry=(Map<?,?>)value;
                Map<String,Object> live=key.equals("collections")
                    ?n.findCollection(n.knownProject(Objects.toString(entry.get("project"),"")),Objects.toString(entry.get("name"),"")):null;
                if(live!=null)n.openCollectionRequest(live,workspace.owner.root);
                else if(key.equals("collections"))workspace.owner.globalMessage("集合请求已变更，请重新搜索");
                else wApi(n,request);
            },null));}
        }
        Object config=state.get("config");if(config instanceof Map){Object rules=((Map<?,?>)config).get("rules");if(rules instanceof List)for(Object rule:(List<?>)rules){if(cancelled.getAsBoolean()||result.size()>=MAX_RESULTS)return;if(!(rule instanceof Map))continue;Map<?,?> data=(Map<?,?>)rule;String text=Json.write(rule);if(matches(q,text)){String kind=Objects.toString(data.get("kind"),Objects.toString(data.get("type"),"local"));String page=kind.equals("remote")?"remote":"local";result.add(new Hit("网络",Objects.toString(data.get("name"),"已保存的映射规则"),toolName(page),snippet(text,q),()->workspace.showNetwork(page),null));}}}
        Object lab=state.get("lab");if(lab instanceof Map)for(Map.Entry<?,?> item:((Map<?,?>)lab).entrySet()){if(cancelled.getAsBoolean()||result.size()>=MAX_RESULTS)return;String key=Objects.toString(item.getKey(),""),text=Json.write(item.getValue());if(matches(q,key,text)){String page=key.equals("events")?"analytics":key.equals("scenario")?"scenarios":key.startsWith("batch")?"batch":key.startsWith("breakpoint")?"breakpoints":"compare";result.add(new Hit("网络",toolName(page)+" · "+key,"已保存的调试配置",snippet(text,q),()->workspace.showNetwork(page),null));}}
    }
    void searchFiles(String q,List<Hit> result,BooleanSupplier cancelled){
        if(!Files.isDirectory(jsonFolder))return;
        try(Stream<Path> files=Files.walk(jsonFolder)){
            Iterator<Path> iterator=files.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")).iterator();
            while(iterator.hasNext()&&!cancelled.getAsBoolean()&&result.size()<MAX_RESULTS){Path file=iterator.next().toAbsolutePath().normalize();if(openJsonFiles.contains(file))continue;try{if(Files.size(file)>16L*1024*1024)continue;String body=new String(Files.readAllBytes(file),StandardCharsets.UTF_8);if(matches(q,file.getFileName().toString(),body))result.add(new Hit("JSON",file.getFileName().toString(),file.toString(),snippet(body,q),()->{workspace.showNetwork("jsoneditor");workspace.network.jsonEditor.openFile(file);},null));}catch(Exception ignored){}}
        }catch(Exception ignored){}
    }
    static boolean matches(String q,String... texts){if(q.isEmpty())return true;for(String text:texts)if(text!=null&&text.toLowerCase(Locale.ROOT).contains(q))return true;return false;}
    static String snippet(String value,String q){if(value==null)return "";int at=q.isEmpty()?0:value.toLowerCase(Locale.ROOT).indexOf(q);int start=Math.max(0,at-45),end=Math.min(value.length(),start+170);return (start>0?"…":"")+value.substring(start,end).replace('\n',' ').replace('\r',' ')+(end<value.length()?"…":"");}
    void openLog(Logs group,Record row){openLog(workspace,group.session,row);}
    static void openLog(LightWorkspace workspace,Desktop.Session session,Record row){
        if(session==null||session.closed){workspace.owner.globalMessage("该会话已关闭");return;}
        Component tab=null;
        for(int i=0;i<workspace.owner.tabs.getTabCount();i++){
            Component candidate=workspace.owner.tabs.getComponentAt(i);
            if(candidate==session||candidate instanceof Container&&SwingUtilities.isDescendingFrom(session,(Container)candidate)){tab=candidate;break;}
        }
        if(tab==null){workspace.owner.globalMessage("该会话已关闭");return;}
        workspace.openSession(tab);
        workspace.owner.activate(session);
        LogEditor editor=session.editor;
        for(LogEditor.Mark mark:editor.marks)if(mark.r==row){editor.stopFollowing();editor.text.setCaretPosition(Math.min(mark.body,editor.text.getDocument().getLength()));editor.text.moveCaretPosition(Math.max(mark.body,Math.min(mark.end-1,editor.text.getDocument().getLength())));editor.text.requestFocusInWindow();return;}
        JTextArea raw=new JTextArea(row.line(),18,90);raw.setEditable(false);raw.setLineWrap(true);raw.setWrapStyleWord(true);
        LogDetails.bindCopySelection(raw,value->LogDetails.copyLog(workspace.owner,ToolActivity.COPY_SELECTION,value));
        JOptionPane.showMessageDialog(workspace.owner.root,new JScrollPane(raw),"日志详情 · 当前筛选条件保持不变",JOptionPane.PLAIN_MESSAGE);
    }
}
