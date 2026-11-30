package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;

/** Compact footer geometry and real feedback transitions; no phone operations. */
public final class CompactFooterTest {
    static int checks;
    static void check(boolean pass,String why){checks++;if(!pass)throw new AssertionError(why);}
    static void picture(Component c,Path path)throws Exception{
        BufferedImage image=new BufferedImage(c.getWidth(),c.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();c.paint(g);g.dispose();ImageIO.write(image,"png",path.toFile());
    }
    static void layout(Desktop d){for(int i=0;i<4;i++)Desktop.layout(d.root);}
    static void geometry(CompactFooter f){
        Rectangle last=null;
        for(Component c:new Component[]{f.session.displayMode,f.session.latest,f.event,f.stats})if(c.isVisible()){
            Rectangle r=c.getBounds();check(r.x>=0&&r.y>=0&&r.x+r.width<=f.getWidth()&&r.y+r.height<=f.getHeight(),"footer control stays inside "+f.getWidth()+": "+r);
            if(last!=null)check(!last.intersects(r),"status, actions and count must not overlap at "+f.getWidth());last=r;
        }
        check(f.getPreferredSize().height==28,"messages never add a second row");
    }
    public static void main(String[] args){try{
        Path out=Paths.get(args[0]);Files.createDirectories(out);
        SwingUtilities.invokeAndWait(()->{try{
            Desktop.theme();Desktop d=new Desktop(true);d.refreshTimer.stop();Desktop.Session s=d.active;CompactFooter f=s.footer;
            s.queryText.setText("tag:Demo");
            for(int i=0;i<220;i++){Record r=new Record(1793000000000L+i*29,1200,1201,i%7==0?"W":"I","Demo","onEvent(): AD_M_SHOW, info = {scenario=home, source=DemoNetwork, ecpm=1.25, sequence="+i+"}");r.app="com.example.demo";s.buffer.add(r);}
            s.refresh();d.root.setSize(1920,1000);layout(d);
            check(((BorderLayout)d.root.getLayout()).getLayoutComponent(BorderLayout.SOUTH)==null,"no duplicate root status strip");
            check(s.applications.feedback.getParent()==null,"persistent application feedback row is detached");
            check(!s.latest.isVisible(),"following latest does not need a redundant latest button");
            // Reading anchors are fixed in history mode; latest mode follows a new marker line.
            s.editor.stopFollowing();s.updateActions();layout(d);
            int editorHeight=s.editor.getHeight();Point anchor=s.editor.scroll.getViewport().getViewPosition();
            String result="17:10:47 · 安装测试包完成 · Demo Phone [DEMO-USB] · com.example.demo · 72.4 秒\nSuccess\n完整中文输出";
            s.applications.mark("安装测试包完成");s.applications.feedback(result,null,s.applications.marker);layout(d);
            check(s.editor.getHeight()==editorHeight&&anchor.equals(s.editor.scroll.getViewport().getViewPosition()),"operation completion cannot resize viewport or move reading anchor: height="+editorHeight+" -> "+s.editor.getHeight()+", position="+anchor+" -> "+s.editor.scroll.getViewport().getViewPosition());
            check(f.event.getText().equals("安装测试包完成 · 72.4 秒"),"compact event omits duplicate device/package metadata");
            check(f.event.getToolTipText().equals(result),"complete result remains available on hover");
            JPopupMenu popup=f.detailsMenu();popup.setSize(popup.getPreferredSize());Desktop.layout(popup);
            check(SwingUtilities.isDescendingFrom(s.applications.locate,popup)&&s.applications.locate.isEnabled(),"marker action stays reachable in popup");
            check(SwingUtilities.isDescendingFrom(s.applications.resultDetails,popup)&&s.applications.resultBody.getText().equals(result),"complete result and full-result dialog remain reachable");
            picture(popup,out.resolve("operation-details.png"));
            for(java.awt.event.ActionListener listener:f.expiry.getActionListeners())listener.actionPerformed(new ActionEvent(f,0,"expiry"));
            check(f.event.getText().equals("操作详情")&&s.applications.resultText.equals(result),"success shrinks without discarding evidence");
            d.globalMessage("设备已断开，等待重新连接：DEMO-USB");layout(d);
            check(f.event.getText().contains("设备已断开")&&s.editor.getHeight()==editorHeight,"device message appears within same row");
            check(d.status.isVisible()&&d.status.getText().contains("设备已断开"),"legacy message model remains intact");
            s.editor.interact.run();check(f.event.getText().contains("设备已断开"),"incoming interactions do not erase notification");
            JPopupMenu message=f.detailsMenu();check(message.getComponentCount()>0,"long messages have readable popup details");
            final int[] retries={0};s.applications.feedback("17:11:00 · 安装测试包失败 · Demo\n设备连接已断开",()->retries[0]++,null);
            for(java.awt.event.ActionListener listener:f.expiry.getActionListeners())listener.actionPerformed(new ActionEvent(f,0,"expiry"));
            check(f.event.getText().contains("失败")&&f.event.getForeground().equals(Desktop.RED),"failure stays visible after expiry");
            popup=f.detailsMenu();check(SwingUtilities.isDescendingFrom(s.applications.retry,popup)&&s.applications.retry.isVisible(),"failure retry is reachable");s.applications.retry.doClick(0);check(retries[0]==1,"retry uses original operation callback");
            s.applications.feedback("正在启动应用 · Demo",null,null);for(java.awt.event.ActionListener listener:f.expiry.getActionListeners())listener.actionPerformed(new ActionEvent(f,0,"expiry"));
            check(f.event.getText().contains("正在启动"),"running operation remains visible");
            for(int width:new int[]{350,500,800,1280,1620})for(boolean follow:new boolean[]{true,false}){
                s.editor.follow=follow;s.updateActions();f.setSize(width,28);f.refresh();geometry(f);
                check(f.stats.getToolTipText().contains("缓存 220"),"exact counts retained in tooltip at "+width);
                check(s.latest.isVisible()==!follow,"latest entry matches reading state");
            }
            s.editor.follow=false;s.updateActions();s.latest.doClick(0);check(s.editor.follow,"original latest action still works");
            s.applications.feedback(result,null,s.applications.marker);s.updateActions();layout(d);picture(d.root,out.resolve("compact-workspace.png"));
            JPopupMenu detail=f.detailsMenu();detail.setSize(detail.getPreferredSize());Desktop.layout(detail);picture(detail,out.resolve("operation-details.png"));
            Desktop.Session original=s;d.newTab();Desktop.Session other=d.active;d.globalMessage("只属于当前会话的通知");
            check(other.footer.event.getText().contains("只属于当前")&&!original.footer.event.getText().contains("只属于当前"),"notifications remain session-local");
            d.closeTab(other);check(!other.footer.expiry.isRunning(),"closed session stops expiry timer");
            for(Desktop.Session current:d.sessions){current.footer.dispose();current.editor.disposeQueue();current.halt(false);}d.messageTimer.stop();d.work.shutdownNow();d.logFilterWork.shutdownNow();d.monitor.shutdownNow();
        }catch(Exception error){throw new RuntimeException(error);}});
        Files.write(out.resolve("validation.json"),("{\"assertions\":"+checks+",\"result\":\"PASS\",\"footerHeight\":28,\"noExtraRootRow\":true,\"fixturesOnly\":true}").getBytes(StandardCharsets.UTF_8));
        System.out.println("PASS "+checks+" compact-footer checks: bounded one-row geometry, stable viewport, accessible results/retry/markers, transient success and retained failures");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
