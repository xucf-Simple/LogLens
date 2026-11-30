package com.loglens.desktop;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

/** Persistent search paint with the caret selection hidden, as when find owns focus. */
public final class ApiFindHighlightTest {
    static int checks;static ApiJsonEditor editor;static JTextArea source;
    static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    static int colorPixels(BufferedImage image,Color color){int count=0;for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)if(image.getRGB(x,y)==color.getRGB())count++;return count;}
    static void paintCheck(Path out)throws Exception{
        editor.setSize(1000,500);Desktop.layout(editor);editor.scroll.getViewport().doLayout();editor.text.getCaret().setSelectionVisible(false);
        BufferedImage image=new BufferedImage(1000,500,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();editor.paint(g);g.dispose();
        check(colorPixels(image,ApiJsonEditor.FIND_OTHER)>50,"passive matches visibly painted without text focus");check(colorPixels(image,ApiJsonEditor.FIND_CURRENT)>50,"current match visibly painted without text focus");javax.imageio.ImageIO.write(image,"png",out.resolve("api-find-highlight.png").toFile());
    }
    public static void main(String[] args){try{Path out=Paths.get(args[0]);Files.createDirectories(out);SwingUtilities.invokeAndWait(()->{try{
        Desktop.theme();String raw="{\"notify_style_sub\":4,\"message\":\"notify_style_sub\",\"nested\":{\"notify_style_sub\":2}}";source=new JTextArea(raw);editor=new ApiJsonEditor(source,true,ApiJsonEditor.defaults());editor.mode(false);editor.showFind();editor.findText.setText("notify_style_sub");
        check(editor.findHits.size()==3,"typing highlights all three matches");check(editor.findHighlights.size()==3,"all matches have persistent highlighters");check(editor.findInfo.getText().equals("3 处匹配"),"typing shows total count");editor.text.setCaretPosition(0);editor.find(true);check(editor.currentFind==0&&editor.findInfo.getText().equals("第 1 / 3 处"),"next reports first occurrence");
        Highlighter.Highlight[] highlights=editor.text.getHighlighter().getHighlights();int active=0;for(Highlighter.Highlight h:highlights)if(((DefaultHighlighter.DefaultHighlightPainter)h.getPainter()).getColor().equals(ApiJsonEditor.FIND_CURRENT))active++;check(active==1,"one distinct current color");paintCheck(out);
        editor.find(true);check(editor.currentFind==1,"next advances");editor.find(false);check(editor.currentFind==0,"previous reverses");editor.find(false);check(editor.currentFind==2,"previous wraps");editor.find(true);check(editor.currentFind==0,"next wraps");check(raw.equals(source.getText()),"find and painting preserve transport source");
        editor.styleNow();check(editor.currentFind==0&&editor.findHighlights.size()==3,"syntax styling preserves search highlight");check(!editor.undo.canUndo(),"search and syntax painting add no undo edits");int beforeEdit=editor.findHits.get(0);editor.text.getDocument().insertString(0," ",null);editor.styleNow();check(editor.currentFind==0&&editor.findHits.get(0)==beforeEdit+1,"editing shifts current occurrence without stale offset");check(source.getText().equals(" "+raw),"only actual edit changes source");
        editor.mode(true);check(editor.findHits.size()==3&&editor.findHighlights.size()==3,"formatted mode refreshes ranges");editor.mode(false);check(editor.findHits.size()==3,"original mode refreshes ranges");
        editor.hideFind();check(editor.findHighlights.isEmpty()&&editor.text.getHighlighter().getHighlights().length==0,"closing clears highlights");editor.showFind();check(editor.findHighlights.size()==3,"reopening restores query highlights");editor.findText.setText("missing");check(editor.findHits.isEmpty()&&editor.findHighlights.isEmpty()&&editor.findInfo.getText().equals("没有匹配"),"no matches remove stale colors");editor.findText.setText("");check(editor.findHighlights.isEmpty(),"empty query clears colors");
        source.setText("{\"通知\":\"通知\",\"value\":\"a.b a.b\"}");editor.findText.setText("通知");check(editor.findHits.size()==2,"Chinese terms highlighted");editor.findText.setText("a.b");check(editor.findHits.size()==2,"literal metacharacters retained");editor.restyle.stop();
        ApiJsonEditor response=new ApiJsonEditor(new JTextArea(raw),false,ApiJsonEditor.defaults());response.showFind();response.findText.setText("notify_style_sub");response.find(true);check(response.findHighlights.size()==3&&!response.text.isEditable(),"read-only response and collection preview share highlights");response.source.setText("{\"ok\":true}");check(response.findHighlights.isEmpty(),"replacing response clears stale results");response.restyle.stop();
    }catch(Exception error){throw new RuntimeException(error);}});
        Files.write(out.resolve("validation.json"),("{\"result\":\"PASS\",\"assertions\":"+checks+",\"persistentKeywordPaint\":true,\"distinctCurrent\":true,\"rawSourcePreserved\":true,\"fixturesOnly\":true}").getBytes(StandardCharsets.UTF_8));System.out.println("PASS API find highlighting: "+checks+" assertions; unfocused pixels, all/current matches, navigation, edits, styling, raw/pretty, close and read-only response");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
