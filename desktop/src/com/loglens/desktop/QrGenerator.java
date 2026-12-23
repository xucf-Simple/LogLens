package com.loglens.desktop;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/** Offline QR generation, plus an explicit fixed-device VIEW action. */
final class QrGenerator extends JPanel {
    final Desktop owner;final DeepLinkService links;
    final DeviceComboBox device=new DeviceComboBox();
    final JButton jump=ToolLayout.action("跳转链接",this::jump);
    final JLabel jumpFeedback=ToolLayout.label("选择在线 Android 设备后可直接跳转",12,false);
    final JComponent jumpStatusView=ToolLayout.wrap(jumpFeedback);
    SwingWorker<String,Void> jumpWorker;boolean jumping,refreshingDevices,disposed;String deviceSignature="";
    final JTextArea input=NetworkWorkspace.area(true);
    final JLabel feedback=ToolLayout.label("输入链接后，点击生成二维码",12,false);
    final JButton generate=ToolLayout.primary("生成二维码",this::generate);
    final JButton copy=ToolLayout.action("复制图片",this::copyImage);
    final JButton save=ToolLayout.action("保存 PNG…",this::saveImage);
    final Preview preview=new Preview();
    SwingWorker<Code,Void> worker;
    Code code;
    long revision;

    QrGenerator(Desktop owner){
        super(new BorderLayout());this.owner=owner;owner.workspace.toolActivity.watch(jumpFeedback,"qrcode",new String[][]{{"跳转指令已完成：","设备跳转","完成"},{"跳转失败：","设备跳转","失败"}});owner.workspace.toolActivity.watch(feedback,"qrcode",new String[][]{{"已生成 ·","生成二维码","完成"},{"生成失败","生成二维码","失败"}});links=new DeepLinkService(owner.applications);setOpaque(false);
        device.setRenderer(new DeviceRenderer());device.setPreferredSize(new Dimension(205,34));device.getAccessibleContext().setAccessibleName("二维码跳转目标设备（Android）");device.setName("qr-jump-device");jump.setName("qr-jump-link");
        JPanel target=new JPanel(new BorderLayout(8,0));target.setOpaque(false);target.setPreferredSize(new Dimension(350,36));target.add(ToolLayout.label("目标设备",12,false),BorderLayout.WEST);target.add(device);target.add(jump,BorderLayout.EAST);
        jumpFeedback.setForeground(ToolLayout.MUTED);
        input.setRows(5);input.setFont(new Font("Microsoft YaHei UI",0,14));
        input.getAccessibleContext().setAccessibleName("二维码链接");
        input.setToolTipText("支持网页链接和 App Deep Link；Ctrl+Enter 生成");
        input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,InputEvent.CTRL_DOWN_MASK),"generate-qr");
        input.getActionMap().put("generate-qr",new AbstractAction(){public void actionPerformed(ActionEvent e){generate();}});
        feedback.setForeground(ToolLayout.MUTED);
        JComponent editor=ToolLayout.form(
            ToolLayout.field("链接",ToolLayout.edit(input,5)),
            ToolLayout.row(generate,ToolLayout.action("清空",this::clear)),
            target,jumpStatusView,
            ToolLayout.note("支持 https://、http:// 和 App Deep Link。<br>链接按输入内容生成，首尾空白会自动去除。<br><br>二维码在本地生成；仅点击“跳转链接”才会向所选 Android 设备发送打开指令。<br>快捷键：Ctrl+Enter 生成二维码。"));
        JPanel result=new JPanel(new BorderLayout(0,8));result.setBackground(Color.WHITE);
        result.add(preview);JPanel message=new JPanel(new BorderLayout());message.setOpaque(false);
        message.setBorder(BorderFactory.createEmptyBorder(0,16,12,16));message.add(feedback);result.add(message,BorderLayout.SOUTH);
        add(ToolLayout.page("qrcode",ToolLayout.columns(
            ToolLayout.card("输入链接",editor,null),
            ToolLayout.card("二维码预览",result,ToolLayout.footer(copy,save)),.43,.50),null));
        invalidateCode("输入链接后，点击生成二维码");
        ToolLayout.watch(()->{revision++;invalidateCode(input.getText().trim().isEmpty()?"输入链接后，点击生成二维码":"链接已修改，请生成二维码");if(!jumping)jumpMessage(input.getText().trim().isEmpty()?"选择在线 Android 设备后可直接跳转":"点击跳转链接，在所选设备上打开当前输入");updateJump();},input);
        device.addActionListener(e->{if(!refreshingDevices){if(!jumping)jumpMessage("点击跳转链接，在所选设备上打开当前输入");updateJump();}});refreshDevices();
    }
    void invalidateCode(String text){code=null;preview.code=null;preview.repaint();copy.setEnabled(false);save.setEnabled(false);feedback.setText(text);feedback.setToolTipText(null);feedback.setForeground(ToolLayout.MUTED);}
    void clear(){input.setText("");input.requestFocusInWindow();}
    void generate(){
        if(worker!=null||disposed)return;
        final String text=input.getText().trim();final long requestedRevision=revision;
        if(text.isEmpty()){invalidateCode("请先输入链接");input.requestFocusInWindow();return;}
        invalidateCode("正在生成…");generate.setEnabled(false);
        worker=new SwingWorker<Code,Void>(){
            protected Code doInBackground() throws Exception{return encode(text);}
            protected void done(){
                worker=null;generate.setEnabled(true);
                if(disposed||revision!=requestedRevision)return;
                try{code=get();preview.code=code;preview.repaint();copy.setEnabled(true);save.setEnabled(true);feedback.setText("已生成 · 使用手机相机或扫码工具扫描");}
                catch(Exception e){Throwable cause=e instanceof ExecutionException?e.getCause():e;invalidateCode(cause instanceof WriterException||cause instanceof IllegalArgumentException?"链接过长，无法生成二维码，请缩短后重试":"生成失败，请重试");feedback.setForeground(new Color(196,57,65));}
            }
        };worker.execute();
    }
    void updateJump(){
        Desktop.DeviceInfo chosen=(Desktop.DeviceInfo)device.getSelectedItem();boolean ready=chosen!=null&&chosen.online&&!chosen.ios();
        jump.setEnabled(!disposed&&!jumping&&ready&&!input.getText().trim().isEmpty());
        jump.setToolTipText(jumping?"正在向已选定的设备发送跳转指令":!ready?"请先选择在线 Android 设备":"在所选设备上打开当前输入的链接，无需先生成二维码");
    }
    void refreshDevices(){
        if(disposed)return;java.util.List<Desktop.DeviceInfo> values=new java.util.ArrayList<>();StringBuilder signature=new StringBuilder();
        for(Desktop.DeviceInfo d:owner.available)if(!d.ios()){values.add(d);signature.append(d.serial).append('\0').append(d.label).append('\0').append(d.online).append('\0').append(d.state).append('\n');}
        if(signature.toString().equals(deviceSignature)&&device.getItemCount()>0)return;deviceSignature=signature.toString();
        Desktop.DeviceInfo previous=(Desktop.DeviceInfo)device.getSelectedItem();String desired=previous!=null?previous.serial:owner.active==null?"":owner.active.serial;Desktop.DeviceInfo selected=null;
        for(Desktop.DeviceInfo d:values)if(d.serial.equals(desired))selected=d;
        if(previous!=null&&selected==null){selected=new Desktop.DeviceInfo(previous.serial,previous.label,false,"offline");values.add(selected);}
        refreshingDevices=true;try{device.removeAllItems();for(Desktop.DeviceInfo d:values)device.addItem(d);if(selected!=null)device.setSelectedItem(selected);else for(Desktop.DeviceInfo d:values)if(d.online){device.setSelectedItem(d);break;}device.setEnabled(!values.isEmpty());}finally{refreshingDevices=false;}updateJump();
    }
    void jump(){
        if(jumping||disposed)return;refreshDevices();final String link;final ApplicationService.Target target;final long sentRevision=revision;
        try{link=DeepLinkModel.validate(input.getText());Desktop.DeviceInfo chosen=(Desktop.DeviceInfo)device.getSelectedItem();if(chosen==null||!chosen.online||chosen.ios())throw new IllegalArgumentException("请先选择在线 Android 设备");target=new ApplicationService.Target(chosen,null);}
        catch(IllegalArgumentException e){jumpMessage(e.getMessage());return;}
        if(!owner.applications.acquire(target)){jumpMessage("目标设备正在执行其他应用操作，请稍后重试");return;}
        jumping=true;updateJump();jumpMessage("正在跳转："+target.device.label);
        jumpWorker=new SwingWorker<String,Void>(){
            protected String doInBackground()throws Exception{try{return links.open(target,link);}finally{owner.applications.release(target);}}
            protected void done(){jumping=false;jumpWorker=null;if(disposed)return;try{String result=get();jumpMessage("跳转指令已完成："+target.device.label+(sentRevision==revision?"":" · 当前输入已修改"));jumpFeedback.setToolTipText("目标："+target.description()+"\n"+result);}catch(Exception e){Throwable cause=e;while(cause.getCause()!=null)cause=cause.getCause();jumpMessage("跳转失败："+target.device.label+" · "+cause.getMessage());}refreshDevices();updateJump();}
        };jumpWorker.execute();
    }
    void jumpMessage(String text){jumpFeedback.setText(text);jumpFeedback.setToolTipText(text);}
    void close(){disposed=true;if(worker!=null)worker.cancel(true);updateJump();}
    static Code encode(String text) throws WriterException {
        if(text==null||text.trim().isEmpty())throw new IllegalArgumentException("empty QR content");
        if(text.length()>3000||text.getBytes(StandardCharsets.UTF_8).length>2331)throw new WriterException("QR content too long");
        Map<EncodeHintType,Object> hints=new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.CHARACTER_SET,"UTF-8");hints.put(EncodeHintType.ERROR_CORRECTION,ErrorCorrectionLevel.M);hints.put(EncodeHintType.MARGIN,4);
        return new Code(new QRCodeWriter().encode(text,BarcodeFormat.QR_CODE,0,0,hints));
    }
    void copyImage(){
        if(code==null)return;
        try{copyTo(Toolkit.getDefaultToolkit().getSystemClipboard());feedback.setText("二维码图片已复制");}
        catch(IllegalStateException|HeadlessException e){feedback.setText("剪贴板暂不可用，请重试或保存 PNG");}
    }
    void copyTo(Clipboard clipboard){if(code!=null)clipboard.setContents(new ImageTransfer(code.image),null);}
    void saveImage(){
        if(code==null)return;Code selected=code;
        JFileChooser chooser=new JFileChooser(StoragePaths.exports().toFile());chooser.setDialogTitle("保存二维码图片");chooser.setSelectedFile(new File("LogLens-二维码.png"));
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PNG 图片 (*.png)","png"));chooser.setAcceptAllFileFilterUsed(false);
        if(chooser.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        File file=pngFile(chooser.getSelectedFile());
        if(file.exists()&&JOptionPane.showConfirmDialog(this,"文件已存在，是否替换？","保存二维码",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        try{writePng(selected,file);feedback.setText("二维码已保存");feedback.setToolTipText(file.getAbsolutePath());}
        catch(IOException e){feedback.setText("保存失败，请检查目录权限或更换位置");}
    }
    static File pngFile(File file){return file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".png")?file:new File(file.getParentFile(),file.getName()+".png");}
    static void writePng(Code code,File file) throws IOException {if(!ImageIO.write(code.image,"png",file))throw new IOException("PNG encoder unavailable");}
    static final class Code {
        final BitMatrix modules;final BufferedImage image;
        Code(BitMatrix modules){this.modules=modules;int scale=Math.max(1,1024/modules.getWidth());image=new BufferedImage(modules.getWidth()*scale,modules.getHeight()*scale,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();draw(g,0,0,scale);g.dispose();}
        void draw(Graphics2D g,int x,int y,int scale){int size=modules.getWidth();g.setColor(Color.WHITE);g.fillRect(x,y,size*scale,size*scale);g.setColor(Color.BLACK);for(int r=0;r<size;r++)for(int c=0;c<size;c++)if(modules.get(c,r))g.fillRect(x+c*scale,y+r*scale,scale,scale);}
    }
    static final class Preview extends JPanel {
        Code code;
        Preview(){setPreferredSize(new Dimension(420,420));setMinimumSize(new Dimension(120,120));getAccessibleContext().setAccessibleName("二维码预览");}
        protected void paintComponent(Graphics raw){super.paintComponent(raw);Graphics2D g=(Graphics2D)raw.create();g.setColor(Desktop.BG);g.fillRect(0,0,getWidth(),getHeight());
            if(code!=null){int modules=code.modules.getWidth(),scale=Math.min(Math.min(getWidth()-32,getHeight()-32),480)/modules;if(scale>0){int qrSize=modules*scale,qx=(getWidth()-qrSize)/2,qy=(getHeight()-qrSize)/2;if(AppTheme.current().dark){g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setColor(Color.WHITE);g.fillRoundRect(qx-10,qy-10,qrSize+20,qrSize+20,14,14);}code.draw(g,qx,qy,scale);}else placeholder(g,"请放大窗口查看二维码");}
            else placeholder(g,"生成后在此显示二维码");g.dispose();}
        void placeholder(Graphics2D g,String text){g.setFont(new Font("Microsoft YaHei UI",0,13));g.setColor(ToolLayout.MUTED);g.drawString(text,Math.max(8,(getWidth()-g.getFontMetrics().stringWidth(text))/2),Math.max(24,getHeight()/2));}
    }
    static final class ImageTransfer implements Transferable {
        final BufferedImage image;ImageTransfer(BufferedImage image){this.image=image;}
        public DataFlavor[] getTransferDataFlavors(){return new DataFlavor[]{DataFlavor.imageFlavor};}
        public boolean isDataFlavorSupported(DataFlavor flavor){return DataFlavor.imageFlavor.equals(flavor);}
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {if(!isDataFlavorSupported(flavor))throw new UnsupportedFlavorException(flavor);return image;}
    }
}
