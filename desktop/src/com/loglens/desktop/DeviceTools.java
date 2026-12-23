package com.loglens.desktop;
import java.awt.*;import java.awt.datatransfer.*;import java.awt.event.*;import java.awt.image.*;import java.io.*;import java.net.*;import java.nio.charset.StandardCharsets;import java.nio.file.*;import java.util.*;import java.util.List;import java.util.concurrent.*;import javax.swing.*;import javax.imageio.ImageIO;

/** Fixed, user-triggered device operations. Never invoked by UI preview tests. */
final class DeviceTools {
    final Set<String> captures=ConcurrentHashMap.newKeySet();final Desktop owner;final Set<String> recording=Collections.synchronizedSet(new HashSet<>());final Map<String,Runnable> stops=new ConcurrentHashMap<>();
    void stopAll(){for(Runnable stop:stops.values())stop.run();ScreenshotExtras.closeAllPins();}
    DeviceTools(Desktop owner){this.owner=owner;}
    static void vmExit(Socket socket,int exitCode)throws IOException{socket.setSoTimeout(5000);byte[] handshake="JDWP-Handshake".getBytes(StandardCharsets.US_ASCII);socket.getOutputStream().write(handshake);socket.getOutputStream().flush();byte[] response=new byte[handshake.length];new DataInputStream(socket.getInputStream()).readFully(response);if(!Arrays.equals(handshake,response))throw new IOException("调试协议握手失败");DataOutputStream output=new DataOutputStream(socket.getOutputStream());output.writeInt(15);output.writeInt(1);output.writeByte(0);output.writeByte(1);output.writeByte(10);output.writeInt(exitCode);output.flush();}
    void terminate(Desktop.Session session,String action){com.loglens.core.Record r=session.editor.selected();if(r==null)return;Integer pid=session.jdwp.contains(r.pid)?r.pid:null;if(pid==null)for(Integer candidate:session.jdwp){String[] names=session.names.get(candidate);if(names!=null&&names[0].equals(r.process)){pid=candidate;break;}}if(pid==null){session.message("该日志对应的进程已不再处于可调试状态");return;}final int targetPid=pid;final String serial=session.serial;
        owner.work.submit(()->{String forward=null;try{if(action.equals("kill")){forward=owner.adb.exec("-s",serial,"forward","tcp:0","jdwp:"+targetPid).trim();int port=Integer.parseInt(forward);try(Socket socket=new Socket()){socket.connect(new InetSocketAddress("127.0.0.1",port),5000);vmExit(socket,1);}}
            else if(action.equals("force-stop"))owner.adb.exec("-s",serial,"shell","am","force-stop",r.app);else owner.adb.exec("-s",serial,"shell","am","crash",r.app);session.message("日志操作 · "+ChineseUi.action(action)+"，已提交命令，目标进程："+r.process);
        }catch(Exception e){session.message("日志操作 · "+ChineseUi.action(action)+"，操作失败："+e.getMessage());}finally{if(forward!=null)try{owner.adb.exec("-s",serial,"forward","--remove","tcp:"+forward);}catch(Exception ignored){}}});
    }
    void screenshot(Desktop.Session session){
        Desktop.DeviceInfo device=(Desktop.DeviceInfo)session.device.getSelectedItem();if(device==null||!device.online||device.ios()||session.file){session.message("请选择在线的 Android 设备后再截图");return;}
        String serial=device.serial;if(captures.contains(serial)){session.message("该设备正在截图，请稍候");return;}Screenshot shot=new Screenshot(serial,null);shot.session=session;shot.show();
    }
    BufferedImage capture(String serial)throws IOException{return ScreenshotImages.decode(owner.adb.bytes(64*1024*1024,15000,"-s",serial,"exec-out","screencap","-p"));}
    final class Screenshot {
        final String serial;BufferedImage original;int rotation,previewRevision;boolean loading,closed;Desktop.Session session;
        final JLabel preview=new JLabel(),status=new JLabel(" "),toolHint=new JLabel(" ");
        final JComboBox<String> scale=new JComboBox<>(new String[]{"100%","50%","25%"});
        final JComboBox<String> decoration=new JComboBox<>(new String[]{"原始矩形","圆角卡片"});
        final JComboBox<String> viewZoom=new JComboBox<>(new String[]{"适应窗口","50%","75%","100%","150%","200%"});
        JDialog dialog;
        JPanel rootPanel;
        final JButton rotateLeft,rotateRight,reloadButton=new JButton("重新截图"),copyButton=new JButton("复制图片"),saveButton=new JButton("保存 PNG…");
        final JButton undoButton=new JButton("撤销"),redoButton=new JButton("重做"),clearButton=new JButton("清空");
        final JButton pinButton=new JButton("贴到屏幕"),ocrButton=new JButton("提取文字"),watermarkButton=new JButton("水印"),shareButton=new JButton("分享");
        final Map<ScreenshotEditor.Tool,JToggleButton> toolButtons=new EnumMap<>(ScreenshotEditor.Tool.class);
        final List<JToggleButton> colorButtons=new ArrayList<>(),sizeButtons=new ArrayList<>();
        final JPanel styleStrip=new JPanel(new BorderLayout(8,0)),colorGroup=new JPanel(new FlowLayout(FlowLayout.LEFT,3,0));
        final ScreenshotEditor editor;
        private boolean syncingViewZoom;

