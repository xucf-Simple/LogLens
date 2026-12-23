package com.loglens.desktop;

import javax.swing.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/** Displays persisted result snapshots for activity records (Bundles with Diff, AI analyses, Activity traces). */
final class ActivitySnapshotDialog {
    static SnapshotView lastView;

    static final class BundleItem {
        final String name,sizeText,path;
        final boolean base;
        BundleItem(String name,String sizeText,String path){
            this.name=name==null?"":name.trim();
            this.sizeText=sizeText==null?"":sizeText.trim();
            this.path=path==null?"":path.trim();
            this.base="base.apk".equals(this.name);
        }
    }

    static final class BundleSnapshot {
        final String device,packageId;
        final List<BundleItem> items;
        BundleSnapshot(String device,String packageId,List<BundleItem> items){
            this.device=device;this.packageId=packageId;this.items=items;
        }
    }

    enum DiffKind {
        ADDED("+ 新增",new Color(234,248,238),new Color(24,121,78)),
        REMOVED("- 已移除",new Color(253,236,236),new Color(180,35,24)),
        CHANGED("~ 大小变更",new Color(254,245,230),new Color(181,71,8)),
        PATH_CHANGED("~ 路径变更",new Color(238,244,255),new Color(29,78,216)),
        UNCHANGED("未变化",Color.WHITE,Desktop.MUTED);
        final String label;final Color bg,fg;
        DiffKind(String label,Color bg,Color fg){this.label=label;this.bg=bg;this.fg=fg;}
    }

    static final class DiffRow {
        final DiffKind kind;
        final String type,name,sizeDisplay,path,detail;
        DiffRow(DiffKind kind,String type,String name,String sizeDisplay,String path,String detail){
            this.kind=kind;this.type=type;this.name=name;this.sizeDisplay=sizeDisplay;this.path=path;this.detail=detail;
        }
    }

    static final class SnapshotView extends JPanel {
        final boolean bundleMode;
        final JLabel headerInfo,statusLabel;
        final JTable table;
        final DefaultTableModel tableModel;
        final JTextArea detailArea;
        final JButton compareLiveBtn,compareOtherBtn,resetViewBtn,copyBtn,copyRowBtn,closeBtn;
        List<DiffRow> currentDiff;
        SnapshotView(boolean bundleMode,JLabel headerInfo,JLabel statusLabel,JTable table,DefaultTableModel tableModel,
                JTextArea detailArea,JButton compareLiveBtn,JButton compareOtherBtn,JButton resetViewBtn,
                JButton copyBtn,JButton copyRowBtn,JButton closeBtn){
            super(new BorderLayout(8,8));
            this.bundleMode=bundleMode;this.headerInfo=headerInfo;this.statusLabel=statusLabel;
            this.table=table;this.tableModel=tableModel;this.detailArea=detailArea;
            this.compareLiveBtn=compareLiveBtn;this.compareOtherBtn=compareOtherBtn;this.resetViewBtn=resetViewBtn;
            this.copyBtn=copyBtn;this.copyRowBtn=copyRowBtn;this.closeBtn=closeBtn;
        }
    }

    static BundleSnapshot parseBundleReport(String details){
        if(details==null||details.trim().isEmpty())return null;
        String[] lines=details.replace("\r\n","\n").replace('\r','\n').split("\n");
        String device="",pkg="";
        List<BundleItem> items=new ArrayList<>();
        boolean inItems=false;
        for(int i=0;i<lines.length;i++){
            String line=lines[i].trim();
            if(line.isEmpty())continue;
            if(line.startsWith("设备：")){device=line.substring(3).trim();continue;}
            if(line.startsWith("包名：")){pkg=line.substring(3).trim();continue;}
            if(line.contains("当前安装的 APK 分包")){inItems=true;continue;}
            if(!inItems)continue;
            int sep=line.indexOf(" · ");
            if(sep>0){
                String name=line.substring(0,sep).trim();
                String size=line.substring(sep+3).trim();
                String path="";
                if(i+1<lines.length){
                    String next=lines[i+1].trim();
                    if(!next.isEmpty()&&!next.contains(" · ")&&(next.startsWith("/")||next.contains(".apk"))){
                        path=next;i++;
                    }
                }
                items.add(new BundleItem(name,size,path));
            }
        }
        if(items.isEmpty())return null;
        return new BundleSnapshot(device,pkg,items);
    }

