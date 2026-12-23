package com.loglens.desktop;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.*;
import java.util.List;

/** Local parser/editor plus an explicit, asynchronous Android jump. */
final class DeepLinkWorkspace extends JPanel {
    final NetworkWorkspace host;final Desktop owner;final DeepLinkService service;
    final JTextArea input=NetworkWorkspace.area(true),output=NetworkWorkspace.area(false),valueEditor=NetworkWorkspace.area(true),execution=NetworkWorkspace.area(false);
    final JTextField scheme=new JTextField(),route=new JTextField(),fragment=new JTextField(),packageName=new JTextField();
    final DeviceComboBox device=new DeviceComboBox();
    final JLabel feedback=ToolLayout.label("输入 Deep Link，点击一键解析",12,false),selection=ToolLayout.label("选中参数后编辑其完整值",12,false);
    final Params rows=new Params();final JTable table=new JTable(rows);
    final JButton parse=ToolLayout.primary("一键解析",this::parse),generate=ToolLayout.primary("生成链接",this::generate),add=ToolLayout.action("新增参数",this::add),remove=ToolLayout.action("删除参数",this::remove),copy=ToolLayout.action("复制链接",this::copy),qr=ToolLayout.action("生成二维码",this::qr),jumpOriginal=ToolLayout.action("跳转原始链接",()->jump(input.getText())),jumpGenerated=ToolLayout.action("跳转生成链接",()->jump(output.getText())),details=ToolLayout.action("执行结果",this::details);
    DeepLinkModel model;String parsedSource="",deviceSignature="";boolean loading,loadingValue,busy;
    SwingWorker<String,Void> jumpWorker;
    DeepLinkWorkspace(NetworkWorkspace host){
        super(new BorderLayout());this.host=host;owner=host.owner;owner.workspace.toolActivity.watch(feedback,"deeplink",new String[][]{{"已解析 ","解析链接","完成"},{"解析失败：","解析链接","失败"},{"链接已生成","生成链接","完成"},{"生成失败：","生成链接","失败"},{"跳转指令已完成：","设备跳转","完成"},{"跳转失败：","设备跳转","失败"}});service=new DeepLinkService(owner.applications);setOpaque(false);
        input.setRows(3);output.setRows(2);valueEditor.setRows(5);execution.setRows(10);
        for(JTextArea area:Arrays.asList(input,output,valueEditor))area.setMargin(new Insets(7,9,7,9));
        input.getAccessibleContext().setAccessibleName("原始 Deep Link");output.getAccessibleContext().setAccessibleName("生成后的 Deep Link");valueEditor.getAccessibleContext().setAccessibleName("参数完整值");
        device.setRenderer(new DeviceRenderer());device.setPreferredSize(new Dimension(265,32));packageName.setColumns(15);packageName.setToolTipText("可选，仅在指定包名中打开链接");
        ToolLayout.styleTable(table);table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);table.putClientProperty("terminateEditOnFocusLost",true);table.getColumnModel().getColumn(0).setPreferredWidth(140);table.getColumnModel().getColumn(1).setPreferredWidth(280);table.getColumnModel().getColumn(2).setPreferredWidth(58);table.getColumnModel().getColumn(2).setMaxWidth(75);
        table.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting())selectValue();});
        table.addPropertyChangeListener("tableCellEditor",e->{if(table.isEditing())invalidateGenerated();});
        JScrollPane inputScroll=ToolLayout.scrolling(input);inputScroll.setPreferredSize(new Dimension(260,54));
        inputScroll.setBorder(BorderFactory.createLineBorder(Desktop.BORDER,1,true));
        parse.putClientProperty("FlatLaf.style","arc: 8; background: "+AppTheme.hex(Desktop.BLUE)+"; foreground: #FFFFFF; borderWidth: 0");
        parse.setMargin(new Insets(6,16,6,16));
        JPanel sourceInner=new JPanel(new BorderLayout(10,0));sourceInner.setOpaque(false);sourceInner.setBorder(BorderFactory.createEmptyBorder(0,12,8,12));
        sourceInner.add(inputScroll,BorderLayout.CENTER);
        JPanel parseWrap=new JPanel(new BorderLayout());parseWrap.setOpaque(false);parseWrap.add(parse,BorderLayout.NORTH);
        sourceInner.add(parseWrap,BorderLayout.EAST);
        JPanel source=compactCard("原始 Deep Link",sourceInner,null);

        JPanel base=new JPanel(new BorderLayout(8,0));base.setOpaque(false);base.setBorder(BorderFactory.createEmptyBorder(0,12,8,12));
        String inputStyle="arc: 8; borderColor: "+AppTheme.hex(Desktop.BORDER);
        for(JTextField tf:new JTextField[]{scheme,route,fragment,packageName})tf.putClientProperty("FlatLaf.style",inputStyle);
        scheme.setPreferredSize(new Dimension(96,30));route.setPreferredSize(new Dimension(220,30));fragment.setPreferredSize(new Dimension(130,30));packageName.setPreferredSize(new Dimension(170,30));
        JComponent schemeField=ToolLayout.field("协议（不含 :）",scheme);schemeField.setPreferredSize(new Dimension(118,52));
        JComponent fragField=ToolLayout.field("Fragment（不含 #）",fragment);fragField.setPreferredSize(new Dimension(150,52));
        base.add(schemeField,BorderLayout.WEST);base.add(ToolLayout.field("主机与路径（如 //open/page）",route),BorderLayout.CENTER);base.add(fragField,BorderLayout.EAST);
        JPanel parameters=new JPanel(new BorderLayout());parameters.setOpaque(false);parameters.add(base,BorderLayout.NORTH);
        JScrollPane tableScroll=ToolLayout.scrolling(table);tableScroll.setBorder(BorderFactory.createMatteBorder(1,0,0,0,Desktop.BORDER));
        parameters.add(tableScroll);
        JPanel editor=new JPanel(new BorderLayout(0,8));editor.setOpaque(false);editor.setBorder(BorderFactory.createEmptyBorder(0,12,8,12));editor.add(selection,BorderLayout.NORTH);
        JScrollPane valScroll=ToolLayout.scrolling(valueEditor);valScroll.setBorder(BorderFactory.createLineBorder(Desktop.BORDER,1,true));
        editor.add(valScroll);
        generate.putClientProperty("FlatLaf.style","arc: 8; background: "+AppTheme.hex(Desktop.BLUE)+"; foreground: #FFFFFF; borderWidth: 0");
        JComponent parameterView=new ToolLayout.Auxiliary(ToolLayout.card("解析后的参数",parameters,ToolLayout.footer(add,remove,generate)),ToolLayout.card("参数值编辑",editor,ToolLayout.footer(ToolLayout.action("解码一层",()->codec(false)),ToolLayout.action("编码一层",()->codec(true)))),"参数值编辑",960);

        JScrollPane outputScroll=ToolLayout.scrolling(output);outputScroll.setPreferredSize(new Dimension(260,38));
        outputScroll.setBorder(BorderFactory.createLineBorder(Desktop.BORDER,1,true));
        JPanel genInner=new JPanel(new BorderLayout(10,0));genInner.setOpaque(false);genInner.setBorder(BorderFactory.createEmptyBorder(0,12,8,12));
        genInner.add(outputScroll,BorderLayout.CENTER);genInner.add(ToolLayout.row(copy,qr),BorderLayout.EAST);
        JPanel targetBar=new JPanel(new BorderLayout(0,3));targetBar.setOpaque(false);targetBar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1,0,0,0,ToolLayout.LINE),BorderFactory.createEmptyBorder(6,12,6,12)));
        targetBar.add(ToolLayout.row(ToolLayout.label("目标设备",12,false),device,ToolLayout.label("限定包名（可选）",12,false),packageName,jumpOriginal,jumpGenerated,details),BorderLayout.NORTH);
        targetBar.add(ToolLayout.wrap(feedback),BorderLayout.SOUTH);
        JPanel bottom=compactCard("生成结果与设备跳转",genInner,targetBar);
        JPanel content=new JPanel(new BorderLayout(0,8));content.setOpaque(false);content.add(source,BorderLayout.NORTH);content.add(parameterView);content.add(bottom,BorderLayout.SOUTH);JPanel page=new JPanel(new BorderLayout(0,6));page.setName("tool-page-deeplink");page.setOpaque(false);page.add(ToolLayout.note(ToolHelp.meta("deeplink")[0]),BorderLayout.NORTH);page.add(content);add(page);
        feedback.setForeground(ToolLayout.MUTED);selection.setForeground(ToolLayout.MUTED);
        ToolLayout.watch(()->{if(loading)return;model=null;parsedSource="";rows.fireTableDataChanged();selectValue();invalidateGenerated();message("输入已修改，请重新解析");updateActions();},input);
        ToolLayout.watch(()->{if(!loading)invalidateGenerated();},scheme,route,fragment);
        ToolLayout.watch(()->{if(loadingValue||model==null)return;int at=table.getSelectedRow();if(at<0||at>=model.params.size())return;DeepLinkModel.Param param=model.params.get(at);param.value=valueEditor.getText();if(!param.value.isEmpty())param.equals=true;rows.fireTableRowsUpdated(at,at);invalidateGenerated();},valueEditor);
        device.addActionListener(e->updateActions());refreshDevices();updateActions();
    }
    private static JPanel compactCard(String title,JComponent body,JComponent footer){
        JPanel p=new JPanel(new BorderLayout());
        p.setBackground(AppTheme.current().dark?Desktop.PANEL:Color.WHITE);
        p.setBorder(new ToolLayout.CardBorder());
        JPanel h=new JPanel(new BorderLayout());
        h.setOpaque(false);
        h.setBorder(BorderFactory.createEmptyBorder(7,12,5,12));
        h.add(ToolLayout.label(title,13,true));
        p.add(h,BorderLayout.NORTH);
        p.add(body,BorderLayout.CENTER);
        if(footer!=null)p.add(footer,BorderLayout.SOUTH);
        return p;
    }
    void message(String text){feedback.setText(text);feedback.setToolTipText(text);}
    void invalidateGenerated(){output.setText("");if(model!=null&&!loading)message("参数已修改，请重新生成链接");updateActions();}
    void updateActions(){
        boolean parsed=model!=null,generated=!output.getText().isEmpty();generate.setEnabled(parsed);add.setEnabled(parsed);remove.setEnabled(parsed&&table.getSelectedRow()>=0);
        scheme.setEnabled(parsed);route.setEnabled(parsed);fragment.setEnabled(parsed);copy.setEnabled(generated);qr.setEnabled(generated);parse.setEnabled(!input.getText().trim().isEmpty());
        Desktop.DeviceInfo chosen=(Desktop.DeviceInfo)device.getSelectedItem();boolean ready=chosen!=null&&chosen.online&&!chosen.ios()&&!busy;
        jumpOriginal.setEnabled(ready&&!input.getText().trim().isEmpty());jumpGenerated.setEnabled(ready&&generated);details.setEnabled(!execution.getText().isEmpty());
    }
    void parse(){
        try{DeepLinkModel next=DeepLinkModel.parse(input.getText());loading=true;model=next;parsedSource=input.getText().trim();scheme.setText(next.scheme);route.setText(next.route);fragment.setText(next.fragment);rows.fireTableDataChanged();if(!next.params.isEmpty())table.setRowSelectionInterval(0,0);selectValue();loading=false;invalidateGenerated();message("已解析 "+next.params.size()+" 个参数 · "+(next.queryEncoded?"已自动编码参数中的空格、换行等字符，原输入保留":"+ 保留原字符，修改后的空格编码为 %20"));}
        catch(IllegalArgumentException e){model=null;rows.fireTableDataChanged();selectValue();invalidateGenerated();message("解析失败："+e.getMessage());}
        finally{loading=false;updateActions();}
    }
    boolean commit(){return !table.isEditing()||table.getCellEditor().stopCellEditing();}
    void generate(){
        if(!commit())return;
        if(model==null||!parsedSource.equals(input.getText().trim())){message("请先解析当前输入的链接");return;}
        try{model.scheme=scheme.getText().trim();model.route=route.getText();model.fragment=fragment.getText();String generated=model.generate();output.setText(generated);output.setCaretPosition(0);message("链接已生成 · 可复制、生成二维码或跳转到目标设备");}
        catch(IllegalArgumentException e){output.setText("");message("生成失败："+e.getMessage());}updateActions();
    }
    void add(){if(model==null||!commit())return;model.params.add(new DeepLinkModel.Param());model.queryPresent=true;int at=model.params.size()-1;rows.fireTableRowsInserted(at,at);table.setRowSelectionInterval(at,at);table.scrollRectToVisible(table.getCellRect(at,0,true));invalidateGenerated();}
    void remove(){if(model==null||!commit())return;int at=table.getSelectedRow();if(at<0)return;model.params.remove(at);if(model.params.isEmpty())model.queryPresent=false;rows.fireTableRowsDeleted(at,at);if(!model.params.isEmpty())table.setRowSelectionInterval(Math.min(at,model.params.size()-1),Math.min(at,model.params.size()-1));selectValue();invalidateGenerated();}
    void selectValue(){
        loadingValue=true;int at=table.getSelectedRow();boolean selected=model!=null&&at>=0&&at<model.params.size();valueEditor.setEnabled(selected);valueEditor.setText(selected?model.params.get(at).value:"");valueEditor.setCaretPosition(0);selection.setText(selected?"参数 "+(at+1)+" · 完整参数值":"选中参数后编辑其完整值");loadingValue=false;updateActions();
    }
    void codec(boolean encode){if(!commit()||model==null||table.getSelectedRow()<0)return;try{valueEditor.setText(encode?DeepLinkModel.encode(valueEditor.getText()):DeepLinkModel.decode(valueEditor.getText()));message(encode?"参数值已编码一层，请重新生成链接":"参数值已解码一层，请重新生成链接");}catch(IllegalArgumentException e){message("解码失败："+e.getMessage());}}
    void copy(){if(output.getText().isEmpty())return;try{Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(output.getText()),null);message("生成后的链接已复制");}catch(IllegalStateException|HeadlessException e){message("剪贴板暂不可用，可在生成结果中手动复制");}}
    void qr(){
        if(output.getText().isEmpty())return;final String link=output.getText();host.qr.input.setText(link);host.showPage("qrcode");
        if(host.qr.worker==null)host.qr.generate();else {javax.swing.Timer pending=new javax.swing.Timer(40,null);pending.addActionListener(e->{if(!host.page.equals("qrcode")||!host.qr.input.getText().equals(link)){pending.stop();return;}if(host.qr.worker==null){pending.stop();host.qr.generate();}});pending.start();}
    }
    void refreshDevices(){
        StringBuilder key=new StringBuilder();for(Desktop.DeviceInfo d:owner.available)if(!d.ios())key.append(d.serial).append(d.label).append(d.online).append(d.state);
        if(key.toString().equals(deviceSignature)&&device.getItemCount()>0)return;deviceSignature=key.toString();
        Desktop.DeviceInfo previous=(Desktop.DeviceInfo)device.getSelectedItem();String desired=previous!=null?previous.serial:owner.active==null?"":owner.active.serial;List<Desktop.DeviceInfo> values=new ArrayList<>();for(Desktop.DeviceInfo d:owner.available)if(!d.ios())values.add(d);
        Desktop.DeviceInfo selected=null;for(Desktop.DeviceInfo d:values)if(d.serial.equals(desired))selected=d;
        if(previous!=null&&selected==null){selected=new Desktop.DeviceInfo(previous.serial,previous.label,false,"offline");values.add(selected);}
        device.removeAllItems();for(Desktop.DeviceInfo d:values)device.addItem(d);if(selected!=null)device.setSelectedItem(selected);else for(Desktop.DeviceInfo d:values)if(d.online){device.setSelectedItem(d);break;}
        device.setEnabled(!values.isEmpty());updateActions();
    }
    void jump(String text){
        if(busy)return;
        final String link;final ApplicationService.Target target;
        try{link=DeepLinkModel.validate(text);Desktop.DeviceInfo chosen=(Desktop.DeviceInfo)device.getSelectedItem();if(chosen==null||!chosen.online||chosen.ios())throw new IllegalArgumentException("请先选择在线 Android 设备");String pkg=packageName.getText().trim();if(!pkg.isEmpty()&&!AppInfo.validId(pkg))throw new IllegalArgumentException("限定包名格式无效");target=new ApplicationService.Target(chosen,pkg.isEmpty()?null:new AppInfo(pkg,pkg,"","",""));}
        catch(IllegalArgumentException e){message(e.getMessage());return;}
        if(!owner.applications.acquire(target)){message("目标设备正在执行其他应用操作，请稍后重试");return;}
        busy=true;message("正在跳转："+target.description()+(link.equals(text.trim())?"":" · 已自动编码参数中的特殊字符"));updateActions();
        jumpWorker=new SwingWorker<String,Void>(){
            protected String doInBackground()throws Exception{try{return service.open(target,link);}finally{owner.applications.release(target);}}
            protected void done(){busy=false;jumpWorker=null;try{String result=get();execution.setText("目标："+target.description()+"\n\n"+result);message("跳转指令已完成："+target.device.label+" · 可查看执行结果");}catch(Exception e){Throwable reason=e;while(reason.getCause()!=null)reason=reason.getCause();execution.setText("目标："+target.description()+"\n\n"+reason.getMessage());message("跳转失败："+target.device.label+" · "+reason.getMessage());}updateActions();}
        };jumpWorker.execute();
    }
    void details(){if(execution.getText().isEmpty()||GraphicsEnvironment.isHeadless())return;execution.setCaretPosition(0);JDialog dialog=new JDialog(SwingUtilities.getWindowAncestor(this),"Deep Link 执行结果",Dialog.ModalityType.MODELESS);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);dialog.add(ToolLayout.scrolling(execution));dialog.setSize(760,480);dialog.setLocationRelativeTo(this);dialog.setVisible(true);}
    final class Params extends AbstractTableModel {
        public int getRowCount(){return model==null?0:model.params.size();}public int getColumnCount(){return 3;}
        public String getColumnName(int c){return c==0?"参数名":c==1?"参数值":"包含 =";}public Class<?> getColumnClass(int c){return c==2?Boolean.class:String.class;}
        public boolean isCellEditable(int r,int c){return true;}
        public Object getValueAt(int r,int c){DeepLinkModel.Param p=model.params.get(r);return c==0?p.key:c==1?p.value:p.equals;}
        public void setValueAt(Object value,int r,int c){DeepLinkModel.Param p=model.params.get(r);if(c==0)p.key=Objects.toString(value,"");else if(c==1){p.value=Objects.toString(value,"");if(!p.value.isEmpty())p.equals=true;}else {p.equals=Boolean.TRUE.equals(value);if(!p.equals)p.value="";}fireTableRowsUpdated(r,r);selectValue();invalidateGenerated();}
    }
}
