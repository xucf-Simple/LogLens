package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.util.*;
import static com.loglens.desktop.NetworkWorkspace.area;
import static com.loglens.desktop.ToolLayout.*;

/** Native views reuse NetworkWorkspace controls and actions, without a second network engine. */
final class NetworkToolPages {
    static void editor(NetworkWorkspace.RuleEditor e){
        e.setOpaque(false);e.setBorder(null);e.responseHeaders.setRows(4);
        java.util.List<Component> cs=new ArrayList<>();
        cs.add(field("规则名称",e.name));cs.add(group(field("请求方法",e.method),field("客户端 IP（* 全部）",e.scope)));cs.add(field("匹配完整 URL（支持 *）",e.pattern));cs.add(row(e.enabled,e.query));
        if(e.kind.equals("local")){cs.add(field("替换为本地文件 / 目录",e.owner().rowFile(e.file,true)));cs.add(field("响应状态码",e.code));cs.add(e.missingError);cs.add(field("响应头，每行 名称: 值",edit(e.responseHeaders,5)));}
        else {cs.add(field("转发目标 URL（尾部 * 保留匹配后缀）",e.target));cs.add(e.preserve);cs.add(e.credentials);cs.add(note("跨域凭据默认移除，请按测试目标核对。"));}
        e.add(form(cs.toArray(new Component[0])));e.add(footer(primary("保存并应用",e::commit),action("上移规则",()->e.move(-1)),action("下移规则",()->e.move(1))),BorderLayout.SOUTH);
    }
    static JPanel rules(NetworkWorkspace n,NetworkWorkspace.RuleEditor e,JList<String> list){
        list.setFixedCellHeight(42);list.setFont(new Font("Microsoft YaHei UI",0,13));list.setSelectionBackground(new Color(231,239,255));list.addListSelectionListener(ev->{if(!ev.getValueIsAdjusting()){int at=n.ruleIndex(e.kind,list.getSelectedIndex());if(at>=0)e.edit(at);}});
        JPanel rules=card("规则与优先级",scrolling(list),footer(action("新增规则",()->e.edit(-1)),action("删除",()->{int at=e.index;if(at>=0&&JOptionPane.showConfirmDialog(n.owner.frame,"删除此规则？","确认删除",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION){n.rules.remove(at);e.index=-1;n.refreshLists();n.apply();}}),action("导入",n::importRules),action("导出",n::exportRules)));
        JTextArea preview=area(false);preview.setText("尚未配置");
        Runnable refresh=()->preview.setText("配置预览（尚未代表已应用）\n\n匹配 URL\n"+e.pattern.getText()+"\n\n方法："+e.method.getSelectedItem()+"\n客户端："+e.scope.getText()+"\n\n"+(e.kind.equals("local")?"本机文件 / 目录\n"+e.file.getText()+"\n\n状态码："+e.code.getValue()+"\n缺失策略："+(e.missingError.isSelected()?"返回错误":"回源并标记"):"目标 URL\n"+e.target.getText()+"\n\n查询参数："+(e.preserve.isSelected()?"保留":"不保留")+"\n跨域凭据："+(e.credentials.isSelected()?"允许传递":"移除 Authorization / Cookie")));
        watch(refresh,e.pattern,e.method,e.scope,e.file,e.target,e.code,e.missingError,e.preserve,e.credentials);
        JPanel check=card("匹配与替换预览",form(field("测试 URL（仅预览）",e.testUrl),primary("测试匹配",e::test),wrap(e.matchResult),edit(preview,16),note("测试只判断 URL；方法、客户端按规则配置。预览不会发送请求。")),null);
        JComponent editor=heroCard("规则配置",e,null);
        return page(e.kind,new Auxiliary(columns(rules,editor,.28),check,"匹配与替换预览"),null);
    }
    static JPanel throttleQuickPresets(NetworkWorkspace n){return ThrottleProfiles.quick(n);}
    static JPanel throttle(NetworkWorkspace n){
        JPanel preset=row(action("慢速网络",()->n.preset(512,128,400)),action("高延迟",()->n.preset(4096,1024,1200)),action("不限速",()->{n.preset(0,0,0);n.throttleEnabled.setSelected(false);n.apply();}));
        JComponent config=form(n.throttleEnabled,throttleQuickPresets(n),ThrottleProfiles.more(n),preset,group(field("下载带宽 kbps",n.down),field("上传带宽 kbps",n.up)),group(field("额外往返延迟 ms",n.latency),field("抖动 ±ms",n.jitter)),field("作用域名（* 通配）",n.throttleHost),field("客户端 IP（* 全部）",n.throttleClient),n.shared,note("0 kbps 为不限速。限速只作用于经过代理且命中范围的流量。"));
        JTextArea summary=area(false);watch(()->summary.setText("待应用的网络条件\n\n"+(n.throttleEnabled.isSelected()?"启用弱网":"弱网关闭")+"\n\n下载："+n.down.getValue()+" kbps\n上传："+n.up.getValue()+" kbps\n额外往返延迟："+n.latency.getValue()+" ms\n延迟抖动：±"+n.jitter.getValue()+" ms\n\n域名："+n.throttleHost.getText()+"\n客户端："+n.throttleClient.getText()+"\n带宽方式："+(n.shared.isSelected()?"同客户端共享":"请求独立")+"\n\n以上为编辑中的配置。点击应用后，以底部操作结果为准。"),n.throttleEnabled,n.down,n.up,n.latency,n.jitter,n.throttleHost,n.throttleClient,n.shared);
        JPanel right=card("网络条件与生效范围",form(edit(summary,18),note("流量 → 代理匹配 → 限速 / 延迟 → 测试服务<br>仅表示作用范围，不是实时流量测量图。"),note("不模拟整机 TCP 丢包、MTU 或蜂窝切换；超时与断连使用故障场景。"),action("故障场景：超时 / 错误 / 断连",()->n.showPage("scenarios"))),null);
        JPanel left=heroCard("网络限速配置",config,footer(primary("应用弱网设置",n::apply),action("恢复不限速",()->{n.throttleEnabled.setSelected(false);n.apply();})));
        return page("throttle",columns(left,right,.60),null);
    }
    static JPanel connection(NetworkWorkspace n){
        n.allowed.putClientProperty("JTextField.placeholderText","如 192.168.1.20；本机始终允许");
        n.start.addActionListener(e->{n.start.setEnabled(false);n.call("configure",WorkspaceState.map("config",n.config()),v->n.call("start",WorkspaceState.map("host",n.bind.getSelectedIndex()==0?"127.0.0.1":"0.0.0.0","port",n.port.getValue(),"tls",n.decrypt.isSelected(),"allowed",n.allowed.getText().trim()),n::setProxyStatus));});n.stop.addActionListener(e->n.call("stop",Collections.emptyMap(),n::setProxyStatus));primary(n.start);
        JPanel banner=new JPanel(new BorderLayout(12,0));
        banner.setOpaque(true);
        banner.setBackground(AppTheme.current().dark?Desktop.PANEL:new Color(0xF5,0xF8,0xFF));
        banner.setBorder(BorderFactory.createCompoundBorder(new CardBorder(),BorderFactory.createEmptyBorder(8,14,8,14)));
        n.connection.setFont(new Font("Microsoft YaHei UI",Font.BOLD,13));
        banner.add(n.connection,BorderLayout.CENTER);
        JPanel bannerActions=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0));
        bannerActions.setOpaque(false);
        bannerActions.add(n.start);bannerActions.add(n.stop);bannerActions.add(action("刷新状态",()->n.call("status",Collections.emptyMap(),n::setProxyStatus)));
        banner.add(bannerActions,BorderLayout.EAST);

