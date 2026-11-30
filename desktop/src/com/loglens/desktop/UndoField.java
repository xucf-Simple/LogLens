package com.loglens.desktop;

import javax.swing.*;
import javax.swing.undo.*;
import java.awt.event.*;

/** Treat a replacement, paste, history selection or clear as one undoable edit. */
final class UndoField extends JTextField {
    final UndoManager undo=new UndoManager();
    CompoundEdit group;int depth;boolean edited;
    UndoField(){
        undo.setLimit(200);
        getDocument().addUndoableEditListener(e->{if(group==null)undo.addEdit(e.getEdit());else{group.addEdit(e.getEdit());edited=true;}});
        bind("control Z","undo",()->{if(undo.canUndo())undo.undo();});
        bind("control Y","redo",()->{if(undo.canRedo())undo.redo();});
        bind("control shift Z","redo",()->{if(undo.canRedo())undo.redo();});
    }
    void bind(String key,String name,Runnable action){getInputMap().put(KeyStroke.getKeyStroke(key),name);getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){action.run();}});}
    void grouped(Runnable action){if(undo==null){action.run();return;}if(depth++==0){group=new CompoundEdit();edited=false;}try{action.run();}finally{if(--depth==0){group.end();if(edited)undo.addEdit(group);group=null;}}}
    public void setText(String value){grouped(()->super.setText(value));}
    public void replaceSelection(String value){grouped(()->super.replaceSelection(value));}
    void discardUndo(){undo.discardAllEdits();}
}
