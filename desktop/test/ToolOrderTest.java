package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;

/** Native button mouse events and actual persisted workspace, with no phone transport. */
public final class ToolOrderTest {
    static int checks;static Desktop d;static LightWorkspace w;
    static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    static void edt(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
    static void layout(int width,int height){d.root.setSize(width,height);for(int i=0;i<12;i++)Desktop.layout(d.root);}
    static JButton row(String id){for(JButton b:w.toolRows.buttons())if(id.equals(b.getClientProperty("debug-tool-id")))return b;throw new AssertionError("missing "+id);}
    static void showTools(){layout(1920,1080);JViewport v=w.listScroll.getViewport();v.setViewPosition(new Point(0,Math.min(w.toolRows.getY(),Math.max(0,w.lists.getHeight()-v.getHeight()))));}
    static void event(JButton b,int type,int modifiers,Point point,int button){b.dispatchEvent(new MouseEvent(b,type,System.currentTimeMillis(),modifiers,point.x,point.y,1,false,button));}
    static void press(JButton b){event(b,MouseEvent.MOUSE_PRESSED,InputEvent.BUTTON1_DOWN_MASK,new Point(20,b.getHeight()/2),MouseEvent.BUTTON1);}
    static void drag(JButton source,Point at){event(source,MouseEvent.MOUSE_DRAGGED,InputEvent.BUTTON1_DOWN_MASK,at,MouseEvent.NOBUTTON);}
    static void release(JButton source,Point at){event(source,MouseEvent.MOUSE_RELEASED,0,at,MouseEvent.BUTTON1);}
    static void picture(Path path)throws Exception{BufferedImage image=new BufferedImage(d.root.getWidth(),d.root.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();d.root.paint(g);g.dispose();ImageIO.write(image,"png",path.toFile());}
    public static void main(String[] args){try{
        Path out=Paths.get(args[0]);Files.createDirectories(out);Path state=out.resolve("workspace.json");System.setProperty("loglens.statePath",state.toAbsolutePath().toString());
        ToolOrder order=new ToolOrder(LightWorkspace.TOOLS);check(order.ids.size()==LightWorkspace.TOOLS.length&&order.common().size()==5,"catalog and common count");
        order.restore(Arrays.asList("qrcode","qrcode","removed",null,123,"api"));check(order.ids.get(0).equals("qrcode")&&order.ids.get(1).equals("api")&&order.ids.size()==LightWorkspace.TOOLS.length,"unknown/duplicate/malformed saved IDs ignored, missing tools appended");
        check(!order.moveBefore("unknown",0)&&!order.moveBefore("qrcode",1),"invalid and same-position moves are no-ops");
        order.restore(Arrays.asList("connect","qrcode","throttle","local","remote","breakpoints","compare","batch","capture","api","connect"));check(order.ids.subList(0,3).equals(Arrays.asList("qrcode","capture","api"))&&!order.ids.contains("connect")&&!order.ids.contains("throttle"),"legacy network subpage IDs disappear while remaining order is preserved");
        order.restore(null);check(order.ids.get(0).equals("capture")&&order.ids.get(6).equals("qrcode"),"legacy state keeps defaults");
        edt(()->{Desktop.theme();d=new Desktop(true);d.refreshTimer.stop();w=d.workspace;d.active.queryText.setText("tag:Retained");w.refresh();showTools();check(!w.commonTools.isVisible(),"expanded sidebar avoids duplicate rail tools");
            JButton source=row("qrcode"),target=row("capture");Desktop.Session original=d.active;String query=original.queryText.getText();press(source);Point dest=SwingUtilities.convertPoint(target,new Point(20,1),source);drag(source,dest);check(w.toolDrag.dragged&&w.toolRows.indicator>=0,"drag threshold and insertion marker");check(w.toolOrder.ids.get(0).equals("capture"),"order unchanged until drop");
            d.tabs.setTitleAt(0,"刷新期间的会话");w.refresh();check(source.getParent()==w.toolRows&&w.toolDrag.holding(),"periodic sidebar refresh cannot detach held button");release(source,dest);check(w.toolOrder.ids.get(0).equals("qrcode")&&w.toolOrder.ids.get(1).equals("capture"),"native drag moves last tool before first");check(w.network==null&&d.active==original&&query.equals(d.active.queryText.getText()),"drag never opens tool or changes current log session/filter");check(w.toolRows.indicator<0&&!w.toolDrag.autoscroll.isRunning(),"marker and timer cleaned after drop");
        });edt(()->{});
        edt(()->{try{showTools();JButton downSource=row("capture"),last=row(w.toolOrder.ids.get(w.toolOrder.ids.size()-1));press(downSource);Point downAt=SwingUtilities.convertPoint(last,new Point(20,last.getHeight()-1),downSource);drag(downSource,downAt);release(downSource,downAt);check(w.toolOrder.ids.get(w.toolOrder.ids.size()-1).equals("capture")&&new HashSet<>(w.toolOrder.ids).size()==LightWorkspace.TOOLS.length,"native downward drop reaches last slot without losing tools");w.reorderTool("capture",1);showTools();check(w.commonTools.getComponentCount()==5&&w.commonTools.getComponent(0)==w.commonNav.get("qrcode"),"common shortcuts immediately match new first five");check(w.toolRows.buttons().get(0).getText().equals("二维码生成"),"visible row order updated");
            JButton source=row("qrcode");press(source);Point outside=SwingUtilities.convertPoint(w.listScroll.getViewport(),new Point(-10,20),source);drag(source,outside);release(source,outside);check(w.toolOrder.ids.get(0).equals("qrcode"),"drop outside tool region leaves order intact");
            WorkspaceState.save(d);check(Files.readAllBytes(state).length>0,"workspace saved with tool order");
        }catch(Exception e){throw new RuntimeException(e);}});edt(()->{});
        edt(()->{try{showTools();JButton source=row("capture");press(source);Point same=new Point(22,source.getHeight()/2+2);drag(source,same);check(!w.toolDrag.dragged,"small mouse movement stays a click");w.toolDrag.cancel();
            layout(1920,500);JViewport edge=w.listScroll.getViewport();edge.setViewPosition(new Point(0,Math.min(w.toolRows.getY(),Math.max(0,w.lists.getHeight()-edge.getHeight()))));source=row("capture");press(source);Point at=SwingUtilities.convertPoint(w.listScroll.getViewport(),new Point(30,w.listScroll.getViewport().getHeight()-3),source);drag(source,at);int y=w.listScroll.getViewport().getViewPosition().y;
            for(ActionListener listener:w.toolDrag.autoscroll.getActionListeners())for(int i=0;i<4;i++)listener.actionPerformed(new ActionEvent(w.toolDrag.autoscroll,0,"tick"));check(w.listScroll.getViewport().getViewPosition().y>y,"edge drag actually scrolls the viewport toward hidden tool rows");
            source.getActionMap().get("cancel-tool-drag").actionPerformed(null);check(!w.toolDrag.holding()&&!w.toolDrag.autoscroll.isRunning()&&w.toolOrder.ids.get(0).equals("qrcode"),"Escape cancels drag and releases refresh guard");
            JPopupMenu menu=w.toolMenu("qrcode");check(!menu.getComponent(0).isEnabled()&&!menu.getComponent(1).isEnabled()&&menu.getComponent(2).isEnabled(),"keyboard/context alternatives respect first boundary");
        }catch(Exception e){throw new RuntimeException(e);}});edt(()->{});
        edt(()->{try{((JMenuItem)w.toolMenu("qrcode").getComponent(2)).doClick();check(w.toolOrder.ids.get(1).equals("qrcode"),"move down alternative");((JMenuItem)w.toolMenu("qrcode").getComponent(0)).doClick();check(w.toolOrder.ids.get(0).equals("qrcode"),"move to top alternative");
            showTools();picture(out.resolve("tool-order-expanded.png"));w.navigation.doClick();layout(1366,900);check(!w.sidebar.isVisible()&&w.commonTools.isVisible(),"manual collapse exposes common tool group");
            for(int width:new int[]{1366,1000,800}){layout(width,900);for(String id:w.toolOrder.common()){JButton b=w.commonNav.get(id);check(b.isVisible()&&b.getWidth()>=24&&b.getHeight()>=24,"shortcut reachable "+id+" at "+width);check(b.getToolTipText().contains(w.toolOrder.catalog.get(id)[1]),"shortcut hover has actual tool name");check(b.getActionListeners().length==1,"no duplicate action after rebuilding common list");Rectangle bounds=SwingUtilities.convertRectangle(b.getParent(),b.getBounds(),w.rail);check(bounds.y>=0&&bounds.y+bounds.height<=w.rail.getHeight(),"shortcut stays inside rail");}}
            picture(out.resolve("tool-order-collapsed.png"));layout(800,350);JButton lastShortcut=w.commonNav.get(w.toolOrder.common().get(4));lastShortcut.scrollRectToVisible(new Rectangle(0,0,lastShortcut.getWidth(),lastShortcut.getHeight()));layout(800,350);check(lastShortcut.getWidth()>=24,"short-window rail scroll preserves full icon width");check(lastShortcut.getParent()==w.commonTools,"short-window rail keeps common actions attached");layout(800,900);Desktop.Session before=d.active;w.commonNav.get("qrcode").doClick();layout(800,900);check(w.network!=null&&w.network.page.equals("qrcode")&&w.network.isVisible(),"collapsed icon opens correct native tool");check(d.active==before&&d.sessions.size()==1&&d.active.queryText.getText().equals("tag:Retained"),"shortcut does not replace log session");check(w.network.bridge.process==null,"local QR shortcut starts no network process");
            w.navigation.doClick();layout(1366,900);check(w.sidebar.isVisible()&&!w.commonTools.isVisible(),"expanding hides duplicate shortcuts");layout(800,900);check(!w.sidebar.isVisible()&&w.commonTools.isVisible(),"responsive collapse exposes same shortcuts");
            w.setCommonToolLimit(8);check(w.toolOrder.commonLimit==8&&w.commonTools.getComponentCount()==8,"custom common tool limit immediately updates rail shortcuts");
            WorkspaceState.save(d);Desktop restored=new Desktop(true);restored.sessions.clear();restored.tabs.removeAll();check(WorkspaceState.load(restored),"actual workspace round trip loads");check(restored.workspace.toolOrder.ids.equals(w.toolOrder.ids)&&restored.workspace.toolOrder.commonLimit==8&&restored.workspace.toolOrder.common().equals(w.toolOrder.common()),"custom order and shortcut count survive restart");
            w.setCommonToolLimit(ToolOrder.COMMON_LIMIT);check(w.commonTools.getComponentCount()==5,"restoring default 5 shortcuts succeeds");
            restored.workspace.restoreSidebar(WorkspaceState.map("toolOrder",Arrays.asList("api","old-id","api")));check(restored.workspace.toolOrder.ids.size()==LightWorkspace.TOOLS.length&&restored.workspace.toolOrder.ids.get(0).equals("api")&&restored.workspace.toolOrder.commonLimit==ToolOrder.COMMON_LIMIT,"saved order tolerates removed tools and defaults missing commonToolLimit to 5");
            for(Desktop owner:Arrays.asList(d,restored)){for(Desktop.Session s:owner.sessions){s.halt(false);s.editor.disposeQueue();}if(owner.workspace.network!=null)owner.workspace.network.flush.stop();owner.work.shutdownNow();owner.logFilterWork.shutdownNow();owner.monitor.shutdownNow();}
        }catch(Exception e){throw new RuntimeException(e);}});
        Files.write(out.resolve("validation.json"),("{\"result\":\"PASS\",\"checks\":"+checks+",\"nativeMouseDrag\":true,\"persistedOrder\":true,\"collapsedCommonLimit\":5,\"sessionPreserved\":true,\"noLivePhone\":true}").getBytes(StandardCharsets.UTF_8));
        System.out.println("PASS tool order: "+checks+" assertions; native drag/drop, marker, cancel/refresh guard, persisted IDs, five responsive shortcuts and retained sessions");System.exit(0);
    }catch(Throwable e){e.printStackTrace();System.exit(1);}}
}
