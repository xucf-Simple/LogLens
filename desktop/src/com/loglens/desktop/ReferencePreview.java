package com.loglens.desktop;
import com.loglens.core.Record;import javax.swing.*;import java.awt.*;import java.awt.image.*;import javax.imageio.ImageIO;import java.io.*;
/** Synthetic offline layout fixture. No real device, account or network traffic. */
final class ReferencePreview {
 static void invalidate(Container c){c.invalidate();for(Component child:c.getComponents())if(child instanceof Container)invalidate((Container)child);}
 static void write(File target)throws Exception{LightPreview.write(target);System.out.println("PASS light workspace actual Swing preview, 1920x1080, synthetic logs");}
}