package com.loglens.desktop;
import javax.swing.*;import java.io.*;import java.util.*;
/** Tests capture lifecycle against an owned fake executable, not a phone. */
public final class SessionTest {
 static Desktop desktop;static Desktop.Session session;
 static void on(Runnable action)throws Exception{SwingUtilities.invokeAndWait(action);}
 static void await(java.util.function.BooleanSupplier test,String failure)throws Exception{long end=System.currentTimeMillis()+12000;while(!test.getAsBoolean()&&System.currentTimeMillis()<end)Thread.sleep(50);if(!test.getAsBoolean())throw new AssertionError(failure);}
 static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
 public static void main(String[] args){try{System.setProperty("java.awt.headless","true");File marker=new File(new File(args[0]).getParentFile(),"fake-clear.marker");if(marker.exists()&&!marker.delete())throw new IOException("Cannot reset fixture");
  on(()->{Desktop.theme();desktop=new Desktop(true,new Adb(args[0],serial->new HashSet<>()));session=desktop.active;session.device.addItem(new Desktop.DeviceInfo("fixture","Fixture",true,"device"));session.begin(true);});
  await(()->session.buffer.size()>=4,"capture did not receive records");
  on(()->{session.refresh();check(session.editor.records.size()>=4,"editor did not receive capture");check(session.buffer.snapshot().get(0).app.equals("com.example.fixture"),"process to application mapping");check(session.device.getRenderer()==session.deviceRenderer,"capture metadata updates must retain the vector-backed device renderer");JLabel deviceLabel=(JLabel)session.device.getRenderer().getListCellRendererComponent(new JList<>(),(Desktop.DeviceInfo)session.device.getSelectedItem(),-1,false,false);check(deviceLabel.getIcon() instanceof StudioIcon&&deviceLabel.getText().contains("API "),"connected capture renders a device icon alongside version metadata");});
  java.awt.image.BufferedImage captured=desktop.deviceTools.capture("fixture");check(captured.getWidth()==24&&captured.getHeight()==48,"binary PNG capture");
  on(()->{DeviceTools.Screenshot preview=desktop.deviceTools.new Screenshot("fixture",captured);preview.rotation=1;preview.scale.setSelectedIndex(1);java.awt.image.BufferedImage transformed=preview.output();check(transformed.getWidth()==24&&transformed.getHeight()==12,"screenshot rotation/scale output");});
  Process original=session.process;on(()->session.togglePause());await(()->!original.isAlive(),"pause did not stop child process");int size=session.buffer.size();Thread.sleep(400);check(session.buffer.size()==size,"records arrived after pause");
  on(()->{session.queryText.setText("message:missing");session.refresh();check(session.editor.records.isEmpty(),"paused backlog not refiltered");session.queryText.setText("");session.togglePause();});
  await(()->session.process!=null&&session.buffer.size()>size,"resume did not preserve and continue buffer");
  List<com.loglens.core.Record> rows=session.buffer.snapshot();Map<String,Integer> identities=new HashMap<>();for(com.loglens.core.Record r:rows){String key=session.identity(r);int occurrences=identities.getOrDefault(key,0)+1;identities.put(key,occurrences);check(occurrences<=2,"resume must preserve source multiplicity without adding replay copies");}check(identities.get(session.identity(rows.get(0)))==2,"identical original source records must both survive");
  on(()->{session.editor.stopFollowing();session.clear();});await(()->marker.isFile(),"device clear command not submitted");await(()->session.buffer.size()>0&&session.buffer.snapshot().get(0).message.startsWith("synthetic message 100"),"local clear or resume after clear failed");on(()->{session.refresh();check(session.editor.follow&&session.displayMode.getText().contains("跟随最新"),"device clear restores following before resumed capture renders");});
  on(()->{session.queryText.setText("level:WARN");String query=session.queryText.getText();session.begin(true);check(session.queryText.getText().equals(query),"restart lost query");session.halt(false);});
  on(()->{session.api=26;session.buffer.add(new com.loglens.core.Record(0,1,1,"I","Tag","old entry"));long touched=marker.lastModified();session.clear();check(marker.lastModified()==touched&&session.buffer.size()==1&&session.buffer.snapshot().get(0).system,"API 26 skips device clear and resets local view");});
  System.out.println("PASS fixture capture, package mapping, pause process termination, paused re-filter, deduplicated resume, device/local clear, API 26 skip and restart query preservation");System.exit(0);
 }catch(Throwable e){e.printStackTrace();if(session!=null)session.halt(false);System.exit(1);}}
}
