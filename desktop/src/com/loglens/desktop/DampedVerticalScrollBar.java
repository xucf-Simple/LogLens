package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;
import com.formdev.flatlaf.ui.FlatScrollBarUI;

/** User-only vertical easing. Model, search and layout changes remain immediate. */
final class DampedVerticalScrollBar extends JScrollBar {
    final Timer animation=new Timer(16,e->tick());
    final Timer repeat=new Timer(90,e->repeatPage());
    IntConsumer onManual=ignored->{},onStep=ignored->{};
    IntUnaryOperator unit=ignored->24;
    double position,target,boundaryFrom,boundaryElapsed;
    int dragOffset,knownValue,direction,boundaryDirection,repeatDirection;
    long lastTick;boolean applying,dragging,disposed;
    DampedVerticalScrollBar(){
        super(VERTICAL);setToolTipText("滚轮缓动滚动 · 拖动滑块实时定位 · 拖至底端恢复跟随最新");repeat.setInitialDelay(350);
        addAdjustmentListener(e->{if(!applying&&getValue()!=knownValue)cancelMotion();});
        bind("UP",()->move(-getUnitIncrement(-1)));bind("DOWN",()->move(getUnitIncrement(1)));
        bind("PAGE_UP",()->move(-getBlockIncrement(-1)));bind("PAGE_DOWN",()->move(getBlockIncrement(1)));
        bind("HOME",()->boundary(-1));bind("END",()->boundary(1));
        JPopupMenu menu=new JPopupMenu();Desktop.item(menu,"平滑滚到顶部",()->boundary(-1));Desktop.item(menu,"平滑滚到最新",()->boundary(1));setComponentPopupMenu(menu);
    }
    public void updateUI(){setUI(new DampedUI());}
    void repeatPage(){move(repeatDirection*getBlockIncrement(repeatDirection));}
    void bind(String key,Runnable action){String name="loglens-vertical-"+key;getInputMap().put(KeyStroke.getKeyStroke(key),name);getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent event){action.run();}});}
    public int getUnitIncrement(int dir){return unit==null?24:Math.max(1,unit.applyAsInt(dir));}
    public int getBlockIncrement(int dir){return Math.max(getUnitIncrement(dir),getVisibleAmount()*4/5);}
    int maximum(){return Math.max(getMinimum(),getMaximum()-getVisibleAmount());}
    double clamp(double value){return Math.max(getMinimum(),Math.min(maximum(),value));}
    void cancelMotion(){animation.stop();repeat.stop();if(getUI() instanceof DampedUI)((DampedUI)getUI()).stopTimers();boundaryDirection=0;position=target=getValue();knownValue=getValue();}
    void start(){if(!animation.isRunning()){lastTick=System.nanoTime();animation.start();}}
    void move(double delta){
        if(disposed||delta==0)return;direction=delta>0?1:-1;onManual.accept(direction);
        if(!animation.isRunning()||boundaryDirection!=0){position=target=getValue();boundaryDirection=0;}
        if((target-position)*delta<0)target=position;
        double lag=Math.max(64,Math.min(320,getVisibleAmount()*.4));
        target=clamp(Math.max(position-lag,Math.min(position+lag,target+delta)));
        if(Math.abs(target-position)<.5){onStep.accept(direction);return;}start();
    }
    void wheel(double rotation,int amount,boolean block){double pixels=rotation*(block?getBlockIncrement(rotation>0?1:-1):Math.max(1,amount)*getUnitIncrement(rotation>0?1:-1));move(Math.max(-240,Math.min(240,pixels)));}
    void boundary(int dir){
        if(disposed||boundaryDirection==dir&&animation.isRunning())return;
        onManual.accept(dir);direction=dir;position=getValue();boundaryFrom=position;boundaryElapsed=0;boundaryDirection=dir;target=dir>0?maximum():getMinimum();
        if(Math.abs(target-position)<.5){boundaryDirection=0;onStep.accept(dir);return;}start();
    }
    void beginDrag(int y,int thumbY){
        if(disposed)return;
        cancelMotion();
        dragging=true;
        dragOffset=y-thumbY;
        direction=0;
        setValueIsAdjusting(true);
        onManual.accept(0);
    }
    void dragTo(int y,int trackStart,int trackHeight,int thumbHeight){
        if(!dragging||disposed)return;
        int travel=Math.max(1,trackHeight-thumbHeight);
        double ratio=Math.max(0.0,Math.min(1.0,(double)(y-dragOffset-trackStart)/travel));
        int next=(int)Math.round(getMinimum()+ratio*(maximum()-getMinimum()));
        int prev=getValue();
        if(next==prev)return;
        direction=next>prev?1:-1;
        onManual.accept(direction);
        applying=true;
        try{
            super.setValue(next);
            position=target=knownValue=getValue();
            onStep.accept(direction);
        }finally{applying=false;}
    }
    void release(){
        repeat.stop();
        if(!dragging)return;
        int lastDir=direction;
        dragging=false;
        setValueIsAdjusting(false);
        position=target=knownValue=getValue();
        if(lastDir>0&&getValue()>=maximum()-2)onStep.accept(1);
    }
    void tick(){long now=System.nanoTime();double seconds=Math.min(.05,Math.max(.001,(now-lastTick)/1_000_000_000.0));lastTick=now;advance(seconds);}
    void advance(double seconds){
        if(disposed)return;
        position=clamp(position);target=clamp(target);
        if(boundaryDirection!=0){boundaryElapsed+=Math.max(0,seconds);target=boundaryDirection>0?maximum():getMinimum();double t=Math.min(1,boundaryElapsed/.35),ease=t*t*(3-2*t);position=clamp(boundaryFrom+(target-boundaryFrom)*ease);if(t>=1){position=target;boundaryDirection=0;animation.stop();}}
        else{double step=(target-position)*(1-Math.exp(-Math.max(0,seconds)/.075)),cap=1400*Math.max(0,seconds);position+=Math.max(-cap,Math.min(cap,step));if(Math.abs(target-position)<.5){position=target;animation.stop();}}
        applying=true;try{super.setValue((int)Math.round(position));knownValue=getValue();onStep.accept(direction);}finally{applying=false;}
    }
    void dispose(){disposed=true;cancelMotion();dragging=false;setValueIsAdjusting(false);}
    final class DampedUI extends FlatScrollBarUI {
        void stopTimers(){if(scrollTimer!=null)scrollTimer.stop();}
        protected void scrollByUnit(int direction){move(direction*getUnitIncrement(direction));}
        protected void scrollByBlock(int direction){move(direction*getBlockIncrement(direction));}
        protected TrackListener createTrackListener(){return new TrackListener(){
            public void mousePressed(MouseEvent event){if(!isEnabled()||!SwingUtilities.isLeftMouseButton(event))return;if(getThumbBounds().contains(event.getPoint())){isDragging=true;beginDrag(event.getY(),getThumbBounds().y);}else{repeatDirection=event.getY()<getThumbBounds().y?-1:1;move(repeatDirection*getBlockIncrement(repeatDirection));repeat.start();}}
            public void mouseDragged(MouseEvent event){
                if(!dragging)return;
                int thumbH=getThumbBounds().height;
                int minY=trackRect.y,maxY=Math.max(minY,trackRect.y+trackRect.height-thumbH);
                int nextThumbY=Math.max(minY,Math.min(maxY,event.getY()-dragOffset));
                setThumbBounds(thumbRect.x,nextThumbY,thumbRect.width,thumbH);
                dragTo(event.getY(),trackRect.y,trackRect.height,thumbH);
            }
            public void mouseReleased(MouseEvent event){if(SwingUtilities.isLeftMouseButton(event)){isDragging=false;release();repaint();}}
        };}
        Rectangle thumb(){return new Rectangle(getThumbBounds());}
    }
}