    static List<DiffRow> diffBundles(List<BundleItem> baseline,List<BundleItem> current){
        Map<String,BundleItem> baseMap=new LinkedHashMap<>(),currMap=new LinkedHashMap<>();
        for(BundleItem b:baseline)baseMap.put(keyFor(b,baseMap),b);
        for(BundleItem c:current)currMap.put(keyFor(c,currMap),c);
        List<DiffRow> added=new ArrayList<>(),changed=new ArrayList<>(),pathChanged=new ArrayList<>(),removed=new ArrayList<>(),unchanged=new ArrayList<>();
        for(Map.Entry<String,BundleItem> e:currMap.entrySet()){
            String k=e.getKey();BundleItem c=e.getValue();BundleItem b=baseMap.get(k);
            String type=c.base?"基础包":"动态分包";
            if(b==null){
                added.add(new DiffRow(DiffKind.ADDED,type,c.name,c.sizeText,c.path,
                    "状态：新增下发分包\n名称："+c.name+"\n大小："+c.sizeText+"\n当前路径："+c.path));
            }else if(!b.sizeText.equals(c.sizeText)){
                String sz=b.sizeText+" → "+c.sizeText;
                changed.add(new DiffRow(DiffKind.CHANGED,type,c.name,sz,c.path,
                    "状态：分包大小变更\n名称："+c.name+"\n大小："+sz+"\n历史路径："+b.path+"\n当前路径："+c.path));
            }else if(!b.path.equals(c.path)){
                pathChanged.add(new DiffRow(DiffKind.PATH_CHANGED,type,c.name,c.sizeText,c.path,
                    "状态：安装路径变更（可能已覆盖安装）\n名称："+c.name+"\n大小："+c.sizeText+"\n历史路径："+b.path+"\n当前路径："+c.path));
            }else{
                unchanged.add(new DiffRow(DiffKind.UNCHANGED,type,c.name,c.sizeText,c.path,
                    "状态：未变化\n名称："+c.name+"\n大小："+c.sizeText+"\n路径："+c.path));
            }
        }
        for(Map.Entry<String,BundleItem> e:baseMap.entrySet()){
            if(!currMap.containsKey(e.getKey())){
                BundleItem b=e.getValue();
                removed.add(new DiffRow(DiffKind.REMOVED,b.base?"基础包":"动态分包",b.name,b.sizeText,b.path,
                    "状态：已移除（历史快照存在，当前不存在）\n名称："+b.name+"\n历史大小："+b.sizeText+"\n历史路径："+b.path));
            }
        }
        List<DiffRow> out=new ArrayList<>(added.size()+changed.size()+pathChanged.size()+removed.size()+unchanged.size());
        out.addAll(added);out.addAll(changed);out.addAll(pathChanged);out.addAll(removed);out.addAll(unchanged);
        return out;
    }

    private static String keyFor(BundleItem item,Map<String,BundleItem> map){
        return map.containsKey(item.name)?item.name+"|"+item.path:item.name;
    }

    static String diffSummary(List<DiffRow> rows){
        int add=0,rem=0,chg=0,path=0,same=0;
        for(DiffRow r:rows){
            switch(r.kind){
                case ADDED:add++;break;
                case REMOVED:rem++;break;
                case CHANGED:chg++;break;
                case PATH_CHANGED:path++;break;
                default:same++;break;
            }
        }
        if(add==0&&rem==0&&chg==0&&path==0)return "对比完成：与基准快照完全一致，无分包变化（共 "+same+" 个分包）";
        StringJoiner j=new StringJoiner(" · ");
        if(add>0)j.add("新增 "+add+" 个");
        if(rem>0)j.add("移除 "+rem+" 个");
        if(chg>0)j.add("大小变更 "+chg+" 个");
        if(path>0)j.add("路径变更 "+path+" 个");
        if(same>0)j.add("未变化 "+same+" 个");
        return "对比完成："+j;
    }

    static String diffReportText(String header,List<DiffRow> rows){
        StringBuilder sb=new StringBuilder(header).append("\n").append(diffSummary(rows)).append("\n");
        for(DiffRow r:rows){
            sb.append("\n[").append(r.kind.label).append("] ").append(r.name).append(" · ").append(r.sizeDisplay);
            if(!r.path.isEmpty())sb.append("\n  ").append(r.path);
        }
        return sb.toString();
    }