        JPanel config=card("电脑代理配置",form(field("监听范围",n.bind),field("监听端口",n.port),field("允许的局域网客户端 IP",n.allowed),n.decrypt,field("上游服务器 CA（可选 PEM）",n.rowFile(n.upstreamCA,false)),action("应用上游 CA",n::apply),note("留空使用系统信任。启动后监听配置锁定，修改前请停止代理。")),null);
        JTextArea guide=area(false);guide.setText("手机接入步骤\n\n1. 手机与电脑处于同一可互通 Wi-Fi。电脑选择局域网，填写允许的手机 IP，启动代理。\n\n2. 点击显示本机地址。手机 Wi-Fi 代理填写电脑局域网 IP 和端口，不能填 0.0.0.0。\n\n3. 需要 HTTPS 时导出公开 CA 并安装。iOS 需开启完全信任；Android 自有测试 App 需信任调试 CA。\n\n4. 手机发请求后检查手机接入，再去网络会话查看。ADB 已连接不代表代理已连通。\n\n5. 使用完恢复手机原代理。客户端不会自动修改系统代理、防火墙或设备证书。\n\n协议：HTTP/1.1、HTTP/2、WebSocket；HTTPS 解密受设备信任策略影响。证书固定、忽略代理、自定义 TLS、QUIC / HTTP/3 不保证可抓。\n\niOS 系统日志与网络代理独立，不要求使用同一种连接方式。");
        JPanel actualBody=new JPanel(new BorderLayout(0,8));actualBody.setOpaque(false);actualBody.setBorder(BorderFactory.createEmptyBorder(8,14,8,14));actualBody.add(row(action("显示本机地址",n::localAddresses),action("导出公开 CA 证书",n::exportCertificate),action("检查手机接入",n.lab::probePhone),action("检查 iOS 日志连接",n.lab::probeIos)),BorderLayout.NORTH);actualBody.add(n.diagnostics);
        JPanel actual=heroCard("实时诊断与手机接入检查",actualBody,footer(action("手机接入说明",()->{JScrollPane help=scrolling(guide);help.setPreferredSize(new Dimension(650,430));JOptionPane.showMessageDialog(n.owner.frame,help,"手机接入说明",JOptionPane.INFORMATION_MESSAGE);})));
        config.setMinimumSize(new Dimension(180,100));
        return page("connect",columns(config,actual,.36,.22),banner);
    }
    static JPanel api(NetworkWorkspace n){
        n.api=new ApiWorkbench(n);return n.api;
    }
}
