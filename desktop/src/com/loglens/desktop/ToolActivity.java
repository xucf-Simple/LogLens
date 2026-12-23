package com.loglens.desktop;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Bounded local activity, including log text the user explicitly copied. */
final class ToolActivity {
    static final String COPY_SELECTION="复制日志选区", COPY_BODY="复制日志正文", COPY_FULL="复制完整日志";
    static final String COPY_PROXY_LOG="复制代理诊断日志";
    private static final Set<String> LOG_COPIES=new HashSet<>(Arrays.asList(COPY_SELECTION,COPY_BODY,COPY_FULL,COPY_PROXY_LOG));
    private static final int MAX_COPY_CHARS=64*1024, MAX_HISTORY_CHARS=1024*1024;
    private static final Set<String> RESULTS = new HashSet<>(Arrays.asList("完成","失败","已取消","已触发"));
    private static final Set<String> EXTRA_PAGES = new HashSet<>(Arrays.asList(
        "logs","application","settings","connect","throttle","local","remote","breakpoints","compare","batch"));
    private static final Set<String> REASONS = new HashSet<>(Arrays.asList("请求超时","操作已取消","证书或 TLS 连接失败",
        "网络连接失败","执行失败，请在工具中查看详情","操作未完成，请在工具中查看详情"));
    static final Set<String> TOOL_CONTROLS = new HashSet<>(Arrays.asList(
        "应用上游 CA","检查手机接入","检查 iOS 日志连接","导出公开 CA 证书","显示本机地址",
        "编辑并重发","创建本地映射","创建远程映射","复制响应","导出","清空","删除规则","新增规则",
        "上移规则","下移规则","生成预览","导出摘要","导出对比","复制差异报告","导出回归报告",
        "刷新异常","定位来源","复制样本","开始新一轮","结束并检查漏报","导出结果","复制结果",
        "连接","断开","发送消息","清空帧列表","复制帧详情","刷新语言","交换语言","翻译设置",
        "复制译文","复制原文与译文","复制图片","保存 PNG…","复制链接","新增参数","删除参数",
        "美化","压缩","清除注释","校验","复制全文","JSON 工具","查找","换行","格式化","原始",
        "复制正文","保存完整响应","恢复响应区","新建标签","左右分屏","上下分屏","关闭分屏"));
    long revision;
    private final javax.swing.Timer saveTimer;
    final LightWorkspace workspace;
    final List<Map<String,Object>> records=new ArrayList<>();
    Consumer<String> clipboard=ApplicationBar::copy;

    ToolActivity(LightWorkspace workspace){
        this.workspace=workspace;
        saveTimer=new javax.swing.Timer(500,e->WorkspaceState.saveActivityAsync(workspace.owner));
        saveTimer.setRepeats(false);
    }

    void control(AbstractButton button,String page,String action){
        button.addActionListener(e->add(page,action,"已触发"));
    }

    void observeToolControls(Component component,Supplier<String> page){
        if(component instanceof AbstractButton){
            AbstractButton button=(AbstractButton)component;
            if(TOOL_CONTROLS.contains(button.getActionCommand())&&!Boolean.TRUE.equals(button.getClientProperty("activity.observed"))){
                button.putClientProperty("activity.observed",true);
                button.addActionListener(e->{
                    String text=button.getActionCommand();
                    if(TOOL_CONTROLS.contains(text))add(page.get(),text,"已触发");
                });
            }
        }
        if(component instanceof Container){
            Container container=(Container)component;
            if(component instanceof JComponent){
                JComponent widget=(JComponent)component;
                if(Boolean.TRUE.equals(widget.getClientProperty("activity.observed.children")))return;
                widget.putClientProperty("activity.observed.children",true);
            }
            for(Component child:container.getComponents())observeToolControls(child,page);
            container.addContainerListener(new ContainerAdapter(){
                @Override public void componentAdded(ContainerEvent e){observeToolControls(e.getChild(),page);}
            });
        }
    }

    void add(String page,String action,String result){
        add(page,action,result,result.equals("失败")?"操作未完成，请在工具中查看详情":"");
    }

