package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.function.Consumer;

/** A row-local copy action must never select/confirm an app, even on a double click. */
final class ApplicationList extends JList<AppInfo> {
    final Consumer<String> copy;AppInfo pressedCopy;boolean copyGesture;
    ApplicationList(DefaultListModel<AppInfo> model,Consumer<String> copy){
        super(model);this.copy=copy;setSelectionMode(ListSelectionModel.SINGLE_SELECTION);setFixedCellHeight(62);
        setCellRenderer((list,app,index,selected,focus)->new Row(app,selected,list));
        addMouseMotionListener(new MouseMotionAdapter(){public void mouseMoved(MouseEvent event){setCursor(Cursor.getPredefinedCursor(copyIndex(event.getPoint())>=0?Cursor.HAND_CURSOR:Cursor.DEFAULT_CURSOR));}});
        getInputMap().put(KeyStroke.getKeyStroke("control C"),"copy-package-id");getActionMap().put("copy-package-id",new AbstractAction(){public void actionPerformed(ActionEvent event){AppInfo app=getSelectedValue();if(app!=null)copy.accept(app.id);}});
    }
    static Rectangle copyBounds(Rectangle cell){return new Rectangle(cell.x+Math.max(0,cell.width-104),cell.y+16,Math.min(94,cell.width),30);}
    int copyIndex(Point point){int at=locationToIndex(point);if(at<0)return -1;Rectangle cell=getCellBounds(at,at);return cell!=null&&cell.contains(point)&&copyBounds(cell).contains(point)?at:-1;}
    public String getToolTipText(MouseEvent event){int at=copyIndex(event.getPoint());return at>=0?"复制包名："+getModel().getElementAt(at).id:super.getToolTipText(event);}
    protected void processMouseEvent(MouseEvent event){
        int kind=event.getID();boolean left=SwingUtilities.isLeftMouseButton(event);int at=left?copyIndex(event.getPoint()):-1;
        if(kind==MouseEvent.MOUSE_PRESSED){copyGesture=left&&at>=0;pressedCopy=copyGesture?getModel().getElementAt(at):null;}
        if(copyGesture&&(kind==MouseEvent.MOUSE_PRESSED||kind==MouseEvent.MOUSE_RELEASED||kind==MouseEvent.MOUSE_CLICKED)){
            if(kind==MouseEvent.MOUSE_RELEASED&&at>=0&&getModel().getElementAt(at)==pressedCopy)copy.accept(pressedCopy.id);
            if(kind==MouseEvent.MOUSE_CLICKED){copyGesture=false;pressedCopy=null;}event.consume();return;
        }
        if(kind==MouseEvent.MOUSE_CLICKED&&at>=0){event.consume();return;}super.processMouseEvent(event);
    }
    static final class Row extends JPanel {
        final JLabel text=new JLabel();final JButton copy=new JButton("复制包名",new StudioIcon("copy"));
        Row(AppInfo app,boolean selected,JList<?> list){super(null);setPreferredSize(new Dimension(320,62));setBackground(selected?list.getSelectionBackground():list.getBackground());text.setFont(list.getFont());text.setForeground(selected?list.getSelectionForeground():list.getForeground());text.setText("<html><b>"+ApplicationBar.h(app.name)+"</b><br><span style='color:#708090'>"+ApplicationBar.h(app.id+" · "+app.versionText())+"</span></html>");copy.setFont(list.getFont().deriveFont(12f));copy.setMargin(new Insets(2,4,2,4));copy.setFocusable(false);add(text);add(copy);setToolTipText(app.name+" · "+app.id+" · "+app.versionText());}
        public void doLayout(){text.setBounds(10,6,Math.max(0,getWidth()-124),50);copy.setBounds(copyBounds(new Rectangle(0,0,getWidth(),getHeight())));}
        public void paint(Graphics g){doLayout();super.paint(g);}
    }
}
