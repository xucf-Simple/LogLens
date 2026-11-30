package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Paint the actual controls at desktop scales and exercise both rotation actions. */
public final class DeviceIconTest {
    static int checks;static Desktop desktop;static Path out;
    static void check(boolean pass,String message){checks++;if(!pass)throw new AssertionError(message);}
    static BufferedImage paint(Icon icon,double scale,boolean enabled){JLabel label=new JLabel();label.setFont(new Font("Monospaced",Font.PLAIN,12));label.setEnabled(enabled);BufferedImage image=new BufferedImage((int)Math.ceil(icon.getIconWidth()*scale),(int)Math.ceil(icon.getIconHeight()*scale),BufferedImage.TYPE_INT_ARGB);Graphics2D graphics=image.createGraphics();graphics.scale(scale,scale);icon.paintIcon(label,graphics,0,0);graphics.dispose();return image;}
    static int pixels(BufferedImage image){int count=0;for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)if((image.getRGB(x,y)>>>24)>0)count++;return count;}
    static BufferedImage sample(){BufferedImage image=new BufferedImage(30,50,BufferedImage.TYPE_INT_ARGB);Graphics2D g=image.createGraphics();g.setColor(Color.RED);g.fillRect(0,0,15,25);g.setColor(Color.GREEN);g.fillRect(15,0,15,25);g.setColor(Color.BLUE);g.fillRect(0,25,15,25);g.setColor(Color.YELLOW);g.fillRect(15,25,15,25);g.dispose();return image;}
    static String kind(JLabel label){return label.getIcon() instanceof StudioIcon?((StudioIcon)label.getIcon()).kind:"";}
    public static void main(String[] args){try{out=Paths.get(args[0]);Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toAbsolutePath().toString());SwingUtilities.invokeAndWait(()->{try{
        Desktop.theme();desktop=new Desktop(true);desktop.refreshTimer.stop();Desktop.Session session=desktop.active;DeviceRenderer renderer=session.deviceRenderer;JList<Desktop.DeviceInfo> list=new JList<>();
        Desktop.DeviceInfo android=new Desktop.DeviceInfo("DEMO-USB","Pixel Demo",true,"device"),ios=new Desktop.DeviceInfo("ios:DEMO-IOS","iPhone Demo",true,"device"),offline=new Desktop.DeviceInfo("DEMO-OFFLINE","Offline Demo",false,"offline"),file=Desktop.DeviceInfo.file("demo.log");
        check(session.device.getRenderer()==renderer,"session uses the persistent vector-backed renderer");renderer.version(android.serial,"Android 16, API 36");
        for(Desktop.DeviceInfo device:Arrays.asList(android,ios,offline,file))for(int index:new int[]{-1,0}){
            JLabel label=(JLabel)renderer.getListCellRendererComponent(list,device,index,index==0,false);
            check(kind(label).equals(device==file?"open":"phone"),"device/file icon exists in both collapsed and popup rows");
            check(label.getText().contains(device.label)&&!label.getText().contains("▯"),"device text retains identity without a font-symbol prefix");
            check(label.getToolTipText().equals(label.getText()),"full device identity remains readable on hover");
        }
        JLabel label=(JLabel)renderer.getListCellRendererComponent(list,android,-1,false,false);check(label.getText().contains("Android 16, API 36"),"connected device version remains visible with its icon");renderer.getListCellRendererComponent(list,ios,-1,false,false);label=(JLabel)renderer.getListCellRendererComponent(list,android,-1,false,false);check(label.getText().contains("Android 16, API 36"),"switching render rows retains each device's own metadata");
        label=(JLabel)renderer.getListCellRendererComponent(list,null,-1,false,false);check(label.getIcon()==null&&label.getText().contains("未发现设备"),"empty-device hint cannot retain a stale phone icon");
        for(String icon:new String[]{"phone","rotate-left","rotate-right"})for(double scale:new double[]{1,1.25,1.5,2})for(boolean enabled:new boolean[]{true,false})check(pixels(paint(new StudioIcon(icon),scale,enabled))>12,"vector paints at scale "+scale+" and enabled="+enabled+": "+icon);
        BufferedImage left=paint(new StudioIcon("rotate-left"),1,true),right=paint(new StudioIcon("rotate-right"),1,true);boolean different=false;for(int y=0;y<16;y++)for(int x=0;x<16;x++)different|=left.getRGB(x,y)!=right.getRGB(x,y);check(different,"left/right rotation icons are visually distinct");
        BufferedImage original=sample();DeviceTools.Screenshot shot=desktop.deviceTools.new Screenshot("DEMO-USB",original);
        for(JButton button:new JButton[]{shot.rotateLeft,shot.rotateRight}){check(button.getIcon() instanceof StudioIcon&&(button.getText()==null||button.getText().isEmpty()),"rotation button uses an icon instead of a font glyph");check(button.getToolTipText().contains("旋转")&&button.getAccessibleContext().getAccessibleName().equals(button.getToolTipText()),"rotation direction has Chinese hover/accessibility names");}
        shot.rotateRight.doClick(0);BufferedImage rotated=shot.output();check(rotated.getWidth()==50&&rotated.getHeight()==30&&rotated.getRGB(0,0)==Color.BLUE.getRGB()&&rotated.getRGB(49,0)==Color.RED.getRGB(),"right icon still performs a clockwise 90-degree image rotation");shot.rotateLeft.doClick(0);check(shot.rotation==0&&shot.output().getRGB(0,0)==original.getRGB(0,0),"left action reverses the previous right rotation");shot.rotateLeft.doClick(0);rotated=shot.output();check(rotated.getWidth()==50&&rotated.getHeight()==30&&rotated.getRGB(0,0)==Color.GREEN.getRGB(),"left icon performs counterclockwise rotation");shot.rotateRight.doClick(0);shot.scale.setSelectedIndex(1);check(shot.output().getWidth()==15&&shot.output().getHeight()==25,"existing screenshot scaling remains intact");
        JPanel preview=new JPanel(new BorderLayout(0,14));preview.setBackground(Desktop.BG);preview.setBorder(BorderFactory.createEmptyBorder(20,20,20,20));JPanel devices=new JPanel(new GridLayout(0,1,0,10));devices.setOpaque(false);for(Desktop.DeviceInfo device:Arrays.asList(android,ios,offline,file)){JComboBox<Desktop.DeviceInfo> combo=new JComboBox<>(new Desktop.DeviceInfo[]{device});combo.setRenderer(renderer);devices.add(combo);}preview.add(devices);JPanel buttons=Desktop.flow();buttons.add(new JLabel("截图旋转："));buttons.add(shot.rotateLeft);buttons.add(shot.rotateRight);preview.add(buttons,BorderLayout.SOUTH);preview.setSize(680,260);Desktop.layout(preview);
        for(double scale:new double[]{1,1.25,1.5,2}){BufferedImage image=new BufferedImage((int)(preview.getWidth()*scale),(int)(preview.getHeight()*scale),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();g.scale(scale,scale);preview.paint(g);g.dispose();ImageIO.write(image,"png",out.resolve("icons-"+(int)(scale*100)+".png").toFile());}
        for(Desktop.Session current:desktop.sessions)current.editor.disposeQueue();desktop.work.shutdownNow();desktop.logFilterWork.shutdownNow();desktop.monitor.shutdownNow();
    }catch(Exception error){throw new RuntimeException(error);}});Files.write(out.resolve("validation.json"),("{\"assertions\":"+checks+",\"scales\":[100,125,150,200],\"vectorDeviceAndRotation\":true,\"rotationAndScalePreserved\":true,\"fixtureOnly\":true}").getBytes(StandardCharsets.UTF_8));System.out.println("PASS device/screenshot icons: "+checks+" assertions; vector pixels at desktop scales, collapsed/popup device rows, metadata/empty state, rotation direction and image scaling; synthetic previews only");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