    void failed(String page,String action,Throwable error){
        String text=Objects.toString(error,"").toLowerCase(Locale.ROOT);
        String reason=text.contains("timeout")||text.contains("超时")?"请求超时":
            text.contains("cancel")||text.contains("取消")?"操作已取消":
            text.contains("ssl")||text.contains("certificate")?"证书或 TLS 连接失败":
            text.contains("connect")||text.contains("连接")?"网络连接失败":"执行失败，请在工具中查看详情";
        add(page,action,reason.equals("操作已取消")?"已取消":"失败",reason);
    }

    void add(String page,String action,String result,String reason){
        append(WorkspaceState.map("time",System.currentTimeMillis(),"page",page,"action",action,"result",result,"reason",reason));
    }

    void application(String action,String result,String id,Path file,String sha256){
        Map<String,Object> row=WorkspaceState.map("time",System.currentTimeMillis(),"page","application",
            "action",action,"result",result,"packageId",id,"packagePath",file==null?"":file.toAbsolutePath().normalize().toString(),
            "sha256",sha256);
        append(row);
    }
    void applicationDetails(String action,String result,String id,String details){
        Map<String,Object> row=WorkspaceState.map("time",System.currentTimeMillis(),"page","application",
            "action",action,"result",result,"packageId",id,"operationDetails",details);
        append(row);
    }

    void details(String page,String action,String result,String details){
        Map<String,Object> row=WorkspaceState.map("time",System.currentTimeMillis(),"page",page,
            "action",action,"result",result,"reason",result.equals("失败")?"操作未完成，请在工具中查看详情":"",
            "operationDetails",details);
        append(row);
    }

    void logCopied(String action,String text){
        if(text.isEmpty())return;
        append(WorkspaceState.map("time",System.currentTimeMillis(),"page","logs","action",action,
            "result","完成","copiedLog",text));
    }

    private void append(Map<String,Object> row){
        if(!SwingUtilities.isEventDispatchThread()){
            SwingUtilities.invokeLater(()->append(row));
            return;
        }
        Map<String,Object> safe=validated(row);
        if(safe==null)return;
        records.add(safe);
        while(records.size()>300)records.remove(0);
        trimCopiedLogs();
        revision++;
        if(!workspace.owner.qa)saveTimer.restart();
    }

    static String safeReason(Object raw){
        String value=Objects.toString(raw,"");
        return REASONS.contains(value)?value:"";
    }

    static boolean validPage(String page){
        if(EXTRA_PAGES.contains(page))return true;
        for(String[] tool:LightWorkspace.TOOLS)if(tool[0].equals(page))return true;
        return false;
    }

    private static Map<String,Object> validated(Map<?,?> row){
        String page=Objects.toString(row.get("page"),""),action=Objects.toString(row.get("action"),"");
        String result=Objects.toString(row.get("result"),"");
        if(!validPage(page)||action.isEmpty()||action.length()>80||!(row.get("time") instanceof Number)||!RESULTS.contains(result))
            return null;
        Map<String,Object> safe=WorkspaceState.map("time",((Number)row.get("time")).longValue(),
            "page",page,"action",action,"result",result,"reason",safeReason(row.get("reason")));
        if("logs".equals(page)&&LOG_COPIES.contains(action)&&"完成".equals(result)&&row.get("copiedLog") instanceof String){
            String text=(String)row.get("copiedLog");
            if(!text.isEmpty()){
                int length=Math.min(text.length(),MAX_COPY_CHARS);
                if(length<text.length()&&Character.isHighSurrogate(text.charAt(length-1)))length--;
                safe.put("copiedLog",text.substring(0,length));
                if(length<text.length()||Boolean.TRUE.equals(row.get("copyExcerpt")))safe.put("copyExcerpt",true);
            }
        }
        if("application".equals(page)){
            String id=Objects.toString(row.get("packageId"),"");
            if(AppInfo.validId(id))safe.put("packageId",id);
            String file=Objects.toString(row.get("packagePath"),"");
            String sha=Objects.toString(row.get("sha256"),"");
            Path path=packagePath(file);
            if("安装测试包".equals(action)||"读取测试包".equals(action)){
                String name=path==null?Objects.toString(row.get("packageName"),""):path.getFileName().toString();
                if(name.length()<=255&&name.indexOf(47)<0&&name.indexOf(92)<0&&name.chars().noneMatch(Character::isISOControl)&&(name.toLowerCase(Locale.ROOT).endsWith(".apk")||name.toLowerCase(Locale.ROOT).endsWith(".ipa")))safe.put("packageName",name);
                if(path!=null&&sha.matches("[0-9a-f]{64}")){safe.put("packagePath",path.toString());safe.put("sha256",sha);}
            }
            String details=Objects.toString(row.get("operationDetails"),"");
            if(!details.isEmpty())safe.put("operationDetails",boundedText(details,MAX_COPY_CHARS));
        }else if(action.startsWith("AI ")&&row.get("operationDetails") instanceof String){
            String details=(String)row.get("operationDetails");
            if(!details.isEmpty())safe.put("operationDetails",boundedText(details,MAX_COPY_CHARS));
        }
        return safe;
    }

