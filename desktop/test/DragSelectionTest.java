package com.loglens.desktop;
import com.loglens.core.Record;import javax.swing.*;import java.awt.*;import java.awt.event.*;import java.awt.datatransfer.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;import java.util.*;import java.util.List;

/** Native caret drag while a live display batch evicts the selected records. */
public final class DragSelectionTest {
 static LogEditor e;static int checks;static List<Record> rows=new ArrayList<>();
 static void check(boolean v,String message){checks++;if(!v)throw new AssertionError(message);}
 static Record row(int i){return new Record(i,1,2,"D","Selection","event "+i+" · 字段=value · selected evidence "+i);}
 static void edt(Runnable task)throws Exception{SwingUtilities.invokeAndWait(task);}
 static void flush()throws Exception{edt(()->{});edt(()->{});}
 static void layout(){Desktop.layout(e);}
 static void mouse(int id,int offset){try{Rectangle r=e.text.modelToView(offset);int button=id==MouseEvent.MOUSE_DRAGGED?MouseEvent.NOBUTTON:MouseEvent.BUTTON1;int flags=id==MouseEvent.MOUSE_RELEASED?0:InputEvent.BUTTON1_DOWN_MASK;e.text.dispatchEvent(new MouseEvent(e.text,id,System.currentTimeMillis(),flags,r.x+1,r.y+r.height/2,1,false,button));}catch(Exception error){throw new RuntimeException(error);}}
 static void drain(){for(int i=0;e.pending!=null&&i<1000;i++)e.renderPending();check(e.pending==null,"queued display catches up");layout();}
 static Desktop liveDesktop;static Desktop.Session liveSession;
 static void until(java.util.function.BooleanSupplier ready,String message)throws Exception{long end=System.currentTimeMillis()+12000;while(System.currentTimeMillis()<end){boolean[] ok={false};edt(()->ok[0]=ready.getAsBoolean());if(ok[0])return;Thread.sleep(25);}throw new AssertionError(message);}
 static void liveCapture(String fake,Path out)throws Exception{
  System.setProperty("loglens.statePath",out.resolve("workspace.json").toAbsolutePath().toString());
  edt(()->{liveDesktop=new Desktop(true,new Adb(Paths.get(fake).toAbsolutePath().toString(),serial->Collections.emptySet()));liveDesktop.refreshTimer.stop();liveSession=liveDesktop.active;e=liveSession.editor;e.format.screenshotView();e.setSize(1000,500);liveSession.queryText.setText("tag:Fixture");liveSession.device.addItem(new Desktop.DeviceInfo("drag-fixture","Drag capture fixture",true,"device"));liveSession.begin(true);});
  until(()->liveSession.buffer.size()>8,"fixture capture did not begin");final int[] count={0};final long[] revision={0};final String[] selection={null};
  edt(()->{liveSession.refresh();liveDesktop.root.setSize(1400,900);LightPreview.layout(liveDesktop);layout();mouse(MouseEvent.MOUSE_PRESSED,e.marks.get(1).body);mouse(MouseEvent.MOUSE_DRAGGED,e.marks.get(3).body+6);mouse(MouseEvent.MOUSE_RELEASED,e.marks.get(3).body+6);selection[0]=e.text.getSelectedText();check(selection[0]!=null,"live session has held selection");count[0]=liveSession.buffer.size();revision[0]=e.documentRevision;});
  until(()->{liveSession.refresh();return liveSession.buffer.size()>=count[0]+8;},"capture stopped while selecting");
  edt(()->{check(liveSession.process!=null&&liveSession.process.isAlive(),"native capture process remains active");check(liveSession.matchedCount>count[0]&&liveSession.filterCursor>count[0],"filtering keeps advancing while display is held");check(e.records.size()>count[0]&&selection[0].equals(e.text.getSelectedText()),"live pure-tail logs continue printing without clearing released selection");check(e.unreadWhilePaused>0&&!e.follow,"paused view tracks newly printed tail logs");liveSession.queryText.setText("tag:Missing");liveSession.refresh();check(!e.selectionProtected()&&e.records.isEmpty()&&e.pending==null,"explicit filter change releases selection and discards old-query backlog");});flush();
  edt(()->{check(e.records.isEmpty(),"stale held rows do not reappear after filter change");liveSession.queryText.setText("tag:Fixture");liveSession.refresh();layout();mouse(MouseEvent.MOUSE_PRESSED,e.marks.get(1).body);mouse(MouseEvent.MOUSE_DRAGGED,e.marks.get(3).body+6);mouse(MouseEvent.MOUSE_RELEASED,e.marks.get(3).body+6);liveSession.setDisplayLimit(100);liveSession.refresh();check(!e.selectionProtected()&&e.records.size()>0,"explicit display range remains responsive");liveSession.closed=true;liveSession.halt(false);e.disposeQueue();liveDesktop.work.shutdownNow();liveDesktop.logFilterWork.shutdownNow();liveDesktop.monitor.shutdownNow();});
 }
 public static void main(String[] args){try{Path out=Paths.get(args[0]);Files.createDirectories(out);final String[] selected={null};final long[] revision={0};
  edt(()->{Desktop.theme();e=new LogEditor();e.format.screenshotView();e.setSize(1000,500);for(int i=0;i<220;i++)rows.add(row(i));e.update(rows,true);layout();e.stopFollowing();e.scroll.getViewport().setViewPosition(new Point(0,0));});
  edt(()->{layout();int start=e.marks.get(100).body+2,end=e.marks.get(103).body+20;mouse(MouseEvent.MOUSE_PRESSED,start);mouse(MouseEvent.MOUSE_DRAGGED,end);selected[0]=e.text.getSelectedText();check(selected[0]!=null&&selected[0].contains("字段=value"),"native drag creates a multiline Unicode selection");e.text.getCaret().setSelectionVisible(true);javax.swing.text.Highlighter.Highlight[] nativePaint=e.text.getHighlighter().getHighlights();check(nativePaint.length>0,"native caret owns a visible selection highlight");e.paintSearchHighlights();check(Arrays.asList(e.text.getHighlighter().getHighlights()).contains(nativePaint[0]),"search repaint retains native selection paint");revision[0]=e.documentRevision;List<Record> incoming=new ArrayList<>(rows.subList(160,rows.size()));for(int i=220;i<270;i++)incoming.add(row(i));rows=incoming;e.offer(rows,false);e.renderPending();check(e.documentRevision==revision[0],"live eviction must not rewrite the document in the middle of a drag");check(selected[0].equals(e.text.getSelectedText()),"in-progress selection survives queued eviction");e.update(rows,true);check(e.documentRevision==revision[0]&&e.pendingForce,"forced background redraw is also deferred");mouse(MouseEvent.MOUSE_RELEASED,end);e.renderPending();check(selected[0].equals(e.text.getSelectedText()),"selection survives mouse release and subsequent live refresh");
   Clipboard copy=new Clipboard("controlled-selection-test");e.logClipboard=()->copy;
   e.onLogCopied=(action,value)->check(ToolActivity.COPY_SELECTION.equals(action)&&selected[0].equals(value),"selection copy publishes the exact multiline text");
   Object copyKey=e.text.getInputMap().get(KeyStroke.getKeyStroke("control C"));
   e.text.getActionMap().get(copyKey).actionPerformed(new ActionEvent(e.text,0,"copy"));try{check(selected[0].equals(copy.getData(DataFlavor.stringFlavor)),"normal text copy exports the exact held selection");}catch(Exception error){throw new RuntimeException(error);}check(!e.follow,"drag keeps historical reading");});flush();
  edt(()->{check(e.documentRevision==revision[0]&&selected[0].equals(e.text.getSelectedText()),"deferred Swing events do not clear released selection");List<Record> latest=new ArrayList<>(rows);latest.add(row(270));e.offer(latest,false);e.renderPending();check(e.pending.size()==latest.size()&&e.records.size()==220,"live offers coalesce while held");e.text.setCaretPosition(e.text.getSelectionEnd());});flush();
  edt(()->{drain();check(e.records.size()==111&&e.records.get(e.records.size()-1).message.equals(row(270).message),"deselect catches up to latest offered records");check(e.text.getSelectedText()==null,"deselect remains explicit");layout();mouse(MouseEvent.MOUSE_PRESSED,e.marks.get(5).body);mouse(MouseEvent.MOUSE_DRAGGED,e.marks.get(8).body+10);mouse(MouseEvent.MOUSE_RELEASED,e.marks.get(8).body+10);List<Record> latest=new ArrayList<>(e.records);latest.add(row(271));e.offer(latest,false);e.end();drain();check(e.follow&&e.text.getSelectedText()==null,"return latest releases selection and resumes follow");
   mouse(MouseEvent.MOUSE_PRESSED,e.marks.get(1).body);mouse(MouseEvent.MOUSE_DRAGGED,e.marks.get(3).body+5);e.clearAndFollowLatest();check(e.records.isEmpty()&&e.text.getDocument().getLength()==0&&e.pending==null&&e.follow,"clear overrides an active drag without replaying queued old rows");
   StringBuilder longPayload=new StringBuilder("long_start ");
   for(int k=0;k<60;k++)longPayload.append("segment_").append(k).append("=value_").append(k).append(" ");
   longPayload.append("LONG_TAIL_END");
   List<Record> wideRows=Arrays.asList(
       new Record(1000,1,2,"I","WideTag",longPayload.toString()),
       new Record(1001,1,2,"I","WideTag","second line")
   );
   e.update(wideRows,true);layout();
   java.awt.image.BufferedImage tmpImg=new java.awt.image.BufferedImage(1000,500,java.awt.image.BufferedImage.TYPE_INT_RGB);
   Graphics2D tmpG=tmpImg.createGraphics();e.paint(tmpG);tmpG.dispose();layout();
   e.text.setCaretPosition(e.marks.get(0).body+4);
   check(e.text.getSelectedText()==null,"caret-only has no selection");
   Clipboard lineClip=new Clipboard("caret-line-copy-test");e.logClipboard=()->lineClip;
   final String[] copiedLine={null};
   e.onLogCopied=(action,value)->copiedLine[0]=value;
   e.copy();
   check(copiedLine[0]!=null&&copiedLine[0].contains("long_start")&&copiedLine[0].contains("LONG_TAIL_END"),"caret-only copy must copy full log line at caret");
   Rectangle startRect;try{startRect=e.text.modelToView(e.marks.get(0).body);}catch(Exception ex){throw new RuntimeException(ex);}
   int vpW=e.scroll.getViewport().getExtentSize().width;
   e.text.dispatchEvent(new MouseEvent(e.text,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),InputEvent.BUTTON1_DOWN_MASK,startRect.x+1,startRect.y+startRect.height/2,1,false,MouseEvent.BUTTON1));
   e.text.dispatchEvent(new MouseEvent(e.text,MouseEvent.MOUSE_DRAGGED,System.currentTimeMillis(),InputEvent.BUTTON1_DOWN_MASK,vpW+80,startRect.y+startRect.height/2,1,false,MouseEvent.NOBUTTON));
   for(int step=0;step<8;step++)e.dragAutoScrollTick();
   int scrolledX=e.scroll.getViewport().getViewPosition().x;
   check(scrolledX>0&&e.horizontalPosition==scrolledX,"dragging past right viewport edge must auto-scroll horizontally");
   e.text.dispatchEvent(new MouseEvent(e.text,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),0,scrolledX+vpW-4,startRect.y+startRect.height/2,1,false,MouseEvent.BUTTON1));
   check(e.horizontalPosition==scrolledX,"releasing mouse after edge drag must retain horizontal scroll position");
   check(e.text.getSelectedText()!=null&&e.text.getSelectedText().length()>30,"edge drag must extend selection across scrolled text");

   // Verify pure tail append prints immediately while selection is held, keeping selection intact
   String heldBefore=e.text.getSelectedText();
   List<Record> withNewTail=new ArrayList<>(wideRows);
   withNewTail.add(new Record(1002,1,2,"I","WideTag","BRAND_NEW_TAIL_LOG"));
   e.update(withNewTail,false);layout();
   check(e.records.size()==3&&e.text.getText().contains("BRAND_NEW_TAIL_LOG"),"pure tail logs must print even while text is selected");
   check(heldBefore.equals(e.text.getSelectedText()),"printing pure tail logs must preserve existing text selection");
   check(e.unreadWhilePaused==1,"unread counter increments for tail logs arrived while paused");

   // Verify single click at bottom (no dragged selection) keeps following latest so new logs keep scrolling
   e.end();layout();
   check(e.follow&&e.unreadWhilePaused==0,"end() restores follow and clears unread counter");
   Rectangle clickR;try{clickR=e.text.modelToView(e.marks.get(1).body+2);}catch(Exception ex){throw new RuntimeException(ex);}
   e.text.dispatchEvent(new MouseEvent(e.text,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),InputEvent.BUTTON1_DOWN_MASK,clickR.x+1,clickR.y+clickR.height/2,1,false,MouseEvent.BUTTON1));
   e.text.dispatchEvent(new MouseEvent(e.text,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),0,clickR.x+1,clickR.y+clickR.height/2,1,false,MouseEvent.BUTTON1));
   check(e.follow,"simple click at bottom without drag selection must keep following latest");
   e.disposeQueue();});
  if(args.length>1)liveCapture(args[1],out);
  Files.write(out.resolve("validation.json"),("{\"result\":\"PASS\",\"assertions\":"+checks+",\"nativeDragAndCopy\":true,\"selectionSurvivesEviction\":true,\"deferredCatchUp\":true,\"captureContinues\":"+(args.length>1)+",\"fixturesOnly\":true}").getBytes(StandardCharsets.UTF_8));System.out.println("PASS drag selection: "+checks+" assertions; native drag, live eviction, released selection, exact clipboard copy, coalesced catch-up, latest, clear and continued capture");System.exit(0);
 }catch(Throwable error){error.printStackTrace();if(e!=null)e.disposeQueue();if(liveSession!=null)liveSession.halt(false);System.exit(1);}}
}


