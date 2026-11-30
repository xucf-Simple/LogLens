package com.loglens.desktop;

import com.loglens.core.LogBuffer;
import com.loglens.core.Record;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;

final class TestQuickTools extends JPanel {
    private static final int MAX_TRACE_ROWS=200;
    private static final Pattern ID_PAIR=Pattern.compile("(?i)^(?:[\"'])?(?:trace[-_]?id|request[-_]?id|order[-_]?id)(?:[\"'])?\\s*[:=]\\s*(.*)$");
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    final NetworkWorkspace network;
    final JTabbedPane tabs=new JTabbedPane();
    final ScreenshotCompare screenshots;
    final JTextField waitingFor=new JTextField(22),traceId=new JTextField(23),timestamp=new JTextField(25);
    final JLabel waitingStatus=plain(" "),traceStatus=plain(" "),timeStatus=plain(" ");
    final JTextArea waitResult=output(),traceResult=output(),timeResult=output();
    final JSpinner timeout=new JSpinner(new SpinnerNumberModel(10,1,300,1));
    final JButton startWait=new JButton("开始等待"),cancelWait=new JButton("取消"),openWait=new JButton("定位日志"),
        openTrace=new JButton("打开原记录"),locateTime=new JButton("定位附近日志");
    final TraceTable traceModel=new TraceTable();
    final JTable traceTable=new JTable(traceModel);
    private SwingWorker<?,?> waitJob,traceJob,timeJob;
    private Record match;
    private Desktop.Session waitSession;
    private Long convertedMillis;

    TestQuickTools(NetworkWorkspace network){
        super(new BorderLayout());
        this.network=network;
        screenshots=new ScreenshotCompare(()->network.owner.workspace.toolActivity.add("testtools","截图差异对比","完成"));
        setName("tool-page-testtools");
        tabs.addTab("截图差异对比",screenshots);
        tabs.addTab("等一条日志",waitPane());
        tabs.addTab("按 ID 查链路",tracePane());
        tabs.addTab("时间戳转换",timePane());
        add(tabs);
    }

    void open(int tab,String selection){
        tabs.setSelectedIndex(tab);
        if(selection==null||selection.trim().isEmpty())return;
        String value=selection.trim();
        if(tab==1&&waitJob==null)waitingFor.setText(bounded(value,512));
        if(tab==2){traceId.setText(bounded(value,200));searchTrace();}
        if(tab==3){timestamp.setText(bounded(value,160));convertTime();}
    }

    static JMenu selectionMenu(JTextComponent field,LightWorkspace workspace,boolean includeWait){
        JMenu tools=new JMenu("快捷处理");
        Desktop.item(tools.getPopupMenu(),"按 ID 查链路",()->workspace.showTestTool(2,field.getSelectedText()));
        Desktop.item(tools.getPopupMenu(),"时间戳转换",()->workspace.showTestTool(3,field.getSelectedText()));
        if(includeWait)Desktop.item(tools.getPopupMenu(),"等一条日志",()->workspace.showTestTool(1,field.getSelectedText()));
        return tools;
    }

    private JPanel waitPane(){
        waitingFor.putClientProperty("JTextField.placeholderText","输入预期日志关键词");
        cancelWait.setEnabled(false);openWait.setEnabled(false);
        startWait.addActionListener(e->waitForLog());waitingFor.addActionListener(e->waitForLog());
        cancelWait.addActionListener(e->{
            if(waitJob!=null){waitJob.cancel(true);waitJob=null;}
            setWaiting(false);waitingStatus.setText("已取消等待");
            network.owner.workspace.toolActivity.add("testtools","等一条日志","已取消");
        });
        openWait.addActionListener(e->{if(match!=null)WorkspaceIndex.openLog(network.owner.workspace,waitSession,match);});
        waitingStatus.setText("先开始等待，再操作设备。仅检查启动后当前会话收到的新日志。");
        return panel(ToolLayout.row(waitingFor,new JLabel("秒"),timeout,startWait,cancelWait,openWait),waitResult,waitingStatus);
    }