    private static String boundedText(String text,int max){
        if(text.length()<=max)return text;
        int len=max;
        if(Character.isHighSurrogate(text.charAt(len-1)))len--;
        return text.substring(0,len);
    }

    static Path packagePath(String text){
        if(text.isEmpty()||text.length()>4096)return null;
        try{
            Path path=Paths.get(text).normalize();
            String suffix=text.toLowerCase(Locale.ROOT);
            return path.isAbsolute()&&path.getFileName()!=null&&(suffix.endsWith(".apk")||suffix.endsWith(".ipa"))?path:null;
        }catch(InvalidPathException e){return null;}
    }

    List<Map<String,Object>> snapshot(){
        List<Map<String,Object>> out=new ArrayList<>();
        for(Map<String,Object> row:records)out.add(new LinkedHashMap<>(row));
        return out;
    }

    private void trimCopiedLogs(){
        int remaining=MAX_HISTORY_CHARS;
        ListIterator<Map<String,Object>> newest=records.listIterator(records.size());
        while(newest.hasPrevious()){
            Map<String,Object> item=newest.previous();
            int length=copiedLog(item).length()+operationDetails(item).length();
            if(length>remaining)newest.remove();
            else remaining-=length;
        }
    }

    void restore(Object raw){
        records.clear();
        if(raw instanceof List){
            for(Object value:(List<?>)raw){
                if(!(value instanceof Map))continue;
                Map<String,Object> row=validated((Map<?,?>)value);
                if(row!=null)records.add(row);
                if(records.size()>300)records.remove(0);
            }
        }
        trimCopiedLogs();
    }

    void watch(JLabel label,String page,String[][] patterns){
        label.addPropertyChangeListener("text",e->{
            String text=Objects.toString(e.getNewValue(),"");
            for(String[] match:patterns)if(text.startsWith(match[0])){add(page,match[1],match[2]);break;}
        });
    }

    void command(String page,String command,boolean ok){
        String action;
        switch(command){
            case "start":action="启动代理";page="connect";break;
            case "stop":action="停止代理";page="connect";break;
            case "configure":action="应用网络设置";break;
            case "cancel":action="取消请求";page="api";break;
            case "resolveBreakpoint":action="处理断点";page="breakpoints";break;
            case "compare":action="对比接口结果";page="compare";break;
            case "importCurl":action="解析 cURL";page="api";break;
            default:return;
        }
        add(page,action,ok?command.equals("cancel")?"已取消":"完成":"失败");
    }

    String summary(Map<String,Object> row){
        StringJoiner details=new StringJoiner(" · ");
        for(String key:Arrays.asList("packageId","packageName")){
            String value=Objects.toString(row.get(key),"");
            if(!value.isEmpty())details.add(value);
        }
        details.add(WorkspaceIndex.toolName(row.get("page").toString())).add(row.get("result").toString());
        String reason=safeReason(row.get("reason"));
        if(!reason.isEmpty())details.add(reason);
        return details.toString();
    }

