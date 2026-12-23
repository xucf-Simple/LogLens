package com.loglens.desktop;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/** Passive metadata-only diagnosis. Unknown network/device causes stay unconfirmed. */
final class ProxyDiagnostics extends JPanel {
    final NetworkWorkspace n;
    final JTextArea summary=NetworkWorkspace.area(false),advice=NetworkWorkspace.area(false);
    final Rows rows=new Rows();final JTable table=new JTable(rows){public String getToolTipText(java.awt.event.MouseEvent e){int r=rowAtPoint(e.getPoint()),c=columnAtPoint(e.getPoint());return r<0||c<0?null:String.valueOf(getValueAt(r,c));}};
    final JCheckBox follow=new JCheckBox("跟随最新",true);
    final JButton clear=ToolLayout.action("清空日志",this::clear),copy=ToolLayout.action("复制日志",this::copyLog);
    final ArrayBlockingQueue<Map<String,Object>> incoming=new ArrayBlockingQueue<>(256);
    final AtomicLong dropped=new AtomicLong();
    final LinkedHashMap<String,Client> clients=new LinkedHashMap<>();
    boolean running,tls,certificate;volatile boolean disposed;String run="",host="",lastResponse="暂无已完成的 HTTP 响应",problem="",problemCode="",problemClient="";int port;
    static final class Client {
        boolean loopback,allowed,rejected,tlsOk,tlsFailed;
        final LinkedHashSet<String> tlsOkHosts=new LinkedHashSet<>();
        final LinkedHashSet<String> tlsFailedHosts=new LinkedHashSet<>();
        void recordOkHost(String host){if(!host.isEmpty()&&tlsOkHosts.size()<16)tlsOkHosts.add(host);}
        void recordFailedHost(String host){if(!host.isEmpty()&&tlsFailedHosts.size()<16)tlsFailedHosts.add(host);}
    }
    ProxyDiagnostics(NetworkWorkspace n){
        super(new BorderLayout(0,8));this.n=n;setOpaque(false);setName("proxy-diagnostics");
        for(JTextArea text:new JTextArea[]{summary,advice}){text.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,12));text.setMargin(new Insets(2,4,2,4));}
        summary.setRows(4);summary.setLineWrap(true);summary.setWrapStyleWord(true);summary.setOpaque(false);summary.setName("proxy-diagnostics-status");
        advice.setRows(3);advice.setLineWrap(true);advice.setWrapStyleWord(true);advice.setOpaque(false);advice.setForeground(new Color(150,93,22));advice.setName("proxy-diagnostics-advice");
        JPanel overview=new JPanel(new BorderLayout(0,5));overview.setOpaque(false);overview.add(summary);overview.add(advice,BorderLayout.SOUTH);add(overview,BorderLayout.NORTH);
        ToolLayout.styleTable(table);table.setName("proxy-diagnostics-events");table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setMinWidth(100);table.getColumnModel().getColumn(0).setMaxWidth(110);table.getColumnModel().getColumn(1).setMinWidth(50);table.getColumnModel().getColumn(1).setMaxWidth(65);table.getColumnModel().getColumn(2).setMinWidth(110);table.getColumnModel().getColumn(2).setMaxWidth(145);table.getColumnModel().getColumn(3).setPreferredWidth(400);
        add(ToolLayout.scrolling(table));add(ToolLayout.row(follow,copy,clear),BorderLayout.SOUTH);refresh();
    }
    private void copyLog(){LogDetails.copyLog(n.owner,ToolActivity.COPY_PROXY_LOG,text());}
    void receive(Map<String,Object> event){if(disposed)return;if(!incoming.offer(new LinkedHashMap<>(event))){incoming.poll();incoming.offer(new LinkedHashMap<>(event));dropped.incrementAndGet();}}
    void flush(){if(disposed)return;boolean changed=false;for(int i=0;i<128;i++){Map<String,Object> event=incoming.poll();if(event==null)break;accept(event);changed=true;}if(changed)refresh();}
    void changeRun(String value){if(!value.isEmpty()&&!value.equals(run)){run=value;clients.clear();lastResponse="暂无已完成的 HTTP 响应";problem="";problemCode="";problemClient="";}}
    void status(Map<String,Object> value){if(disposed)return;changeRun(str(value.get("diagnosticRun")));running=Boolean.TRUE.equals(value.get("running"));host=str(value.get("host"));port=value.get("port") instanceof Number?((Number)value.get("port")).intValue():0;tls=Boolean.TRUE.equals(value.get("tls"));certificate=!str(value.get("certificate")).isEmpty();refresh();}
    static String str(Object value){return value==null?"":value.toString();}
    static String safe(Object value){String s=str(value).replaceAll("[\\p{Cntrl}]"," ");return s.length()>160?s.substring(0,160)+"…":s;}
    Client client(String ip,Map<String,Object> e){Client c=clients.get(ip);if(c==null){c=new Client();clients.put(ip,c);while(clients.size()>64)clients.remove(clients.keySet().iterator().next());}c.loopback=Boolean.TRUE.equals(e.get("loopback"))||ip.startsWith("127.")||ip.equals("::1");return c;}
    static String hostTag(String target){return target.isEmpty()?"":" ["+target+"]";}
    static String describeTlsFailure(String reason,String alert){
        String code=alert.isEmpty()?"":"（"+alert+"）";
        switch(reason){
            case "cert_rejected":return "客户端拒绝调试证书"+code+" — App 未信任用户 CA 或开启了 SSL Pinning";
            case "eof":return "客户端在握手完成前主动断开"+code+" — 常见于 Android 7+ 未信任用户 CA、SSL Pinning 或连接取消";
            case "timeout":return "客户端 TLS 握手超时"+code+" — 手机未继续发送握手数据";
            case "protocol":return "TLS 协议版本或加密套件不兼容"+code;
            case "other":return alert.isEmpty()?"TLS 握手异常，具体原因待检查":"TLS 握手异常"+code;
            default:return "";
        }
    }
    static String joinHosts(Set<String> hosts){
        if(hosts.isEmpty())return "";
        StringBuilder sb=new StringBuilder();int n=0;
        for(String h:hosts){if(n>0)sb.append("、");sb.append(h);if(++n>=3)break;}
        if(hosts.size()>3)sb.append(" 等 ").append(hosts.size()).append(" 个域名");
        return sb.toString();
    }
    void accept(Map<String,Object> e){
        String code=str(e.get("code")),eventRun=str(e.get("run")),ip=safe(e.get("client"));
        String target=safe(e.get("target")),tlsReason=safe(e.get("tlsReason")),tlsAlert=safe(e.get("tlsAlert")),alpn=safe(e.get("alpn"));
        if(code.equals("PROXY_STARTED"))changeRun(eventRun);else if(!run.isEmpty()&&!eventRun.isEmpty()&&!eventRun.equals(run))return;
        Client c=ip.isEmpty()?null:client(ip,e);String level="信息",message;
        switch(code){
            case "PROXY_STARTED":running=true;host=safe(e.get("host"));port=e.get("port") instanceof Number?((Number)e.get("port")).intValue():0;tls=Boolean.TRUE.equals(e.get("tls"));message="代理已监听 "+host+":"+port;level="通过";break;
            case "PROXY_STOPPED":running=false;message="代理已停止；手机若仍设置此代理，请启动代理或恢复手机原设置";break;
            case "ENGINE_EXIT":running=false;problemCode=code;problem="网络组件已退出，请重新启动代理；反复退出时检查组件安装是否完整";problemClient="";message=problem;level="问题";Map<String,Object> stopped=new LinkedHashMap<>(n.proxyStatus);stopped.put("running",false);n.setProxyStatus(stopped);break;
            case "CLIENT_CONNECTED":message="连接已到达电脑"+(c!=null&&c.loopback?"（本机来源，不能证明手机接通）":"；接入权限待检查");break;
            case "CLIENT_ALLOWED":if(c!=null){c.allowed=true;c.rejected=false;}recover(ip,"CLIENT_REJECTED");message="此来源已通过客户端 IP 限制";level="通过";break;
            case "CLIENT_REJECTED":if(c!=null)c.rejected=true;message="连接被 IP 允许列表拒绝；当前允许："+safe(e.get("allowed"));fail(code,ip,"已收到 "+ip+" 的连接，但被允许列表拒绝。请核对并手动修改允许的手机 IP，停止后重新启动代理。当前允许："+safe(e.get("allowed")));level="问题";break;
            case "CLIENT_TLS_STARTED":message="客户端 TLS 握手开始"+hostTag(target)+"；尚未确认成功";break;
            case "CLIENT_TLS_OK":
                if(c!=null){c.tlsOk=true;c.recordOkHost(target);}
                if(c!=null&&c.tlsFailed&&problemCode.equals("CLIENT_TLS_FAILED")&&problemClient.equals(ip)){
                    String okList=joinHosts(c.tlsOkHosts),failList=joinHosts(c.tlsFailedHosts);
                    problem="该来源曾有 TLS 握手失败"+(failList.isEmpty()?"":"（"+failList+"）")+"，也观察到成功连接"+(okList.isEmpty()?"":"（"+okList+"）")+"；不能据此确认所有 App 已信任 CA，请单独验证目标 App。";
                }
                String proto=alpn.equals("h2")?"TLS / HTTP/2":alpn.equals("http/1.1")?"TLS / HTTP/1.1":"TLS";
                message="客户端 TLS 握手成功"+hostTag(target)+"（"+proto+"）；不代表所有 App 都信任证书";level="通过";break;
            case "CLIENT_TLS_FAILED":
                if(c!=null){c.tlsFailed=true;c.recordFailedHost(target);}
                String detail=describeTlsFailure(tlsReason,tlsAlert);
                message=detail.isEmpty()?"客户端 TLS 握手未完成"+hostTag(target)+"，具体原因待检查":"客户端 TLS 握手失败"+hostTag(target)+" · "+detail;
                String adviceText="客户端 "+ip+" 对"+(target.isEmpty()?"目标站点":" "+target)+" 的 TLS 握手未完成"+(detail.isEmpty()?"":"（"+detail+"）")+"。可检查 CA 信任、App 的证书策略或连接是否被取消；不能据此认定证书未安装。";
                fail(code,ip,adviceText);level="问题";break;
            case "CERTIFICATE_FAILED":message="代理未能生成目标调试证书"+hostTag(target);fail(code,ip,"本机调试证书生成失败，请检查数据目录权限和网络组件；这不是手机证书安装状态的证明。");level="问题";break;
            case "HTTP_REQUEST":message="收到有效的 "+safe(e.get("protocol"))+" 请求"+hostTag(target)+"（不记录路径、请求头或正文）";break;
            case "HTTP_RESPONSE":lastResponse="最近完成：HTTP "+safe(e.get("status"))+(target.isEmpty()?"":" ["+target+"]")+" · "+ip;recover(ip,"UPSTREAM_FAILED");recover(ip,"REQUEST_FAILED");message="此请求已完成代理转发"+hostTag(target)+"，HTTP 状态 "+safe(e.get("status"));level=e.get("status") instanceof Number&&((Number)e.get("status")).intValue()>=400?"信息":"通过";break;
            case "UPSTREAM_FAILED":
                String upDetail=describeTlsFailure(tlsReason,tlsAlert);
                message="代理连接上游目标失败"+hostTag(target)+(upDetail.isEmpty()?"，详见网络会话对应错误":" · "+upDetail);
                fail(code,ip,"客户端已到达代理，但目标请求"+hostTag(target)+"未完成。请查看网络会话中的连接、DNS 或响应错误；不能直接归因于手机 CA。");level="问题";break;
            case "REQUEST_FAILED":
                String reqDetail=describeTlsFailure(tlsReason,tlsAlert);
                message="连接已到达"+hostTag(target)+"，但未完成有效请求"+(reqDetail.isEmpty()?"；可能取消、超时或格式不受支持":" · "+reqDetail);
                fail(code,ip,message+"。请结合手机操作和网络会话进一步确认。");level="待确认";break;
            case "RULE_INTERRUPTED":message="断点操作或故障场景中止了请求，请检查当前规则";level="待确认";break;
            case "TUNNEL_STARTED":message="进入未解密的 HTTPS 隧道"+hostTag(target)+"；不能验证客户端对调试 CA 的信任";break;
            case "CERTIFICATE_SERVED":message="已提供公开 CA 下载；不代表设备已安装或信任";level="通过";break;
            case "GUIDE_SERVED":message="连接引导页已返回；只证明此来源可访问电脑监听";level="通过";break;
            default:return;
        }
        long when=e.get("time") instanceof Number?(long)(((Number)e.get("time")).doubleValue()*1000):System.currentTimeMillis();add(when,level,ip,message);
    }
    void fail(String code,String ip,String text){problemCode=code;problemClient=ip;problem=text;}
    void recover(String ip,String code){if(problemCode.equals(code)&&problemClient.equals(ip)){problem="";problemCode="";problemClient="";}}
    void operation(String action,String phase,Map<String,Object> args,Throwable error){
        if(disposed)return;String title=action.equals("start")?"启动代理":action.equals("stop")?"停止代理":action.equals("configure")?"应用网络配置":action.equals("status")?"刷新代理状态":action.equals("probe")?"检查手机接入":"";if(title.isEmpty())return;
        if(error==null){add(System.currentTimeMillis(),phase.equals("开始")?"信息":"通过","",title+"："+phase);}
        else{String raw=NetworkBridge.error(error).toLowerCase(Locale.ROOT),hint;
            if(raw.contains("already in use")||raw.contains("10048")||raw.contains("address in use"))hint="监听端口被占用，请更换端口或关闭占用此端口的程序";
            else if(raw.contains("10013")||raw.contains("permission denied")||raw.contains("access is denied"))hint="系统拒绝了此操作，请检查端口或数据目录权限；防火墙原因尚未确认";
            else if(raw.contains("局域网监听需要指定"))hint="局域网模式未填写允许的手机 IP，请先填写再启动";
            else hint=title+"未完成，请检查填写的参数和页面底部错误详情";
            fail("OPERATION_FAILED","",hint);add(System.currentTimeMillis(),"问题","",title+"失败："+hint);
        }refresh();
    }
    void note(String message){if(disposed)return;add(System.currentTimeMillis(),"信息","",message);refresh();}
    void probe(){n.call("probe",Collections.emptyMap(),this::probeResult);}
    void probeResult(Map<String,Object> value){
        Map<String,Object> status=new LinkedHashMap<>(n.proxyStatus);status.put("running",value.get("running"));status(status);
        Map<?,?> recent=value.get("recentClients") instanceof Map?(Map<?,?>)value.get("recentClients"):Collections.emptyMap();int i=0;
        for(Map.Entry<?,?> e:recent.entrySet()){if(i++>=64)break;if(!(e.getValue() instanceof Map))continue;String ip=safe(e.getKey());if(clients.containsKey(ip))continue;Map<?,?> v=(Map<?,?>)e.getValue();Map<String,Object> event=new LinkedHashMap<>();event.put("client",ip);event.put("code",Boolean.TRUE.equals(v.get("tlsVerified"))?"CLIENT_TLS_OK":"CLIENT_ALLOWED");accept(event);}
        note("接入检查完成；本机来源不等于手机接入，公开 CA 已生成不等于设备信任。");
    }
    void refresh(){
        int remote=0,local=0,verified=0,failed=0;
        LinkedHashSet<String> allOkHosts=new LinkedHashSet<>(),allFailHosts=new LinkedHashSet<>();
        for(Client c:clients.values()){if(c.loopback){local++;continue;}remote++;if(c.tlsOk)verified++;if(c.tlsFailed)failed++;allOkHosts.addAll(c.tlsOkHosts);allFailHosts.addAll(c.tlsFailedHosts);}
        String hostSummary="";
        if(!allFailHosts.isEmpty())hostSummary+="（失败域名："+joinHosts(allFailHosts)+(allOkHosts.isEmpty()?"":"；成功域名："+joinHosts(allOkHosts))+"）";
        else if(!allOkHosts.isEmpty())hostSummary+="（成功域名："+joinHosts(allOkHosts)+"）";
        summary.setText("监听："+(running?host+":"+port+(host.equals("127.0.0.1")?"（仅本机）":"（局域网）"):"未启动 / 已停止")+"\n接入："+(remote>0?(running?"最近观察到 ":"上次观察到 ")+remote+" 个局域网来源":local>0?"仅观察到本机来源，手机接入待确认":"尚未观察到局域网来源")+"\nHTTPS："+(!tls?"隧道模式，不检查客户端 CA 信任":failed>0?"观察到 "+failed+" 个来源曾握手失败；成功来源 "+verified+hostSummary:verified>0?verified+" 个局域网来源曾完成 TLS 握手"+hostSummary+"；其他 App 待验证":certificate?"本机 CA 已生成；设备信任待验证":"尚未确认本机 CA 生成状态")+"\n请求："+lastResponse);
        String hint=!problem.isEmpty()?problem:!running?"代理未运行。手机若仍使用此代理可能无法联网，请启动代理或恢复手机原代理设置。":remote==0?"尚未收到局域网客户端连接。请核对手机代理地址、端口、网络可达性和防火墙；当前无法确定是哪一项阻断。":host.equals("127.0.0.1")?"当前仅监听本机；手机需要使用可达的局域网监听。":"已观察到客户端接入；只有对应连接的结果可确认，其他 App 和证书信任仍需分别验证。";
        advice.setText(hint+(dropped.get()>0?"（界面繁忙，部分事件未显示："+dropped.get()+"）":""));summary.setCaretPosition(0);advice.setCaretPosition(0);
        if(follow.isSelected()&&table.getSelectedRow()<0&&rows.getRowCount()>0)table.scrollRectToVisible(table.getCellRect(rows.getRowCount()-1,0,true));
    }
    void add(long when,String level,String client,String message){rows.add(new String[]{new SimpleDateFormat("HH:mm:ss.SSS").format(new Date(when)),level,safe(client),message.length()>600?message.substring(0,600)+"…":message});}
    void clear(){rows.clear();}String text(){StringBuilder s=new StringBuilder();for(String[] row:rows.values)s.append(String.join("\t",row)).append('\n');return s.toString();}
    void close(){disposed=true;incoming.clear();}
    static final class Rows extends AbstractTableModel {
        final java.util.List<String[]> values=new ArrayList<>();
        public int getRowCount(){return values.size();}public int getColumnCount(){return 4;}public String getColumnName(int c){return new String[]{"时间","结果","客户端 IP","操作 / 连接事件"}[c];}public Object getValueAt(int r,int c){return values.get(r)[c];}
        void add(String[] value){if(values.size()==300){values.remove(0);fireTableRowsDeleted(0,0);}values.add(value);fireTableRowsInserted(values.size()-1,values.size()-1);}void clear(){int size=values.size();values.clear();if(size>0)fireTableRowsDeleted(0,size-1);}
    }
}