    static String formatTime(Map<String,Object> row){
        Object t=row.get("time");
        if(!(t instanceof Number))return "";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(((Number)t).longValue()));
    }

    static List<Map<String,Object>> otherBundleSnapshots(LightWorkspace workspace,Map<String,Object> currentRow,String packageId){
        List<Map<String,Object>> out=new ArrayList<>();
        if(packageId==null||packageId.isEmpty())return out;
        Object curTime=currentRow.get("time");
        List<Map<String,Object>> all=workspace.toolActivity.snapshot();
        for(int i=all.size()-1;i>=0;i--){
            Map<String,Object> candidate=all.get(i);
            if(Objects.equals(candidate.get("time"),curTime)&&Objects.equals(candidate.get("action"),currentRow.get("action")))continue;
            if(packageId.equals(workspace.toolActivity.packageId(candidate))&&ToolActivity.isBundleActivity(candidate)){
                if(parseBundleReport(ToolActivity.operationDetails(candidate))!=null)out.add(candidate);
            }
        }
        return out;
    }

    static void show(LightWorkspace workspace,Map<String,Object> row){
        String details=ToolActivity.operationDetails(row);
        if(details.isEmpty())return;
        BundleSnapshot parsed=ToolActivity.isBundleActivity(row)?parseBundleReport(details):null;
        if(parsed!=null)showBundleSnapshot(workspace,row,parsed,details);
        else showTextSnapshot(workspace,row,details);
    }

    private static void showBundleSnapshot(LightWorkspace workspace,Map<String,Object> row,BundleSnapshot snap,String rawDetails){
        String pkg=!snap.packageId.isEmpty()?snap.packageId:workspace.toolActivity.packageId(row);
        String timeStr=formatTime(row);
        String title="Bundle 历史快照 · "+(pkg.isEmpty()?"应用分包":pkg);
        JDialog dialog=GraphicsEnvironment.isHeadless()?null:new JDialog(workspace.owner.frame,title,false);
        if(dialog!=null)dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        JLabel headerInfo=new JLabel("历史快照 · 记录于 "+timeStr+(snap.device.isEmpty()?"":" · 设备："+snap.device)+" · 包名："+pkg+" · 共 "+snap.items.size()+" 个分包");
        headerInfo.setFont(new Font("Microsoft YaHei UI",Font.BOLD,13));
        headerInfo.setForeground(Desktop.TEXT);

        DefaultTableModel model=new DefaultTableModel(new String[]{"状态","类型","Bundle / APK","大小","设备路径"},0){
            public boolean isCellEditable(int r,int c){return false;}
        };
        final List<DiffRow> renderedRows=new ArrayList<>();
        JTable table=new JTable(model){
            public String getToolTipText(MouseEvent e){
                int r=rowAtPoint(e.getPoint()),c=columnAtPoint(e.getPoint());
                if(r>=0&&c>=0){Object v=getValueAt(r,c);return v==null?null:v.toString();}
                return null;
            }
        };
        ToolLayout.styleTable(table);
        table.setRowHeight(30);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);

        DefaultTableCellRenderer cellRenderer=new DefaultTableCellRenderer(){
            public Component getTableCellRendererComponent(JTable tbl,Object value,boolean isSelected,boolean hasFocus,int r,int c){
                Component comp=super.getTableCellRendererComponent(tbl,value,isSelected,hasFocus,r,c);
                if(r>=0&&r<renderedRows.size()){
                    DiffKind k=renderedRows.get(r).kind;
                    if(!isSelected)comp.setBackground(k.bg);
                    comp.setForeground(c==0?k.fg:Desktop.TEXT);
                    if(c==0&&k!=DiffKind.UNCHANGED)comp.setFont(tbl.getFont().deriveFont(Font.BOLD));
                }
                return comp;
            }
        };
        for(int c=0;c<5;c++)table.getColumnModel().getColumn(c).setCellRenderer(cellRenderer);

        JScrollPane tableScroll=new JScrollPane(table,ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);

        JTextArea detail=new JTextArea(4,40);
        detail.setEditable(false);detail.setLineWrap(true);detail.setWrapStyleWord(false);
        detail.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        detail.setBackground(new Color(247,249,252));
        detail.setBorder(BorderFactory.createEmptyBorder(6,8,6,8));
        JButton copyRow=new JButton("复制选中路径");copyRow.setEnabled(false);
        JPanel detailHeader=new JPanel(new BorderLayout(8,0));detailHeader.setOpaque(false);
        JLabel detailTitle=new JLabel("完整信息（支持选中复制）");detailTitle.setForeground(Desktop.MUTED);detailTitle.setFont(detailTitle.getFont().deriveFont(12f));
        detailHeader.add(detailTitle,BorderLayout.WEST);detailHeader.add(copyRow,BorderLayout.EAST);
        JPanel detailBox=new JPanel(new BorderLayout(0,4));detailBox.setOpaque(false);
        detailBox.add(detailHeader,BorderLayout.NORTH);
        JScrollPane detailScroll=new JScrollPane(detail);detailScroll.setPreferredSize(new Dimension(100,92));
        detailBox.add(detailScroll,BorderLayout.CENTER);

        JLabel status=new JLabel("此视图为历史快照（离线可查）；可点击右侧按钮与当前设备或其他历史快照进行 Diff 对比。");
        status.setForeground(Desktop.MUTED);

        List<Map<String,Object>> peers=otherBundleSnapshots(workspace,row,pkg);
        JButton compareLive=new JButton("与当前设备对比");
        JButton compareOther=new JButton("与历史快照对比 ("+peers.size()+")");
        compareOther.setEnabled(!peers.isEmpty());
        JButton resetView=new JButton("返回原快照");resetView.setVisible(false);
        JButton copyBtn=new JButton("复制清单");
        JButton closeBtn=new JButton("关闭");

        SnapshotView view=new SnapshotView(true,headerInfo,status,table,model,detail,compareLive,compareOther,resetView,copyBtn,copyRow,closeBtn);
        lastView=view;

        Runnable syncDetail=()->{
            int r=table.getSelectedRow();
            if(r<0||r>=renderedRows.size()){
                detail.setText("选择一行查看完整 Bundle 名称与设备路径");
                copyRow.setEnabled(false);
                return;
            }
            DiffRow dr=renderedRows.get(r);
            detail.setText(dr.detail);detail.setCaretPosition(0);
            copyRow.setEnabled(!dr.path.isEmpty());
        };
        table.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting())syncDetail.run();});
        copyRow.addActionListener(e->{
            int r=table.getSelectedRow();
            if(r>=0&&r<renderedRows.size()&&!renderedRows.get(r).path.isEmpty()){
                workspace.toolActivity.clipboard.accept(renderedRows.get(r).path);
                status.setText("已复制选中分包的设备路径");
            }
        });

        int[] minWidths={84,80,220,104,460};
        Runnable fitColumns=()->{
            FontMetrics fm=table.getFontMetrics(table.getFont());
            FontMetrics hfm=table.getTableHeader().getFontMetrics(table.getTableHeader().getFont());
            int total=0;
            for(int c=0;c<model.getColumnCount();c++){
                int w=Math.max(minWidths[c],hfm.stringWidth(model.getColumnName(c))+28);
                for(int r=0;r<model.getRowCount();r++){
                    w=Math.max(w,fm.stringWidth(Objects.toString(model.getValueAt(r,c),""))+28);
                }
                int cap=c==2?620:c==4?1400:260;
                w=Math.min(w,cap);
                table.getColumnModel().getColumn(c).setMinWidth(minWidths[c]);
                table.getColumnModel().getColumn(c).setPreferredWidth(w);
                total+=w;
            }
            int vp=tableScroll.getViewport().getWidth();
            if(vp>total){
                TableColumn last=table.getColumnModel().getColumn(model.getColumnCount()-1);
                last.setPreferredWidth(last.getPreferredWidth()+(vp-total));
            }
        };

        Runnable loadBaseline=()->{
            renderedRows.clear();model.setRowCount(0);view.currentDiff=null;
            for(BundleItem item:snap.items){
                String type=item.base?"基础包":"动态分包";
                DiffRow dr=new DiffRow(DiffKind.UNCHANGED,type,item.name,item.sizeText,item.path,
                    "快照时间："+timeStr+"\n类型："+type+"    大小："+item.sizeText+"\n名称："+item.name+"\n路径："+item.path);
                renderedRows.add(dr);
                model.addRow(new Object[]{"快照",type,item.name,item.sizeText,item.path});
            }
            resetView.setVisible(false);copyBtn.setText("复制清单");
            status.setText("此视图为历史快照（记录于 "+timeStr+"，共 "+snap.items.size()+" 个分包）；可点击按钮对比变化。");
            fitColumns.run();
            if(model.getRowCount()>0)table.setRowSelectionInterval(0,0);
            syncDetail.run();
        };

        java.util.function.BiConsumer<String,List<BundleItem>> showDiff=(label,currentItems)->{
            List<DiffRow> diff=diffBundles(snap.items,currentItems);
            renderedRows.clear();model.setRowCount(0);view.currentDiff=diff;
            for(DiffRow dr:diff){
                renderedRows.add(dr);
                model.addRow(new Object[]{dr.kind.label,dr.type,dr.name,dr.sizeDisplay,dr.path});
            }
            resetView.setVisible(true);copyBtn.setText("复制对比报告");
            status.setText(label+" · "+diffSummary(diff));
            fitColumns.run();
            if(model.getRowCount()>0)table.setRowSelectionInterval(0,0);
            syncDetail.run();
        };

        resetView.addActionListener(e->loadBaseline.run());

        compareOther.addActionListener(e->{
            if(peers.isEmpty())return;
            Map<String,Object> chosen=peers.get(0);
            if(peers.size()>1&&!GraphicsEnvironment.isHeadless()){
                String[] options=new String[peers.size()];
                for(int i=0;i<peers.size();i++){
                    BundleSnapshot ps=parseBundleReport(ToolActivity.operationDetails(peers.get(i)));
                    options[i]=formatTime(peers.get(i))+"（"+(ps==null?0:ps.items.size())+" 个分包）";
                }
                Object sel=JOptionPane.showInputDialog(dialog,"选择另一条同包名的历史 Bundle 快照（以当前弹窗为基准，观察目标快照的变化）：",
                    "选择对比快照",JOptionPane.PLAIN_MESSAGE,null,options,options[0]);
                if(sel==null)return;
                for(int i=0;i<options.length;i++)if(options[i].equals(sel)){chosen=peers.get(i);break;}
            }
            BundleSnapshot targetSnap=parseBundleReport(ToolActivity.operationDetails(chosen));
            if(targetSnap!=null)showDiff.accept("对比历史快照（"+formatTime(chosen)+"）",targetSnap.items);
        });

        compareLive.addActionListener(e->{
            Desktop.Session active=workspace.owner.active;
            ApplicationBar bar=active==null?null:active.applications;
            Object selectedDev=active==null?null:active.device.getSelectedItem();
            Desktop.DeviceInfo dev=selectedDev instanceof Desktop.DeviceInfo?(Desktop.DeviceInfo)selectedDev:null;
            if(bar==null||dev==null||!dev.online||dev.serial.equals("file")||dev.ios()){
                status.setText("未检测到在线 Android 设备；请连接设备后再试，或使用「与历史快照对比」。");
                return;
            }
            if(pkg.isEmpty()){status.setText("快照缺少包名，无法读取当前设备分包。");return;}
            ApplicationService.Target liveTarget=new ApplicationService.Target(dev,new AppInfo(pkg,pkg,"","",""));
            if(!bar.service.acquire(liveTarget)){status.setText("设备正在执行其他应用操作，请稍后再试。");return;}
            compareLive.setEnabled(false);status.setText("正在读取当前设备 "+dev.label+" 上的最新分包列表…");
            workspace.owner.work.submit(()->{
                try{
                    List<ApplicationService.InstalledBundle> live=bar.service.installedBundles(liveTarget);
                    List<BundleItem> liveItems=new ArrayList<>(live.size());
                    for(ApplicationService.InstalledBundle b:live)liveItems.add(new BundleItem(b.name,b.sizeText(),b.path));
                    SwingUtilities.invokeLater(()->{
                        bar.service.release(liveTarget);
                        compareLive.setEnabled(true);
                        if(dialog!=null&&!dialog.isDisplayable())return;
                        showDiff.accept("对比当前设备（"+dev.label+"）",liveItems);
                    });
                }catch(Exception err){
                    SwingUtilities.invokeLater(()->{
                        bar.service.release(liveTarget);
                        compareLive.setEnabled(true);
                        status.setText("读取当前设备分包失败："+Objects.toString(err.getMessage(),err.toString()));
                    });
                }
            });
        });

        copyBtn.addActionListener(e->{
            String text=view.currentDiff!=null
                ?diffReportText("Bundle 分包对比 · "+pkg+"（基准快照 "+timeStr+"）",view.currentDiff)
                :rawDetails;
            workspace.toolActivity.clipboard.accept(text);
            status.setText(view.currentDiff!=null?"已复制 Bundle 对比报告":"已复制 Bundle 快照清单");
        });
        closeBtn.addActionListener(e->{if(dialog!=null)dialog.dispose();});

        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0));buttons.setOpaque(false);
        buttons.add(resetView);buttons.add(compareOther);buttons.add(compareLive);buttons.add(copyBtn);buttons.add(closeBtn);
        JPanel bottomBar=new JPanel(new BorderLayout(0,6));bottomBar.setOpaque(false);bottomBar.setBorder(BorderFactory.createEmptyBorder(4,0,0,0));
        bottomBar.add(status,BorderLayout.NORTH);bottomBar.add(buttons,BorderLayout.SOUTH);
        JPanel south=new JPanel(new BorderLayout(0,8));south.setOpaque(false);
        south.add(detailBox,BorderLayout.CENTER);south.add(bottomBar,BorderLayout.SOUTH);

        view.setBorder(BorderFactory.createEmptyBorder(14,14,14,14));
        view.add(headerInfo,BorderLayout.NORTH);view.add(tableScroll,BorderLayout.CENTER);view.add(south,BorderLayout.SOUTH);
        loadBaseline.run();

        if(dialog!=null){
            dialog.setContentPane(view);dialog.setSize(1060,560);dialog.setMinimumSize(new Dimension(760,400));
            dialog.setLocationRelativeTo(workspace.owner.frame);
            dialog.getRootPane().registerKeyboardAction(e->dialog.dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);
            dialog.setVisible(true);fitColumns.run();
        }
    }

    private static void showTextSnapshot(LightWorkspace workspace,Map<String,Object> row,String details){
        String action=Objects.toString(row.get("action"),"活动快照");
        String result=Objects.toString(row.get("result"),"");
        String pkg=workspace.toolActivity.packageId(row);
        String timeStr=formatTime(row);
        String title="历史快照 · "+action;
        JDialog dialog=GraphicsEnvironment.isHeadless()?null:new JDialog(workspace.owner.frame,title,false);
        if(dialog!=null)dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        JLabel headerInfo=new JLabel(action+" · 状态："+result+" · 记录于 "+timeStr+(pkg.isEmpty()?"":" · "+pkg));
        headerInfo.setFont(new Font("Microsoft YaHei UI",Font.BOLD,13));
        headerInfo.setForeground(Desktop.TEXT);

        JTextArea area=new JTextArea(details);
        area.setEditable(false);area.setLineWrap(true);area.setWrapStyleWord(true);
        area.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,14));
        area.setBackground(new Color(249,251,254));
        area.setBorder(BorderFactory.createEmptyBorder(12,14,12,14));
        area.setCaretPosition(0);

        JLabel status=new JLabel("此内容为历史执行结果快照（离线可查，不重新触发请求或设备操作）。");
        status.setForeground(Desktop.MUTED);
        JButton copyBtn=new JButton("复制全文");
        JButton copyPkgBtn=new JButton("复制包名");copyPkgBtn.setVisible(!pkg.isEmpty());
        JButton closeBtn=new JButton("关闭");
        copyBtn.addActionListener(e->{workspace.toolActivity.clipboard.accept(details);status.setText("已复制完整快照内容");});
        copyPkgBtn.addActionListener(e->{workspace.toolActivity.clipboard.accept(pkg);status.setText("已复制包名："+pkg);});
        closeBtn.addActionListener(e->{if(dialog!=null)dialog.dispose();});

        JPanel buttons=Desktop.flow();
        if(!pkg.isEmpty())buttons.add(copyPkgBtn);
        buttons.add(copyBtn);buttons.add(closeBtn);
        JPanel bottom=new JPanel(new BorderLayout(8,8));bottom.setBorder(BorderFactory.createEmptyBorder(6,0,0,0));
        bottom.add(status,BorderLayout.CENTER);bottom.add(buttons,BorderLayout.EAST);

        SnapshotView view=new SnapshotView(false,headerInfo,status,null,null,area,null,null,null,copyBtn,copyPkgBtn,closeBtn);
        lastView=view;
        view.setBorder(BorderFactory.createEmptyBorder(14,14,14,14));
        view.add(headerInfo,BorderLayout.NORTH);view.add(new JScrollPane(area),BorderLayout.CENTER);view.add(bottom,BorderLayout.SOUTH);

        if(dialog!=null){
            dialog.setContentPane(view);dialog.setSize(760,520);dialog.setMinimumSize(new Dimension(520,340));
            dialog.setLocationRelativeTo(workspace.owner.frame);
            dialog.getRootPane().registerKeyboardAction(e->dialog.dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);
            dialog.setVisible(true);
        }
    }
}
