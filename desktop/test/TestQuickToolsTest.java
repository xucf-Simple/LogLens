package com.loglens.desktop;

import com.loglens.core.Record;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.*;

public final class TestQuickToolsTest {
    static int checks;
    static void check(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
    static Desktop desktop;
    static TestQuickTools tools;
    static final long EPOCH=1704067200000L;

    private static void algorithms(){
        BufferedImage a=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB),b=new BufferedImage(3,2,BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0,0,0xff008080);
        a.setRGB(1,1,0x00123456);b.setRGB(1,1,0x00654321);
        ScreenshotCompare.Diff whole=ScreenshotCompare.compare(a,b,null,0);
        check(whole.changed==3&&whole.pixels==6&&whole.image.getRGB(0,0)==0xfff04d73,"screenshot diff counts changed pixels and mismatched edges");
        ScreenshotCompare.Diff roi=ScreenshotCompare.compare(a,b,new Rectangle(0,0,1,2),0);
        check(roi.changed==1&&roi.pixels==2,"only the selected region contributes to the result");
        a.setRGB(0,0,0xff008181);
        check(ScreenshotCompare.compare(a,b,new Rectangle(0,0,1,1),1).changed==0,"small differences can be ignored using tolerance");
        check(TestQuickTools.parseTime("1704067200000",ZoneOffset.UTC).toEpochMilli()==EPOCH,"milliseconds");
        check(TestQuickTools.parseTime("1704067200",ZoneOffset.UTC).toEpochMilli()==EPOCH,"seconds");
        check(TestQuickTools.parseTime("1704067200000000",ZoneOffset.UTC).toEpochMilli()==EPOCH,"microseconds");
        check(TestQuickTools.parseTime("1704067200000000000",ZoneOffset.UTC).toEpochMilli()==EPOCH,"nanoseconds");
        check(TestQuickTools.parseTime("2024-01-01 08:00:00",ZoneId.of("Asia/Shanghai")).toEpochMilli()==EPOCH,"local date honors the supplied timezone");
        check(TestQuickTools.parseTime("2024-01-01T08:00:00+08:00",ZoneOffset.UTC).toEpochMilli()==EPOCH,"explicit date offset is preserved");
        check(TestQuickTools.identifier("\"trace_id\":\"abc-123\"").equals("abc-123"),"accepts selected key/value JSON");
        check(TestQuickTools.flowMatches(TestQuickTools.traceToken("abc-123"),WorkspaceState.map("requestHeaders",Arrays.asList(Arrays.asList("X-Trace-Id","abc-123")))),"matches header values");
        check(!TestQuickTools.flowMatches(TestQuickTools.traceToken("abc-123"),WorkspaceState.map("responseBody","abc-1234")),"longer IDs are not partial matches");
        ForegroundActivity a1=ForegroundActivity.resumed("ResumedActivity: ActivityRecord{x u0 com.demo/.First t1}");
        ForegroundActivity a2=ForegroundActivity.resumed("ResumedActivity: ActivityRecord{x u0 com.demo/.Second t1}");
        ForegroundActivityPanel.ActivityHistory history=new ForegroundActivityPanel.ActivityHistory();
        check(history.add(a1,EPOCH)&&!history.add(a1,EPOCH+1000)&&history.add(a2,EPOCH+2000),"Activity history records transitions without repeated samples");
        check(history.size()==2&&history.text().contains("com.demo.Second"),"Activity history keeps timestamps and components");
        history.clear();
        for(int i=0;i<221;i++)history.add(i%2==0?a1:a2,EPOCH+i);
        check(history.size()==200,"Activity history bounds retained records");
    }

    private static Record record(long time,String message,String device){
        Record row=new Record(time,1,1,"I","Fixture",message);
        row.source=device;
        return row;
    }

    private static void await(BooleanSupplier condition,String name)throws Exception{
        long deadline=System.nanoTime()+8_000_000_000L;
        while(System.nanoTime()<deadline){
            AtomicBoolean ready=new AtomicBoolean();
            SwingUtilities.invokeAndWait(()->ready.set(condition.getAsBoolean()));
            if(ready.get())return;
            Thread.sleep(35);
        }
        throw new AssertionError("Timed out waiting for "+name);
    }

