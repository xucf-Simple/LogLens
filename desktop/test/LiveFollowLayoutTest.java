package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/** Samples each layout before the deferred Swing queue, as a visible frame would. */
public final class LiveFollowLayoutTest {
    static LogEditor editor;static List<Record> rows=new ArrayList<>();static int checks;
    static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    static void edt(Runnable action)throws Exception{SwingUtilities.invokeAndWait(action);}
    static void flush()throws Exception{edt(()->{});edt(()->{});}
    static Record row(int i){return new Record(i,1,1,"D","SK.Stats",i%31==0?String.join("",Collections.nCopies(100,"long event field=value ")):"onEvent event:9,action:1 "+i);}
    static int bottom(){return Math.max(0,editor.text.getHeight()-editor.scroll.getViewport().getExtentSize().height);}
    static void layout(){Desktop.layout(editor);}
    static void pinned(String message){check(editor.scroll.getViewport().getViewPosition().y==bottom(),message+": y="+editor.scroll.getViewport().getViewPosition().y+", bottom="+bottom());}
    public static void main(String[] args){try{
        System.setProperty("java.awt.headless","true");
        edt(()->{Desktop.theme();editor=new LogEditor();editor.setSize(900,520);for(int i=0;i<200;i++)rows.add(row(i));editor.update(rows,true);layout();editor.end();});flush();
        edt(()->{layout();pinned("initial latest");editor.horizontal.jump(550);});flush();
        for(int batch=0;batch<24;batch++){final int next=batch;
            edt(()->{for(int i=0;i<7;i++)rows.add(row(200+next*7+i));editor.update(rows,false);layout();pinned("append frame stays at latest before deferred follow");check(editor.follow,"append does not exit follow");});flush();
        }
        for(int batch=0;batch<12;batch++){final int next=batch;
            edt(()->{rows=new ArrayList<>(rows.subList(7,rows.size()));for(int i=0;i<7;i++)rows.add(row(1000+next*7+i));editor.update(rows,false);layout();pinned("eviction frame stays at latest");check(editor.scroll.getViewport().getViewPosition().x==550,"latest retains horizontal position");});flush();
        }
        edt(()->{editor.stopFollowing();editor.scroll.getViewport().setViewPosition(new Point(550,800));Record target=editor.new ViewAnchor(editor.scroll.getViewport().getViewPosition()).record;rows.add(row(2000));editor.update(rows,false);layout();check(editor.new ViewAnchor(editor.scroll.getViewport().getViewPosition()).record==target,"manual history remains anchored");});flush();
        edt(()->{check(!editor.follow,"layout does not resume history");editor.setAutoScrollRate(2);editor.follow=true;editor.scroll.getViewport().setViewPosition(new Point(550,800));layout();check(editor.scroll.getViewport().getViewPosition().y<bottom(),"configured slow following does not jump");editor.disposeQueue();});
        if(args.length>0){java.nio.file.Path out=java.nio.file.Paths.get(args[0]);java.nio.file.Files.createDirectories(out);java.nio.file.Files.write(out.resolve("validation.json"),("{\"result\":\"PASS\",\"assertions\":"+checks+",\"sameLayoutLatest\":true,\"appendAndEviction\":true,\"horizontalAndHistoryPreserved\":true,\"slowFollowingPreserved\":true,\"fixturesOnly\":true}").getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        System.out.println("PASS live-follow layout: "+checks+" assertions; append and eviction frames, horizontal intent, manual history and configured speed");System.exit(0);
    }catch(Throwable failure){failure.printStackTrace();System.exit(1);}}
}
