package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;

/** Verifies real Swing input bindings, bounded drag motion and viewport isolation. */
public final class InputComfortTest {
    static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    static void key(JComponent field,String key){Object name=field.getInputMap().get(KeyStroke.getKeyStroke(key));check(name!=null,"missing binding: "+key);field.getActionMap().get(name).actionPerformed(new ActionEvent(field,0,key));}
    static void mouse(DampedScrollBar bar,int id,int x){int modifiers=id==MouseEvent.MOUSE_RELEASED?0:InputEvent.BUTTON1_DOWN_MASK;bar.dispatchEvent(new MouseEvent(bar,id,System.currentTimeMillis(),modifiers,x,bar.getHeight()/2,1,false,id==MouseEvent.MOUSE_DRAGGED?MouseEvent.NOBUTTON:MouseEvent.BUTTON1));}
    static void settle(DampedScrollBar bar){for(int i=0;i<200&&bar.animation.isRunning();i++)bar.advance(.016);check(!bar.animation.isRunning(),"easing must settle in bounded time");}
    public static void main(String[] args){try{SwingUtilities.invokeAndWait(()->{
        Desktop.theme();Desktop d=new Desktop(true);Desktop.Session s=d.active;UndoField field=s.queryText;String original="AS.GameCdnPreload | AS.GamePlayStatsStore | AS.GameFeedLoadManager";field.setText(original);field.discardUndo();
        field.select(0,original.indexOf(" |"));field.replaceSelection("");key(field,"control Z");check(field.getText().equals(original),"Ctrl+Z restores selected deleted tag");key(field,"control Y");check(!field.getText().equals(original),"Ctrl+Y redoes deletion");key(field,"control Z");
        field.selectAll();field.replaceSelection("tag:Network");key(field,"control Z");check(field.getText().equals(original),"pasting over a selection is one undo step");key(field,"control shift Z");check(field.getText().equals("tag:Network"),"Ctrl+Shift+Z redoes replacement");
        field.setText("");key(field,"control Z");check(field.getText().equals("tag:Network"),"clear icon/setText can be undone");
        s.buffer.add(new Record(1,1,1,"I","Network","kept"));s.buffer.add(new Record(2,1,1,"I","Other","excluded"));s.refresh();check(s.editor.records.size()==1,"restored query actually filters logs");
        field.setText("tag:Other");key(field,"control Z");s.refresh();check(s.editor.records.size()==1&&s.editor.records.get(0).tag.equals("Network"),"undo programmatic history replacement applies restored filter");
        field.replaceSelection("x");check(!field.undo.canRedo(),"new edit invalidates redo branch");d.newTab();check(!d.active.queryText.undo.canUndo(),"undo stacks are session local");

        LogEditor editor=new LogEditor();editor.format.screenshotView();java.util.List<Record> rows=new ArrayList<>();String longLine=String.join("",Collections.nCopies(4000,"abcdefgh "));for(int i=0;i<100;i++)rows.add(new Record(i,1,1,"I","Long","row "+i+longLine));editor.update(rows,true);editor.setSize(900,400);for(int i=0;i<3;i++)Desktop.layout(editor);editor.end();JScrollBar vertical=editor.scroll.getVerticalScrollBar();vertical.setValue(vertical.getMaximum()-vertical.getVisibleAmount());int y=editor.scroll.getViewport().getViewPosition().y;check(editor.follow,"fixture starts following latest");
        DampedScrollBar bar=editor.horizontal;check(bar.maximum()>100000,"fixture must exercise very long logs");Rectangle thumb=((DampedScrollBar.DampedUI)bar.getUI()).thumb();int start=thumb.x+thumb.width/2;
        mouse(bar,MouseEvent.MOUSE_PRESSED,start);mouse(bar,MouseEvent.MOUSE_DRAGGED,start+20);check(bar.getValue()>0&&!bar.animation.isRunning(),"horizontal thumb drag follows pointer immediately without lag");Rectangle movedThumb=((DampedScrollBar.DampedUI)bar.getUI()).thumb();check(Math.abs((movedThumb.x+movedThumb.width/2)-(start+20))<=2,"horizontal thumb stays locked to mouse pointer");mouse(bar,MouseEvent.MOUSE_RELEASED,start+20);check(!bar.animation.isRunning(),"releasing horizontal thumb leaves no drift");check(editor.scroll.getViewport().getViewPosition().x==bar.getValue()&&editor.scroll.getViewport().getViewPosition().y==y&&editor.follow,"horizontal drag changes only x and keeps following latest");
        bar.move(300);bar.advance(.016);double before=bar.position;bar.move(-48);check(bar.target<before,"reverse input must reverse immediately without old accumulated momentum");settle(bar);
        int oldX=bar.getValue();MouseWheelEvent wheel=new MouseWheelEvent(editor.scroll,MouseEvent.MOUSE_WHEEL,System.currentTimeMillis(),InputEvent.SHIFT_DOWN_MASK,20,20,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,1);editor.scroll.dispatchEvent(wheel);check(wheel.isConsumed()&&bar.getValue()==oldX&&editor.follow,"Shift+wheel uses horizontal easing and keeps following latest");settle(bar);check(bar.getValue()==oldX+48&&editor.scroll.getViewport().getViewPosition().y==y&&editor.follow,"Shift+wheel moves a bounded horizontal distance without vertical scrolling or pausing follow");
        vertical.setValue((vertical.getMaximum()-vertical.getVisibleAmount())/2);int verticalBefore=vertical.getValue();MouseWheelEvent down=new MouseWheelEvent(editor.scroll,MouseEvent.MOUSE_WHEEL,System.currentTimeMillis(),0,20,20,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,2);editor.scroll.dispatchEvent(down);check(!editor.follow&&vertical.getValue()>=verticalBefore,"downward history movement pauses latest-follow state");editor.follow=true;MouseWheelEvent up=new MouseWheelEvent(editor.scroll,MouseEvent.MOUSE_WHEEL,System.currentTimeMillis(),0,20,20,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,-2);editor.scroll.dispatchEvent(up);check(!editor.follow,"upward history movement pauses latest-follow state");
        int retained=bar.getValue();rows.add(new Record(101,1,1,"I","Long","new"));editor.update(rows,false);Desktop.layout(editor);check(bar.getValue()==retained,"new logs preserve horizontal reading position");
        bar.jump(bar.maximum()-5);bar.move(160);settle(bar);check(bar.getValue()==bar.maximum(),"right bound clamps without overshoot");bar.jump(3);bar.move(-160);settle(bar);check(bar.getValue()==0,"left bound clamps without overshoot");
        bar.move(100);editor.setWrap(true);check(!bar.animation.isRunning(),"wrap cancels pending motion");editor.setWrap(false);bar.move(100);editor.disposeQueue();check(!bar.animation.isRunning(),"closing editor stops motion timer");
    });System.out.println("PASS filter undo/redo/delete/clear/paste/history/filter results/session isolation; damped horizontal scrolling preserves follow, vertical history reading pause in either direction, reverse, viewport axes/append stability and timer cleanup");System.exit(0);}catch(Throwable e){e.printStackTrace();System.exit(1);}}
}