        Screenshot(String serial,BufferedImage image){
            this.serial=serial;
            this.original=image;
            this.editor=new ScreenshotEditor(owner,()->rotation,r->rotation=r,this::syncEditorUi);
            if(image!=null)editor.setSourceImage(image,deviceMetaSummary());
            rotateLeft=rotationButton(false);
            rotateRight=rotationButton(true);
            reloadButton.addActionListener(e->reload());
            copyButton.addActionListener(e->copyImage());
            saveButton.addActionListener(e->saveImage());
            initEditorControls();
        }

        private String deviceMetaSummary(){
            String dev=serial;
            String app=currentAppPackage();
            if(session!=null){
                Object sel=session.device.getSelectedItem();
                if(sel instanceof Desktop.DeviceInfo){
                    String lbl=((Desktop.DeviceInfo)sel).label;
                    if(lbl!=null&&!lbl.trim().isEmpty())dev=lbl.trim();
                }
            }
            return app.isEmpty()?dev:(dev+" · "+app);
        }

        private String currentAppPackage(){
            if(session!=null&&session.applications!=null){
                String pkg=session.applications.currentPackageId();
                if(pkg!=null&&!pkg.isEmpty())return pkg;
            }
            return "";
        }

        private void initEditorControls(){
            Font uiFont=new Font("Microsoft YaHei UI",Font.PLAIN,12);
            for(ScreenshotEditor.Tool t:ScreenshotEditor.Tool.values()){
                JToggleButton tb=new JToggleButton(t.label,ScreenshotEditor.icon(t.iconKind,null));
                tb.setFont(uiFont);
                tb.setToolTipText(t.tip);
                tb.setMargin(new Insets(3,7,3,7));
                tb.setFocusPainted(false);
                tb.putClientProperty("JButton.buttonType","roundRect");
                tb.addActionListener(e->editor.selectTool(t));
                toolButtons.put(t,tb);
            }
            undoButton.setIcon(ScreenshotEditor.icon("undo",null));
            redoButton.setIcon(ScreenshotEditor.icon("redo",null));
            pinButton.setIcon(ScreenshotEditor.icon("pin",null));
            ocrButton.setIcon(ScreenshotEditor.icon("ocr",null));
            watermarkButton.setIcon(ScreenshotEditor.icon("watermark",null));
            shareButton.setIcon(ScreenshotEditor.icon("share",null));

            for(JButton b:new JButton[]{reloadButton,undoButton,redoButton,clearButton,copyButton,saveButton,pinButton,ocrButton,watermarkButton,shareButton}){
                b.setFont(uiFont);
                b.setFocusPainted(false);
                b.setMargin(new Insets(4,9,4,9));
                b.putClientProperty("JButton.buttonType","roundRect");
            }
            copyButton.setBackground(new Color(22,93,255));
            copyButton.setForeground(Color.WHITE);
            copyButton.setFont(new Font("Microsoft YaHei UI",Font.BOLD,12));
            copyButton.setToolTipText("复制合成标注与水印后的截图到剪贴板 · Ctrl+C");
            saveButton.setToolTipText("导出 PNG 图片到本地 · Ctrl+S");
            undoButton.setToolTipText("撤销上一步标注或裁剪 · Ctrl+Z");
            redoButton.setToolTipText("重做 · Ctrl+Y / Ctrl+Shift+Z");
            clearButton.setToolTipText("清空全部标注并恢复未裁剪原图");
            pinButton.setToolTipText("将当前截图变成置顶无边框悬浮贴图（支持拖动、滚轮缩放、透明度调节）");
            ocrButton.setToolTipText("使用本机 Windows 离线 OCR 提取截图中的中英文文本");
            watermarkButton.setToolTipText("配置防泄密斜向水印或测试设备信息角标");
            shareButton.setToolTipText("复制为 PNG 文件、生成带设备信息的提单卡片、定位文件夹或发送到翻译工具");
            scale.setToolTipText("复制与导出图片时的分辨率比例");
            decoration.setToolTipText("输出图片边框样式");
            viewZoom.setToolTipText("画布预览缩放（也可按住 Ctrl + 鼠标滚轮缩放）");

            undoButton.addActionListener(e->editor.undo());
            redoButton.addActionListener(e->editor.redo());
            clearButton.addActionListener(e->{
                editor.clearAnnotations();
                status.setText("已清空全部标注与裁剪");
            });
            pinButton.addActionListener(e->{
                if(original==null||loading)return;
                ScreenshotExtras.pinToScreen(owner,dialog,output(),mediaName("png"),status::setText);
            });
            ocrButton.addActionListener(e->{
                if(original==null||loading)return;
                ScreenshotExtras.showOcrDialog(dialog,owner,editor::renderForOcr,status::setText);
            });
            watermarkButton.addActionListener(e->ScreenshotExtras.showWatermarkDialog(dialog,editor,this::syncEditorUi));
            shareButton.addActionListener(e->{
                if(original==null||loading)return;
                JPopupMenu menu=ScreenshotExtras.buildShareMenu(
                    owner,dialog,this::output,()->mediaName("png"),
                    serial,currentAppPackage(),editor.captureTimeLabel,status::setText);
                menu.show(shareButton,0,shareButton.getHeight()+2);
            });

            // Style strip: color swatches + 3 stroke/font sizes + contextual tool hint
            styleStrip.setBackground(new Color(247,249,252));
            styleStrip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1,0,1,0,new Color(226,232,240)),
                BorderFactory.createEmptyBorder(4,10,4,10)));
            JPanel leftStyle=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));
            leftStyle.setOpaque(false);
            colorGroup.setOpaque(false);
            JLabel colorLbl=new JLabel("颜色：");
            colorLbl.setFont(uiFont);
            colorGroup.add(colorLbl);
            for(int i=0;i<ScreenshotEditor.PALETTE.length;i++){
                final Color c=ScreenshotEditor.PALETTE[i];
                JToggleButton swatch=new JToggleButton(ScreenshotEditor.colorSwatch(c,false));
                swatch.setToolTipText(ScreenshotEditor.PALETTE_NAMES[i]);
                swatch.setPreferredSize(new Dimension(24,24));
                swatch.setMargin(new Insets(1,1,1,1));
                swatch.setContentAreaFilled(false);
                swatch.setBorderPainted(false);
                swatch.setFocusPainted(false);
                swatch.addActionListener(e->{
                    editor.activeColor=c;
                    syncEditorUi();
                });
                colorButtons.add(swatch);
                colorGroup.add(swatch);
            }
            leftStyle.add(colorGroup);

            JPanel sizeGroup=new JPanel(new FlowLayout(FlowLayout.LEFT,3,0));
            sizeGroup.setOpaque(false);
            JLabel sizeLbl=new JLabel("  粗细/字号：");
            sizeLbl.setFont(uiFont);
            sizeGroup.add(sizeLbl);
            for(int i=0;i<ScreenshotEditor.SIZE_LABELS.length;i++){
                final int idx=i;
                JToggleButton sb=new JToggleButton(ScreenshotEditor.SIZE_LABELS[i]);
                sb.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,11));
                sb.setMargin(new Insets(2,8,2,8));
                sb.setFocusPainted(false);
                sb.putClientProperty("JButton.buttonType","roundRect");
                sb.addActionListener(e->{
                    editor.activeSizeIdx=idx;
                    syncEditorUi();
                });
                sizeButtons.add(sb);
                sizeGroup.add(sb);
            }
            leftStyle.add(sizeGroup);

            toolHint.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,11));
            toolHint.setForeground(Desktop.MUTED);
            styleStrip.add(leftStyle,BorderLayout.WEST);
            styleStrip.add(toolHint,BorderLayout.EAST);

            viewZoom.addActionListener(e->{
                if(syncingViewZoom)return;
                int idx=viewZoom.getSelectedIndex();
                editor.viewZoomPercent=idx<=0?0:new int[]{0,50,75,100,150,200}[idx];
                editor.canvas.revalidate();
                editor.canvas.repaint();
            });
            syncEditorUi();
        }

        private void syncEditorUi(){
            for(Map.Entry<ScreenshotEditor.Tool,JToggleButton> entry:toolButtons.entrySet()){
                entry.getValue().setSelected(editor.activeTool==entry.getKey());
            }
            for(int i=0;i<colorButtons.size();i++){
                Color c=ScreenshotEditor.PALETTE[i];
                boolean sel=c.equals(editor.activeColor);
                JToggleButton btn=colorButtons.get(i);
                btn.setSelected(sel);
                btn.setIcon(ScreenshotEditor.colorSwatch(c,sel));
            }
            for(int i=0;i<sizeButtons.size();i++){
                sizeButtons.get(i).setSelected(editor.activeSizeIdx==i);
            }
            boolean ready=original!=null&&!loading;
            undoButton.setEnabled(ready&&editor.canUndo());
            redoButton.setEnabled(ready&&editor.canRedo());
            clearButton.setEnabled(ready&&editor.hasEdits());

            boolean showStyle=editor.activeTool!=ScreenshotEditor.Tool.NONE;
            styleStrip.setVisible(showStyle);
            colorGroup.setVisible(editor.activeTool!=ScreenshotEditor.Tool.MOSAIC&&editor.activeTool!=ScreenshotEditor.Tool.CROP);
            if(editor.activeTool==ScreenshotEditor.Tool.STEP){
                toolHint.setText("单击盖章（下一个：#"+editor.nextStepNumber+"）· 按住拖动可拉出指向箭头");
            }else if(editor.activeTool!=ScreenshotEditor.Tool.NONE){
                toolHint.setText(editor.activeTool.tip);
            }else{
                toolHint.setText("");
            }

            if(editor.watermark.enabled){
                watermarkButton.setText("水印 · 已开");
                watermarkButton.setForeground(new Color(22,93,255));
            }else{
                watermarkButton.setText("水印");
                watermarkButton.setForeground(Desktop.TEXT);
            }

            if(editor.viewZoomPercent==0&&viewZoom.getSelectedIndex()!=0){
                syncingViewZoom=true;
                viewZoom.setSelectedIndex(0);
                syncingViewZoom=false;
            }
        }

        JButton rotationButton(boolean clockwise){
            String title=clockwise?"向右旋转 90°":"向左旋转 90°";
            JButton button=Desktop.icon(clockwise?"rotate-right":"rotate-left",title,()->{
                editor.rotate(clockwise);
                refresh();
            });
            button.setPreferredSize(new Dimension(30,28));
            button.getAccessibleContext().setAccessibleName(title);
            return button;
        }

        BufferedImage output(){
            if(original==null)throw new IllegalStateException("截图尚未完成");
            if(!editor.hasImage())editor.setSourceImage(original,deviceMetaSummary());
            return editor.renderOutput(percent(),decoration.getSelectedIndex());
        }

        int percent(){return scale.getSelectedIndex()==0?100:scale.getSelectedIndex()==1?50:25;}

        void updateControls(){
            boolean ready=original!=null&&!loading;
            for(JComponent c:new JComponent[]{rotateLeft,rotateRight,scale,decoration,viewZoom,copyButton,saveButton,pinButton,ocrButton,watermarkButton,shareButton}){
                c.setEnabled(ready);
            }
            for(JToggleButton tb:toolButtons.values())tb.setEnabled(ready);
            reloadButton.setEnabled(!loading);
            reloadButton.setText(loading?"正在截图…":"重新截图");
            syncEditorUi();
        }

        void refresh(){
            if(original==null||closed)return;
            if(!editor.hasImage())editor.setSourceImage(original,deviceMetaSummary());
            editor.canvas.revalidate();
            editor.canvas.repaint();
            final BufferedImage image=original;
            final int angle=rotation,size=percent(),revision=++previewRevision;
            owner.work.submit(()->{
                BufferedImage thumb=ScreenshotImages.preview(image,angle,size);
                SwingUtilities.invokeLater(()->{
                    if(closed||revision!=previewRevision||image!=original)return;
                    preview.setText("");
                    preview.setIcon(new ImageIcon(thumb));
                });
            });
        }

        void reload(){
            if(closed||loading)return;
            if(!captures.add(serial)){status.setText("该设备正在截图，请稍候再试");return;}
            loading=true;previewRevision++;updateControls();status.setText("正在获取设备画面…");
            if(original==null)preview.setText("正在截图，请稍候…");
            if(session!=null)session.message("正在截取设备屏幕…");
            final long start=System.nanoTime();
            final int angle=rotation,size=percent(),revision=previewRevision;
            owner.work.submit(()->{
                try{
                    BufferedImage image=capture(serial);
                    BufferedImage thumb=ScreenshotImages.preview(image,angle,size);
                    double elapsed=(System.nanoTime()-start)/1e9;
                    SwingUtilities.invokeLater(()->{
                        if(closed)return;
                        loading=false;
                        original=image;
                        editor.setSourceImage(image,deviceMetaSummary());
                        updateControls();
                        status.setText(String.format(Locale.ROOT,"截图完成 · %d × %d · %.2f 秒",image.getWidth(),image.getHeight(),elapsed));
                        if(revision==previewRevision){preview.setText("");preview.setIcon(new ImageIcon(thumb));}
                        else refresh();
                        if(session!=null)session.message(status.getText());
                    });
                }catch(Exception error){
                    SwingUtilities.invokeLater(()->{
                        if(closed)return;
                        loading=false;
                        updateControls();
                        status.setText("截图失败："+Objects.toString(error.getMessage(),error.toString()));
                        status.setToolTipText(status.getText());
                        if(original==null)preview.setText("截图失败，可点击“重新截图”重试");
                        if(session!=null)session.message(status.getText());
                    });
                }finally{captures.remove(serial);}
            });
        }

        void copyImage(){
            if(original==null||loading)return;
            editor.canvas.commitInlineText();
            final BufferedImage image=output();
            try{
                ScreenshotExtras.copyImage(image);
                status.setText("已复制截图（"+image.getWidth()+" × "+image.getHeight()+" px"+(editor.annotationCount()>0?" · 含 "+editor.annotationCount()+" 处标注":"")+(editor.watermark.enabled?" · 含水印":"")+"）");
            }catch(Exception error){
                status.setText("复制失败："+error.getMessage());
            }
        }

        void saveImage(){
            if(original==null||loading)return;
            editor.canvas.commitInlineText();
            JFileChooser chooser=new JFileChooser(owner.prefs.get("screenshotFolder",StoragePaths.directory("Screenshots").toString()));
            chooser.setSelectedFile(new File(mediaName("png")));
            if(chooser.showSaveDialog(dialog)!=JFileChooser.APPROVE_OPTION)return;
            File f=chooser.getSelectedFile();
            if(f.exists()&&JOptionPane.showConfirmDialog(dialog,"是否覆盖文件："+f.getName()+"?","保存",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
            try{
                BufferedImage img=output();
                ImageIO.write(img,"png",f);
                owner.prefs.put("screenshotFolder",f.getParent());
                status.setText("已保存 PNG："+f.getAbsolutePath()+"（"+img.getWidth()+" × "+img.getHeight()+"）");
                postSave(f);
            }catch(Exception ex){
                JOptionPane.showMessageDialog(dialog,ex.getMessage());
            }
        }

        void close(){
            if(closed)return;
            closed=true;
            previewRevision++;
            if(loading&&session!=null)session.message("截图窗口已关闭");
        }

        JPanel buildContent(){
            if(rootPanel!=null)return rootPanel;
            JPanel root=new JPanel(new BorderLayout(0,8));
            root.setBackground(Desktop.BG);
            root.setBorder(BorderFactory.createEmptyBorder(10,12,10,12));

            JPanel north=new JPanel(new BorderLayout(0,6));
            north.setOpaque(false);

            JPanel toolbar=new JPanel(new FlowLayout(FlowLayout.LEFT,4,2));
            toolbar.setOpaque(false);
            toolbar.add(reloadButton);
            toolbar.add(rotateLeft);
            toolbar.add(rotateRight);
            toolbar.add(toolbarDivider());
            for(ScreenshotEditor.Tool t:ScreenshotEditor.Tool.values()){
                toolbar.add(toolButtons.get(t));
            }
            toolbar.add(toolbarDivider());
            toolbar.add(undoButton);
            toolbar.add(redoButton);
            toolbar.add(clearButton);

            north.add(toolbar,BorderLayout.NORTH);
            north.add(styleStrip,BorderLayout.SOUTH);
            root.add(north,BorderLayout.NORTH);

            JScrollPane scroll=new JScrollPane(editor.canvas);
            scroll.setBorder(BorderFactory.createLineBorder(Desktop.BORDER));
            scroll.getVerticalScrollBar().setUnitIncrement(24);
            scroll.getHorizontalScrollBar().setUnitIncrement(24);
            root.add(scroll,BorderLayout.CENTER);

            JPanel bottom=new JPanel(new BorderLayout(4,6));
            bottom.setOpaque(false);

            JPanel actionBar=new JPanel(new BorderLayout(8,0));
            actionBar.setOpaque(false);

            JPanel leftActions=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));
            leftActions.setOpaque(false);
            leftActions.add(copyButton);
            leftActions.add(saveButton);
            leftActions.add(pinButton);
            leftActions.add(ocrButton);
            leftActions.add(watermarkButton);
            leftActions.add(shareButton);

            JPanel rightOptions=new JPanel(new FlowLayout(FlowLayout.RIGHT,5,0));
            rightOptions.setOpaque(false);
            Font small=new Font("Microsoft YaHei UI",Font.PLAIN,12);
            JLabel zoomLbl=new JLabel("预览：");zoomLbl.setFont(small);
            JLabel scaleLbl=new JLabel("输出：");scaleLbl.setFont(small);
            rightOptions.add(zoomLbl);
            rightOptions.add(viewZoom);
            rightOptions.add(scaleLbl);
            rightOptions.add(scale);
            rightOptions.add(decoration);
            JButton saveCfgBtn=new JButton(new AbstractAction("保存设置…"){
                public void actionPerformed(ActionEvent e){configureSave();}
            });
            saveCfgBtn.setFont(small);
            saveCfgBtn.setMargin(new Insets(4,8,4,8));
            rightOptions.add(saveCfgBtn);

            scale.addActionListener(e->refresh());
            decoration.addActionListener(e->refresh());

            actionBar.add(leftActions,BorderLayout.WEST);
            actionBar.add(rightOptions,BorderLayout.EAST);

            bottom.add(actionBar,BorderLayout.NORTH);
            status.setForeground(Desktop.MUTED);
            status.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,12));
            bottom.add(status,BorderLayout.SOUTH);
            root.add(bottom,BorderLayout.SOUTH);

            bindShortcuts(root);
            rootPanel=root;
            return root;
        }

        private JComponent toolbarDivider(){
            JPanel sep=new JPanel();
            sep.setPreferredSize(new Dimension(1,22));
            sep.setBackground(new Color(216,222,233));
            return sep;
        }

        private void bindShortcuts(JComponent root){
            InputMap im=root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
            ActionMap am=root.getActionMap();

            im.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z,InputEvent.CTRL_DOWN_MASK),"shot-undo");
            am.put("shot-undo",new AbstractAction(){
                public void actionPerformed(ActionEvent e){if(!isEditingText())editor.undo();}
            });
            im.put(KeyStroke.getKeyStroke(KeyEvent.VK_Y,InputEvent.CTRL_DOWN_MASK),"shot-redo");
            im.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z,InputEvent.CTRL_DOWN_MASK|InputEvent.SHIFT_DOWN_MASK),"shot-redo");
            am.put("shot-redo",new AbstractAction(){
                public void actionPerformed(ActionEvent e){if(!isEditingText())editor.redo();}
            });
            im.put(KeyStroke.getKeyStroke(KeyEvent.VK_C,InputEvent.CTRL_DOWN_MASK),"shot-copy");
            am.put("shot-copy",new AbstractAction(){
                public void actionPerformed(ActionEvent e){if(!isEditingText())copyImage();}
            });
            im.put(KeyStroke.getKeyStroke(KeyEvent.VK_S,InputEvent.CTRL_DOWN_MASK),"shot-save");
            am.put("shot-save",new AbstractAction(){
                public void actionPerformed(ActionEvent e){if(!isEditingText())saveImage();}
            });
            im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"shot-enter");
            am.put("shot-enter",new AbstractAction(){
                public void actionPerformed(ActionEvent e){
                    if(!isEditingText()&&editor.canvas.pendingCrop!=null){
                        if(editor.applyCrop(editor.canvas.pendingCrop)){
                            status.setText("已完成局部裁剪");
                            refresh();
                        }
                    }
                }
            });
            im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),"shot-esc");
            am.put("shot-esc",new AbstractAction(){
                public void actionPerformed(ActionEvent e){
                    if(isEditingText())return;
                    if(editor.canvas.pendingCrop!=null){
                        editor.canvas.pendingCrop=null;
                        editor.canvas.doLayout();
                        editor.canvas.repaint();
                    }else if(editor.activeTool!=ScreenshotEditor.Tool.NONE){
                        editor.selectTool(ScreenshotEditor.Tool.NONE);
                    }
                }
            });
        }

        private boolean isEditingText(){
            Component focus=KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            return focus instanceof javax.swing.text.JTextComponent&&SwingUtilities.isDescendingFrom(focus,rootPanel);
        }

        void show(){
            dialog=new JDialog(owner.frame,"设备截图 · "+serial,false);
            dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            dialog.addWindowListener(new WindowAdapter(){
                public void windowClosing(WindowEvent event){close();}
                public void windowClosed(WindowEvent event){close();}
            });
            dialog.setContentPane(buildContent());
            Dimension scr=Toolkit.getDefaultToolkit().getScreenSize();
            int w=Math.min(1140,Math.max(860,scr.width-80));
            int h=Math.min(860,Math.max(640,scr.height-80));
            dialog.setSize(w,h);
            dialog.setLocationRelativeTo(owner.frame);
            updateControls();
            dialog.setVisible(true);
            if(original==null)reload();else refresh();
        }
    }
    String mediaName(String extension){int counter=owner.prefs.getInt("mediaCounter",1);String value=owner.prefs.get("mediaTemplate","{type}-{datetime}-{counter}").replace("{type}",extension.equals("png")?"截图":"录屏").replace("{datetime}",new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date())).replace("{counter}",String.valueOf(counter));value=value.replaceAll("[\\\\/:*?\"<>|]","_");return value+"."+extension;}
    void configureSave(){JPanel p=new JPanel(new GridLayout(0,2,8,8));JTextField template=new JTextField(owner.prefs.get("mediaTemplate","{type}-{datetime}-{counter}"));JComboBox<String> post=new JComboBox<>(new String[]{"无","打开所在文件夹","打开文件"});post.setSelectedIndex(owner.prefs.getInt("mediaPostSave",0));p.add(new JLabel("文件名模板"));template.setToolTipText("{type}：类型 · {datetime}：日期时间 · {counter}：编号");p.add(template);p.add(new JLabel("保存后操作"));p.add(post);if(JOptionPane.showConfirmDialog(owner.frame,p,"保存设置",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){owner.prefs.put("mediaTemplate",template.getText());owner.prefs.putInt("mediaPostSave",post.getSelectedIndex());}}
    void postSave(File file)throws IOException{owner.prefs.putInt("mediaCounter",owner.prefs.getInt("mediaCounter",1)+1);int action=owner.prefs.getInt("mediaPostSave",0);if(action==2)java.awt.Desktop.getDesktop().open(file);else if(action==1)java.awt.Desktop.getDesktop().open(file.getParentFile());}
    static String shellQuote(String value){return "'"+value.replace("'","'\"'\"'")+"'";}
    void record(Desktop.Session session){
        Desktop.DeviceInfo selected=(Desktop.DeviceInfo)session.device.getSelectedItem();if(selected==null||!selected.online||selected.ios()){session.message("请选择在线的 Android 设备后再录屏");return;}
        final String serial=selected.serial;if(!recording.add(serial)){session.message("该设备正在录屏");return;}
        JPanel settings=new JPanel(new GridLayout(0,2,10,10));JSpinner bitrate=new JSpinner(new SpinnerNumberModel(Math.max(1,Math.min(32,owner.prefs.getInt("recordBitrate",4))),1,32,1));
        JComboBox<String> scale=new JComboBox<>(new String[]{"100%","75%","50%","37%","25%"});scale.setSelectedIndex(Math.max(0,Math.min(4,owner.prefs.getInt("recordScale",0))));
        JCheckBox taps=new JCheckBox("显示触摸位置",owner.prefs.getBoolean("recordTaps",false));JTextField folder=new JTextField(owner.prefs.get("recordFolder",StoragePaths.directory("Video").toString()));
        settings.add(new JLabel("最长录制时间"));settings.add(new JLabel("根据设备能力自动检测（最多 30 分钟）"));settings.add(new JLabel("视频码率（Mbps）"));settings.add(bitrate);settings.add(new JLabel("分辨率"));settings.add(scale);settings.add(taps);settings.add(new JLabel(""));settings.add(new JLabel("保存目录"));settings.add(folder);settings.add(new JLabel("保存格式"));settings.add(new JLabel("兼容 MP4 · H.264 · 固定 30 帧"));
        if(JOptionPane.showConfirmDialog(owner.frame,settings,"录屏设置 · "+selected.label,JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION){recording.remove(serial);return;}
        final int bitrateValue=(Integer)bitrate.getValue(),percent=new int[]{100,75,50,37,25}[scale.getSelectedIndex()];final Path destination;
        try{destination=Paths.get(folder.getText().trim(),mediaName("mp4"));}catch(RuntimeException error){recording.remove(serial);JOptionPane.showMessageDialog(owner.frame,error.getMessage(),"保存路径无效",JOptionPane.ERROR_MESSAGE);return;}
        owner.prefs.putInt("recordBitrate",bitrateValue);owner.prefs.putInt("recordScale",scale.getSelectedIndex());owner.prefs.putBoolean("recordTaps",taps.isSelected());owner.prefs.put("recordFolder",folder.getText().trim());
        JDialog progress=new JDialog(owner.frame,"设备录屏 · "+serial,false);JLabel elapsed=new JLabel("正在准备录屏…");JTextArea detail=new JTextArea(5,52);detail.setEditable(false);detail.setLineWrap(true);detail.setWrapStyleWord(true);JScrollPane detailScroll=new JScrollPane(detail);detailScroll.setVisible(false);JButton stop=new JButton("停止录制");
        JPanel panel=new JPanel(new BorderLayout(12,12));panel.setBorder(BorderFactory.createEmptyBorder(20,20,20,20));panel.add(elapsed,BorderLayout.NORTH);panel.add(detailScroll);panel.add(stop,BorderLayout.SOUTH);progress.setContentPane(panel);progress.setSize(430,180);progress.setLocationRelativeTo(owner.frame);progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        ScreenRecording job=new ScreenRecording(owner.adb,serial,bitrateValue,percent,taps.isSelected(),destination,message->SwingUtilities.invokeLater(()->{detail.setText(message);detailScroll.setVisible(true);progress.setSize(540,245);panel.revalidate();}));
        Runnable signal=()->{if(job.finished.get()){progress.dispose();return;}stop.setEnabled(false);stop.setText("正在停止并保存…");owner.work.submit(()->{try{job.stop();}catch(IOException error){SwingUtilities.invokeLater(()->{detail.setText("停止录屏失败："+error.getMessage());detailScroll.setVisible(true);stop.setText("重试停止录制");stop.setEnabled(true);panel.revalidate();});}});};
        stops.put(serial,signal);stop.addActionListener(e->signal.run());progress.addWindowListener(new java.awt.event.WindowAdapter(){public void windowClosing(java.awt.event.WindowEvent e){signal.run();}});
        javax.swing.Timer timer=new javax.swing.Timer(500,e->{if(job.startedAt>0){if(job.process!=null&&job.process.isAlive())elapsed.setText("录制中："+(System.currentTimeMillis()-job.startedAt)/1000+" / "+job.limit+" 秒");else elapsed.setText("正在保存并生成兼容视频…");}});timer.start();progress.setVisible(true);
        owner.work.submit(()->{String failure=null;try{Path saved=job.run();if(saved==null)session.message("录屏已取消");else{String warning="";try{postSave(saved.toFile());}catch(IOException error){warning="；打开保存结果失败："+error.getMessage();}session.message("录屏已保存（兼容 MP4，30 帧）："+saved+warning);}}
            catch(Exception error){failure=error.getMessage()==null?error.toString():error.getMessage();session.message("录屏失败："+failure);}
            finally{stops.remove(serial);recording.remove(serial);String reason=failure;SwingUtilities.invokeLater(()->{timer.stop();if(reason==null)progress.dispose();else{elapsed.setText("录屏失败 · "+selected.label);detail.setText(reason);detail.setCaretPosition(0);detailScroll.setVisible(true);for(java.awt.event.ActionListener listener:stop.getActionListeners())stop.removeActionListener(listener);stop.setText("关闭");stop.setEnabled(true);stop.addActionListener(e->progress.dispose());progress.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);progress.setSize(630,310);progress.setLocationRelativeTo(owner.frame);panel.revalidate();}});}
        });
    }
}
