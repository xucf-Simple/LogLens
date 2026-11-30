package com.loglens.desktop;

import javax.swing.*;
import java.awt.event.ActionEvent;

/** Body undo remains usable after presentation changes, without crossing requests. */
public final class ApiUndoTest {
    static int checks;
    static void check(boolean yes,String why){checks++;if(!yes)throw new AssertionError(why);}
    static void key(ApiJsonEditor e,JComponent focus,String key){Object id=focus.getInputMap(focus==e.text?JComponent.WHEN_FOCUSED:JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(key));check(id!=null,"shortcut reachable: "+key);focus.getActionMap().get(id).actionPerformed(new ActionEvent(focus,0,"test"));}
    public static void main(String[] args)throws Exception{
        SwingUtilities.invokeAndWait(()->{
            String raw="{\"total\":99,\"nested\":{\"value\":1}}";
            JTextArea source=new JTextArea(raw);ApiJsonEditor e=new ApiJsonEditor(source,true,ApiJsonEditor.defaults());
            check(!e.undo.canUndo(),"opening has no undo entry");
            int at=e.text.getText().indexOf("99");e.text.select(at,at+2);e.text.replaceSelection("100");String changed=source.getText();check(changed.contains("100"),"replace selected value");
            e.mode(false);e.mode(true);e.styleNow();e.features.ensure();key(e,e.tools,"control Z");check(source.getText().equals(raw),"one undo restores exact raw body after format toggles");check(!e.undo.canUndo(),"paste replacement is one step");
            key(e,e.tools,"control shift Z");check(source.getText().equals(changed),"redo restores replaced value");
            at=e.text.getText().indexOf("100");e.text.select(at,at+3);e.text.replaceSelection("");String deleted=source.getText();check(!deleted.contains("100"),"delete selection");
            key(e,e.text,"control Z");check(source.getText().equals(changed),"undo deletion");key(e,e.text,"control Y");check(source.getText().equals(deleted),"redo deletion");
            key(e,e.text,"control Z");key(e,e.text,"control Z");check(source.getText().equals(raw),"multiple undo operations restore original");
            key(e,e.text,"control Y");e.mode(false);e.text.setCaretPosition(e.text.getDocument().getLength());e.text.replaceSelection(" ");check(!e.undo.canRedo(),"editing after undo discards redo branch");
            source.setText("{\"differentRequest\":true}");check(!e.undo.canUndo()&&!e.undo.canRedo(),"loading another request resets history");
            e.text.selectAll();e.text.replaceSelection("{broken");check(source.getText().equals("{broken"),"invalid JSON remains editable");key(e,e.text,"control Z");check(source.getText().equals("{\"differentRequest\":true}"),"invalid paste undo restores whole original");
            e.text.setEditable(false);key(e,e.text,"control Y");check(source.getText().equals("{\"differentRequest\":true}"),"read only blocks redo");e.restyle.stop();e.features.analysis.stop();
        });
        System.out.println("PASS body undo: "+checks+" assertions");System.exit(0);
    }
}
