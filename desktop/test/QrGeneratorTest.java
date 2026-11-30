package com.loglens.desktop;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import javax.imageio.ImageIO;

/** Decode actual exported/painted/clipboard images; no network or phone required. */
public final class QrGeneratorTest {
    static int checks;static Desktop d;static NetworkWorkspace n;static QrGenerator q;
    static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    static String decode(BufferedImage image) throws Exception {
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(image.getWidth(),image.getHeight(),image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth()))))).getText();
    }
    static void edt(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
    static void settle()throws Exception{long end=System.nanoTime()+8_000_000_000L;final boolean[] done={false};while(System.nanoTime()<end){edt(()->done[0]=q.worker==null);if(done[0])return;Thread.sleep(20);}throw new AssertionError("QR generation did not finish");}
    static void layout(int width){d.root.setSize(width,900);for(int i=0;i<10;i++)Desktop.layout(d.root);}
    static boolean visible(Component c){Rectangle r=SwingUtilities.convertRectangle(c.getParent(),c.getBounds(),d.root);return c.isVisible()&&r.width>0&&r.height>0&&new Rectangle(0,0,d.root.getWidth(),d.root.getHeight()).contains(r);}
    public static void main(String[] args){try{
        Path out=Paths.get(args[0]);Files.createDirectories(out);
        String[] samples={"https://example.com/path?a=1&b=a%2Bb#target","https://example.com/测试?名字=张三&emoji=😀","loglens-demo://open/page?id=123&token=a%2Fb%3D","http://127.0.0.1:8899/test","https://example.com/?payload="+String.join("",java.util.Collections.nCopies(140,"abcdefghij"))};
        for(int i=0;i<samples.length;i++){
            QrGenerator.Code code=QrGenerator.encode(samples[i]);check(decode(code.image).equals(samples[i]),"PNG round trip original link "+i);
            Path file=out.resolve("qr-roundtrip-"+i+".png");QrGenerator.writePng(code,file.toFile());check(decode(ImageIO.read(file.toFile())).equals(samples[i]),"saved PNG decodes without parameter changes "+i);
            int width=code.modules.getWidth();boolean white=true;for(int y=0;y<width;y++)for(int x=0;x<width;x++)if(x<4||y<4||x>=width-4||y>=width-4)white&=!code.modules.get(x,y);check(white,"four-module quiet zone "+i);
        }
        try{QrGenerator.encode("");throw new AssertionError("accepted empty");}catch(IllegalArgumentException expected){checks++;}
        try{QrGenerator.encode(String.join("",java.util.Collections.nCopies(3000,"长")));throw new AssertionError("accepted oversized");}catch(WriterException expected){checks++;}
        check(QrGenerator.pngFile(out.resolve("测试").toFile()).getName().equals("测试.png"),"PNG suffix added");check(QrGenerator.pngFile(out.resolve("QR.PNG").toFile()).getName().equals("QR.PNG"),"existing case-insensitive suffix retained");
        edt(()->{Desktop.theme();d=new Desktop(true);d.refreshTimer.stop();d.workspace.showNetwork("qrcode");n=d.workspace.network;n.flush.stop();q=n.qr;check(n.title.getText().equals("二维码生成"),"tool navigation title");check(!n.status.isVisible(),"local tool hides unrelated proxy footer");check(n.bridge.process==null,"opening QR tool starts no network engine");check(!q.copy.isEnabled()&&!q.save.isEnabled(),"empty state disables image actions");q.generate.doClick();check(q.code==null&&q.feedback.getText().equals("请先输入链接"),"empty input gives actionable feedback");q.input.setText("  "+samples[1]+"  \n");q.input.getActionMap().get("generate-qr").actionPerformed(null);});settle();
        edt(()->{try{check(q.code!=null&&q.copy.isEnabled()&&q.save.isEnabled(),"generate enables image actions");check(decode(q.code.image).equals(samples[1]),"only surrounding whitespace removed");Clipboard clipboard=new Clipboard("qr-test");q.copyTo(clipboard);check(clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor),"clipboard exports an actual image");check(decode((BufferedImage)clipboard.getData(DataFlavor.imageFlavor)).equals(samples[1]),"clipboard image decodes");check(!clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor),"image action does not copy link text");for(int width:new int[]{1920,1366,800}){layout(width);check(visible(q.generate)&&visible(q.copy)&&visible(q.save),"all primary actions visible at "+width);check(q.preview.getHeight()>180&&q.preview.getWidth()>180,"scan preview retains usable area "+width);BufferedImage image=new BufferedImage(q.preview.getWidth(),q.preview.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();q.preview.paint(g);g.dispose();check(decode(image).equals(samples[1]),"actual preview decodes at "+width);BufferedImage page=new BufferedImage(d.root.getWidth(),d.root.getHeight(),BufferedImage.TYPE_INT_RGB);g=page.createGraphics();d.root.paint(g);g.dispose();ImageIO.write(page,"png",out.resolve("qr-page-"+width+".png").toFile());}
            n.showPage("api");n.showPage("qrcode");check(q.code!=null&&q.input.getText().contains("名字"),"navigation retains current QR draft");check(n.bridge.process==null,"generation and navigation require no backend");q.input.append("&changed=1");check(q.code==null&&!q.copy.isEnabled()&&!q.save.isEnabled(),"editing invalidates old output immediately");q.generate.doClick();q.input.setText(samples[0]);
        }catch(Exception e){throw new RuntimeException(e);}});settle();
        edt(()->{check(q.code==null&&!q.copy.isEnabled(),"stale async generation cannot publish old link");q.generate.doClick();});settle();
        edt(()->{try{check(decode(q.code.image).equals(samples[0]),"subsequent generation uses newest input");q.clear();check(q.input.getText().isEmpty()&&q.code==null,"clear resets both input and output");q.input.setText(String.join("",java.util.Collections.nCopies(3000,"长")));q.generate.doClick();}catch(Exception e){throw new RuntimeException(e);}});settle();
        edt(()->{check(q.code==null&&!q.copy.isEnabled()&&q.feedback.getText().contains("过长"),"oversize failure visible and no stale exports");check(q.generate.isEnabled(),"generation recovers after error");for(Desktop.Session s:d.sessions){s.halt(false);s.editor.disposeQueue();}n.flush.stop();d.work.shutdownNow();d.logFilterWork.shutdownNow();d.monitor.shutdownNow();});
        Files.write(out.resolve("validation.json"),("{\"result\":\"PASS\",\"checks\":"+checks+",\"roundtripLinks\":5,\"offline\":true,\"previewWidths\":[1920,1366,800],\"clipboardImage\":true,\"staleResultRejected\":true}").getBytes(StandardCharsets.UTF_8));
        System.out.println("PASS QR generator: "+checks+" assertions; decoded UTF-8/Deep Link/long URL, PNG and clipboard images, responsive preview, offline and stale-result checks");System.exit(0);
    }catch(Throwable e){e.printStackTrace();System.exit(1);}}
}
