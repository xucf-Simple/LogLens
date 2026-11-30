package com.loglens.desktop;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CancellationException;

final class ScreenshotCompare extends JPanel {
    private static final long MAX_PIXELS=16_000_000;
    private final JLabel summary=new JLabel("选择两张截图，或在图上拖动框选对比区域");
    private final JButton baseline=new JButton("选择基准图"), candidate=new JButton("选择对比图"), reset=new JButton("整图对比");
    private final JComboBox<String> mode=new JComboBox<>(new String[]{"差异","叠加","基准图","对比图"});
    private final JSlider opacity=new JSlider(0,100,50), tolerance=new JSlider(0,64,0);
    private final Canvas canvas=new Canvas();
    private final Runnable onCompared;
    private BufferedImage before,after;
    private Diff difference;
    private Rectangle region;
    private SwingWorker<?,?> loading, comparing;
    private long imageRevision, diffRevision;

    ScreenshotCompare(Runnable onCompared){
        super(new BorderLayout(0,10));
        this.onCompared=onCompared;
        JPanel files=Desktop.flow();
        for(JComponent control:Arrays.asList(baseline,candidate,mode,reset))files.add(control);
        JPanel settings=Desktop.flow();
        for(JComponent control:Arrays.asList(new JLabel("叠加透明度"),opacity,new JLabel("颜色容差"),tolerance))settings.add(control);
        opacity.setPreferredSize(new Dimension(112,26)); tolerance.setPreferredSize(new Dimension(112,26));
        tolerance.setToolTipText("最大颜色通道差达到设定容差以上时标为差异");
        JPanel top=new JPanel(new BorderLayout(0,5));
        top.add(files,BorderLayout.NORTH);top.add(settings);add(top,BorderLayout.NORTH);
        add(canvas);add(summary,BorderLayout.SOUTH);
        summary.putClientProperty("html.disable",true);
        baseline.addActionListener(e->choose(true));candidate.addActionListener(e->choose(false));
        reset.addActionListener(e->{region=null;updateDiff();});
        mode.addActionListener(e->{opacity.setEnabled(mode.getSelectedIndex()==1);canvas.repaint();});
        opacity.addChangeListener(e->canvas.repaint());
        tolerance.addChangeListener(e->{if(!tolerance.getValueIsAdjusting())updateDiff();});
        opacity.setEnabled(false);
    }

    private void choose(boolean first){
        JFileChooser chooser=new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("常用截图格式（PNG / JPEG / BMP）","png","jpg","jpeg","bmp"));
        if(chooser.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        load(chooser.getSelectedFile(),first);
    }

    private void load(File file,boolean first){
        if(loading!=null)loading.cancel(true);
        long ticket=++imageRevision;
        summary.setText("正在读取截图…");
        loading=new SwingWorker<BufferedImage,Void>(){
            @Override protected BufferedImage doInBackground()throws IOException{return decode(file);}
            @Override protected void done(){
                if(ticket!=imageRevision)return;
                loading=null;
                try{
                    BufferedImage image=get();
                    BufferedImage other=first?after:before;
                    if(other!=null)checkDimensions(Math.max(image.getWidth(),other.getWidth()),Math.max(image.getHeight(),other.getHeight()));
                    if(first){before=image;baseline.setToolTipText(file.getName());baseline.setText("更换基准图");}
                    else{after=image;candidate.setToolTipText(file.getName());candidate.setText("更换对比图");}
                    region=null;updateDiff();
                }catch(Exception e){
                    Throwable reason=e.getCause()==null?e:e.getCause();
                    summary.setText("读取失败 · "+Objects.toString(reason.getMessage(),"无法读取图片"));
                }
            }
        };
        loading.execute();
    }

    private static BufferedImage decode(File file)throws IOException{
        try(ImageInputStream stream=ImageIO.createImageInputStream(file)){
            if(stream==null)throw new IOException("无法打开图片");
            Iterator<ImageReader> available=ImageIO.getImageReaders(stream);
            if(!available.hasNext())throw new IOException("不支持的图片格式");
            ImageReader reader=available.next();
            try{
                reader.setInput(stream,true,true);
                checkDimensions(reader.getWidth(0),reader.getHeight(0));
                return reader.read(0);
            }finally{reader.dispose();}
        }
    }

    private static void checkDimensions(int width,int height)throws IOException{
        if(width<1||height<1||(long)width*height>MAX_PIXELS)throw new IOException("截图对比区域超过 1600 万像素");
    }

    private void updateDiff(){
        if(comparing!=null)comparing.cancel(true);
        long ticket=++diffRevision;
        difference=null;canvas.repaint();
        if(before==null||after==null){summary.setText("请再选择一张截图");return;}
        BufferedImage left=before,right=after;
        Rectangle area=region;
        int threshold=tolerance.getValue();
        summary.setText("正在计算像素差异…");
        comparing=new SwingWorker<Diff,Void>(){
            @Override protected Diff doInBackground(){return compare(left,right,area,threshold);}
            @Override protected void done(){
                if(ticket!=diffRevision)return;
                comparing=null;
                try{
                    difference=get();
                    String dims=left.getWidth()+"×"+left.getHeight()+" → "+right.getWidth()+"×"+right.getHeight();
                    summary.setText(dims+"   ·   "+(area==null?"整图":"选区 "+area.width+"×"+area.height)+"   ·   "+
                        String.format(Locale.ROOT,"%,d / %,d 像素不同（%.2f%%）",difference.changed,difference.pixels,
                            difference.pixels==0?0:100.0*difference.changed/difference.pixels));
                    canvas.repaint();onCompared.run();
                }catch(Exception e){summary.setText("无法计算截图差异");}
            }
        };
        comparing.execute();
    }