    private static void fixture()throws Exception{
        SwingUtilities.invokeAndWait(()->{
            Desktop.theme();desktop=new Desktop(true);desktop.refreshTimer.stop();
            desktop.active.serial="device-1";desktop.active.wanted=true;
            desktop.active.buffer.add(record(EPOCH,"WaitMark from old cache","device-1"));
            desktop.workspace.showTestTool(1,"WaitMark");tools=desktop.workspace.network.testTools;
            tools.network.flush.stop();
            check(tools.tabs.getTabCount()==4&&tools.tabs.getSelectedIndex()==1,"standalone tool and pre-filled tab mounted");
            tools.startWait.doClick(0);
            desktop.active.buffer.add(record(EPOCH+1005,"WaitMark from wrong device","device-2"));
        });
        Thread.sleep(250);
        SwingUtilities.invokeAndWait(()->{
            check(!tools.openWait.isEnabled(),"wait ignores known cached logs and other device");
            desktop.active.buffer.add(record(EPOCH+1006,"WaitMark from new arrival","device-1"));
        });
        await(()->tools.openWait.isEnabled(),"wait result");
        SwingUtilities.invokeAndWait(()->{
            check(tools.waitResult.getText().contains("new arrival"),"wait shows the correct log");
            desktop.active.buffer.add(record(EPOCH+1000,"trace_id=demo-123","device-1"));
            desktop.active.buffer.add(record(EPOCH+2200,"trace_id=demo-1234","device-1"));
            tools.network.flows.add(WorkspaceState.map("id","flow-1","time",1704067200.5,"requestId","demo-123","method","GET","url","https://example.test/demo"));
            tools.network.flowModel.fireTableDataChanged();
            desktop.workspace.showTestTool(2,"trace_id=demo-123");
        });
        await(()->tools.traceTable.getRowCount()==2,"cross-source trace");
        SwingUtilities.invokeAndWait(()->{
            check("接口".equals(tools.traceTable.getValueAt(0,1))&&"日志".equals(tools.traceTable.getValueAt(1,1)),"trace orders request and log by their timestamps");
            tools.openTrace.doClick(0);
            check(tools.network.page.equals("capture")&&tools.network.flowTable.getSelectedRow()==0,"request result opens the original network row");
            desktop.workspace.showTestTool(3,"1704067200000");
            check(tools.timeResult.getText().contains("2024-01-01T00:00:00Z")&&tools.locateTime.isEnabled(),"timestamp conversion displays UTC and log navigation");
            desktop.workspace.showTestTool(1,"missing-test-log");
            tools.timeout.setValue(1);
            tools.startWait.doClick(0);
        });
        await(()->tools.waitingStatus.getText().startsWith("等待超时"),"no-match timeout");
        SwingUtilities.invokeAndWait(()->{
            check(!tools.openWait.isEnabled()&&tools.startWait.isEnabled(),"timeout releases the controls with no stale hit");

            // Verify ForegroundActivityPanel ignores transient updating=true ComboBox refreshes (3s device polling)
            Desktop.Session s=desktop.active;
            Desktop.DeviceInfo phone=new Desktop.DeviceInfo("CPH2735-serial","CPH2735",true,"device");
            s.updating=true;s.device.removeAllItems();s.device.addItem(phone);s.device.setSelectedItem(phone);s.updating=false;
            s.serial=phone.serial;s.applications.update();
            ApplicationService.Target tgt=s.applications.target();
            check(tgt!=null&&tgt.device.serial.equals(phone.serial),"online Android device must produce valid target");
            ForegroundActivityPanel fg=new ForegroundActivityPanel(s.applications,tgt);
            fg.activeForTest=true;
            java.awt.event.ItemListener listener=ev->fg.deviceChanged();
            s.device.addItemListener(listener);
            ForegroundActivity sampleAct=ForegroundActivity.resumed("ResumedActivity: ActivityRecord{x u0 com.demo/.MainActivity t1}");
            fg.render(sampleAct);
            check(fg.activity.getText().contains("com.demo.MainActivity"),"rendered foreground activity visible");
            // Simulate 3-second background device poll while same device stays online
            s.devices(Collections.singletonList(new Desktop.DeviceInfo("CPH2735-serial","CPH2735",true,"device")));
            check(!fg.info.getText().contains("离线"),"periodic device refresh for same online device must not falsely mark offline, got: "+fg.info.getText());
            check(fg.activity.getText().contains("com.demo.MainActivity"),"periodic device refresh must preserve displayed Activity");
            // Simulate real disconnect -> panel invalidates cleanly
            s.devices(Collections.singletonList(new Desktop.DeviceInfo("CPH2735-serial","CPH2735",false,"offline")));
            fg.deviceChanged();
            check(fg.info.getText().contains("设备已离线或已切换"),"real disconnect must mark panel offline");
            // Simulate device coming back online -> panel recovers automatically
            s.devices(Collections.singletonList(new Desktop.DeviceInfo("CPH2735-serial","CPH2735",true,"device")));
            fg.deviceChanged();
            check(fg.refresh.isEnabled()&&fg.recordButton.isEnabled(),"reconnecting same device must re-enable controls");
            s.device.removeItemListener(listener);

            desktop.workspace.closeNetwork();
            desktop.work.shutdownNow();desktop.monitor.shutdownNow();desktop.logFilterWork.shutdownNow();
        });
    }

    public static void main(String[] args){
        try{
            Path out=Paths.get(args[0]).toAbsolutePath();
            Files.createDirectories(out);
            System.setProperty("loglens.statePath",out.resolve("workspace.json").toString());
            algorithms();fixture();
            System.out.println("PASS test quick tools: "+checks+" assertions");
            System.exit(0);
        }catch(Throwable failure){failure.printStackTrace();System.exit(1);}
    }
}
