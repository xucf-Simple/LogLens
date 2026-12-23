package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import com.formdev.flatlaf.ui.FlatScrollBarUI;

/** Relative, low-gain horizontal dragging with a short bounded easing tail. */
final class DampedScrollBar extends JScrollBar {
    final Timer animation=new Timer(16,e->tick());
    Runnable onManual=()->{},onStep=()->{};
    double position,target;int dragOffset,knownValue;long lastTick;
    boolean dragging,applying;
    DampedScrollBar(){
        super(HORIZONTAL);setUnitIncrement(24);setToolTipText("Shift+滚轮缓动横向滚动 · 拖动滑块实时定位 · 右键跳到两端");
        addAdjustmentListener(e->{if(!applying&&getValue()!=knownValue)cancelMotion();});
        JPopupMenu menu=new JPopupMenu();Desktop.item(menu,"回到最左端",()->jump(getMinimum()));Desktop.item(menu,"跳到最右端",()->jump(maximum()));setComponentPopupMenu(menu);
    }
    public void updateUI(){setUI(new DampedUI());}
    int maximum(){return Math.max(getMinimum(),getMaximum()-getVisibleAmount());}
    double clamp(double value){return Math.max(getMinimum(),Math.min(maximum(),value));}
    void cancelMotion(){animation.stop();position=target=getValue();knownValue=getValue();}
    void jump(int value){cancelMotion();onManual.run();setValue(value);onStep.run();}
    void move(double delta){
        if(delta==0||maximum()<=getMinimum())return;onManual.run();
        if(!animation.isRunning())position=target=getValue();
        if((target-position)*delta<0)target=position;
        double lag=Math.max(64,Math.min(320,getVisibleAmount()*.4));
        target=clamp(Math.max(position-lag,Math.min(position+lag,target+delta)));
        if(!animation.isRunning()){lastTick=System.nanoTime();animation.start();}
    }
    void wheel(double rotation){move(Math.max(-160,Math.min(160,rotation*48)));}
    void beginDrag(int x,int thumbX){cancelMotion();onManual.run();dragging=true;dragOffset=x-thumbX;setValueIsAdjusting(true);}
    void dragTo(int x,int trackStart,int trackWidth,int thumbWidth){
        if(!dragging)return;
        int travel=Math.max(1,trackWidth-thumbWidth);
        double ratio=Math.max(0.0,Math.min(1.0,(double)(x-dragOffset-trackStart)/travel));
        int next=(int)Math.round(getMinimum()+ratio*(maximum()-getMinimum()));
        if(next==getValue())return;
        onManual.run();
        applying=true;
        try{
            super.setValue(next);
            position=target=knownValue=getValue();
            onStep.run();
        }finally{applying=false;}
    }
    void release(){if(!dragging)return;dragging=false;setValueIsAdjusting(false);position=target=knownValue=getValue();}
    void tick(){long now=System.nanoTime();double seconds=Math.min(.05,Math.max(.001,(now-lastTick)/1_000_000_000.0));lastTick=now;advance(seconds);}
    void advance(double seconds){
        position=clamp(position);target=clamp(target);double error=target-position;
        double step=error*(1-Math.exp(-seconds/.075));double cap=1400*seconds;position+=Math.max(-cap,Math.min(cap,step));
        if(Math.abs(target-position)<.5){position=target;animation.stop();}
        applying=true;try{super.setValue((int)Math.round(position));knownValue=getValue();onStep.run();}finally{applying=false;}
    }
    void dispose(){cancelMotion();dragging=false;setValueIsAdjusting(false);}
    final class DampedUI extends FlatScrollBarUI {
        protected TrackListener createTrackListener(){return new TrackListener(){
            public void mousePressed(MouseEvent e){if(!isEnabled()||!SwingUtilities.isLeftMouseButton(e))return;if(getThumbBounds().contains(e.getPoint())){isDragging=true;beginDrag(e.getX(),getThumbBounds().x);}else move((e.getX()<getThumbBounds().x?-1:1)*Math.max(48,getVisibleAmount()*.65));}
            public void mouseDragged(MouseEvent e){
                if(!dragging)return;
                int thumbW=getThumbBounds().width;
                int minX=trackRect.x,maxX=Math.max(minX,trackRect.x+trackRect.width-thumbW);
                int nextThumbX=Math.max(minX,Math.min(maxX,e.getX()-dragOffset));
                setThumbBounds(nextThumbX,thumbRect.y,thumbW,thumbRect.height);
                dragTo(e.getX(),trackRect.x,trackRect.width,thumbW);
            }
            public void mouseReleased(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e)){isDragging=false;release();repaint();}}
        };}
        Rectangle thumb(){return new Rectangle(getThumbBounds());}
    }
}
