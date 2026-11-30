package com.loglens.desktop;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;

/** Decode in memory and render only preview-sized pixels; full-resolution source stays intact. */
final class ScreenshotImages {
    static BufferedImage decode(byte[] data)throws IOException{MemoryCacheImageInputStream input=new MemoryCacheImageInputStream(new ByteArrayInputStream(data));try{BufferedImage image=ImageIO.read(input);if(image==null)throw new IOException("设备未返回有效的 PNG 图片");return image;}finally{try{input.close();}catch(IOException alreadyClosed){/* ImageIO may close a recognized image stream itself. */}}}
    static BufferedImage preview(BufferedImage source,int rotation,int percent){
        int w=(rotation&1)==0?source.getWidth():source.getHeight(),h=(rotation&1)==0?source.getHeight():source.getWidth();double selected=percent/100.0,ratio=Math.min(selected,Math.min(850.0/w,620.0/h));int pw=Math.max(1,(int)(w*ratio)),ph=Math.max(1,(int)(h*ratio));BufferedImage image=new BufferedImage(pw,ph,BufferedImage.TYPE_INT_ARGB);Graphics2D g=image.createGraphics();try{g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);g.scale(pw/(double)w,ph/(double)h);if(rotation==1){g.translate(w,0);g.rotate(Math.PI/2);}else if(rotation==2){g.translate(w,h);g.rotate(Math.PI);}else if(rotation==3){g.translate(0,h);g.rotate(-Math.PI/2);}g.drawImage(source,0,0,null);}finally{g.dispose();}return image;
    }
}
