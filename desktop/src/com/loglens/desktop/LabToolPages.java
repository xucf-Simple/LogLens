package com.loglens.desktop;
import javax.swing.*;import java.awt.*;import java.util.*;
import com.loglens.core.Json;
import static com.loglens.desktop.ToolLayout.*;
import static com.loglens.desktop.NetworkWorkspace.area;
import static com.loglens.desktop.NetworkWorkspace.copy;
import static com.loglens.desktop.LabWorkspace.selected;
import static com.loglens.desktop.LabWorkspace.table;

/** Tool presentation only: existing analysis, breakpoint, batch and socket actions are reused. */
final class LabToolPages {
    static JPanel issues(LabWorkspace l){
        l.issueTable.getSelectionModel().addListSelectionListener(e->{Map<String,Object> v=selected(l.issueTable,l.issueRows);if(v!=null){Object samples=v.get("samples");l.issueDetail.setText(v.get("kind")+" · "+v.get("title")+"\n次数："+v.get("count")+"\n\n"+(samples instanceof java.util.List?String.join("\n\n",(java.util.List<String>)samples):Objects.toString(samples,"")));l.issueDetail.setCaretPosition(0);}});
        JLabel count=label("缓存中 0 类异常",14,true);l.issueRows.addTableModelListener(e->count.setText("缓存中 "+l.issueRows.getRowCount()+" 类异常"));styleTable(l.issueTable);
        ButtonGroup kindGroup=new ButtonGroup();
        JToggleButton fAll=issueFilterChip(l,"全部","");JToggleButton fLog=issueFilterChip(l,"错误日志","错误日志");JToggleButton fApi=issueFilterChip(l,"接口失败","接口失败");JToggleButton fSlow=issueFilterChip(l,"慢请求","慢请求");
        for(JToggleButton b:new JToggleButton[]{fAll,fLog,fApi,fSlow})kindGroup.add(b);
        fAll.setSelected(true);
        JComponent top=row(count,fAll,fLog,fApi,fSlow,l.issueLive,label("慢请求阈值 ms",12,false),l.slow,action("刷新异常",l::scanIssues));
        JPanel list=heroCard("异常列表",scrolling(l.issueTable),footer(note("当前日志与网络缓存 · 同类合并 · 故障模拟单独标记")));
        JPanel detail=heroCard("样本与来源",scrolling(l.issueDetail),footer(
            primary("定位来源",l::locateIssue),
            action("AI 解析异常",l::diagnoseIssue),
            action("加载混淆映射",l::loadMappingForIssue),
            action("复制样本",()->copy(l.issueDetail.getText())),
            action("导出摘要",()->l.export("异常摘要.json",LabWorkspace.summaries(l.issueRows.values)))));
        return page("exceptions",columns(list,detail,.48),top);
    }
    private static JToggleButton issueFilterChip(LabWorkspace l,String text,String kind){
        JToggleButton b=new JToggleButton(text);
        b.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,12));
        b.setMargin(new Insets(2,8,2,8));b.setFocusable(false);
        b.putClientProperty("FlatLaf.style","background: #FFFFFF; foreground: #475569; borderColor: #DCE3EC; arc: 12; selectedBackground: #EAF1FF; selectedForeground: #255CF4");
        b.addActionListener(e->{
            javax.swing.table.TableRowSorter<?> sorter=(javax.swing.table.TableRowSorter<?>)l.issueTable.getRowSorter();
            if(sorter!=null){
                sorter.setRowFilter(kind.isEmpty()?null:RowFilter.regexFilter("^"+java.util.regex.Pattern.quote(kind)+"$",0));
                if(l.issueTable.getRowCount()>0&&l.issueTable.getSelectedRow()<0)l.issueTable.setRowSelectionInterval(0,0);
            }
        });
        return b;
    }
    static JPanel scenarios(LabWorkspace l){
        JComponent presets=row(action("服务端错误",()->l.scenarioPreset(0,500,"{\"code\":500,\"message\":\"模拟服务异常\"}")),action("空数据",()->l.scenarioPreset(0,200,"{\"code\":0,\"data\":[]}")),action("非法 JSON",()->l.scenarioPreset(0,200,"{invalid json")),action("超时",()->l.scenarioPreset(1,200,"")),action("间歇失败",()->{l.scenarioPreset(0,503,"{\"message\":\"间歇失败\"}");l.scenarioEvery.setValue(2);}));
        JPanel config=heroCard("故障配置",form(l.scenarioEnabled,presets,field("场景名称",l.scenarioName),field("故障方式",l.scenarioMode),field("完整 URL 范围（* 通配）",l.scenarioPattern),field("客户端 IP（* 全部）",l.scenarioClient),group(field("每 N 次命中触发一次",l.scenarioEvery),field("响应前延迟 ms",l.scenarioDelay)),group(field("模拟状态码",l.scenarioStatus),field("断开前正文 字节",l.scenarioAfter)),field("模拟响应正文",edit(l.scenarioBody,9))),footer(primary("应用故障场景",()->{l.scenarioEnabled.setSelected(true);l.n.apply();}),action("恢复正常",()->{l.scenarioEnabled.setSelected(false);l.n.apply();})));
        JTextArea preview=area(false);watch(()->preview.setText("编辑中的场景（应用后生效）\n\n"+l.scenarioName.getText()+"\n"+l.scenarioMode.getSelectedItem()+"\n\nURL："+l.scenarioPattern.getText()+"\n客户端："+l.scenarioClient.getText()+"\n\n每 "+l.scenarioEvery.getValue()+" 次命中触发一次\n额外延迟："+l.scenarioDelay.getValue()+" ms\n响应状态："+l.scenarioStatus.getValue()+"\n断开前正文："+l.scenarioAfter.getValue()+" 字节\n\n只有当前故障方式对应的参数生效。恢复正常关闭场景，重启后默认关闭。"),l.scenarioName,l.scenarioMode,l.scenarioPattern,l.scenarioClient,l.scenarioEvery,l.scenarioDelay,l.scenarioStatus,l.scenarioAfter);
        JPanel scope=card("作用范围与触发方式",form(edit(preview,20),note("请求 → 经过代理 → 范围命中 → 按次数触发故障<br>这是配置示意，不是已执行的测试结果。"),note("故障记录会单独标记；带宽限速请使用弱网模拟。"),action("打开弱网模拟",()->l.n.showPage("throttle"))),null);
        return page("scenarios",columns(config,scope,.58),null);
    }
    static JPanel breakpoints(LabWorkspace l){
        l.pendingList.setFixedCellHeight(36);l.pendingList.addListSelectionListener(e->{if(!e.getValueIsAdjusting())l.selectBreakpoint();});
        l.breakpointFormat.addActionListener(e->{Map<String,Object> p=l.pending.get(l.pendingId);if(p!=null)l.breakpointBody.setText(Objects.toString(p.get(l.breakpointFormat.getSelectedIndex()==0?"body":"bodyBase64"),""));});
        JPanel rules=new JPanel(new BorderLayout(0,8));rules.setOpaque(true);rules.setBackground(AppTheme.current().dark?Desktop.PANEL:Color.WHITE);rules.setBorder(BorderFactory.createCompoundBorder(new CardBorder(),BorderFactory.createEmptyBorder(10,14,10,14)));rules.add(row(l.requestBreak,l.responseBreak,label("超时自动放行 秒",12,false),l.breakpointTimeout,primary("应用断点规则",l.n::apply),action("关闭并放行等待项",()->{l.requestBreak.setSelected(false);l.responseBreak.setSelected(false);l.n.apply();})),BorderLayout.NORTH);rules.add(group(field("完整 URL 范围（* 通配）",l.breakpointPattern),field("客户端 IP（* 全部）",l.breakpointClient)));
        JPanel queue=card("等待队列",scrolling(l.pendingList),footer(note("最多 32 条 · 到期自动原样放行")));
        JPanel editor=heroCard("断点编辑器",form(l.breakpointInfo,field("请求地址（仅请求阶段可改）",l.breakpointURL),group(field("响应状态码",l.breakpointStatus),field("正文编码",l.breakpointFormat)),field("头字段，每行 名称: 值",edit(l.breakpointHeaders,5)),field("正文",edit(l.breakpointBody,12)),note("方法保持原样；正文超过 1MiB 自动跳过编辑并流式转发。")),footer(action("拒绝并断开",()->l.resolvePoint("reject")),action("原样放行",()->l.resolvePoint("pass")),primary("修改并放行",()->l.resolvePoint("replace"))));
        return page("breakpoints",columns(queue,editor,.28),rules);
    }
    static JPanel compare(LabWorkspace l){
        JTable t=table(l.compareRows);styleTable(t);JTextArea change=area(false),before=area(false),after=area(false);
        t.getSelectionModel().addListSelectionListener(e->{Map<String,Object> v=selected(t,l.compareRows);if(v!=null){change.setText(NetworkWorkspace.pretty(Json.write(v)));change.setCaretPosition(0);}});
        Runnable previews=()->{int a=l.compareLeft.getSelectedIndex(),b=l.compareRight.getSelectedIndex();before.setText(a>=0&&a<l.compareValues.size()?Objects.toString(l.compareValues.get(a).get("responseBody"),Objects.toString(l.compareValues.get(a).get("body"),"")):"");after.setText(b>=0&&b<l.compareValues.size()?Objects.toString(l.compareValues.get(b).get("responseBody"),Objects.toString(l.compareValues.get(b).get("body"),"")):"");before.setCaretPosition(0);after.setCaretPosition(0);};watch(previews,l.compareLeft,l.compareRight);
        JPanel config=card("选择结果与忽略项",form(field("基准结果",l.compareLeft),field("对比结果",l.compareRight),field("忽略 JSON 路径（逗号分隔，支持 *）",l.ignoredPaths),action("刷新可选结果",l::refreshComparisons),note("结果来自网络缓存及手动接口请求。切换来源后需重新开始对比。正文最多 64KiB，最多 2000 处差异。")),footer(primary("开始对比",l::compareNow),action("导出对比",()->l.export("接口结果对比.json",l.compareRows.values))));
        JComponent details=tabs(new String[]{"选中差异","基准正文预览","对比正文预览"},scrolling(change),scrolling(before),scrolling(after));
        JPanel right=heroCard("差异结果",vertical(scrolling(t),details,.55),footer(l.compareInfo));return page("compare",columns(config,right,.32),null);
    }
    static JPanel batch(LabWorkspace l){
        l.batchList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);l.batchList.setFixedCellHeight(34);l.batchTable.getSelectionModel().addListSelectionListener(e->{Map<String,Object> v=selected(l.batchTable,l.batchRows);if(v!=null){l.batchDetail.setText(NetworkWorkspace.pretty(Json.write(v)));l.batchDetail.setCaretPosition(0);}});styleTable(l.batchTable);primary(l.batchRun);
        JScrollPane selected=scrolling(l.batchList);selected.setPreferredSize(new Dimension(260,160));
        JPanel config=card("执行计划",form(note("选中集合请求，按列表顺序执行；Ctrl 可多选。"),selected,row(action("刷新集合",l::refreshBatch),action("上移",()->l.moveBatch(-1)),action("下移",()->l.moveBatch(1))),group(field("轮数",l.batchIterations),field("间隔 秒",l.batchInterval)),field("单次超时 秒",l.batchTimeout),l.batchStop,field("断言，每行一条",edit(l.batchAssertions,5)),note("status=200 / duration&lt;=2000<br>exists:data.id / json:code=0"),field("本次环境变量 key=value",edit(l.batchVariables,4)),field("提取变量：变量名=JSON路径",edit(l.batchExtract,4))),footer(l.batchRun,l.batchCancel));
        JLabel count=label("已收到 0 次请求结果",13,false);l.batchRows.addTableModelListener(e->count.setText("已收到 "+l.batchRows.getRowCount()+" 次请求结果"));
        JPanel result=heroCard("执行结果与详情",vertical(scrolling(l.batchTable),scrolling(l.batchDetail),.6),footer(count,action("导出回归报告",()->l.export("接口回归报告.json",l.batchReport.isEmpty()?WorkspaceState.map("running",!l.batchCall.isEmpty(),"results",new ArrayList<>(l.batchRows.values)):l.batchReport))));return page("batch",columns(config,result,.36),null);
    }
    static JPanel websocket(LabWorkspace l){
        l.wsJsonEditor=new ApiJsonEditor(l.wsPayloadText,false,ApiJsonEditor.defaults(),"WebSocket 帧载荷");
        l.wsJsonEditor.setName("ws-frame-json-editor");
        l.wsJsonEditor.setWrap(true);
        l.wsTable.getSelectionModel().addListSelectionListener(e->{
            Map<String,Object> v=selected(l.wsTable,l.wsRows);
            if(v==null)return;
            String fullJson=NetworkWorkspace.pretty(Json.write(v));
            l.wsDetail.setText(fullJson);
            l.wsDetail.setCaretPosition(0);
            String payload=Objects.toString(v.get("data"),"");
            LogJsonExtractor.Result extracted=LogJsonExtractor.extract(payload);
            if(extracted.hasJson()){
                l.wsPayloadText.setText(extracted.segments.get(0).raw);
                l.wsJsonEditor.setJson(true);
                l.wsJsonEditor.mode(true);
            }else if(!payload.isEmpty()){
                l.wsPayloadText.setText(payload);
                l.wsJsonEditor.setJson(false);
                l.wsJsonEditor.mode(false);
            }else{
                l.wsPayloadText.setText(fullJson);
                l.wsJsonEditor.setJson(true);
                l.wsJsonEditor.mode(true);
            }
        });
        styleTable(l.wsTable);

        // Collapsible top connection bar (replaces 31% permanent left column)
        JPanel connectBar=new JPanel(new BorderLayout(0,8));
        connectBar.setBackground(Color.WHITE);
        connectBar.setBorder(BorderFactory.createCompoundBorder(new CardBorder(),BorderFactory.createEmptyBorder(10,12,10,12)));
        JPanel primaryRow=new JPanel(new BorderLayout(8,0));
        primaryRow.setOpaque(false);
        l.wsURL.setFont(new Font(Font.MONOSPACED,Font.PLAIN,13));
        l.wsURL.putClientProperty("JTextField.placeholderText","ws:// 或 wss:// 地址");
        primaryRow.add(l.wsURL,BorderLayout.CENTER);
        JButton advToggle=action("高级配置",()->{});
        advToggle.setIcon(new StudioIcon("chevron"));
        advToggle.setHorizontalTextPosition(SwingConstants.LEADING);
        JButton connectBtn=primary("连接",l::connectWebSocket);
        JButton disconnectBtn=action("断开",()->{if(!l.wsConnection.isEmpty())l.n.call("wsClose",WorkspaceState.map("connection",l.wsConnection),v->{l.wsConnection="";l.wsInfo.setText("已断开");});});
        JPanel primaryActions=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0));
        primaryActions.setOpaque(false);
        l.wsProxy.setOpaque(false);
        primaryActions.add(l.wsProxy);primaryActions.add(advToggle);primaryActions.add(connectBtn);primaryActions.add(disconnectBtn);
        primaryRow.add(primaryActions,BorderLayout.EAST);
        connectBar.add(primaryRow,BorderLayout.NORTH);

        JPanel advPanel=new JPanel(new BorderLayout(12,8));
        advPanel.setOpaque(false);
        advPanel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1,0,0,0,LINE),BorderFactory.createEmptyBorder(8,0,0,0)));
        JComponent advLeft=group(field("子协议（逗号分隔）",l.wsProtocols),field("自定义服务端 CA（可选）",l.n.rowFile(l.wsCA,false)));
        advPanel.add(advLeft,BorderLayout.NORTH);
        advPanel.add(field("握手头，每行 名称: 值",edit(l.wsHeaders,3)),BorderLayout.CENTER);
        advPanel.add(note("帧记录也包含由代理捕获的连接，请根据连接字段区分。"),BorderLayout.SOUTH);
        advPanel.setVisible(false);
        advToggle.addActionListener(e->{
            boolean next=!advPanel.isVisible();
            advPanel.setVisible(next);
            advToggle.setText(next?"收起配置":"高级配置");
            connectBar.revalidate();
            if(connectBar.getParent()!=null)connectBar.getParent().revalidate();
        });
        connectBar.add(advPanel,BorderLayout.CENTER);

        // Direction & search filter above frames table
        JTextField wsFilter=new JTextField();
        ButtonGroup dirGroup=new ButtonGroup();
        String[] activeDir={""};
        Runnable applyWsFilter=()->{
            javax.swing.table.TableRowSorter<?> sorter=(javax.swing.table.TableRowSorter<?>)l.wsTable.getRowSorter();
            if(sorter==null)return;
            String q=wsFilter.getText().trim();
            String dir=activeDir[0];
            if(q.isEmpty()&&dir.isEmpty()){sorter.setRowFilter(null);return;}
            java.util.regex.Pattern p=q.isEmpty()?null:java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(q),java.util.regex.Pattern.CASE_INSENSITIVE|java.util.regex.Pattern.UNICODE_CASE);
            sorter.setRowFilter(new RowFilter<Object,Integer>(){
                @Override public boolean include(Entry<?,? extends Integer> entry){
                    int idx=entry.getIdentifier();
                    if(idx<0||idx>=l.wsRows.values.size())return false;
                    Map<String,Object> row=l.wsRows.values.get(idx);
                    if(!dir.isEmpty()&&!dir.equals(Objects.toString(row.get("direction"),"")))return false;
                    if(p!=null){
                        String hay=Objects.toString(row.get("data"),"")+" "+Objects.toString(row.get("connection"),"")+" "+Objects.toString(row.get("kind"),"");
                        return p.matcher(hay).find();
                    }
                    return true;
                }
            });
        };
        Desktop.changed(wsFilter,applyWsFilter);
        JPanel wsFilterChips=new JPanel(new FlowLayout(FlowLayout.LEFT,5,0));
        wsFilterChips.setOpaque(false);
        for(String[] opt:new String[][]{{"全部",""},{"发送","发送"},{"接收","接收"}}){
            JToggleButton chip=new JToggleButton(opt[0]);
            chip.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,12));
            chip.setMargin(new Insets(2,8,2,8));chip.setFocusable(false);
            chip.putClientProperty("FlatLaf.style","background: #FFFFFF; foreground: #475569; borderColor: #DCE3EC; arc: 12; selectedBackground: #EAF1FF; selectedForeground: #255CF4");
            chip.addActionListener(e->{activeDir[0]=opt[1];applyWsFilter.run();});
            dirGroup.add(chip);wsFilterChips.add(chip);
            if(opt[1].isEmpty())chip.setSelected(true);
        }
        JPanel wsFilterRow=new JPanel(new BorderLayout(8,0));
        wsFilterRow.setOpaque(false);
        wsFilterRow.setBorder(BorderFactory.createEmptyBorder(6,10,6,10));
        wsFilterRow.add(wsFilterChips,BorderLayout.WEST);
        wsFilterRow.add(SearchSurface.filter(wsFilter,"筛选帧载荷、连接或类型"),BorderLayout.CENTER);
        JPanel tableBody=new JPanel(new BorderLayout());
        tableBody.setOpaque(false);
        tableBody.add(wsFilterRow,BorderLayout.NORTH);
        tableBody.add(scrolling(l.wsTable),BorderLayout.CENTER);
        JPanel tableCard=heroCard("消息帧",tableBody,footer(l.wsInfo,action("清空帧列表",()->l.wsRows.set(Collections.emptyList()))));

        JTabbedPane frameTabs=new JTabbedPane();
        ApiWorkbench.addTab(frameTabs,"载荷 JSON",l.wsJsonEditor);
        ApiWorkbench.addTab(frameTabs,"完整帧信息",scrolling(l.wsDetail));
        JButton openInJson=action("JSON 编辑器打开",()->{
            String text=l.wsPayloadText.getText();
            if(text==null||text.trim().isEmpty())return;
            l.d.workspace.showNetwork("jsoneditor");
            l.n.jsonEditor.newDocument(text,null);
        });
        JPanel detailCard=card("选中帧详情",frameTabs,footer(action("复制载荷",()->copy(l.wsPayloadText.getText())),action("复制帧详情",()->copy(l.wsDetail.getText())),openInJson));
        JPanel composerCard=card("发送消息",edit(l.wsMessage,5),footer(l.wsBinary,primary("发送消息",()->{if(l.wsConnection.isEmpty()){l.n.message("请先连接 WebSocket。");return;}l.n.call("wsSend",WorkspaceState.map("connection",l.wsConnection,"text",l.wsMessage.getText(),"binary",l.wsBinary.isSelected()),v->l.n.message("WebSocket 消息已发送。"));})));
        JComponent bottomArea=columns(detailCard,composerCard,.64);
        return page("websocket",vertical(tableCard,bottomArea,.50),connectBar);
    }
}
