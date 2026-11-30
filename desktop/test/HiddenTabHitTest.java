package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.nio.file.*;

/** Hidden native tabs must have no mouse targets over the session header. */
public final class HiddenTabHitTest {
    static int checks;
    static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception {
        Path state=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(state);
        System.setProperty("loglens.statePath",state.resolve("workspace.json").toString());
        try {SwingUtilities.invokeAndWait(()->{
            Desktop.theme();Desktop d=new Desktop(true);d.refreshTimer.stop();
            for(int i=0;i<25;i++){if(i>0)d.newTab();d.tabs.setTitleAt(i,"日志会话 "+i+" | AD_M_CLICK | AD_M_SHOW");}
            d.tabs.updateUI();SwingUtilities.updateComponentTreeUI(d.root);
            for(boolean expanded:new boolean[]{true,false})for(int width:new int[]{1920,1680,1366,800}){
                d.workspace.expanded=expanded;d.root.setSize(width,960);
                for(int i=0;i<5;i++){ReferencePreview.invalidate(d.root);Desktop.layout(d.root);}
                Component selected=d.tabs.getSelectedComponent();
                check(selected.getY()<10,"UI refresh never restores the native tab strip or pushes logs downward");
                for(int y=0;y<100;y+=5)for(int x=0;x<d.tabs.getWidth();x+=20)
                    check(d.tabs.indexAtLocation(x,y)==-1,"invisible tab target at "+x+","+y+" width="+width+" expanded="+expanded);
                for(int y=0;y<100;y+=10){
                    d.tabs.dispatchEvent(new MouseEvent(d.tabs,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),0,260,y,1,false,MouseEvent.BUTTON1));
                    d.tabs.dispatchEvent(new MouseEvent(d.tabs,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),0,260,y,1,false,MouseEvent.BUTTON1));
                    check(d.tabs.getSelectedComponent()==selected,"blank header click preserves selected session");
                }
                Component target=d.tabs.getComponentAt(2);d.workspace.openSession(target);
                check(d.tabs.getSelectedComponent()==target&&d.active==d.first(target),"sidebar selection still works");
                Component next=d.tabs.getComponentAt(4);d.workspace.sessionFlyout.prepare().select(next);
                check(d.tabs.getSelectedComponent()==next,"flyout selection still works");
                d.workspace.sessionFlyout.dismiss();
                d.tabs.setSelectedComponent(selected);
                check(d.tabs.getSelectedComponent()==selected,"programmatic session navigation still works");
            }
            d.work.shutdownNow();d.logFilterWork.shutdownNow();d.monitor.shutdownNow();
        });System.out.println("PASS hidden tab hit targets: "+checks+" assertions");System.exit(0);}
        catch(Throwable e){e.printStackTrace();System.exit(1);}
    }
}
