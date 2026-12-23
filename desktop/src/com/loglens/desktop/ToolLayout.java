package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.*;

/** Shared native workbench layout. Controls remain owned by their existing models. */
final class ToolLayout {
    static Color BACK=new Color(247,249,252), LINE=new Color(224,230,239), BLUE=new Color(47,105,219), MUTED=new Color(111,126,149);
    static JLabel label(String s,int size,boolean bold){JLabel l=new JLabel(s);l.setFont(new Font("Microsoft YaHei UI",bold?Font.BOLD:Font.PLAIN,size));return l;}
    static JLabel note(String s){JLabel l=label("<html>"+s+"</html>",12,false);l.setForeground(MUTED);return l;}
    static JComponent wrap(JLabel source){JTextArea a=new JTextArea(source.getText());a.setEditable(false);a.setLineWrap(true);a.setWrapStyleWord(true);a.setOpaque(false);a.setFont(new Font("Microsoft YaHei UI",0,12));a.setForeground(MUTED);a.setRows(2);a.setPreferredSize(new Dimension(220,42));source.addPropertyChangeListener("text",e->{a.setText(source.getText());a.setCaretPosition(0);a.setToolTipText(source.getToolTipText());});return a;}
    static JPanel row(Component... c){return NetworkWorkspace.row(c);}
    static JButton action(String s,Runnable r){JButton b=NetworkWorkspace.button(s,r);b.setFocusable(false);b.setFont(new Font("Microsoft YaHei UI",0,12));b.setMargin(new Insets(5,12,5,12));return b;}
    static JButton primary(String s,Runnable r){JButton b=action(s,r);primary(b);return b;}
    static void primary(JButton b){b.setFocusable(false);b.setFont(new Font("Microsoft YaHei UI",Font.BOLD,12));b.setMargin(new Insets(6,14,6,14));b.setBackground(BLUE);b.setForeground(Color.WHITE);b.putClientProperty("JButton.buttonType","roundRect");b.putClientProperty("FlatLaf.style","arc: 8; background: "+AppTheme.hex(BLUE)+"; foreground: #FFFFFF; borderWidth: 0");}
    static JPanel footer(Component... c){JPanel p=row(c);p.setOpaque(true);p.setBackground(AppTheme.current().dark?Desktop.PANEL:new Color(0xFA,0xFB,0xFD));p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1,0,0,0,LINE),BorderFactory.createEmptyBorder(8,12,8,12)));return p;}
    static JPanel card(String title,JComponent body,JComponent footer){return buildCard(title,body,footer,false);}
    static JPanel heroCard(String title,JComponent body,JComponent footer){return buildCard(title,body,footer,true);}
    private static JPanel buildCard(String title,JComponent body,JComponent footer,boolean hero){
        JPanel p=new JPanel(new BorderLayout());
        boolean dark=AppTheme.current().dark;
        p.setBackground(dark?Desktop.PANEL:Color.WHITE);
        p.setBorder(new CardBorder());
        JPanel h=new JPanel(new BorderLayout(8,0));
        h.setOpaque(true);
        h.setBackground(dark?AppTheme.blend(Desktop.BG,Desktop.PANEL,0.55f):(hero?new Color(0xF5,0xF8,0xFF):new Color(0xFA,0xFB,0xFD)));
        h.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0,0,1,0,LINE),
            BorderFactory.createEmptyBorder(10,14,10,14)));
        JPanel titleWrap=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));
        titleWrap.setOpaque(false);
        if(hero){
            JComponent bar=new JComponent(){
                @Override public Dimension getPreferredSize(){return new Dimension(10,15);}
                @Override protected void paintComponent(Graphics raw){
                    Graphics2D g=(Graphics2D)raw.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(AppTheme.current().accent);
                    g.fillRoundRect(0,1,3,getHeight()-2,3,3);
                    g.dispose();
                }
            };
            titleWrap.add(bar);
        }
        titleWrap.add(label(title,13,true));
        h.add(titleWrap,BorderLayout.WEST);
        p.add(h,BorderLayout.NORTH);
        p.add(body);
        if(footer!=null)p.add(footer,BorderLayout.SOUTH);
        p.setMinimumSize(new Dimension(180,150));
        return p;
    }
    static final class CardBorder extends AbstractBorder {public Insets getBorderInsets(Component c){return new Insets(1,1,1,1);}public void paintBorder(Component c,Graphics g,int x,int y,int w,int h){Graphics2D q=(Graphics2D)g.create();q.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);q.setColor(LINE);q.drawRoundRect(x,y,w-1,h-1,12,12);q.dispose();}}
    static final class Stack extends JPanel implements Scrollable {
        Stack(Component... cs){setOpaque(false);setLayout(null);setBorder(BorderFactory.createEmptyBorder(4,16,14,16));for(Component c:cs)add(c);}
        int height(Component c,int width){int h=c.getPreferredSize().height;if(c instanceof JLabel){Object html=((JLabel)c).getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey);if(html instanceof javax.swing.text.View){javax.swing.text.View v=(javax.swing.text.View)html;v.setSize(Math.max(60,width),0);h=Math.max(24,(int)Math.ceil(v.getPreferredSpan(javax.swing.text.View.Y_AXIS)));}}return h;}
        public Dimension getPreferredSize(){Insets in=getInsets();int w=getWidth()>50?getWidth():350,h=in.top;for(Component c:getComponents())if(c.isVisible())h+=height(c,w-in.left-in.right)+14;return new Dimension(w,h+in.bottom);}
        public void doLayout(){Insets in=getInsets();int y=in.top,w=Math.max(0,getWidth()-in.left-in.right);for(Component c:getComponents())if(c.isVisible()){int h=height(c,w);c.setBounds(in.left,y,w,h);if(c instanceof Container)((Container)c).doLayout();y+=h+14;}}
        public Dimension getPreferredScrollableViewportSize(){return new Dimension(350,500);}public boolean getScrollableTracksViewportWidth(){return true;}public boolean getScrollableTracksViewportHeight(){return false;}public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 24;}public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(100,r.height-40);}
    }
    static JPanel stack(Component... cs){return new Stack(cs);}
    static JScrollPane scrolling(Component c){JScrollPane s=NetworkWorkspace.scroll(c);s.getViewport().setBackground(Desktop.BG);s.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);return s;}
    static JComponent form(Component... cs){return scrolling(stack(cs));}
    static JComponent field(String name,JComponent c){JPanel p=NetworkWorkspace.field(name,c);int h=c.getPreferredSize().height;p.setPreferredSize(new Dimension(250,Math.max(32,h)+26));return p;}
    static JComponent edit(JTextArea a,int rows){JScrollPane s=scrolling(a);s.setPreferredSize(new Dimension(260,Math.max(64,rows*20)));return s;}
    static JComponent group(JComponent... cs){return NetworkWorkspace.grid(cs);}
    static JComponent tabs(String[] titles,JComponent... cs){JTabbedPane t=new JTabbedPane();t.setFont(new Font("Microsoft YaHei UI",0,14));for(int i=0;i<cs.length;i++)t.addTab(titles[i],cs[i]);return t;}
    static JSplitPane columns(Component a,Component b,double ratio){return columns(a,b,ratio,.42);}
    static JSplitPane columns(Component a,Component b,double ratio,double verticalRatio){JSplitPane s=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,a,b){boolean ready;int orientation=-1;public void doLayout(){int next=getWidth()<740?JSplitPane.VERTICAL_SPLIT:JSplitPane.HORIZONTAL_SPLIT;if(orientation!=next){orientation=next;setOrientation(next);ready=false;}if(!ready&&getWidth()>100&&getHeight()>100){ready=true;setDividerLocation(next==JSplitPane.VERTICAL_SPLIT?verticalRatio:ratio);}super.doLayout();}};s.setOpaque(false);s.setBorder(null);s.setContinuousLayout(true);s.setDividerSize(12);s.setResizeWeight(ratio);return s;}
    static JSplitPane vertical(Component a,Component b,double ratio){JSplitPane s=NetworkWorkspace.split(JSplitPane.VERTICAL_SPLIT,a,b,ratio);s.setBorder(null);s.setDividerSize(10);s.setResizeWeight(ratio);s.setContinuousLayout(true);return s;}
    static JPanel page(String id,JComponent content,JComponent top){
        JPanel p=new JPanel(new BorderLayout(0,10));
        p.setName("tool-page-"+id);
        p.setOpaque(true);
        p.setBackground(Desktop.BG);
        p.setBorder(BorderFactory.createEmptyBorder(10,0,0,0));
        if(top!=null)p.add(top,BorderLayout.NORTH);
        p.add(content,BorderLayout.CENTER);
        return p;
    }
    static void watch(Runnable r,JComponent... cs){for(JComponent c:cs){if(c instanceof javax.swing.text.JTextComponent)((javax.swing.text.JTextComponent)c).getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){r.run();}public void removeUpdate(DocumentEvent e){r.run();}public void changedUpdate(DocumentEvent e){r.run();}});else if(c instanceof JComboBox)((JComboBox<?>)c).addActionListener(e->r.run());else if(c instanceof AbstractButton)((AbstractButton)c).addItemListener(e->r.run());else if(c instanceof JSpinner)((JSpinner)c).addChangeListener(e->r.run());}r.run();}
    static void styleTable(JTable t){t.setRowHeight(33);t.setFont(new Font("Microsoft YaHei UI",0,13));t.setShowGrid(false);t.setIntercellSpacing(new Dimension(0,0));t.getTableHeader().setFont(new Font("Microsoft YaHei UI",0,12));t.setSelectionBackground(AppTheme.current().dark?AppTheme.current().rowHighlight:new Color(231,239,255));t.setSelectionForeground(Desktop.TEXT);t.setFillsViewportHeight(true);}
    /** Supplementary pane moves to a modeless dialog on compact windows, retaining its controls. */
    static final class Auxiliary extends JPanel {
        final JComponent main,aux;final JButton open;final JPanel entry=new JPanel(new FlowLayout(FlowLayout.RIGHT,0,0));final String title;final int threshold;JDialog dialog;boolean compact;
        Auxiliary(JComponent main,JComponent aux,String title){this(main,aux,title,1240);}
        Auxiliary(JComponent main,JComponent aux,String title,int threshold){super(new BorderLayout(12,8));this.main=main;this.aux=aux;this.title=title;this.threshold=threshold;setOpaque(false);add(main);open=ToolLayout.action(title+"…",this::showDetails);open.setName("compact-details");entry.setOpaque(false);entry.add(open);add(aux,BorderLayout.EAST);add(entry,BorderLayout.NORTH);}
        void showDetails(){if(GraphicsEnvironment.isHeadless())return;if(dialog==null){dialog=new JDialog(SwingUtilities.getWindowAncestor(this),title,Dialog.ModalityType.MODELESS);dialog.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);dialog.setSize(600,560);dialog.setLocationRelativeTo(this);}dialog.getContentPane().add(aux);dialog.setVisible(true);}
        public void doLayout(){compact=getWidth()<threshold;entry.setVisible(compact);open.setVisible(compact);if(!compact){if(dialog!=null&&dialog.isVisible())dialog.setVisible(false);if(aux.getParent()!=this)add(aux,BorderLayout.EAST);aux.setVisible(true);aux.setPreferredSize(new Dimension(280,400));}else if(aux.getParent()==this){remove(aux);}super.doLayout();}
    }
}
