package com.loglens.desktop;

import com.loglens.core.Json;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;

/** Native quick-profile actions and draft configuration; never starts a proxy or changes a phone. */
public final class ThrottlePresetTest {
    static int checks;static Desktop desktop;static NetworkWorkspace n;static Path out;
    static void check(boolean yes,String why){checks++;if(!yes)throw new AssertionError(why);}
    static Component named(Container root,String name){for(Component c:root.getComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container){Component found=named((Container)c,name);if(found!=null)return found;}}return null;}
    static JToggleButton button(String id){Component c=named(n.networkTabs,"throttle-preset-"+id);check(c instanceof JToggleButton,"named quick-profile entry "+id);return (JToggleButton)c;}
    static void layout(int width){desktop.root.setSize(width,900);NetworkToolsTest.d=desktop;for(int i=0;i<8;i++)NetworkToolsTest.layout();}
    static boolean visible(Component c){if(!c.isVisible()||!c.isShowing()&&!java.awt.GraphicsEnvironment.isHeadless())return false;Rectangle r=SwingUtilities.convertRectangle(c.getParent(),c.getBounds(),desktop.root);if(r.width<=0||r.height<=0||!new Rectangle(0,0,desktop.root.getWidth(),desktop.root.getHeight()).contains(r))return false;for(Container p=c.getParent();p!=null;p=p.getParent())if(p instanceof JViewport){Rectangle view=SwingUtilities.convertRectangle(c.getParent(),c.getBounds(),p);if(!new Rectangle(0,0,p.getWidth(),p.getHeight()).contains(view))return false;}return true;}
    public static void main(String[] args){try{
        out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());
        SwingUtilities.invokeAndWait(()->{try{
            Desktop.theme();desktop=new Desktop(true);desktop.refreshTimer.stop();desktop.workspace.showNetwork("throttle");n=desktop.workspace.network;n.flush.stop();n.lab.issueLive.setSelected(false);n.lab.eventLive.setSelected(false);
            String[] ids={"2g","3g","4g","wifi"},labels={"2G","3G","4G","WiFi"};int[][] values={{256,128,800},{4096,1024,120},{16384,8192,80},{30000,15000,20}};JToggleButton[] buttons=new JToggleButton[4];
            for(int i=0;i<buttons.length;i++){buttons[i]=button(ids[i]);check(buttons[i].getText().equals(labels[i])&&buttons[i].getActionListeners().length==1,"visible label and one action for "+labels[i]);check(buttons[i].getToolTipText().contains("模拟参考")&&buttons[i].getToolTipText().contains("应用弱网设置"),"profile describes reference values and explicit apply");}
            n.throttleHost.setText("*.example.test");n.throttleClient.setText("192.0.2.20");n.shared.setSelected(false);n.url.setText("https://example.test/never-send");n.body.setText("{\"retained\":true}");Object logs=desktop.active.editor.text.getDocument();String originalStatus=n.status.getText();long sequence=n.bridge.sequence.get();
            for(int i=0;i<buttons.length;i++){
                n.jitter.setValue(39);n.throttleEnabled.setSelected(false);buttons[i].doClick(0);Map<String,Object> data=n.throttleData();int[] v=values[i];
                check(Boolean.TRUE.equals(data.get("enabled"))&&data.get("download").equals(v[0])&&data.get("upload").equals(v[1])&&data.get("latency").equals(v[2])&&data.get("jitter").equals(0),labels[i]+" fills enabled download/upload/latency and resets jitter");
                for(int j=0;j<buttons.length;j++)check(buttons[j].isSelected()==(i==j),"only matching profile selected after "+labels[i]);
                check(data.get("host").equals("*.example.test")&&data.get("client").equals("192.0.2.20")&&Boolean.FALSE.equals(data.get("shared")),"quick preset preserves host/client/shared scope");
                check(n.bridge.process==null&&n.bridge.sequence.get()==sequence&&n.status.getText().equals(originalStatus),"quick preset is draft-only without proxy commands or applied feedback");
            }
            n.jitter.setValue(7);check(!buttons[3].isSelected(),"manual jitter change clears preset selection");n.jitter.setValue(0);check(buttons[3].isSelected(),"matching fields restore preset selection");n.down.setValue(30001);check(!buttons[3].isSelected(),"manual bandwidth change clears preset selection");n.down.setValue(30000);check(buttons[3].isSelected(),"restoring bandwidth recovers exact preset selection");n.throttleEnabled.doClick(0);check(!buttons[3].isSelected(),"disabled weak network clears active profile");n.throttleEnabled.doClick(0);check(buttons[3].isSelected(),"enabled matching draft restores active profile");
            JButton slow=DebugLabTest.button(n.networkTabs,"慢速网络"),delay=DebugLabTest.button(n.networkTabs,"高延迟");check(slow!=null&&delay!=null&&DebugLabTest.button(n.networkTabs,"不限速")!=null&&DebugLabTest.button(n.networkTabs,"恢复不限速")!=null,"existing presets and reset entries remain");slow.doClick(0);check(n.down.getValue().equals(512)&&n.up.getValue().equals(128)&&n.latency.getValue().equals(400)&&!buttons[3].isSelected(),"legacy slow draft unchanged and quick selection cleared");delay.doClick(0);check(n.down.getValue().equals(4096)&&n.up.getValue().equals(1024)&&n.latency.getValue().equals(1200),"legacy high-delay draft unchanged");
            buttons[2].doClick(0);Map<String,Object> saved=n.config();buttons[0].doClick(0);n.restore(WorkspaceState.map("config",saved));check(buttons[2].isSelected()&&!buttons[0].isSelected()&&n.down.getValue().equals(16384),"existing config restore infers selected quick profile");n.showPage("capture");n.showPage("throttle");check(buttons[2].isSelected()&&named(n.networkTabs,"throttle-preset-4g")==buttons[2],"network tab switch retains draft and same profile controls");
            for(int width:new int[]{1920,1366,800}){layout(width);for(JToggleButton button:buttons)check(visible(button),"quick button fully reachable at "+width+": "+button.getText());JButton apply=DebugLabTest.button(n.networkTabs,"应用弱网设置");check(apply!=null&&visible(apply),"existing primary Apply remains reachable at "+width);NetworkToolsTest.picture(out.resolve("throttle-presets-"+width+".png"));}
            check(n.url.getText().equals("https://example.test/never-send")&&n.body.getText().equals("{\"retained\":true}")&&desktop.active.editor.text.getDocument()==logs,"presets and tab switches retain API and log contents");check(n.bridge.process==null&&n.bridge.sequence.get()==sequence,"all quick-profile operations issue zero backend calls");check(ToolHelp.text("throttle").contains("2G")&&ToolHelp.text("throttle").contains("WiFi")&&ToolHelp.text("throttle").contains("不自动应用"),"offline help explains presets and apply behavior");
            for(JsonWorkspace.Document doc:n.jsonEditor.documents){doc.editor.restyle.stop();doc.editor.features.analysis.stop();}desktop.monitor.shutdownNow();desktop.work.shutdownNow();
        }catch(Exception error){throw new RuntimeException(error);}});
        Map<String,Object> result=new LinkedHashMap<>();result.put("result","PASS");result.put("assertions",checks);for(String key:new String[]{"fourQuickProfiles","draftOnly","scopePreserved","liveSelection","configRestore","legacyPresetsPreserved","responsiveButtons","fixturesOnly"})result.put(key,true);Files.write(out.resolve("validation.json"),Json.write(result).getBytes(StandardCharsets.UTF_8));System.out.println("PASS weak-network quick profiles: "+checks+" assertions; four presets, live selection, draft-only configuration and retained scope");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
