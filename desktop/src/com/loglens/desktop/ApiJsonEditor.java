package com.loglens.desktop;

import javax.swing.*;
import javax.swing.event.*;
import javax.swing.text.*;
import javax.swing.undo.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.util.*;
import java.util.List;

/** Styled presentation over the existing transport text. Styling never rewrites the source. */
final class ApiJsonEditor extends JPanel {
    private static volatile Font cachedCodeBase;
    static Font codeFont(float size){
        Font base=cachedCodeBase;
        if(base==null){
            String family=null;
            try{
                File bundled=new File(System.getProperty("java.home"),"lib/fonts/JetBrainsMono-Regular.ttf");
                if(bundled.isFile()){
                    Font loaded=Font.createFont(Font.TRUETYPE_FONT,bundled);
                    GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(loaded);
                    family=loaded.getFamily();
                }
            }catch(Exception ignored){}
            if(family==null){
                Set<String> available=new HashSet<>(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
                for(String candidate:new String[]{"JetBrains Mono","Cascadia Mono","Cascadia Code","Consolas","Menlo","SF Mono"}){
                    if(available.contains(candidate)){family=candidate;break;}
                }
            }
            if(family==null)family=Font.MONOSPACED;
            base=new Font(family,Font.PLAIN,13);
            cachedCodeBase=base;
        }
        return base.deriveFont(Font.PLAIN,size);
    }
    int fontSize=13;
    static final Color FIND_OTHER=new Color(255,239,179),FIND_CURRENT=new Color(255,202,124);
    final List<Integer> findHits=new ArrayList<>();final List<Object> findHighlights=new ArrayList<>();
    int currentFind=-1;Position currentFindStart;
    static final String[] KEYS={"key","string","number","boolean","punct"};
    static final String[] NAMES={"字段名","字符串","数字","布尔值 / null","括号与分隔符"};
    static LinkedHashMap<String,Color> defaults(){
        // Postman-inspired high-contrast JSON syntax palette
        LinkedHashMap<String,Color> p=new LinkedHashMap<>();
        p.put("key",new Color(0xA3,0x15,0x15));     // Postman crimson key
        p.put("string",new Color(0x04,0x51,0xA5));  // Postman deep blue string
        p.put("number",new Color(0x09,0x86,0x58));  // Postman emerald number
        p.put("boolean",new Color(0x00,0x00,0xFF)); // Postman royal blue bool/null
        p.put("punct",new Color(0x37,0x41,0x51));   // Crisp slate brackets/colons
        return p;
    }
    static Color methodColor(String method){
        if(method==null)return new Color(0x64,0x74,0x8B);
        switch(method.trim().toUpperCase(Locale.ROOT)){
            case "GET": return new Color(0x00,0x7F,0x31);
            case "POST": return new Color(0xAD,0x7A,0x03);
            case "PUT": return new Color(0x00,0x53,0xB8);
            case "PATCH": return new Color(0x62,0x34,0x97);
            case "DELETE": return new Color(0xC8,0x23,0x33);
            default: return new Color(0x64,0x74,0x8B);
        }
    }
    final String contextLabel;
    JsonEditorFeatures features;
    final JTextArea source;final Map<String,Color> palette;final boolean editable;
    // EditorKit serialization can insert CRLF on Windows. All styling/search/model offsets
    // must use the document's actual characters; untouched transport/source text stays separate.
    final JTextPane text=new JTextPane(){public void paste(){if(features!=null&&features.tryPasteFragmentFromClipboard())return;super.paste();}public void replaceSelection(String value){if(undo!=null&&!syncing)atomicEdit(()->super.replaceSelection(value));else super.replaceSelection(value);}public String getText(){javax.swing.text.Document doc=getDocument();if(doc==null)return "";try{return doc.getText(0,doc.getLength());}catch(BadLocationException error){throw new IllegalStateException(error);}}protected void paintComponent(Graphics g){if(features!=null)features.paintBefore(g);super.paintComponent(g);if(features!=null)features.paintAfter(g);}public boolean getScrollableTracksViewportWidth(){return wrap||getParent()==null||getUI().getPreferredSize(this).width<getParent().getSize().width;}public void setSize(Dimension d){if(!wrap&&getParent()!=null)d.width=Math.max(d.width,getParent().getSize().width);super.setSize(d);}};
    final JPanel tools=new JPanel(new BorderLayout(8,0)),left=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0)),right=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0));
    final JLabel info=ToolLayout.label("",11,false),findInfo=ToolLayout.label("",11,false);
    final JToggleButton formatted=new JToggleButton("格式化"),original=new JToggleButton("原始"),wrapButton=new JToggleButton("换行");
    final JTextField findText=new JTextField(16);
    final SearchSurface findBar=new SearchSurface();
    final JLayeredPane findCanvas;
    final JButton previousFind=SearchSurface.button("previous","上一个匹配 · Shift+Enter / Shift+F3",()->find(false));
    final JButton nextFind=SearchSurface.button("next","下一个匹配 · Enter / F3",()->find(true));
    final JScrollPane scroll;final UndoManager undo=new UndoManager();final javax.swing.Timer restyle;
    CompoundEdit compound;
    Runnable onWrapChanged=()->{};
    boolean replaying;boolean syncing,styling,prettyMode=true,wrap;boolean json=true,allowComments;
    ApiJsonEditor(JTextArea source,boolean editable,Map<String,Color> palette){
        this(source,editable,palette,editable?"请求体":"只读预览");
    }
    ApiJsonEditor(JTextArea source,boolean editable,Map<String,Color> palette,String contextLabel){
        super(new BorderLayout());this.contextLabel=contextLabel;this.source=source;this.editable=editable;this.palette=palette;setBackground(Color.WHITE);
        tools.setOpaque(false);left.setOpaque(false);right.setOpaque(false);tools.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,ToolLayout.LINE),BorderFactory.createEmptyBorder(5,10,5,10)));tools.add(left);tools.add(right,BorderLayout.EAST);
        ButtonGroup modes=new ButtonGroup();modes.add(formatted);modes.add(original);formatted.setSelected(true);
        String pillStyle="arc: 7; borderColor: "+AppTheme.hex(Desktop.BORDER)+"; selectedBackground: "+AppTheme.hex(AppTheme.current().rowHighlight)+"; selectedForeground: "+AppTheme.hex(Desktop.BLUE);
        for(AbstractButton b:new AbstractButton[]{formatted,original,wrapButton}){b.setFocusable(false);b.setFont(new Font("Microsoft YaHei UI",0,12));b.setMargin(new Insets(4,10,4,10));b.putClientProperty("FlatLaf.style",pillStyle);}
        right.add(formatted);right.add(original);right.add(wrapButton);JButton find=ToolLayout.action("查找",this::showFind);find.setFocusable(false);find.setFont(find.getFont().deriveFont(12f));find.setMargin(new Insets(4,10,4,10));find.putClientProperty("FlatLaf.style","arc: 7; borderColor: "+AppTheme.hex(Desktop.BORDER));right.add(find);add(tools,BorderLayout.NORTH);
        text.setEditorKit(JsonEditorFeatures.kit(this));text.setOpaque(false);text.setEditable(editable);text.setFont(codeFont(fontSize));text.setForeground(Desktop.TEXT);text.setBackground(Color.WHITE);text.setMargin(new Insets(10,14,14,16));
        scroll=new JScrollPane(text);scroll.setBorder(null);scroll.getViewport().setBackground(Color.WHITE);scroll.getVerticalScrollBar().setUnitIncrement(22);scroll.getHorizontalScrollBar().setUnitIncrement(32);scroll.setRowHeaderView(new LineNumbers());
        SearchSurface.styleInput(findText,"查找内容");
        findBar.setName("json-find");
        JButton closeFind=SearchSurface.button("close","关闭查找 · Esc",this::hideFind);
        JPanel findControls=new JPanel(new BorderLayout());findControls.setOpaque(false);
        findControls.add(SearchSurface.queryRow(findText,closeFind),BorderLayout.CENTER);
        findControls.add(SearchSurface.commands(findInfo,previousFind,nextFind),BorderLayout.SOUTH);
        findBar.add(findControls);
        findBar.setVisible(false);
        info.setForeground(ToolLayout.MUTED);info.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1,0,0,0,ToolLayout.LINE),BorderFactory.createEmptyBorder(4,12,4,12)));add(info,BorderLayout.SOUTH);
        restyle=new javax.swing.Timer(110,e->styleNow());restyle.setRepeats(false);
        text.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){edited();}public void removeUpdate(DocumentEvent e){edited();}public void changedUpdate(DocumentEvent e){}});
        Desktop.changed(source,()->{if(!syncing)refresh();});formatted.addActionListener(e->mode(true));original.addActionListener(e->mode(false));wrapButton.addActionListener(e->{setWrap(wrapButton.isSelected());onWrapChanged.run();});findText.addActionListener(e->find(true));Desktop.changed(findText,()->refreshFindHighlights(true));
        SearchSurface.bind(findText,WHEN_FOCUSED,"shift ENTER","previous-match",()->find(false));
        SearchSurface.bind(findBar,WHEN_ANCESTOR_OF_FOCUSED_COMPONENT,"ESCAPE","close-find",this::hideFind);
        SearchSurface.bind(findBar,WHEN_ANCESTOR_OF_FOCUSED_COMPONENT,"F3","next-match",()->find(true));
        SearchSurface.bind(findBar,WHEN_ANCESTOR_OF_FOCUSED_COMPONENT,"shift F3","previous-match",()->find(false));
        bind("control Z","undo",()->{if(text.isEditable()&&undo.canUndo())undo.undo();});bind("control Y","redo",()->{if(text.isEditable()&&undo.canRedo())undo.redo();});bind("control shift Z","redo-shift",()->{if(text.isEditable()&&undo.canRedo())undo.redo();});bind("control F","find",this::showFind);
        bind("F3","next-match",()->find(true));bind("shift F3","previous-match",()->find(false));
        features=new JsonEditorFeatures(this);
        features.replacement.setOpaque(false);
        features.replacement.setBorder(BorderFactory.createEmptyBorder(3,12,6,8));
        findBar.add(features.replacement,BorderLayout.SOUTH);
        findCanvas=new JLayeredPane(){
            @Override public Dimension getPreferredSize(){return features.views.getPreferredSize();}
            @Override public void doLayout(){
                features.views.setBounds(0,0,getWidth(),getHeight());
                layoutFindBar();
            }
        };
        findCanvas.add(features.views,JLayeredPane.DEFAULT_LAYER);
        findCanvas.add(findBar,JLayeredPane.PALETTE_LAYER);
        add(findCanvas);
        JButton jsonTools=features.button("JSON 工具",()->{});jsonTools.setFocusable(false);jsonTools.setMargin(new Insets(4,10,4,10));jsonTools.putClientProperty("FlatLaf.style","arc: 7; borderColor: "+AppTheme.hex(Desktop.BORDER));for(java.awt.event.ActionListener listener:jsonTools.getActionListeners())jsonTools.removeActionListener(listener);jsonTools.addActionListener(event->features.menu(jsonTools));right.add(jsonTools);refresh();
    }

    private void layoutFindBar() {
        int width=Math.min(SearchSurface.FIND_WIDTH,Math.max(0,findCanvas.getWidth()-24));
        int height=findBar.getPreferredSize().height;
        int x=findCanvas.getWidth()-width-12, y=8;
        if(findBar.isVisible()&&currentFindStart!=null&&findCanvas.getHeight()>=height*2+26){
            try{
                Rectangle match=text.modelToView(currentFindStart.getOffset());
                if(match!=null&&SwingUtilities.convertRectangle(text,match,findCanvas).intersects(new Rectangle(x,y,width,height)))
                    y=findCanvas.getHeight()-height-10;
            }catch(BadLocationException ignored){}
        }
        findBar.setBounds(x,y,width,height);
    }

    void setFontSize(int size){
        fontSize=Math.max(11,Math.min(22,size));
        text.setFont(codeFont(fontSize));
        if(scroll.getRowHeader()!=null&&scroll.getRowHeader().getView() instanceof LineNumbers){
            scroll.getRowHeader().getView().setFont(codeFont(Math.max(10,fontSize-2)));
        }
        styleNow();
        text.revalidate();text.repaint();
        if(scroll.getRowHeader()!=null){scroll.getRowHeader().revalidate();scroll.getRowHeader().repaint();}
    }
    void setWrap(boolean value){
        wrap=value;
        wrapButton.setSelected(value);
        scroll.setHorizontalScrollBarPolicy(value?ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER:ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        if(value){
            JViewport viewport=scroll.getViewport();
            Point position=viewport.getViewPosition();
            if(position.x!=0)viewport.setViewPosition(new Point(0,position.y));
        }
        text.revalidate();
        scroll.revalidate();
        scroll.repaint();
    }
    void dispose(){
        restyle.stop();
        if(features!=null)features.dispose();
    }
    void bind(String key,String id,Runnable action){Action handler=new AbstractAction(){public void actionPerformed(ActionEvent e){action.run();}};text.getInputMap().put(KeyStroke.getKeyStroke(key),id);text.getActionMap().put(id,handler);if(id.equals("undo")||id.startsWith("redo")){for(JComponent target:new JComponent[]{this,tools}){target.getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key),id);target.getActionMap().put(id,handler);}}}
    void atomicEdit(Runnable action){if(compound!=null){action.run();return;}compound=new CompoundEdit();try{action.run();}finally{CompoundEdit complete=compound;compound=null;complete.end();undo.addEdit(complete);}}
    void edited(){if(syncing||styling)return;if(editable){String before=source.getText(),after=text.getText();if(!replaying&&!before.equals(after)){UndoableEdit edit=new BodyEdit(before,after,text.getCaretPosition());if(compound!=null)compound.addEdit(edit);else undo.addEdit(edit);}syncing=true;try{source.setText(after);}finally{syncing=false;}}restyle.restart();if(features!=null)features.changed();updateInfo();scroll.getRowHeader().revalidate();scroll.getRowHeader().repaint();}
    void mode(boolean pretty){prettyMode=pretty;formatted.setSelected(pretty);original.setSelected(!pretty);refresh(false);}
    void setJson(boolean value){json=value;formatted.setEnabled(value);if(!value){mode(false);if(features!=null)features.view("text");}else styleNow();}
    void refresh(){refresh(true);}
    void refresh(boolean resetHistory){String raw=source.getText(),shown=json&&prettyMode?pretty(raw):raw;currentFindStart=null;currentFind=-1;syncing=true;try{text.setText(shown);text.setCaretPosition(0);if(resetHistory)undo.discardAllEdits();}finally{syncing=false;}styleNow();if(features!=null)features.changed();updateInfo();scroll.getRowHeader().revalidate();scroll.getRowHeader().repaint();}
    // Keep source diffs rather than StyledDocument edits: formatting replaces that document's
    // contents, but must not invalidate actual body edits or include syntax attributes in undo.
    final class BodyEdit extends AbstractUndoableEdit {
        final int at,caret;final String removed,inserted;
        BodyEdit(String before,String after,int caret){int start=0,end=0;while(start<before.length()&&start<after.length()&&before.charAt(start)==after.charAt(start))start++;while(end<before.length()-start&&end<after.length()-start&&before.charAt(before.length()-1-end)==after.charAt(after.length()-1-end))end++;at=start;this.caret=caret;removed=before.substring(start,before.length()-end);inserted=after.substring(start,after.length()-end);}
        public void undo(){super.undo();restore(inserted,removed);}
        public void redo(){super.redo();restore(removed,inserted);}
        void restore(String old,String value){String current=source.getText();replaying=true;syncing=true;try{source.setText(current.substring(0,at)+value+current.substring(at+old.length()));}finally{syncing=false;}try{refresh(false);text.setCaretPosition(Math.min(caret,text.getDocument().getLength()));}finally{replaying=false;}}
    }
    static String pretty(String raw){try{return JsonStructure.format(raw,true);}catch(Exception invalid){return raw;}}
    void updateInfo(){int lines=text.getDocument().getDefaultRootElement().getElementCount();info.setText(contextLabel+" · "+lines+" 行 · UTF-8"+(text.getDocument().getLength()>524288?" · 超长正文仅前 512KiB 着色":""));}
    static final class Token {final int start,end;final String kind;Token(int s,int e,String k){start=s;end=e;kind=k;}}
    static List<Token> tokens(String s){List<Token> out=new ArrayList<>();int end=Math.min(s.length(),524288);for(int i=0;i<end&&out.size()<20000;){char c=s.charAt(i);int start=i;if(c=='/'&&i+1<end&&(s.charAt(i+1)=='/'||s.charAt(i+1)=='*')){boolean line=s.charAt(i+1)=='/';i+=2;if(line){while(i<end&&s.charAt(i)!='\n'&&s.charAt(i)!='\r')i++;}else{while(i+1<end&&!(s.charAt(i)=='*'&&s.charAt(i+1)=='/'))i++;i=Math.min(end,i+2);}out.add(new Token(start,i,"comment"));}else if(c=='"'){i++;boolean escaped=false;while(i<end){char at=s.charAt(i++);if(at=='"'&&!escaped)break;if(at=='\\')escaped=!escaped;else escaped=false;}int next=i;while(next<end&&Character.isWhitespace(s.charAt(next)))next++;out.add(new Token(start,i,next<end&&s.charAt(next)==':'?"key":"string"));}else if(c=='-'||Character.isDigit(c)){i++;while(i<end&&"0123456789.eE+-".indexOf(s.charAt(i))>=0)i++;out.add(new Token(start,i,"number"));}else if(Character.isLetter(c)){i++;while(i<end&&Character.isJavaIdentifierPart(s.charAt(i)))i++;String word=s.substring(start,i);if(word.equals("true")||word.equals("false")||word.equals("null"))out.add(new Token(start,i,"boolean"));}else{if("{}[]:,".indexOf(c)>=0)out.add(new Token(i,i+1,"punct"));i++;}}return out;}
    void styleNow(){
        restyle.stop();
        StyledDocument doc=text.getStyledDocument();
        styling=true;
        try{
            SimpleAttributeSet para=new SimpleAttributeSet();
            StyleConstants.setLineSpacing(para,0.22f);
            doc.setParagraphAttributes(0,doc.getLength(),para,false);
            SimpleAttributeSet normal=new SimpleAttributeSet();
            StyleConstants.setForeground(normal,text.getForeground());
            StyleConstants.setFontFamily(normal,text.getFont().getFamily());
            StyleConstants.setFontSize(normal,fontSize);
            StyleConstants.setItalic(normal,false);
            StyleConstants.setBold(normal,false);
            doc.setCharacterAttributes(0,doc.getLength(),normal,true);
            int depth=0;
            String content=text.getText();
            boolean dark=features!=null&&features.dark;
            if(json)for(Token t:tokens(content)){
                SimpleAttributeSet style=new SimpleAttributeSet();
                Color color;
                if(t.kind.equals("comment")){
                    color=dark?new Color(0x62,0x72,0xA4):new Color(0x6A,0x99,0x55);
                    StyleConstants.setItalic(style,true);
                }else if(dark){
                    switch(t.kind){
                        case "key": color=new Color(0xFF,0x79,0xC6); break;
                        case "string": color=new Color(0x8B,0xE9,0xFD); break;
                        case "number": color=new Color(0x50,0xFA,0x7B); break;
                        case "boolean": color=new Color(0xBD,0x93,0xF9); break;
                        default: color=new Color(0xA9,0xB1,0xD6); break;
                    }
                }else{
                    color=palette.getOrDefault(t.kind,Desktop.TEXT);
                }
                if(t.kind.equals("punct")){
                    char c=content.charAt(t.start);
                    if(c=='}'||c==']')depth=Math.max(0,depth-1);
                    if("{}[]".indexOf(c)>=0)color=JsonEditorFeatures.levelColor(depth,dark);
                    if(c=='{'||c=='[')depth++;
                }
                StyleConstants.setForeground(style,color);
                doc.setCharacterAttributes(t.start,t.end-t.start,style,false);
            }
        }finally{styling=false;}
        refreshFindHighlights(false);
    }
    void showFind(){features.view("text");findBar.setVisible(true);refreshFindHighlights(false);layoutFindBar();findCanvas.revalidate();findText.requestFocusInWindow();findText.selectAll();}
    void hideFind(){findBar.setVisible(false);features.replacement.setVisible(false);refreshFindHighlights(true);findCanvas.revalidate();findCanvas.repaint();text.requestFocusInWindow();}
    void refreshFindHighlights(boolean reset){
        int wanted=!reset&&currentFindStart!=null?currentFindStart.getOffset():-1;findHits.clear();currentFind=-1;currentFindStart=null;
        String needle=findText.getText();if(findBar.isVisible()&&!needle.isEmpty()){String all=text.getText();for(int at=all.indexOf(needle);at>=0;at=all.indexOf(needle,at+needle.length())){if(at==wanted)currentFind=findHits.size();findHits.add(at);}}
        if(currentFind>=0)try{currentFindStart=text.getDocument().createPosition(findHits.get(currentFind));}catch(BadLocationException ignored){}
        paintFindHighlights();
    }
    void paintFindHighlights(){
        Highlighter highlighter=text.getHighlighter();for(Object tag:findHighlights)highlighter.removeHighlight(tag);findHighlights.clear();int length=findText.getText().length();
        try{for(int i=0;i<findHits.size();i++){int at=findHits.get(i);findHighlights.add(highlighter.addHighlight(at,at+length,new DefaultHighlighter.DefaultHighlightPainter(i==currentFind?FIND_CURRENT:FIND_OTHER)));}}catch(BadLocationException ignored){}
        previousFind.setEnabled(!findHits.isEmpty());nextFind.setEnabled(!findHits.isEmpty());
        findInfo.setText(findText.getText().isEmpty()?"输入查找内容":findHits.isEmpty()?"没有匹配":currentFind<0?findHits.size()+" 处匹配":"第 "+(currentFind+1)+" / "+findHits.size()+" 处");
    }
    void find(boolean forward){
        if(!findBar.isVisible())showFind();
        refreshFindHighlights(false);if(findHits.isEmpty())return;
        if(currentFind>=0)currentFind=Math.floorMod(currentFind+(forward?1:-1),findHits.size());else{int caret=forward?text.getSelectionEnd():text.getSelectionStart()-1;currentFind=forward?0:findHits.size()-1;for(int i=0;i<findHits.size();i++){if(forward&&findHits.get(i)>=caret){currentFind=i;break;}if(!forward&&findHits.get(i)<=caret)currentFind=i;}}
        int pos=findHits.get(currentFind);if(features!=null)features.reveal(pos);try{currentFindStart=text.getDocument().createPosition(pos);}catch(BadLocationException ignored){}text.select(pos,pos+findText.getText().length());paintFindHighlights();try{Rectangle r=text.modelToView(pos);if(r!=null){Rectangle last=text.modelToView(pos+findText.getText().length());if(last!=null&&last.y==r.y)r=r.union(last);text.scrollRectToVisible(r);}}catch(BadLocationException ignored){}layoutFindBar();findCanvas.repaint();
    }
    final class LineNumbers extends JComponent {
        LineNumbers(){setFont(codeFont(Math.max(10,fontSize-2)));setForeground(new Color(0x94,0xA3,0xB8));}
        public Dimension getPreferredSize(){return new Dimension(54,Math.max(text.getHeight(),text.getPreferredSize().height));}
        protected void paintComponent(Graphics raw){
            Graphics2D g=(Graphics2D)raw.create();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean dark=features!=null&&features.dark;
            g.setColor(dark?AppTheme.blend(Desktop.BG,Desktop.PANEL,0.5f):new Color(0xFA,0xFB,0xFD));
            g.fillRect(0,0,getWidth(),getHeight());
            g.setColor(dark?Desktop.BORDER:new Color(0xEA,0xEE,0xF5));
            g.drawLine(getWidth()-1,0,getWidth()-1,getHeight());
            Element root=text.getDocument().getDefaultRootElement();
            int activeLine=root.getElementIndex(Math.max(0,Math.min(text.getCaretPosition(),text.getDocument().getLength())));
            Rectangle clip=g.getClipBounds();
            Font normalFont=getFont(),boldFont=normalFont.deriveFont(Font.BOLD);
            Color mutedColor=dark?new Color(0x62,0x72,0xA4):new Color(0x94,0xA3,0xB8);
            Color activeColor=dark?Desktop.TEXT:new Color(0x1E,0x29,0x3B);
            Color activeBg=dark?new Color(189,147,249,20):new Color(0xEF,0xF6,0xFF);
            int first=Math.max(0,root.getElementIndex(text.viewToModel(new Point(0,clip.y))));
            for(int i=first;i<root.getElementCount();i++)try{
                if(features!=null&&features.hidden(root.getElement(i).getStartOffset()))continue;
                Rectangle r=text.modelToView(root.getElement(i).getStartOffset());
                if(r==null||r.y>clip.y+clip.height)break;
                boolean active=i==activeLine;
                if(active){g.setColor(activeBg);g.fillRect(0,r.y,getWidth()-1,r.height);}
                g.setFont(active?boldFont:normalFont);
                FontMetrics fm=g.getFontMetrics();
                String line=String.valueOf(i+1);
                g.setColor(active?activeColor:mutedColor);
                int baseline=r.y+fm.getAscent()+Math.max(0,(r.height-fm.getHeight())/2);
                g.drawString(line,getWidth()-10-fm.stringWidth(line),baseline);
                if(features!=null)features.gutter(g,i,r.y+r.height/2);
            }catch(BadLocationException ignored){}
            g.dispose();
        }
    }
}