    static final class Diff{
        final BufferedImage image;
        final int changed,pixels;
        Diff(BufferedImage image,int changed,int pixels){this.image=image;this.changed=changed;this.pixels=pixels;}
    }

    static Diff compare(BufferedImage left,BufferedImage right,Rectangle selected,int threshold){
        int width=Math.max(left.getWidth(),right.getWidth()),height=Math.max(left.getHeight(),right.getHeight());
        Rectangle full=new Rectangle(0,0,width,height),area=selected==null?full:full.intersection(selected);
        BufferedImage marked=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        int changed=0;
        for(int y=0;y<height;y++){
            if(Thread.currentThread().isInterrupted())throw new CancellationException();
            for(int x=0;x<width;x++){
                boolean inLeft=x<left.getWidth()&&y<left.getHeight(),inRight=x<right.getWidth()&&y<right.getHeight();
                int a=inLeft?left.getRGB(x,y):0,b=inRight?right.getRGB(x,y):0;
                if(area.contains(x,y)&&(inLeft!=inRight||difference(a,b)>threshold)){
                    marked.setRGB(x,y,0xfff04d73);changed++;
                }else if(inRight||inLeft){
                    int current=inRight?b:a;
                    marked.setRGB(x,y,((current>>>24)/2)<<24|(current&0x00ffffff));
                }
            }
        }
        return new Diff(marked,changed,Math.max(0,area.width)*Math.max(0,area.height));
    }

    private static int difference(int a,int b){
        if((a>>>24)==0&&(b>>>24)==0)return 0;
        int max=0;
        for(int shift=0;shift<=24;shift+=8)max=Math.max(max,Math.abs((a>>>shift&255)-(b>>>shift&255)));
        return max;
    }

    void close(){
        imageRevision++;diffRevision++;
        if(loading!=null)loading.cancel(true);
        if(comparing!=null)comparing.cancel(true);
    }

    private final class Canvas extends JComponent{
        private Point start,end;
        Canvas(){
            setOpaque(true);setBackground(new Color(239,242,246));
            MouseAdapter drag=new MouseAdapter(){
                public void mousePressed(MouseEvent e){
                    if(SwingUtilities.isLeftMouseButton(e)&&before!=null&&after!=null&&display().contains(e.getPoint()))start=end=source(e.getPoint());
                }
                public void mouseDragged(MouseEvent e){if(start!=null){end=source(e.getPoint());repaint();}}
                public void mouseReleased(MouseEvent e){
                    if(start==null)return;
                    end=source(e.getPoint());
                    Rectangle choice=selection();
                    start=end=null;
                    if(choice.width>0&&choice.height>0){region=choice;updateDiff();}else repaint();
                }
            };
            addMouseListener(drag);addMouseMotionListener(drag);
        }
        int width(){return Math.max(before==null?0:before.getWidth(),after==null?0:after.getWidth());}
        int height(){return Math.max(before==null?0:before.getHeight(),after==null?0:after.getHeight());}
        Rectangle display(){
            if(width()==0||height()==0||getWidth()<1||getHeight()<1)return new Rectangle();
            double scale=Math.min((double)getWidth()/width(),(double)getHeight()/height());
            int w=Math.max(1,(int)(scale*width())),h=Math.max(1,(int)(scale*height()));
            return new Rectangle((getWidth()-w)/2,(getHeight()-h)/2,w,h);
        }
        Point source(Point p){
            Rectangle d=display();
            if(d.isEmpty())return new Point();
            return new Point(Math.max(0,Math.min(width(),(int)((p.x-d.x)*(double)width()/d.width))),
                Math.max(0,Math.min(height(),(int)((p.y-d.y)*(double)height()/d.height))));
        }
        Rectangle selection(){return new Rectangle(Math.min(start.x,end.x),Math.min(start.y,end.y),Math.abs(start.x-end.x),Math.abs(start.y-end.y));}
        private void draw(Graphics2D g,BufferedImage image,Rectangle at){
            if(image!=null)g.drawImage(image,at.x,at.y,(int)((long)at.width*image.getWidth()/width()),(int)((long)at.height*image.getHeight()/height()),null);
        }
        @Override protected void paintComponent(Graphics raw){
            Graphics2D g=(Graphics2D)raw.create();
            g.setColor(getBackground());g.fillRect(0,0,getWidth(),getHeight());
            Rectangle at=display();
            if(!at.isEmpty()){
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                int view=mode.getSelectedIndex();
                if(view==1){
                    draw(g,before,at);
                    g.setComposite(AlphaComposite.SrcOver.derive(opacity.getValue()/100f));draw(g,after,at);
                    g.setComposite(AlphaComposite.SrcOver);
                }else if(view==2)draw(g,before,at);
                else if(view==3)draw(g,after,at);
                else draw(g,difference==null?(after==null?before:after):difference.image,at);
                Rectangle selected=start!=null?selection():region;
                if(selected!=null){
                    g.setColor(new Color(21,92,217));
                    g.drawRect(at.x+(int)((long)selected.x*at.width/width()),at.y+(int)((long)selected.y*at.height/height()),
                        (int)((long)selected.width*at.width/width()),(int)((long)selected.height*at.height/height()));
                }
            }
            g.dispose();
        }
    }
}