    String context(Map<String,Object> row){
        return summary(row)+" · "+new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(((Number)row.get("time")).longValue()));
    }

    static String copiedLog(Map<String,Object> row){return Objects.toString(row.get("copiedLog"),"");}
    static boolean copyExcerpt(Map<String,Object> row){return Boolean.TRUE.equals(row.get("copyExcerpt"));}
    static String operationDetails(Map<String,Object> row){return Objects.toString(row.get("operationDetails"),"");}
    static boolean isBundleActivity(Map<String,Object> row){
        String action=Objects.toString(row.get("action"),"");
        String details=operationDetails(row);
        return action.contains("Bundle")||details.contains("当前安装的 APK 分包");
    }

    static String detailsPreview(Map<String,Object> row,String query){
        String details=operationDetails(row);
        if(details.isEmpty())return "";
        if(query!=null&&!query.isEmpty()&&details.toLowerCase(Locale.ROOT).contains(query)){
            return WorkspaceIndex.snippet(details,query);
        }
        String action=Objects.toString(row.get("action"),"");
        if(isBundleActivity(row)){
            ActivitySnapshotDialog.BundleSnapshot snap=ActivitySnapshotDialog.parseBundleReport(details);
            if(snap!=null){
                int total=snap.items.size();
                ActivitySnapshotDialog.BundleItem first=snap.items.get(0);
                String pkg=!snap.packageId.isEmpty()?snap.packageId:Objects.toString(row.get("packageId"),"");
                String head=(pkg.isEmpty()?"":pkg+" · ")+total+" 个分包（"+first.name+" "+first.sizeText
                    +(total>1?" 等":"")+"）· 点击查看快照与对比";
                return head;
            }
        }
        if(action.startsWith("AI ")){
            int marker=details.indexOf("=== AI ");
            int nl=marker>=0?details.indexOf('\n',marker):-1;
            String body=nl>=0?details.substring(nl+1).trim():details;
            return WorkspaceIndex.snippet(body,"");
        }
        return WorkspaceIndex.snippet(details,"");
    }

    void copyRecordedLog(Map<String,Object> row){
        String text=copiedLog(row);
        if(text.isEmpty())return;
        try{
            clipboard.accept(text);
            workspace.owner.globalMessage(copyExcerpt(row)?"已复制日志节选":"已再次复制日志");
        }catch(IllegalStateException|SecurityException e){workspace.owner.globalMessage("复制日志失败，请重试");}
    }
    void copyOperationDetails(Map<String,Object> row){
        String text=operationDetails(row);if(text.isEmpty())return;
        try{clipboard.accept(text);workspace.owner.globalMessage(isBundleActivity(row)?"已复制 Bundle 清单":"已复制结果快照");}
        catch(RuntimeException error){workspace.owner.globalMessage("复制操作详情失败，请重试");}
    }

    String packageId(Map<String,Object> row){return Objects.toString(row.get("packageId"),"");}
    boolean canReinstall(Map<String,Object> row){
        return "安装测试包".equals(row.get("action"))&&packagePath(Objects.toString(row.get("packagePath"),""))!=null;
    }

    void copyRecordedPackage(Map<String,Object> row){
        String id=packageId(row);
        if(!AppInfo.validId(id))return;
        try{
            clipboard.accept(id);
            workspace.owner.globalMessage("已复制包名："+id);
        }catch(RuntimeException e){workspace.owner.globalMessage("复制包名失败，请重试");}
    }

    void open(Map<String,Object> row){
        String page=Objects.toString(row.get("page"),"");
        if(!copiedLog(row).isEmpty())copyRecordedLog(row);
        else if(canReinstall(row)){
            workspace.showLogs();
            Desktop.Session session=workspace.owner.active;
            if(session==null||session.applications==null){
                workspace.owner.globalMessage("请先选择连接设备的日志会话");
                return;
            }
            session.applications.reinstallFromActivity(packagePath(row.get("packagePath").toString()),
                row.get("sha256").toString(),packageId(row));
        }else if("复制包名".equals(row.get("action"))&&!packageId(row).isEmpty())copyRecordedPackage(row);
        else if(!operationDetails(row).isEmpty())ActivitySnapshotDialog.show(workspace,row);
        else if("logs".equals(page)||"application".equals(page))workspace.showLogs();
        else if("settings".equals(page))workspace.owner.settings();
        else workspace.showNetwork(page);
    }
}