    private void waitForLog(){
        if(waitJob!=null)return;
        String keyword=waitingFor.getText().trim();
        Desktop.Session session=network.owner.active;
        if(keyword.isEmpty()||keyword.length()>512){waitingStatus.setText("请输入 1–512 个字符的关键词");return;}
        if(session==null||session.file||session.serial.isEmpty()||session.paused||!session.wanted){
            waitingStatus.setText("请先在实时日志里选择设备并启动采集");return;
        }
        try{timeout.commitEdit();}catch(java.text.ParseException e){waitingStatus.setText("等待时间应在 1–300 秒内");return;}
        int seconds=(Integer)timeout.getValue();
        String serial=session.serial;
        long epoch=session.generation;
        long initial=session.buffer.cursor();
        match=null;waitSession=session;waitResult.setText("");
        setWaiting(true);openWait.setEnabled(false);
        waitingStatus.setText("等待新日志 · "+seconds+" 秒 · "+serial);
        waitJob=new SwingWorker<WaitResult,Void>(){
            @Override protected WaitResult doInBackground()throws InterruptedException{
                long cursor=initial,deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);
                boolean skipped=false;
                while(!isCancelled()){
                    if(session.generation!=epoch)return new WaitResult(null,skipped);
                    LogBuffer.Delta next=session.buffer.since(cursor);
                    skipped|=next.start>cursor;
                    Record row=firstMatch(next.rows,keyword,serial);
                    if(row!=null)return new WaitResult(row,skipped);
                    cursor=next.next;
                    if(System.nanoTime()>=deadline)return new WaitResult(null,skipped);
                    Thread.sleep(100);
                }
                return new WaitResult(null,skipped);
            }
            @Override protected void done(){
                if(waitJob!=this)return;
                waitJob=null;setWaiting(false);
                if(session.closed||!serial.equals(session.serial)||session.generation!=epoch){
                    waitingStatus.setText("日志采集已切换或重启，请重新开始等待");return;
                }
                try{
                    WaitResult result=get();match=result.record;
                    if(match!=null){
                        waitResult.setText(match.line());waitResult.setCaretPosition(0);openWait.setEnabled(true);
                        waitingStatus.setText("已命中 · "+match.clock());
                    }else waitingStatus.setText(result.skipped?"等待超时，期间有日志已离开缓存":"等待超时，没有命中关键词");
                    network.owner.workspace.toolActivity.add("testtools","等一条日志",match==null?"失败":"完成");
                }catch(Exception e){waitingStatus.setText("无法读取日志，请重新开始");}
            }
        };
        waitJob.execute();
    }

    private void setWaiting(boolean waiting){
        startWait.setEnabled(!waiting);cancelWait.setEnabled(waiting);
        waitingFor.setEnabled(!waiting);timeout.setEnabled(!waiting);
    }

    private static final class WaitResult{
        final Record record;
        final boolean skipped;
        WaitResult(Record record,boolean skipped){this.record=record;this.skipped=skipped;}
    }

    static Record firstMatch(List<Record> rows,String keyword,String device){
        String query=keyword.toLowerCase(Locale.ROOT);
        for(Record row:rows){
            if(row.system||!row.source.isEmpty()&&!device.equals(row.source))continue;
            if(WorkspaceIndex.matches(query,row.message,row.tag,row.app))return row;
        }
        return null;
    }

    private JPanel tracePane(){
        JButton find=new JButton("查链路");
        find.addActionListener(e->searchTrace());traceId.addActionListener(e->searchTrace());
        openTrace.setEnabled(false);openTrace.addActionListener(e->openTraceResult());
        ToolLayout.styleTable(traceTable);traceTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        traceTable.getColumnModel().getColumn(0).setPreferredWidth(115);
        traceTable.getColumnModel().getColumn(1).setPreferredWidth(80);
        traceTable.getColumnModel().getColumn(2).setPreferredWidth(430);
        traceTable.getSelectionModel().addListSelectionListener(e->{
            TraceRow row=selectedTrace();
            openTrace.setEnabled(row!=null);
            traceResult.setText(row==null?"":row.detail());traceResult.setCaretPosition(0);
        });
        traceTable.addMouseListener(new MouseAdapter(){
            @Override public void mouseClicked(MouseEvent e){if(e.getClickCount()==2&&SwingUtilities.isLeftMouseButton(e))openTraceResult();}
        });
        JSplitPane panes=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(traceTable),new JScrollPane(traceResult));
        panes.setResizeWeight(.64);panes.setBorder(null);
        traceStatus.setText("搜索当前日志缓存与网络会话，结果按时间排列");
        JPanel panel=new JPanel(new BorderLayout(0,8));
        panel.add(ToolLayout.row(SearchSurface.filter(traceId,"trace_id / request_id / order_id"),find,openTrace),BorderLayout.NORTH);panel.add(panes);panel.add(traceStatus,BorderLayout.SOUTH);
        return panel;
    }

    private TraceRow selectedTrace(){
        int index=traceTable.getSelectedRow();
        return index>=0&&index<traceModel.rows.size()?traceModel.rows.get(index):null;
    }

    private void openTraceResult(){
        TraceRow row=selectedTrace();
        if(row==null)return;
        if(row.session!=null){WorkspaceIndex.openLog(network.owner.workspace,row.session,row.record);return;}
        int index=network.flows.indexOf(row.flow);
        Object id=row.flow.get("id");
        if(index<0&&id!=null){
            for(int i=0;i<network.flows.size();i++)if(id.equals(network.flows.get(i).get("id"))){index=i;break;}
        }
        if(index<0){traceStatus.setText("该请求已离开网络缓存");return;}
        network.owner.workspace.showNetwork("capture");
        int view=network.flowTable.convertRowIndexToView(index);
        if(view<0){
            network.proxyFilter.setText("");
            view=network.flowTable.convertRowIndexToView(index);
        }
        if(view>=0){
            network.flowTable.setRowSelectionInterval(view,view);
            network.flowTable.scrollRectToVisible(network.flowTable.getCellRect(view,0,true));
        }
    }

    private void searchTrace(){
        String value=identifier(traceId.getText());
        if(traceJob!=null){traceJob.cancel(true);traceJob=null;}
        traceTable.clearSelection();traceModel.set(Collections.emptyList());traceResult.setText("");
        if(value.isEmpty()){traceStatus.setText("请输入有效的 ID，也可粘贴 trace_id=值");return;}
        traceStatus.setText("正在查找 "+value+"…");
        List<Desktop.Session> sessions=new ArrayList<>(network.owner.sessions);
        List<Map<String,Object>> flows=new ArrayList<>(network.flows);
        traceJob=new SwingWorker<List<TraceRow>,Void>(){
            @Override protected List<TraceRow> doInBackground(){
                Pattern token=traceToken(value);
                PriorityQueue<TraceRow> matches=new PriorityQueue<>(Comparator.comparingLong(r->r.time));
                Set<Record> seen=Collections.newSetFromMap(new IdentityHashMap<Record,Boolean>());
                for(Desktop.Session session:sessions){
                    for(Record row:session.buffer.snapshot()){
                        if(isCancelled())return Collections.emptyList();
                        if(token.matcher(row.message).find()&&seen.add(row))retain(matches,new TraceRow(row,session));
                    }
                }
                for(Map<String,Object> flow:flows){
                    if(isCancelled())return Collections.emptyList();
                    if(flowMatches(token,flow))retain(matches,new TraceRow(flow));
                }
                List<TraceRow> sorted=new ArrayList<>(matches);
                sorted.sort(Comparator.comparingLong(r->r.time));
                return sorted;
            }
            @Override protected void done(){
                if(traceJob!=this)return;
                traceJob=null;
                try{
                    List<TraceRow> rows=get();traceModel.set(rows);
                    traceStatus.setText(rows.isEmpty()?"没有找到匹配的日志或接口":
                        (rows.size()==MAX_TRACE_ROWS?"显示最近 ":"找到 ")+rows.size()+" 条记录 · 日志使用设备时间");
                    if(!rows.isEmpty())traceTable.setRowSelectionInterval(0,0);
                    network.owner.workspace.toolActivity.add("testtools","按 ID 查链路","完成");
                }catch(Exception e){traceStatus.setText("查链路失败，请重试");}
            }
        };
        traceJob.execute();
    }

    static String identifier(String input){
        String value=input.trim();
        Matcher pair=ID_PAIR.matcher(value);
        if(pair.matches())value=pair.group(1).trim();
        if(value.length()>1&&(value.startsWith("\"")&&value.endsWith("\"")||value.startsWith("'")&&value.endsWith("'")))
            value=value.substring(1,value.length()-1);
        return value.matches("[A-Za-z0-9_./:+-]{1,160}")?value:"";
    }

    static Pattern traceToken(String id){return Pattern.compile("(?<![A-Za-z0-9_.-])"+Pattern.quote(id)+"(?![A-Za-z0-9_.-])");}

    static boolean flowMatches(Pattern token,Map<String,Object> flow){
        for(String key:new String[]{"requestId","url","requestHeaders","responseHeaders","requestBody","responseBody"})
            if(token.matcher(Objects.toString(flow.get(key),"")).find())return true;
        return false;
    }

    private static void retain(PriorityQueue<TraceRow> rows,TraceRow row){
        if(rows.size()<MAX_TRACE_ROWS){rows.add(row);return;}
        if(row.time>rows.peek().time){rows.poll();rows.add(row);}
    }

    private JPanel timePane(){
        timestamp.putClientProperty("JTextField.placeholderText","Unix 时间戳或日期时间");
        JButton convert=new JButton("转换时间");
        convert.addActionListener(e->convertTime());timestamp.addActionListener(e->convertTime());
        Desktop.changed(timestamp,()->{convertedMillis=null;locateTime.setEnabled(false);});
        locateTime.setEnabled(false);locateTime.addActionListener(e->findNearby());
        timeStatus.setText("支持秒、毫秒、微秒、纳秒时间戳。无时区的日期按本机时区解析。");
        return panel(ToolLayout.row(timestamp,convert,locateTime),timeResult,timeStatus);
    }

    private void convertTime(){
        if(timeJob!=null){timeJob.cancel(true);timeJob=null;}
        ZoneId local=ZoneId.systemDefault();
        String value=timestamp.getText();
        try{
            Instant instant=parseTime(value,local);
            convertedMillis=instant.toEpochMilli();
            DateTimeFormatter format=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS XXX (VV)");
            timeResult.setText("本地时间   "+format.format(instant.atZone(local))+"\n"+
                "UTC       "+DateTimeFormatter.ISO_INSTANT.format(instant)+"\n"+
                "Unix 毫秒  "+convertedMillis+"\nUnix 秒    "+instant.getEpochSecond());
            locateTime.setEnabled(true);timeStatus.setText("可在当前日志会话定位最接近这时刻的一条记录");
            network.owner.workspace.toolActivity.add("testtools","时间戳转换","完成");
        }catch(RuntimeException e){
            convertedMillis=null;locateTime.setEnabled(false);timeResult.setText("");
            timeStatus.setText("无法识别时间。请输入 Unix 时间戳或 ISO 日期");
        }
    }

    static Instant parseTime(String input,ZoneId zone){
        String value=input.trim();
        if(value.matches("[+-]?\\d{1,19}")){
            long number=Long.parseLong(value);
            int digits=value.startsWith("-")||value.startsWith("+")?value.length()-1:value.length();
            long divisor=digits<=10?1:digits<=13?1000:digits<=16?1_000_000:1_000_000_000;
            return Instant.ofEpochSecond(Math.floorDiv(number,divisor),Math.floorMod(number,divisor)*(1_000_000_000/divisor));
        }
        String iso=value.replace(' ','T');
        try{return Instant.parse(iso);}catch(DateTimeException ignored){}
        try{return OffsetDateTime.parse(iso).toInstant();}catch(DateTimeException ignored){}
        if(iso.matches("\\d{4}-\\d{2}-\\d{2}"))return LocalDate.parse(iso).atStartOfDay(zone).toInstant();
        return LocalDateTime.parse(iso).atZone(zone).toInstant();
    }

    private void findNearby(){
        if(convertedMillis==null)return;
        Desktop.Session session=network.owner.active;
        if(session==null){timeStatus.setText("请先打开一个日志会话");return;}
        long target=convertedMillis;
        locateTime.setEnabled(false);
        timeJob=new SwingWorker<Record,Void>(){
            @Override protected Record doInBackground(){
                Record closest=null;double distance=Double.POSITIVE_INFINITY;
                for(Record row:session.buffer.snapshot()){
                    if(isCancelled())return null;
                    if(row.system)continue;
                    double difference=Math.abs((double)row.time-target);
                    if(difference<distance){distance=difference;closest=row;}
                }
                return closest;
            }
            @Override protected void done(){
                if(timeJob!=this)return;
                timeJob=null;
                if(convertedMillis==null||convertedMillis!=target)return;
                locateTime.setEnabled(true);
                try{
                    Record row=get();
                    if(row==null){timeStatus.setText("当前会话还没有可定位的缓存日志");return;}
                    timeStatus.setText("最近一条日志与目标相差 "+String.format(Locale.ROOT,"%.3f",Math.abs((double)row.time-target)/1000)+" 秒");
                    WorkspaceIndex.openLog(network.owner.workspace,session,row);
                }catch(Exception e){timeStatus.setText("无法定位日志");}
            }
        };
        timeJob.execute();
    }

    private static JPanel panel(Component controls,JTextArea output,JLabel status){
        JPanel panel=new JPanel(new BorderLayout(0,8));
        panel.add(controls,BorderLayout.NORTH);panel.add(new JScrollPane(output));panel.add(status,BorderLayout.SOUTH);
        return panel;
    }
    private static JLabel plain(String text){JLabel label=new JLabel(text);label.putClientProperty("html.disable",true);return label;}
    private static JTextArea output(){
        JTextArea area=new JTextArea(6,40);
        area.setEditable(false);area.setLineWrap(true);area.setWrapStyleWord(false);
        return area;
    }
    private static String bounded(String value,int max){return value.substring(0,Math.min(value.length(),max));}
    void close(){
        screenshots.close();
        if(waitJob!=null){waitJob.cancel(true);waitJob=null;}
        if(traceJob!=null){traceJob.cancel(true);traceJob=null;}
        if(timeJob!=null){timeJob.cancel(true);timeJob=null;}
    }

    private static final class TraceRow{
        final long time;
        final Desktop.Session session;
        final Record record;
        final Map<String,Object> flow;
        TraceRow(Record record,Desktop.Session session){time=record.time;this.session=session;this.record=record;flow=null;}
        TraceRow(Map<String,Object> flow){time=(long)(NetworkWorkspace.num(flow.get("time"))*1000);this.flow=flow;session=null;record=null;}
        String summary(){return record!=null?record.tag+" · "+record.message:Objects.toString(flow.get("method"),"")+" "+Objects.toString(flow.get("url"),"");}
        String detail(){return record!=null?record.line():summary()+"\n状态："+Objects.toString(flow.get("status"),"")+
            " · 请求 ID："+Objects.toString(flow.get("requestId"),"")+"\n\n请求体\n"+
            Objects.toString(flow.get("requestBody"),"")+"\n\n响应体\n"+Objects.toString(flow.get("responseBody"),"");}
    }

    private static final class TraceTable extends AbstractTableModel{
        private final String[] names={"时间","来源","内容"};
        List<TraceRow> rows=Collections.emptyList();
        void set(List<TraceRow> matches){rows=matches;fireTableDataChanged();}
        public int getRowCount(){return rows.size();}
        public int getColumnCount(){return names.length;}
        public String getColumnName(int i){return names[i];}
        public Object getValueAt(int row,int column){
            TraceRow match=rows.get(row);
            if(column==0)return CLOCK.format(Instant.ofEpochMilli(match.time).atZone(ZoneId.systemDefault()));
            if(column==1)return match.record==null?"接口":"日志";
            return bounded(match.summary(),240).replace('\n',' ').replace('\r',' ');
        }
    }
}
