package com.loglens.desktop;
import com.loglens.core.Record;
import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/** Verify actual painted glyph backgrounds, not just highlighter registration. */
public final class SearchColorsTest {
    static LogEditor e;static int checks;static Path out;
    static void check(boolean pass,String message){checks++;if(!pass)throw new AssertionError(message);}
    static BufferedImage paint(){e.setSize(1000,500);for(int i=0;i<4;i++)Desktop.layout(e);e.scroll.getViewport().doLayout();BufferedImage image=new BufferedImage(e.text.getWidth(),e.text.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();e.text.paint(g);g.dispose();return image;}
    static boolean colored(BufferedImage image,int[] hit,Color color){try{Rectangle start=e.text.modelToView(hit[0]),end=e.text.modelToView(hit[1]-1);int right=Math.min(image.getWidth(),end.x+e.text.getFontMetrics(e.text.getFont()).charWidth('M'));for(int y=start.y;y<Math.min(image.getHeight(),end.y+end.height);y++)for(int x=Math.max(0,start.x);x<right;x++)if(image.getRGB(x,y)==color.getRGB())return true;return false;}catch(Exception error){throw new RuntimeException(error);}}
    public static void main(String[] args){try{out=Paths.get(args[0]);Files.createDirectories(out);SwingUtilities.invokeAndWait(()->{try{Desktop.theme();e=new LogEditor();List<Record> rows=Arrays.asList(new Record(0,1,1,"I","Demo","needle first needle second needle third"),new Record(1,1,1,"I","Demo","needle fourth needle fifth"));e.update(rows,true);e.showSearch(true);e.search.setText("needle");String original=e.documentText();BufferedImage first=paint();check(e.hits.size()==5&&e.selectedHit==0,"fixture has five occurrences and an active first result");for(int i=0;i<e.hits.size();i++)check(colored(first,e.hits.get(i),i==0?LogEditor.MATCH_CURRENT:LogEditor.MATCH_OTHER),"every match is painted with the correct current/passive color: "+i);check(e.text.getHighlighter().getHighlights().length==1,"passive backgrounds do not allocate thousands of highlighter tags");
            e.find(1);BufferedImage next=paint();check(e.selectedHit==1&&e.matches.getText().equals("第 2 / 5 处"),"navigation updates current rank");for(int i=0;i<e.hits.size();i++)check(colored(next,e.hits.get(i),i==1?LogEditor.MATCH_CURRENT:LogEditor.MATCH_OTHER),"current color moves and previous hit becomes passive: "+i);check(!colored(next,e.hits.get(0),LogEditor.MATCH_CURRENT),"previous occurrence loses strong color");ImageIO.write(next,"png",out.resolve("search-colors.png").toFile());
            e.showSearch(false);BufferedImage closed=paint();for(int[] hit:e.hits)check(!colored(closed,hit,LogEditor.MATCH_CURRENT)&&!colored(closed,hit,LogEditor.MATCH_OTHER),"closing find removes both color layers");e.showSearch(true);BufferedImage reopened=paint();check(e.selectedHit==1&&colored(reopened,e.hits.get(1),LogEditor.MATCH_CURRENT)&&colored(reopened,e.hits.get(0),LogEditor.MATCH_OTHER),"reopening preserves current and restores passive matches");check(original.equals(e.documentText()),"painting and navigation do not change log text");e.regex.setSelected(true);e.search.setText("[");BufferedImage invalid=paint();check(e.hits.isEmpty()&&e.text.getHighlighter().getHighlights().length==0,"invalid expression clears both layers");e.disposeQueue();}catch(Exception error){throw new RuntimeException(error);}});
        Files.write(out.resolve("validation.json"),("{\"assertions\":"+checks+",\"allMatchesPainted\":true,\"currentDistinct\":true,\"rawPreserved\":true}").getBytes(StandardCharsets.UTF_8));System.out.println("PASS search colors: "+checks+" assertions; actual passive/current pixels, navigation, close/reopen and raw integrity");System.exit(0);
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
