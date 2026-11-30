package com.loglens.desktop;
import com.loglens.core.*;import com.loglens.core.Record;
import javax.swing.*;import javax.swing.text.*;import java.awt.*;import java.awt.datatransfer.Clipboard;import java.awt.datatransfer.StringSelection;import java.awt.event.*;import java.util.*;import java.util.List;import java.util.regex.*;

/** Selectable plain-text editor with inline styled fields and multiline messages. */
final class LogEditor extends JPanel {
    static final Color MATCH_OTHER=new Color(255,239,179),MATCH_CURRENT=new Color(255,202,124);
    final LogFormat format=new LogFormat();Desktop owner;Set<String> foldRules=Collections.emptySet();java.util.function.Function<String,String> rewrite=value->value;boolean wrap,follow=true,rendering,ios;
    final JTextPane text=new JTextPane(){public boolean getScrollableTracksViewportWidth(){return wrap;}protected void paintComponent(Graphics raw){Graphics2D g=(Graphics2D)raw.create();g.setColor(getBackground());g.fillRect(0,0,getWidth(),getHeight());if(!rendering&&getSelectionStart()==getSelectionEnd()){int caret=getCaretPosition();Mark mark=markAt(caret);if(mark!=null){try{Rectangle first=modelToView(mark.start),last=modelToView(Math.max(mark.start,mark.end-1));if(first!=null&&last!=null){g.setColor(new Color(234,241,255));g.fillRect(0,first.y,getWidth(),last.y+last.height-first.y);g.setColor(Desktop.BLUE);g.fillRect(scroll.getViewport().getViewPosition().x,first.y,3,last.y+last.height-first.y);}}catch(BadLocationException ignored){}}}paintCurrentMatchRow(g);g.dispose();super.paintComponent(raw);}protected void processKeyEvent(KeyEvent event){int direction=manualVerticalKey(event);super.processKeyEvent(event);if(direction>0)resumeAtManualBottom();}};
    final DampedScrollBar horizontal=new DampedScrollBar();
    final DampedVerticalScrollBar vertical=new DampedVerticalScrollBar();
    final JScrollPane scroll=new JScrollPane(text){
        protected JViewport createViewport(){return new JViewport(){public void doLayout(){super.doLayout();pinLatestLayout(this);}};}
        protected void processMouseWheelEvent(MouseWheelEvent e){if(e.isShiftDown()){if(!wrap&&horizontal.isVisible())horizontal.wheel(e.getPreciseWheelRotation());e.consume();return;}vertical.wheel(e.getPreciseWheelRotation(),e.getScrollAmount(),e.getScrollType()==MouseWheelEvent.WHEEL_BLOCK_SCROLL);e.consume();}
    };final Set<Record> folded=Collections.newSetFromMap(new IdentityHashMap<Record,Boolean>());
    final List<Mark> marks=new ArrayList<>();List<Record> records=new ArrayList<>();
    int horizontalPosition;boolean restoringHorizontal,horizontalRestoreQueued,disposed;
    boolean selectionDragging,selectionHeld,selectionResumeQueued;
    final List<Object> searchHighlightTags=new ArrayList<>();
    long viewportRevision,manualRevision;boolean verticalGesture;
    long heldHistoryRevision=-1;
    final Map<Record,String> operationMarks=new WeakHashMap<>();
    final Map<Record,String> pendingOperationMarks=new WeakHashMap<>();
    final Map<Record,Integer> blankLinesAfter=new WeakHashMap<>();int leadingBlankLines;
    int autoScrollRate;long autoLastTick;double autoPixelRemainder;
    long followTicket,followPinRevision=-1,followPinManual=-1;
    List<Object> presentation;
    final javax.swing.Timer autoScroll=new javax.swing.Timer(25,e->autoScrollTick());
    final JPanel header=new JPanel();final JPanel banners=new JPanel();
    final SearchBar searchBar=new SearchBar();final JTextArea search=new JTextArea(1,30);boolean inSelection,scrollToResults=true,boundary;int selectionFrom,selectionTo;final java.util.List<int[]> multiSelections=new ArrayList<>();final JLabel matches=new JLabel();final JCheckBox matchCase=new JCheckBox("区分"),regex=new JCheckBox(".*"),wholeWord=new JCheckBox("整词");
    java.util.function.Supplier<Clipboard> logClipboard=()->Toolkit.getDefaultToolkit().getSystemClipboard();
    java.util.function.BiConsumer<String,String> onLogCopied=(action,value)->{};
    java.util.function.Consumer<String> copyFeedback=ignored->{};
    Runnable interact=()->{},onDetails=()->{},onFollowLatest=()->{},renderComplete=()->interact.run();java.util.function.Consumer<String> link=ignored->{};List<int[]> hits=new ArrayList<>();int selectedHit=-1;
    final JButton previousMatch,nextMatch;final JMenuItem locateMatch;final MatchOverview matchOverview=new MatchOverview();final JLayeredPane canvas;
    boolean searchResultsValid,searchMuted,currentMatchMissing,currentMatchPending,searchCapped;String searchNotice="";SearchAnchor currentSearchAnchor;
    final Color[] tagColors={new Color(79,117,146),new Color(73,127,111),new Color(115,103,151),new Color(151,110,86),new Color(88,118,158),new Color(141,125,70)};
    static class StackRef{final int start,end;final String source;StackRef(int s,int e,String value){start=s;end=e;source=value;}}
    final List<Mark> stackMarks=new ArrayList<>();
    static class Mark{final List<StackRef> stacks=new ArrayList<>();Record r;int start,end,body;Mark(Record r,int start,int end,int body){this.r=r;this.start=start;this.end=end;this.body=body;}}
    LogEditor(){super(new BorderLayout());text.setEditorKit(new StyledEditorKit(){public ViewFactory getViewFactory(){ViewFactory standard=super.getViewFactory();return element->{if(AbstractDocument.ParagraphElementName.equals(element.getName()))return new ParagraphView(element){protected void layout(int width,int height){super.layout(wrap?width:268435456,height);}public float getMinimumSpan(int axis){return !wrap&&axis==View.X_AXIS?getPreferredSpan(axis):super.getMinimumSpan(axis);}};return standard.create(element);};}});setBackground(Desktop.BG);header.setLayout(new BoxLayout(header,BoxLayout.Y_AXIS));banners.setLayout(new BoxLayout(banners,BoxLayout.Y_AXIS));header.setBackground(Desktop.PANEL);banners.setBackground(Desktop.PANEL);header.add(banners);add(header,BorderLayout.NORTH);text.setOpaque(false);text.setEditable(false);text.setBackground(Desktop.BG);text.setForeground(Desktop.TEXT);text.setCaretColor(Desktop.TEXT);text.setSelectionColor(new Color(220,233,255));text.setMargin(new Insets(0,0,0,8));DefaultCaret caret=new DefaultCaret(){protected void adjustVisibility(Rectangle position){if(!rendering)super.adjustVisibility(position);}};caret.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);text.setCaret(caret);installSearchHighlighter();
        scroll.setVerticalScrollBar(vertical);vertical.unit=dir->text.getScrollableUnitIncrement(scroll.getViewport().getViewRect(),Adjustable.VERTICAL,dir);vertical.onManual=dir->pauseForVerticalInput();vertical.onStep=dir->{manualRevision++;if(dir>0)resumeAtManualBottom();};scroll.setHorizontalScrollBar(horizontal);horizontal.onStep=()->{if(!restoringHorizontal){horizontalPosition=horizontal.getValue();manualRevision++;}};bindHorizontal("LEFT",()->horizontal.jump(horizontal.getValue()-24));bindHorizontal("RIGHT",()->horizontal.jump(horizontal.getValue()+24));bindHorizontal("HOME",()->horizontal.jump(0));bindHorizontal("END",()->horizontal.jump(horizontal.maximum()));scroll.getViewport().addChangeListener(e->queueHorizontalRestore());text.addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){queueHorizontalRestore();}});addHierarchyListener(e->{if((e.getChangeFlags()&HierarchyEvent.SHOWING_CHANGED)!=0){if(isShowing()){queueHorizontalRestore();}else vertical.cancelMotion();}});scroll.setBorder(BorderFactory.createEmptyBorder());scroll.getViewport().setBackground(Desktop.BG);scroll.setRowHeaderView(new Gutter());scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);scroll.setColumnHeaderView(new FieldHeader());
        emptyPanel.setOpaque(false);emptyPanel.setLayout(new BoxLayout(emptyPanel,BoxLayout.Y_AXIS));emptyTitle.setFont(new Font("Microsoft YaHei UI",Font.BOLD,16));emptyTitle.setForeground(Desktop.TEXT);emptyHint.setForeground(Desktop.MUTED);emptyKeys.setForeground(Desktop.MUTED);
        for(JComponent c:Arrays.asList(emptyTitle,emptyHint,emptyKeys,emptyImport))c.setAlignmentX(.5f);
        for(JLabel label:Arrays.asList(emptyTitle,emptyHint,emptyKeys))label.setHorizontalAlignment(SwingConstants.CENTER);emptyPanel.add(emptyTitle);emptyPanel.add(Box.createVerticalStrut(12));emptyPanel.add(emptyHint);emptyPanel.add(Box.createVerticalStrut(8));emptyPanel.add(emptyKeys);emptyPanel.add(Box.createVerticalStrut(18));emptyPanel.add(emptyImport);emptyPanel.setVisible(false);
        canvas=new JLayeredPane(){
            public void doLayout(){
                int overview=matchOverview.isVisible()?14:0;
                scroll.setBounds(0,0,Math.max(0,getWidth()-overview),getHeight());
                scroll.doLayout();
                Rectangle viewport=scroll.getViewport().getBounds();
                matchOverview.setBounds(getWidth()-overview,viewport.y,overview,viewport.height);
                int width=Math.min(700,Math.max(0,getWidth()-overview-32));
                emptyPanel.setBounds((getWidth()-width)/2,Math.max(40,(getHeight()-170)/2),width,170);
                int findWidth=Math.min(SearchSurface.FIND_WIDTH,Math.max(0,getWidth()-overview-24));
                searchBar.setBounds(getWidth()-overview-12-findWidth,viewport.y+8,findWidth,searchBar.getPreferredSize().height);
            }
        };
        matchOverview.setVisible(false);canvas.add(scroll,JLayeredPane.DEFAULT_LAYER);canvas.add(matchOverview,JLayeredPane.DEFAULT_LAYER);
        canvas.add(emptyPanel,JLayeredPane.PALETTE_LAYER);
        searchBar.setVisible(false);canvas.add(searchBar,JLayeredPane.MODAL_LAYER);add(canvas);

        SearchSurface.styleInput(search,"查找日志");
        search.setToolTipText("查找内容 · Enter 下一个 · Shift+Enter 上一个");
        JScrollPane searchInput=new JScrollPane(search,JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        searchInput.setOpaque(false);searchInput.getViewport().setOpaque(false);searchInput.setBorder(BorderFactory.createEmptyBorder());
        searchInput.setMinimumSize(new Dimension(0,0));
        JButton close=SearchSurface.button("close","关闭查找 · Esc",()->{showSearch(false);text.requestFocusInWindow();});
        previousMatch=SearchSurface.button("previous","上一个匹配 · Shift+Enter / Shift+F3",()->find(-1));
        nextMatch=SearchSurface.button("next","下一个匹配 · Enter / F3",()->find(1));
        locateMatch=new JMenuItem("定位当前匹配");
        locateMatch.addActionListener(e->revealCurrentMatch());
        previousMatch.setEnabled(false);nextMatch.setEnabled(false);locateMatch.setEnabled(false);
        JButton options=SearchSurface.button("more","查找选项",()->{});
        options.addActionListener(e->searchOptions().show(options,0,options.getHeight()));
        searchBar.add(SearchSurface.queryRow(searchInput,close),BorderLayout.CENTER);
        searchBar.add(SearchSurface.commands(matches,previousMatch,nextMatch,options),BorderLayout.SOUTH);
        Desktop.changed(search,()->{canvas.revalidate();canvas.repaint();highlight(false);});
        search.getInputMap().put(KeyStroke.getKeyStroke("ENTER"),"next");search.getActionMap().put("next",new AbstractAction(){public void actionPerformed(ActionEvent e){find(1);}});
        search.getInputMap().put(KeyStroke.getKeyStroke("shift ENTER"),"previous");search.getActionMap().put("previous",new AbstractAction(){public void actionPerformed(ActionEvent e){find(-1);}});
        search.getInputMap().put(KeyStroke.getKeyStroke("control shift ENTER"),"newline");search.getActionMap().put("newline",new AbstractAction(){public void actionPerformed(ActionEvent e){search.insert("\n",search.getCaretPosition());}});
        search.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"),"close");search.getActionMap().put("close",new AbstractAction(){public void actionPerformed(ActionEvent e){showSearch(false);text.requestFocusInWindow();}});
        text.getInputMap().put(KeyStroke.getKeyStroke("shift F3"),"previous");text.getActionMap().put("previous",new AbstractAction(){public void actionPerformed(ActionEvent e){find(-1);}});
        text.getInputMap().put(KeyStroke.getKeyStroke("alt ENTER"),"details");text.getActionMap().put("details",new AbstractAction(){public void actionPerformed(ActionEvent e){stopFollowing();onDetails.run();}});
        text.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(e.getClickCount()==2&&SwingUtilities.isLeftMouseButton(e)&&!e.isControlDown())onDetails.run();}public void mousePressed(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e)&&!e.isControlDown()){selectionDragging=true;selectionHeld=false;renderQueue.stop();}multiSelections.clear();if(!rendering)stopFollowing();if(e.isControlDown()){int pos=text.viewToModel(e.getPoint());String value=linkAt(pos);if(value!=null)link.accept(value);}}public void mouseReleased(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e))finishSelectionGesture();}});
        text.addCaretListener(e->{if(!rendering&&!selectionDragging&&selectionHeld&&e.getDot()==e.getMark()){selectionHeld=false;queueSelectionResume();}});
        text.addFocusListener(new FocusAdapter(){public void focusLost(FocusEvent e){if(selectionDragging)finishSelectionGesture();}});
        text.addMouseMotionListener(new MouseMotionAdapter(){public void mouseMoved(MouseEvent e){text.setCursor(Cursor.getPredefinedCursor(e.isControlDown()&&linkAt(text.viewToModel(e.getPoint()))!=null?Cursor.HAND_CURSOR:Cursor.TEXT_CURSOR));}});
        text.addKeyListener(new KeyAdapter(){public void keyPressed(KeyEvent e){int key=e.getKeyCode();if(key==KeyEvent.VK_UP||key==KeyEvent.VK_DOWN||key==KeyEvent.VK_PAGE_UP||key==KeyEvent.VK_PAGE_DOWN||key==KeyEvent.VK_HOME||key==KeyEvent.VK_END&&!e.isControlDown())stopFollowing();}});
        text.getInputMap().put(KeyStroke.getKeyStroke("control C"),"copy-log");text.getInputMap().put(KeyStroke.getKeyStroke("meta C"),"copy-log");text.getActionMap().put("copy-log",new AbstractAction(){public void actionPerformed(ActionEvent e){copy();}});text.getInputMap().put(KeyStroke.getKeyStroke("control F"),"find");text.getActionMap().put("find",new AbstractAction(){public void actionPerformed(ActionEvent e){showSearch(true);}});
        text.getInputMap().put(KeyStroke.getKeyStroke("ENTER"),"blank-line");text.getActionMap().put("blank-line",new AbstractAction(){public void actionPerformed(ActionEvent e){appendBlankLine();}});
        text.getInputMap().put(KeyStroke.getKeyStroke("control END"),"end");text.getActionMap().put("end",new AbstractAction(){public void actionPerformed(ActionEvent e){end();}});
        search.getInputMap().put(KeyStroke.getKeyStroke("F3"),"next");search.getInputMap().put(KeyStroke.getKeyStroke("shift F3"),"previous");
        text.getInputMap().put(KeyStroke.getKeyStroke("F3"),"next");text.getActionMap().put("next",new AbstractAction(){public void actionPerformed(ActionEvent e){find(1);}});
    }
    final JPanel emptyPanel=new JPanel();final JLabel emptyTitle=new JLabel(),emptyHint=new JLabel(),emptyKeys=new JLabel("Ctrl+F 查找 · Ctrl+L 筛选 · Enter 空白分隔");final JButton emptyImport=new JButton("导入日志文件…");boolean emptyRequested;
    void emptyState(boolean show,String title,String hint,Runnable open){emptyRequested=show;emptyTitle.setText(title);emptyHint.setText("<html><div style='text-align:center'>"+hint+"</div></html>");if(emptyImport.getActionListeners().length==0)emptyImport.addActionListener(e->open.run());syncEmptyState();}
    void syncEmptyState(){boolean visible=emptyRequested&&text.getDocument().getLength()==0; if(emptyPanel.isVisible()!=visible){emptyPanel.setVisible(visible);repaint();}}
    final class SearchBar extends SearchSurface {
        @Override public Dimension getPreferredSize(){
            int lineHeight=search.getFontMetrics(search.getFont()).getHeight();
            return new Dimension(FIND_WIDTH,72+lineHeight*(Math.min(4,search.getLineCount())-1));
        }
    }

    JPopupMenu searchOptions(){
        JPopupMenu menu=new JPopupMenu();
        Desktop.check(menu,"区分大小写",matchCase.isSelected(),()->{matchCase.setSelected(!matchCase.isSelected());highlight(false);});
        Desktop.check(menu,"全词匹配",wholeWord.isSelected(),()->{wholeWord.setSelected(!wholeWord.isSelected());highlight(false);});
        Desktop.check(menu,"正则表达式",regex.isSelected(),()->{regex.setSelected(!regex.isSelected());highlight(false);});
        Desktop.check(menu,"仅在选中内容中查找",inSelection,()->{inSelection=!inSelection;highlight(false);});
        Desktop.check(menu,"输入时滚动到匹配结果",scrollToResults,()->scrollToResults=!scrollToResults);
        menu.addSeparator();
        menu.add(locateMatch);
        Desktop.item(menu,"追加选择下一个匹配",()->multiple(1));
        Desktop.item(menu,"取消最后一个选择",()->multiple(-1));
        Desktop.item(menu,"选择全部匹配",()->multiple(0));
        menu.addSeparator();
        Desktop.item(menu,"插入换行 · Ctrl+Shift+Enter",()->search.insert("\n",search.getCaretPosition()));
        Desktop.item(menu,"清空查找内容",()->search.setText(""));
        return menu;
    }

    final class FieldHeader extends JComponent {
        public Dimension getPreferredSize(){return new Dimension(Math.max(text.getWidth(),scroll.getViewport().getWidth()),26);}
        FieldHeader(){setToolTipText("双击日志或按 Alt+Enter 查看完整字段与正文");}
        protected void paintComponent(Graphics original){Graphics2D g=(Graphics2D)original.create();g.setColor(Desktop.PANEL);g.fillRect(0,0,getWidth(),getHeight());g.setColor(Desktop.BORDER);g.drawLine(0,25,getWidth(),25);g.setFont(new Font("Microsoft YaHei UI",0,11));
            java.util.List<String> labels=new ArrayList<>();java.util.List<Integer> widths=new ArrayList<>();FontMetrics fm=text.getFontMetrics(new Font(format.fontFamily,0,format.fontSize));int unit=fm.charWidth(' ');
            if(format.date&&format.time){labels.add("日期");widths.add(11*unit);}if(format.time){labels.add("时间");widths.add(13*unit);}if(format.pid){labels.add(format.tid?"进程 / 线程":"进程 ID");widths.add((format.tid?12:6)*unit);}if(format.tag){labels.add("标签");widths.add((format.tagWidth+1)*unit);}if(format.app){labels.add(ios?"应用 / 进程":"应用包名");widths.add((format.appWidth+1)*unit);}if(format.process){labels.add("进程名");widths.add((format.processWidth+1)*unit);}if(format.level){labels.add("级别");widths.add(4*unit);}labels.add("日志内容");widths.add(Math.max(100,getWidth()));int x=0;
            for(int i=0;i<labels.size();i++){int w=widths.get(i);Graphics part=g.create(x,0,w,26);part.setColor(Desktop.MUTED);part.drawString(labels.get(i),1,17);part.dispose();x+=w;g.setColor(Desktop.BORDER);g.drawLine(x-5,6,x-5,20);}g.dispose();
        }
    }
    String bannerKey="";
    void banner(boolean paused,boolean missingIds,boolean hidden,Runnable resume,Runnable configure,Runnable clear){String key=paused+":"+missingIds+":"+hidden;if(key.equals(bannerKey))return;bannerKey=key;banners.removeAll();if(paused)addBanner("日志采集已暂停","继续采集",resume);if(missingIds)addBanner("未获取到项目的 Android 应用包名，请配置项目应用包名。","配置项目",configure);else if(hidden)addBanner("当前筛选条件隐藏了全部日志","清空筛选条件",clear);header.revalidate();header.repaint();}
    void addBanner(String text,String action,Runnable run){JPanel row=new JPanel(new FlowLayout(FlowLayout.LEFT,8,4));row.setBackground(new Color(255,248,229));row.add(new JLabel(text));JButton button=new JButton(action);button.addActionListener(e->run.run());row.add(button);row.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));banners.add(row);}
    void showSearch(boolean show){
        if(show){selectionFrom=text.getSelectionStart();selectionTo=text.getSelectionEnd();searchMuted=false;searchBar.setVisible(true);search.requestFocusInWindow();String selection=text.getSelectedText();if(selection!=null&&!selection.contains("\n"))search.setText(selection);else if(!search.getText().isEmpty())highlight(true);}
        else{searchBar.setVisible(false);searchMuted=true;cancelAsyncSearch();searchRefresh.stop();paintSearchHighlights();}
        updateSearchOverview();canvas.revalidate();canvas.repaint();
    }

    /** Enter adds a visual separator after the last displayed record, never a captured record. */
    void appendBlankLine(){
        if(replacement!=null)pendingForce=true;discardReplacement();
        StyledDocument doc=text.getStyledDocument();int offset=doc.getLength();boolean previous=rendering;rendering=true;
        try{insert("\n",Desktop.TEXT,null);SimpleAttributeSet paragraph=new SimpleAttributeSet();StyleConstants.setLineSpacing(paragraph,.10f);doc.setParagraphAttributes(offset,1,paragraph,false);
            if(records.isEmpty())leadingBlankLines++;else{Record last=records.get(records.size()-1);blankLinesAfter.put(last,blankLinesAfter.getOrDefault(last,0)+1);}documentRevision++;
        }catch(BadLocationException error){throw new IllegalStateException(error);}finally{rendering=previous;}
        if(!search.getText().isEmpty()&&!searchRefresh.isRunning())searchRefresh.start();syncEmptyState();text.revalidate();end();
    }
    void clearBlankLines(){blankLinesAfter.clear();operationMarks.clear();pendingOperationMarks.clear();leadingBlankLines=0;}
    void discardPendingRender(){renderQueue.stop();pending=null;pendingForce=false;heldHistoryRevision=-1;discardReplacement();}
    boolean selectionProtected(){return selectionDragging||selectionHeld&&text.getSelectionStart()!=text.getSelectionEnd();}
    void finishSelectionGesture(){if(!selectionDragging)return;selectionDragging=false;selectionHeld=text.getSelectionStart()!=text.getSelectionEnd();queueSelectionResume();}
    void queueSelectionResume(){if(disposed||selectionResumeQueued)return;selectionResumeQueued=true;SwingUtilities.invokeLater(()->{selectionResumeQueued=false;resumePendingRender();});}
    void resumePendingRender(){if(disposed||selectionProtected())return;flushOperationMarks();if(pending!=null&&!renderQueue.isRunning()&&(follow||heldHistoryRevision!=manualRevision))renderQueue.start();}
    void cancelSelectionHold(){selectionDragging=selectionHeld=false;boolean before=rendering;rendering=true;try{if(text.getSelectionStart()!=text.getSelectionEnd())text.setCaretPosition(text.getCaretPosition());}finally{rendering=before;}}
    void clearAndFollowLatest(){
        // Discard queued pre-clear rendering and invalidate deferred historical anchors.
        cancelSelectionHold();discardPendingRender();vertical.cancelMotion();horizontalPosition=0;autoScroll.stop();autoPixelRemainder=0;verticalGesture=false;currentSearchAnchor=null;currentMatchMissing=false;currentMatchPending=false;selectedHit=-1;
        manualRevision++;follow=true;clearBlankLines();update(Collections.emptyList(),true);
        text.setCaretPosition(0);if(!search.getText().isEmpty())highlight(true);followLatest(true);
        // Do not call interact: an asynchronous clear must not activate a different session.
    }
    int afterLength(Record r){String label=operationMarks.get(r);return blankLinesAfter.getOrDefault(r,0)+(label==null?0:label.length()+6);}
    void insertAfter(Record r)throws BadLocationException{insertBlankLines(blankLinesAfter.getOrDefault(r,0));String label=operationMarks.get(r);if(label!=null)insert("── "+label+" ─\n",Desktop.BLUE,null);}
    void insertBlankLines(int count)throws BadLocationException{if(count>0)insert(String.join("",Collections.nCopies(count,"\n")),Desktop.TEXT,null);}
    /** Change only the visual operation line; never replay the captured records. */
    void setOperationMark(Record row,String label){
        if(disposed||row==null)return;
        if(selectionProtected()||rendering){pendingOperationMarks.put(row,label);if(rendering)queueSelectionResume();return;}
        String previous=operationMarks.get(row);if(Objects.equals(previous,label))return;
        int index=-1;for(int i=0;i<marks.size();i++)if(marks.get(i).r==row){index=i;break;}
        operationMarks.put(row,label);if(index<0)return; // Retain for a later filtered view.
        StyledDocument doc=text.getStyledDocument();Mark mark=marks.get(index);
        ViewAnchor view=new ViewAnchor(scroll.getViewport().getViewPosition());int caret=text.getCaretPosition(),anchor=text.getCaret().getMark();long revision=++viewportRevision,manual=manualRevision;
        rendering=true;
        try{
            int limit=index+1<marks.size()?marks.get(index+1).start:doc.getLength();
            int at=Math.min(limit,mark.end+blankLinesAfter.getOrDefault(row,0)),removed=0;
            if(previous!=null){String old="── "+previous+" ─\n";int found=doc.getText(mark.end,limit-mark.end).indexOf(old);if(found>=0){at=mark.end+found;removed=old.length();}}
            String line="── "+label+" ─\n";if(removed>0)doc.remove(at,removed);insertAt(at,line,Desktop.BLUE,null);
            SimpleAttributeSet paragraph=new SimpleAttributeSet();StyleConstants.setLineSpacing(paragraph,.10f);doc.setParagraphAttributes(at,line.length(),paragraph,false);
            int delta=line.length()-removed;for(int i=index+1;i<marks.size();i++){Mark later=marks.get(i);later.start+=delta;later.end+=delta;later.body+=delta;}
            selectionFrom=shiftDecoration(selectionFrom,at,removed,line.length());selectionTo=shiftDecoration(selectionTo,at,removed,line.length());
            for(int[] selection:multiSelections){selection[0]=shiftDecoration(selection[0],at,removed,line.length());selection[1]=shiftDecoration(selection[1],at,removed,line.length());}
            text.setCaretPosition(Math.min(doc.getLength(),shiftDecoration(anchor,at,removed,line.length())));text.moveCaretPosition(Math.min(doc.getLength(),shiftDecoration(caret,at,removed,line.length())));
            documentRevision++;structureRevision++;text.revalidate();
            scroll.getViewport().setViewPosition(view.point());SwingUtilities.invokeLater(()->{if(!disposed&&revision==viewportRevision&&manual==manualRevision)scroll.getViewport().setViewPosition(view.point());});
            if(!search.getText().isEmpty()&&!searchRefresh.isRunning())searchRefresh.start();scroll.getRowHeader().repaint();syncEmptyState();
        }catch(BadLocationException error){if(previous==null)operationMarks.remove(row);else operationMarks.put(row,previous);throw new IllegalStateException(error);}
        finally{rendering=false;queueHorizontalRestore();}
        renderComplete.run();
    }
    static int shiftDecoration(int value,int at,int removed,int added){if(value<=at)return value;if(value>=at+removed)return value+added-removed;return at+Math.min(value-at,added);}
    void flushOperationMarks(){if(disposed||selectionProtected()||rendering||pendingOperationMarks.isEmpty())return;Map<Record,String> ready=new LinkedHashMap<>(pendingOperationMarks);pendingOperationMarks.clear();for(Map.Entry<Record,String> entry:ready.entrySet())setOperationMark(entry.getKey(),entry.getValue());}
    void end(){heldHistoryRevision=-1;cancelSelectionHold();resumePendingRender();vertical.cancelMotion();manualRevision++;follow=true;onFollowLatest.run();boolean previous=rendering;rendering=true;try{text.setCaretPosition(text.getDocument().getLength());}finally{rendering=previous;}followLatest(true);interact.run();}
    void pauseForVerticalInput(){follow=false;manualRevision++;autoScroll.stop();interact.run();}
    void stopFollowing(){vertical.cancelMotion();pauseForVerticalInput();}
    static int manualVerticalKey(KeyEvent event){if(event.getID()!=KeyEvent.KEY_PRESSED||event.isControlDown()||event.isAltDown()||event.isShiftDown())return 0;switch(event.getKeyCode()){case KeyEvent.VK_DOWN:case KeyEvent.VK_PAGE_DOWN:case KeyEvent.VK_END:return 1;case KeyEvent.VK_UP:case KeyEvent.VK_PAGE_UP:case KeyEvent.VK_HOME:return -1;default:return 0;}}

    /** Called only after a downward user input, never from model/layout change listeners. */
    void resumeAtManualBottom(){if(disposed||rendering||follow||selectionDragging)return;JScrollBar bar=scroll.getVerticalScrollBar();boolean fits=scroll.getViewport().getHeight()>0&&text.getPreferredSize().height<=scroll.getViewport().getHeight();if(!fits&&(long)bar.getMaximum()-bar.getVisibleAmount()-bar.getValue()>2)return;heldHistoryRevision=-1;cancelSelectionHold();resumePendingRender();vertical.cancelMotion();manualRevision++;viewportRevision++;follow=true;onFollowLatest.run();followLatest(true);interact.run();}
    void setAutoScrollRate(int value){if(value<0||value>80)throw new IllegalArgumentException("滚动速度无效");boolean moving=autoScroll.isRunning();autoScrollRate=value;autoScroll.stop();autoPixelRemainder=0;if(follow&&moving)followLatest(false);}
    // Pin within the same layout that changes document height, before a frame can paint
    // the old bottom. A deferred scrollbar maximum can otherwise lag one layout behind.
    void pinLatestLayout(JViewport viewport){if(disposed||!follow||rendering||followPinRevision!=viewportRevision||followPinManual!=manualRevision||autoScrollRate!=0||viewport.getView()!=text||viewport.getHeight()<=0)return;Point p=viewport.getViewPosition();int y=Math.max(0,text.getHeight()-viewport.getExtentSize().height);if(p.y!=y)viewport.setViewPosition(new Point(p.x,y));}
    void followLatest(boolean immediately){final long ticket=++followTicket,revision=viewportRevision,manual=manualRevision;followPinRevision=revision;followPinManual=manual;SwingUtilities.invokeLater(()->{if(disposed||!follow||ticket!=followTicket||revision!=viewportRevision||manual!=manualRevision){if(ticket==followTicket)followPinRevision=-1;return;}try{if(immediately||autoScrollRate==0){autoScroll.stop();JViewport viewport=scroll.getViewport();viewport.doLayout();Point p=viewport.getViewPosition();viewport.setViewPosition(new Point(p.x,Math.max(0,text.getHeight()-viewport.getExtentSize().height)));}else if(!autoScroll.isRunning()){autoLastTick=System.nanoTime();autoScroll.start();}}finally{if(ticket==followTicket)followPinRevision=-1;}});}
    void autoScrollTick(){if(!follow||autoScrollRate==0){autoScroll.stop();return;}long now=System.nanoTime();double seconds=Math.min(.25,Math.max(0,(now-autoLastTick)/1_000_000_000.0));autoLastTick=now;JScrollBar bar=scroll.getVerticalScrollBar();int target=bar.getMaximum()-bar.getVisibleAmount();if(bar.getValue()>=target){autoScroll.stop();autoPixelRemainder=0;return;}autoPixelRemainder+=seconds*autoScrollRate*text.getFontMetrics(text.getFont()).getHeight()*1.10;int pixels=(int)autoPixelRemainder;autoPixelRemainder-=pixels;if(pixels>0)bar.setValue(Math.min(target,bar.getValue()+pixels));}
    final class ViewAnchor {
        final Record record;final int relative,pixelOffset,x,y;
        Mark originalMark;ViewAnchor(Point point){x=point.x;y=point.y;int offset=text.viewToModel(new Point(0,point.y));Mark found=markAt(offset);originalMark=found;record=found==null?null:found.r;relative=found==null?0:offset-found.start;int pixel=0;try{Rectangle rectangle=text.modelToView(offset);if(rectangle!=null)pixel=point.y-rectangle.y;}catch(BadLocationException ignored){}pixelOffset=pixel;}
        Point point(){if(record==null)return new Point(x,y);if(originalMark!=null&&markAt(originalMark.start)==originalMark)try{Rectangle rectangle=text.modelToView(Math.min(originalMark.end-1,originalMark.start+relative));if(rectangle!=null)return new Point(x,Math.max(0,rectangle.y+pixelOffset));}catch(BadLocationException ignored){}for(Mark mark:marks)if(mark.r==record)try{Rectangle rectangle=text.modelToView(Math.min(mark.end-1,mark.start+relative));if(rectangle!=null)return new Point(x,Math.max(0,rectangle.y+pixelOffset));}catch(BadLocationException ignored){}return new Point(x,0);}
    }
    void setWrap(boolean enabled){
        if(disposed||wrap==enabled)return;
        ViewAnchor reading=records.isEmpty()?null:new ViewAnchor(scroll.getViewport().getViewPosition());
        if(!wrap)rememberHorizontal();horizontal.cancelMotion();vertical.cancelMotion();
        // Reflow the existing document. A wrap toggle must never replay its records.
        if(reading!=null)stopFollowing();
        long revision=++viewportRevision,manual=manualRevision;
        wrap=enabled;text.getUI().getRootView(text).preferenceChanged(null,true,true);text.revalidate();
        scroll.setHorizontalScrollBarPolicy(wrap?JScrollPane.HORIZONTAL_SCROLLBAR_NEVER:JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        if(reading!=null){
            restoreWrapAnchor(reading);
            SwingUtilities.invokeLater(()->{if(!disposed&&revision==viewportRevision&&manual==manualRevision&&!follow)restoreWrapAnchor(reading);});
        }
        queueHorizontalRestore();text.repaint();matchOverview.repaint();
    }
    void restoreWrapAnchor(ViewAnchor reading){
        JViewport viewport=scroll.getViewport();
        // Complete the width/height reflow before painting, including scrollbar width changes.
        for(int pass=0;pass<2;pass++){
            scroll.doLayout();viewport.doLayout();Dimension extent=viewport.getExtentSize();
            if(extent.width<=0||extent.height<=0)return;
            int width=wrap?extent.width:Math.max(extent.width,text.getPreferredSize().width);
            text.setSize(width,Math.max(extent.height,text.getHeight()));
            text.setSize(width,Math.max(extent.height,text.getPreferredSize().height));
        }
        Point point=reading.point();int x=wrap?0:Math.min(horizontalPosition,Math.max(0,text.getWidth()-viewport.getWidth()));
        viewport.setViewPosition(new Point(x,point.y));
    }
    void bindHorizontal(String key,Runnable action){String name="loglens-pan-"+key;horizontal.getInputMap().put(KeyStroke.getKeyStroke(key),name);horizontal.getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){action.run();}});}
    void queueHorizontalRestore(){if(wrap||restoringHorizontal||horizontalRestoreQueued||disposed)return;horizontalRestoreQueued=true;SwingUtilities.invokeLater(()->{horizontalRestoreQueued=false;if(wrap||disposed)return;Point p=scroll.getViewport().getViewPosition();int x=Math.min(horizontalPosition,Math.max(0,text.getWidth()-scroll.getViewport().getWidth()));if(p.x==x)return;restoringHorizontal=true;try{scroll.getViewport().setViewPosition(new Point(x,p.y));}finally{restoringHorizontal=false;}});}
    void rememberHorizontal(){horizontalPosition=scroll.getViewport().getViewPosition().x;}
    List<Record> pending;boolean pendingForce;LogEditor replacement;List<Record> replacementTarget;List<Object> replacementKey;int batchLimit=128;long documentRevision,structureRevision;final javax.swing.Timer renderQueue=new javax.swing.Timer(16,e->renderPending());final javax.swing.Timer searchRefresh=new javax.swing.Timer(200,e->refreshSearch());
    void disposeQueue(){disposed=true;selectionDragging=selectionHeld=false;cancelAsyncSearch();horizontal.dispose();vertical.dispose();renderQueue.stop();autoScroll.stop();searchRefresh.stop();pending=null;discardReplacement();clearBlankLines();}
    void refreshSearch(){searchRefresh.stop();highlight(true);}
    List<Object> presentationKey(){return Arrays.asList(format.data(),owner==null?null:owner.logColors.data(),owner==null?null:Arrays.asList(owner.levelColors.clone()),new HashSet<>(foldRules),rewrite);}
    boolean needsRebuild(boolean force){return force&&(presentation==null||!presentation.equals(presentationKey()));}
    void offer(List<Record> next,boolean force){pending=Collections.unmodifiableList(new ArrayList<>(next));pendingForce|=force;if(force)heldHistoryRevision=-1;resumePendingRender();}
    int overlap(List<Record> next){if(records.isEmpty()||next.isEmpty())return 0;int removed=records.get(0)==next.get(0)?0:records.indexOf(next.get(0));if(removed<0)return -1;int length=Math.min(records.size()-removed,next.size());for(int i=0;i<length;i++)if(records.get(removed+i)!=next.get(i))return -1;return removed;}
    void renderPending(){
        if(selectionProtected()||owner!=null&&!owner.qa&&!isShowing()){renderQueue.stop();return;}if(pending==null){renderQueue.stop();return;}
        List<Record> target=pending;
        // Buffer retention must not take the log being read out from under the user.
        // Keep this bounded displayed snapshot until navigation/latest or an explicit query change.
        if(replacement==null&&!pendingForce&&!follow&&!records.isEmpty()&&(target.isEmpty()||overlap(target)>=0)){ViewAnchor reading=new ViewAnchor(scroll.getViewport().getViewPosition());if(reading.record!=null&&!target.contains(reading.record)){heldHistoryRevision=manualRevision;renderQueue.stop();return;}}
        heldHistoryRevision=-1;boolean reset=needsRebuild(pendingForce);pendingForce=false;int removed=reset?-1:overlap(target);
        // A real filter/style replacement is prepared offscreen. Keep the complete current
        // document visible until its successor is ready; never paint a partial history replay.
        boolean staged=!records.isEmpty()&&!target.isEmpty()&&(replacement!=null||removed<0);LogEditor renderer=this;
        if(staged){List<Object> key=presentationKey();if(replacement==null||!key.equals(replacementKey)){discardReplacement();replacement=new LogEditor();replacement.owner=owner;replacement.follow=false;replacement.format.restore(format.data());replacement.foldRules=new HashSet<>(foldRules);replacement.rewrite=rewrite;replacement.folded.addAll(folded);replacement.blankLinesAfter.putAll(blankLinesAfter);replacement.operationMarks.putAll(operationMarks);replacement.leadingBlankLines=leadingBlankLines;replacementKey=key;replacementTarget=target;}target=replacementTarget;renderer=replacement;removed=renderer.overlap(target);reset=false;}else discardReplacement();
        int retained=removed<0?0:Math.min(renderer.records.size()-removed,target.size());int end=Math.min(target.size(),retained+batchLimit);int chars=0;for(int i=retained;i<end;i++){chars+=target.get(i).message.length();if(chars>=32768){end=i+1;break;}}
        long before=System.nanoTime();int completed=renderer.updateBudget(target.subList(0,end),reset||removed<0,before+6_000_000L,true);long elapsed=System.nanoTime()-before;if(elapsed>12_000_000L)batchLimit=Math.max(1,batchLimit/2);else if(elapsed<4_000_000L)batchLimit=Math.min(256,batchLimit+4);
        if(completed==target.size()){if(staged)commitReplacement();if(pending==target){pending=null;renderQueue.stop();}}renderComplete.run();
    }
    void discardReplacement(){if(replacement!=null){LogEditor previous=replacement;replacement=null;replacementKey=null;replacementTarget=null;previous.disposeQueue();}}
    void commitReplacement(){
        LogEditor ready=replacement;for(Map.Entry<Record,String> mark:operationMarks.entrySet())ready.setOperationMark(mark.getKey(),mark.getValue());ViewAnchor view=new ViewAnchor(scroll.getViewport().getViewPosition());SearchAnchor caret=new SearchAnchor(text.getCaretPosition()),anchor=new SearchAnchor(text.getCaret().getMark());int overlap=overlap(ready.records);boolean newTail=overlap>=0&&ready.records.size()>Math.min(records.size()-overlap,ready.records.size());long revision=++viewportRevision,manual=manualRevision;cancelAsyncSearch();rendering=true;
        try{StyledDocument doc=ready.text.getStyledDocument();Font font=ready.text.getFont();ready.text.setStyledDocument(new DefaultStyledDocument());text.setStyledDocument(doc);text.setFont(font);attributeCache.clear();records=ready.records;marks.clear();marks.addAll(ready.marks);stackMarks.clear();stackMarks.addAll(ready.stackMarks);folded.clear();folded.addAll(ready.folded);multiSelections.clear();presentation=ready.presentation;documentRevision++;structureRevision++;searchResultsValid=false;
            int from=anchor.offset(),to=caret.offset();text.setCaretPosition(Math.max(0,Math.min(doc.getLength(),from)));text.moveCaretPosition(Math.max(0,Math.min(doc.getLength(),to)));
            scroll.getViewport().doLayout();if(follow&&newTail)followLatest(false);else{scroll.getViewport().setViewPosition(view.point());SwingUtilities.invokeLater(()->{if(!disposed&&revision==viewportRevision&&manual==manualRevision)scroll.getViewport().setViewPosition(view.point());});}
            paintSearchHighlights();if(!search.getText().isEmpty())searchRefresh.restart();scroll.getRowHeader().repaint();scroll.getColumnHeader().repaint();syncEmptyState();text.revalidate();
        }finally{rendering=false;discardReplacement();queueHorizontalRestore();}
    }
    void update(List<Record> next,boolean force){updateBudget(next,force,Long.MAX_VALUE,false);}
    int updateBudget(List<Record> next,boolean force,long deadline,boolean trusted){
        if(selectionProtected()){offer(next,force);return records.size();}
        flushOperationMarks();
        force=needsRebuild(force);if(force){horizontal.cancelMotion();vertical.cancelMotion();}
        int removed=force?-1:overlap(next);boolean append=removed>=0;int retained=append?Math.min(records.size()-removed,next.size()):0;
        boolean newTail=append&&next.size()>retained||records.isEmpty()&&!next.isEmpty();
        if(append&&removed==0&&records.size()==next.size())return records.size();if(!append||removed>0||retained<records.size()){structureRevision++;searchResultsValid=false;paintSearchHighlights();}
        ViewAnchor view=new ViewAnchor(scroll.getViewport().getViewPosition());int caret=text.getCaretPosition(),anchor=text.getCaret().getMark();long revision=++viewportRevision,manual=manualRevision;rendering=true;
        StyledDocument doc=text.getStyledDocument();Font font=new Font(format.fontFamily,Font.PLAIN,format.fontSize);if(!font.equals(text.getFont())){text.setFont(font);attributeCache.clear();}
        int completed=retained;try{int start=retained;if(!append){doc.remove(0,doc.getLength());marks.clear();stackMarks.clear();multiSelections.clear();insertBlankLines(leadingBlankLines);}else if(removed>0||retained<records.size()){int cut=removed>=marks.size()?doc.getLength():marks.get(removed).start;if(cut>0){doc.remove(0,cut);for(int i=0;i<removed;i++){folded.remove(marks.get(i).r);stackMarks.remove(marks.get(i));}marks.subList(0,removed).clear();for(Mark mark:marks){mark.start-=cut;mark.end-=cut;mark.body-=cut;}caret=Math.max(0,caret-cut);anchor=Math.max(0,anchor-cut);}if(marks.size()>retained){int tail=retained==0?0:marks.get(retained-1).end+afterLength(marks.get(retained-1).r);doc.remove(tail,doc.getLength()-tail);for(int i=retained;i<marks.size();i++)stackMarks.remove(marks.get(i));marks.subList(retained,marks.size()).clear();}multiSelections.clear();}int changedFrom=append?doc.getLength():0;
            if(append&&removed>0&&retained>0&&(format.duplicates||!format.repeatTag||!format.repeatApp||!format.repeatProcess)){Mark first=marks.get(0);if(!first.r.system){int oldBody=first.body;doc.remove(first.start,oldBody-first.start);int body=insertFields(first.r,null,first.start),delta=body-oldBody;first.body=body;first.end+=delta;for(int i=1;i<marks.size();i++){Mark mark=marks.get(i);mark.start+=delta;mark.body+=delta;mark.end+=delta;}caret=shiftDecoration(caret,first.start,oldBody-first.start,body-first.start);anchor=shiftDecoration(anchor,first.start,oldBody-first.start,body-first.start);}}
            for(int i=start;i<next.size()&&(i==start||System.nanoTime()<deadline);i++){completed=i+1;Record r=next.get(i),previous=i==0?null:next.get(i-1);int offset=doc.getLength();
                if(r.system){insert(r.message+"\n",Desktop.MUTED,null);marks.add(new Mark(r,offset,doc.getLength(),offset));insertAfter(r);continue;}
                Color color=levelColor(r);int body=insertFields(r,previous,offset),indent=body-offset;String msg=rewrite.apply(r.message);for(String rule:foldRules)if(!rule.isEmpty()&&msg.contains(rule)){folded.add(r);break;}
                if(folded.contains(r)&&msg.contains("\n"))msg=msg.substring(0,msg.indexOf('\n'))+"  … "+(msg.split("\n",-1).length-1)+" 行";
                String pad=String.join("",Collections.nCopies(indent," "));String rendered=msg.replace("\n","\n"+pad);insert(rendered+"\n",partColor("body",color),null);if(owner!=null)owner.logColors.decorate(doc,body,rendered);
                Mark mark=new Mark(r,offset,doc.getLength(),body);marks.add(mark);decorateLinks(mark);insertAfter(r);
            }
            SimpleAttributeSet paragraph=new SimpleAttributeSet();StyleConstants.setLineSpacing(paragraph,.10f);if(doc.getLength()>changedFrom)doc.setParagraphAttributes(changedFrom,doc.getLength()-changedFrom,paragraph,false);documentRevision++;records=trusted?Collections.unmodifiableList(next.subList(0,completed)):new ArrayList<>(next.subList(0,completed));if(!append||removed>0){text.setCaretPosition(Math.min(anchor,doc.getLength()));text.moveCaretPosition(Math.min(caret,doc.getLength()));}
            if(presentation==null||force)presentation=presentationKey();
            if(follow&&newTail&&autoScrollRate==0)followLatest(false);else{scroll.getViewport().setViewPosition(view.point());SwingUtilities.invokeLater(()->{if(revision==viewportRevision&&manual==manualRevision&&(!follow||!newTail||autoScrollRate>0))scroll.getViewport().setViewPosition(view.point());});if(follow&&newTail)followLatest(false);}
            if(!search.getText().isEmpty()){if(!searchRefresh.isRunning())searchRefresh.start();}else if(!hits.isEmpty()){highlight(true);}scroll.getRowHeader().repaint();scroll.getColumnHeader().repaint();syncEmptyState();
        }catch(BadLocationException e){throw new IllegalStateException(e);}finally{rendering=false;queueHorizontalRestore();}return completed;
    }
    Color partColor(String name,Color fallback){return owner==null?fallback:owner.logColors.get(name,fallback);}
    int insertField(int at,String value,Color foreground,Color background)throws BadLocationException{insertAt(at,value,foreground,background);return at+value.length();}
    int insertFields(Record r,Record previous,int at)throws BadLocationException{
        List<String> fields=format.columns(r,previous);int f=0;Color dim=new Color(118,131,150);
        if(format.date&&format.time)at=insertField(at,fields.get(f++),partColor("date",dim),null);if(format.time)at=insertField(at,fields.get(f++),partColor("time",dim),null);if(format.pid)at=insertField(at,fields.get(f++),partColor("pid",dim),null);
        if(format.tag)at=insertField(at,fields.get(f++),partColor("tag",format.colorizeTag?tagColors[Math.floorMod(r.tag.hashCode(),tagColors.length)]:dim),null);
        if(format.app)at=insertField(at,fields.get(f++),partColor("app",dim),null);if(format.process)at=insertField(at,fields.get(f++),partColor("process",dim),null);
        if(format.level){Color[] badges={new Color(242,244,247),new Color(237,241,248),new Color(235,244,248),new Color(255,244,219),new Color(255,234,238),new Color(255,225,232)};Color color=levelColor(r);at=insertField(at," "+r.level+" ",color,badges[Math.max(0,Record.severity(r.level))]);at=insertField(at," ",color,null);}return at;
    }
    Color levelColor(Record r){return owner==null?Desktop.TEXT:owner.levelColors[Math.max(0,Record.severity(r.level))];}
    final Map<String,AttributeSet> attributeCache=new HashMap<>();
    void insert(String s,Color fg,Color bg)throws BadLocationException {insertAt(text.getDocument().getLength(),s,fg,bg);}
    void insertAt(int offset,String s,Color fg,Color bg)throws BadLocationException {String family=LogFonts.readable(text.getFont(),s).getFamily();String key=family+":"+format.fontSize+":"+fg.getRGB()+":"+(bg==null?"none":bg.getRGB());AttributeSet attrs=attributeCache.get(key);if(attrs==null){SimpleAttributeSet value=new SimpleAttributeSet();StyleConstants.setFontFamily(value,family);StyleConstants.setFontSize(value,format.fontSize);StyleConstants.setForeground(value,fg);if(bg!=null)StyleConstants.setBackground(value,bg);attrs=value;attributeCache.put(key,attrs);}text.getStyledDocument().insertString(offset,s,attrs);}
    static final Pattern LINKS=Pattern.compile("https?://[^\\s<>]+|"+SourceLinks.REFERENCE);
    void decorateLinks(Mark mark)throws BadLocationException{String content=text.getDocument().getText(mark.body,mark.end-mark.body);Matcher stack=STACK_LINES.matcher(content);while(stack.find())mark.stacks.add(new StackRef(stack.start(),stack.end(),stack.group(1)));if(!mark.stacks.isEmpty())stackMarks.add(mark);Matcher m=LINKS.matcher(content);while(m.find()){SimpleAttributeSet a=new SimpleAttributeSet();StyleConstants.setUnderline(a,true);a.addAttribute("loglens-link",m.group());if(m.group().startsWith("http"))StyleConstants.setForeground(a,partColor("link",new Color(88,157,246)));text.getStyledDocument().setCharacterAttributes(mark.body+m.start(),m.end()-m.start(),a,false);}}
    String linkAt(int offset){if(offset<0||offset>=text.getDocument().getLength())return null;Object value=text.getStyledDocument().getCharacterElement(offset).getAttributes().getAttribute("loglens-link");return value==null?null:value.toString();}
    Mark markAt(int caret){int lo=0,hi=marks.size()-1;while(lo<=hi){int mid=(lo+hi)>>>1;Mark m=marks.get(mid);if(caret<m.start)hi=mid-1;else if(caret>=m.end)lo=mid+1;else return m;}return null;} Record selected(){Mark mark=markAt(text.getCaretPosition());return mark==null?null:mark.r;}
    void toggleFold(Record record){if(record==null||!record.message.contains("\n"))return;discardReplacement();presentation=null;if(!folded.remove(record))folded.add(record);update(records,true);}
    String documentText(){try{return text.getDocument().getText(0,text.getDocument().getLength());}catch(BadLocationException error){throw new IllegalStateException(error);}}
    /** Stable occurrence identity: a record plus its rendered body/metadata offset. */
    final class SearchAnchor {
        final Record record;final Mark original;final int relative;final boolean body;final long structure=structureRevision;
        SearchAnchor(int start){original=markAt(start);record=original==null?null:original.r;body=original!=null&&start>=original.body;relative=original==null?start:start-(body?original.body:original.start);}
        int offset(){if(original==null)return structure==structureRevision?relative:-1;Mark live=markAt(original.start);if(live!=original){live=null;for(Mark mark:marks)if(mark.r==record){live=mark;break;}}return live==null?-1:(body?live.body:live.start)+relative;}
    }
    static final class SearchResult {final List<int[]> rows;final boolean capped;SearchResult(List<int[]> rows,boolean capped){this.rows=rows;this.capped=capped;}}
    SwingWorker<SearchResult,Void> searchTask;long searchTicket,searchResultRevision=-1;String asyncSearchKey="";boolean repeatSearch;int pendingFindDirection;
    void cancelAsyncSearch(){searchTicket++;if(searchTask!=null)searchTask.cancel(true);searchTask=null;repeatSearch=false;pendingFindDirection=0;}
    String searchKey(){return search.getText()+"|"+regex.isSelected()+"|"+wholeWord.isSelected()+"|"+matchCase.isSelected()+"|"+inSelection+"|"+selectionFrom+"|"+selectionTo;}
    Pattern searchPattern(){String needle=regex.isSelected()?search.getText():Pattern.quote(search.getText());return Pattern.compile(wholeWord.isSelected()?"(?<![\\p{L}\\p{N}_])"+needle+"(?![\\p{L}\\p{N}_])":needle,matchCase.isSelected()?0:Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);}
    SearchResult scanSearch(Pattern pattern,String content,boolean scope,int from,int to,java.util.function.BooleanSupplier cancelled){
        Matcher matcher=pattern.matcher(content);if(scope)matcher.region(Math.max(0,Math.min(from,content.length())),Math.max(0,Math.min(to,content.length())));List<int[]> found=new ArrayList<>();boolean capped=false;
        while(!cancelled.getAsBoolean()&&matcher.find()){if(matcher.start()==matcher.end())continue;if(found.size()==10000){capped=true;break;}found.add(new int[]{matcher.start(),matcher.end()});}return new SearchResult(found,capped);
    }
    void highlight(boolean updating){
        if(disposed)return;
        if(!updating){vertical.cancelMotion();currentSearchAnchor=null;currentMatchMissing=false;currentMatchPending=false;selectedHit=-1;searchNotice="";searchResultsValid=false;hits.clear();multiSelections.clear();paintSearchHighlights();updateSearchButtons();}
        if(search.getText().isEmpty()){cancelAsyncSearch();hits.clear();selectedHit=-1;currentSearchAnchor=null;currentMatchMissing=false;currentMatchPending=false;searchCapped=false;searchResultsValid=true;searchNotice="";matches.setText("");matches.setToolTipText("查找范围：当前已显示日志");search.setForeground(Desktop.TEXT);paintSearchHighlights();updateSearchButtons();return;}
        if(inSelection&&selectionFrom==selectionTo){searchFailure("尚未选择内容",false);return;}
        final Pattern pattern;try{pattern=searchPattern();}catch(PatternSyntaxException error){searchFailure("正则表达式无效",true);return;}
        if(text.getDocument().getLength()>=262144){asyncHighlight(updating,pattern);return;}
        cancelAsyncSearch();try{acceptSearchResult(scanSearch(pattern,documentText(),inSelection,Math.min(selectionFrom,selectionTo),Math.max(selectionFrom,selectionTo),()->false),updating,documentRevision);}catch(Exception error){searchFailure("查找失败",true);}
    }
    void searchFailure(String message,boolean invalid){cancelAsyncSearch();hits.clear();selectedHit=-1;currentSearchAnchor=null;currentMatchMissing=false;currentMatchPending=false;searchResultsValid=false;searchNotice="";matches.setText(message);matches.setToolTipText(message+"；查找范围：当前已显示日志");matches.setForeground(invalid?Desktop.RED:Desktop.MUTED);search.setForeground(invalid?Desktop.RED:Desktop.TEXT);paintSearchHighlights();updateSearchButtons();}
    void asyncHighlight(boolean updating,Pattern pattern){
        final String key=searchKey();if(updating&&searchTask!=null&&!searchTask.isDone()&&asyncSearchKey.equals(key)){repeatSearch=true;return;}
        int queued=pendingFindDirection;cancelAsyncSearch();pendingFindDirection=updating?queued:0;asyncSearchKey=key;final long ticket=searchTicket,structure=structureRevision,revision=documentRevision;final String content=documentText();final boolean scope=inSelection;final int from=Math.min(selectionFrom,selectionTo),to=Math.max(selectionFrom,selectionTo);
        if(!searchResultsValid||hits.isEmpty()){matches.setText("正在查找…");matches.setForeground(Desktop.MUTED);}else matches.setToolTipText("正在更新匹配总数；当前命中与阅读位置保持不变");
        searchTask=new SwingWorker<SearchResult,Void>(){
            protected SearchResult doInBackground(){return scanSearch(pattern,content,scope,from,to,this::isCancelled);}
            protected void done(){
                if(ticket!=searchTicket||isCancelled()||disposed)return;searchTask=null;
                if(structure!=structureRevision){searchRefresh.restart();return;}
                try{SearchResult result=get();acceptSearchResult(result,updating,revision);int steps=pendingFindDirection;pendingFindDirection=0;if(steps!=0)advanceSearch(steps);if(repeatSearch||revision!=documentRevision){repeatSearch=false;searchRefresh.restart();}}
                catch(java.util.concurrent.CancellationException ignored){}catch(Exception error){searchFailure("查找失败",true);}
            }
        };searchTask.execute();
    }
    void acceptSearchResult(SearchResult result,boolean updating,long revision){
        int wanted=updating&&currentSearchAnchor!=null?currentSearchAnchor.offset():-1;boolean hadCurrent=updating&&currentSearchAnchor!=null;
        hits=result.rows;searchCapped=result.capped;searchResultRevision=revision;searchResultsValid=true;searchNotice="";
        currentMatchPending=false;
        if(updating&&(hadCurrent||currentMatchMissing)){selectedHit=hitAt(wanted);currentMatchPending=selectedHit<0&&hadCurrent&&pending!=null;currentMatchMissing=selectedHit<0&&!currentMatchPending;if(currentMatchMissing)currentSearchAnchor=null;}
        else{selectedHit=hits.isEmpty()?-1:0;currentMatchMissing=false;}
        if(selectedHit>=0)currentSearchAnchor=new SearchAnchor(hits.get(selectedHit)[0]);
        updateSearchCount();paintSearchHighlights();updateSearchButtons();
        if(!updating&&scrollToResults&&!searchMuted&&!selectionProtected()&&selectedHit>=0&&(owner==null||owner.qa||isShowing()))revealCurrentMatch();
    }
    int hitAt(int offset){int lo=0,hi=hits.size()-1;while(lo<=hi){int mid=(lo+hi)>>>1,start=hits.get(mid)[0];if(start==offset)return mid;if(start<offset)lo=mid+1;else hi=mid-1;}return -1;}
    void updateSearchCount(){
        String total=hits.size()+(searchCapped?"+":"");String count=currentMatchPending?"正在恢复当前项 · "+total+" 处":currentMatchMissing?"当前项已移除 · "+total+" 处":hits.isEmpty()?"0 处匹配":"第 "+(selectedHit+1)+" / "+total+" 处";
        matches.setText(count+(searchNotice.isEmpty()?"":" · "+searchNotice));matches.setForeground(currentMatchPending?Desktop.MUTED:hits.isEmpty()?Desktop.RED:Desktop.TEXT);search.setForeground(currentMatchPending?Desktop.TEXT:hits.isEmpty()?Desktop.RED:Desktop.TEXT);
        matches.setToolTipText((currentMatchPending?"日志正在分批重绘，当前项恢复后继续保持原命中。 ":currentMatchMissing?"当前命中已离开显示范围或被缓存淘汰，请用上一个／下一个重新选择。 ":"")+"查找范围：当前已显示日志；"+(searchCapped?"已达到 10000 处结果上限；":"")+searchNotice);
    }
    void updateSearchButtons(){boolean any=searchResultsValid&&!hits.isEmpty();previousMatch.setEnabled(any);nextMatch.setEnabled(any);locateMatch.setEnabled(any&&selectedHit>=0);}
    void installSearchHighlighter(){
        final DefaultHighlighter.DefaultHighlightPainter passive=new DefaultHighlighter.DefaultHighlightPainter(MATCH_OTHER);
        text.setHighlighter(new DefaultHighlighter(){public void paintLayeredHighlights(Graphics g,int p0,int p1,Shape bounds,JTextComponent component,View view){
            if(!searchMuted&&searchResultsValid){int lo=0,hi=hits.size();while(lo<hi){int mid=(lo+hi)>>>1;if(hits.get(mid)[1]<=p0)lo=mid+1;else hi=mid;}
                for(int i=lo;i<hits.size();i++){int[] range=hits.get(i);if(range[0]>=p1)break;if(i!=selectedHit)passive.paintLayer(g,Math.max(p0,range[0]),Math.min(p1,range[1]),bounds,component,view);}}
            super.paintLayeredHighlights(g,p0,p1,bounds,component,view);
        }});
    }
    void paintSearchHighlights(){
        Highlighter highlighter=text.getHighlighter();for(Object tag:searchHighlightTags)highlighter.removeHighlight(tag);searchHighlightTags.clear();int length=text.getDocument().getLength();
        try{for(int[] range:multiSelections)if(range[0]>=0&&range[1]<=length)searchHighlightTags.add(highlighter.addHighlight(range[0],range[1],new DefaultHighlighter.DefaultHighlightPainter(new Color(220,233,255))));
            if(!searchMuted&&searchResultsValid&&selectedHit>=0&&selectedHit<hits.size()){int[] hit=hits.get(selectedHit);if(hit[1]<=length)searchHighlightTags.add(highlighter.addHighlight(hit[0],hit[1],new DefaultHighlighter.DefaultHighlightPainter(MATCH_CURRENT)));}}
        catch(BadLocationException ignored){}updateSearchOverview();text.repaint();
    }
    void paintCurrentMatchRow(Graphics2D g){
        if(searchMuted||!searchResultsValid||selectedHit<0||selectedHit>=hits.size())return;int[] hit=hits.get(selectedHit);
        try{Rectangle first=text.modelToView(hit[0]),last=text.modelToView(Math.max(hit[0],hit[1]-1));if(first==null||last==null)return;int height=last.y+last.height-first.y;g.setColor(new Color(255,247,234));g.fillRect(0,first.y,text.getWidth(),height);g.setColor(new Color(215,129,40));g.fillRect(scroll.getViewport().getViewPosition().x,first.y,3,height);}catch(BadLocationException ignored){}
    }
    void find(int direction){
        if(searchMuted){searchMuted=false;searchBar.setVisible(true);canvas.revalidate();canvas.repaint();}
        if(!searchResultsValid&&searchTask==null)highlight(true);if(!searchResultsValid&&searchTask!=null){pendingFindDirection+=direction;return;}
        if(owner!=null&&!search.getText().isEmpty()){owner.findHistory.remove(search.getText());owner.findHistory.add(0,search.getText());while(owner.findHistory.size()>20)owner.findHistory.remove(owner.findHistory.size()-1);}
        advanceSearch(direction);
    }
    void advanceSearch(int steps){if(!searchResultsValid||hits.isEmpty())return;int base=selectedHit>=0?selectedHit:steps>0?-1:0,next=base+steps;String notice=next<0||next>=hits.size()?"已循环":"";selectSearchHit(Math.floorMod(next,hits.size()),true,notice);}
    void selectSearchHit(int index,boolean reveal,String notice){if(!searchResultsValid||index<0||index>=hits.size())return;selectedHit=index;currentMatchMissing=false;currentMatchPending=false;currentSearchAnchor=new SearchAnchor(hits.get(index)[0]);searchNotice=notice;updateSearchCount();paintSearchHighlights();updateSearchButtons();if(reveal)revealCurrentMatch();}
    void revealCurrentMatch(){
        if(selectionDragging||!searchResultsValid||selectedHit<0||selectedHit>=hits.size())return;cancelSelectionHold();resumePendingRender();stopFollowing();horizontal.cancelMotion();viewportRevision++;final long manual=manualRevision;int[] hit=hits.get(selectedHit);boolean previous=rendering;rendering=true;try{text.setCaretPosition(hit[0]);}finally{rendering=previous;}
        scrollCurrentMatch();final SearchAnchor anchor=currentSearchAnchor;SwingUtilities.invokeLater(()->{if(!disposed&&manual==manualRevision&&anchor==currentSearchAnchor&&searchResultsValid)scrollCurrentMatch();});
    }
    void scrollCurrentMatch(){
        if(selectedHit<0||selectedHit>=hits.size())return;int[] hit=hits.get(selectedHit);
        try{JViewport viewport=scroll.getViewport();viewport.doLayout();Rectangle first=text.modelToView(hit[0]),last=text.modelToView(Math.max(hit[0],hit[1]-1));if(first==null||last==null)return;Point current=viewport.getViewPosition();Dimension extent=viewport.getExtentSize();int right=first.y==last.y?last.x+Math.max(8,text.getFontMetrics(text.getFont()).charWidth('M')):first.x+16;int width=Math.max(1,extent.width),height=Math.max(1,extent.height);int x=current.x;
            if(wrap)x=0;else if(first.x<current.x+16)x=first.x-16;else if(right>current.x+width-16)x=right-first.x>width-32?first.x-16:right-width+16;
            int y=first.y-Math.max(0,(height-Math.min(height,last.y+last.height-first.y))/2);x=Math.max(0,Math.min(x,Math.max(0,text.getWidth()-width)));y=Math.max(0,Math.min(y,Math.max(0,text.getHeight()-height)));horizontalPosition=x;viewport.setViewPosition(new Point(x,y));matchOverview.repaint();
        }catch(BadLocationException ignored){}
    }
    void updateSearchOverview(){if(canvas==null)return;boolean visible=!searchMuted&&searchResultsValid&&!hits.isEmpty();if(matchOverview.isVisible()!=visible){matchOverview.setVisible(visible);canvas.revalidate();}matchOverview.repaint();}
    /** Compact text-line distribution, independent of current viewport and document width. */
    final class MatchOverview extends JComponent {
        MatchOverview(){setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));setToolTipText("匹配位置概览 · 按文本行分布；橙色为当前项，点击跳转");addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent event){if(SwingUtilities.isLeftMouseButton(event)){int index=nearest(event.getY());if(index>=0)selectSearchHit(index,true,"");}}});addMouseMotionListener(new MouseMotionAdapter(){public void mouseMoved(MouseEvent event){int index=nearest(event.getY());if(index>=0)setToolTipText("第 "+(index+1)+" / "+hits.size()+" 处 · 文本第 "+(line(index)+1)+" 行 · 点击定位");}});}
        int line(int index){return text.getDocument().getDefaultRootElement().getElementIndex(hits.get(index)[0]);}
        int markerY(int index){int total=Math.max(1,text.getDocument().getDefaultRootElement().getElementCount()-1);return 5+(int)Math.round((getHeight()-10.0)*line(index)/total);}
        int nearest(int y){if(!searchResultsValid||hits.isEmpty()||getHeight()<10)return -1;int lo=0,hi=hits.size();while(lo<hi){int mid=(lo+hi)>>>1;if(markerY(mid)<y)lo=mid+1;else hi=mid;}int candidate=Math.min(lo,hits.size()-1);if(candidate>0&&Math.abs(markerY(candidate-1)-y)<Math.abs(markerY(candidate)-y))candidate--;return candidate;}
        protected void paintComponent(Graphics raw){Graphics2D g=(Graphics2D)raw.create();g.setColor(Desktop.PANEL);g.fillRect(0,0,getWidth(),getHeight());if(searchResultsValid){g.setColor(new Color(169,190,219));int lastY=-10;for(int i=0;i<hits.size();i++){int y=markerY(i);if(y!=lastY){g.fillRect(4,y-1,Math.max(1,getWidth()-8),2);lastY=y;}}if(selectedHit>=0&&selectedHit<hits.size()){g.setColor(new Color(219,128,34));g.fillRoundRect(1,markerY(selectedHit)-3,Math.max(1,getWidth()-2),6,3,3);}}g.dispose();}
    }
    void multiple(int action){
        if(action<0){if(!multiSelections.isEmpty())multiSelections.remove(multiSelections.size()-1);}
        else if(action==0){multiSelections.clear();for(int[] hit:hits){multiSelections.add(hit);if(multiSelections.size()==1000)break;}showSearch(false);}
        else if(multiSelections.size()<1000){if(multiSelections.isEmpty()&&text.getSelectionStart()!=text.getSelectionEnd())multiSelections.add(new int[]{text.getSelectionStart(),text.getSelectionEnd()});int after=multiSelections.isEmpty()?text.getSelectionEnd():multiSelections.get(multiSelections.size()-1)[1];int[] candidate=null;for(int pass=0;pass<2&&candidate==null;pass++)for(int[] hit:hits){if(pass==0&&hit[0]<after)continue;boolean selected=false;for(int[] range:multiSelections)if(Arrays.equals(range,hit)){selected=true;break;}if(!selected){candidate=hit;break;}}if(candidate!=null)multiSelections.add(candidate);}
        paintSearchHighlights();
    }

    void copy(){
        if(multiSelections.isEmpty()){
            String value=text.getSelectedText();
            TransferHandler transfer=text.getTransferHandler();
            if(value==null||value.isEmpty()||transfer==null)return;
            try{
                transfer.exportToClipboard(text,logClipboard.get(),TransferHandler.COPY);
            }catch(IllegalStateException|SecurityException e){
                copyFeedback.accept("复制失败，剪贴板暂不可用");
                return;
            }
            onLogCopied.accept(ToolActivity.COPY_SELECTION,value);
            return;
        }
        StringBuilder value=new StringBuilder();
        for(int[] range:multiSelections)try{
            String part=text.getDocument().getText(range[0],range[1]-range[0]);
            if(value.length()>0)value.append('\n');
            value.append(part);
        }catch(BadLocationException ignored){}
        copyText(ToolActivity.COPY_SELECTION,value.toString());
    }
    void copyCurrentMessage(){copyText(ToolActivity.COPY_BODY,messageText());}
    private void copyText(String action,String value){
        if(value.isEmpty())return;
        try{
            logClipboard.get().setContents(new StringSelection(value),null);
        }catch(IllegalStateException|SecurityException e){
            copyFeedback.accept("复制失败，剪贴板暂不可用");
            return;
        }
        onLogCopied.accept(action,value);
    }
    String fieldAtCaret(){int offset=text.getCaretPosition();for(Mark mark:marks)if(offset>=mark.start&&offset<mark.body){int pos=mark.start;List<String> fields=format.columns(mark.r,null);int index=0;if(format.date&&format.time)pos+=fields.get(index++).length();if(format.time)pos+=fields.get(index++).length();if(format.pid)pos+=fields.get(index++).length();if(format.tag){int end=pos+fields.get(index++).length();if(offset>=pos&&offset<end)return "tag";pos=end;}if(format.app){int end=pos+fields.get(index++).length();if(offset>=pos&&offset<end)return "app";}}return "";}
    String messageText(){int start=text.getSelectionStart(),end=text.getSelectionEnd();StringBuilder result=new StringBuilder();for(Mark mark:marks)if(end>start?mark.start<end&&mark.end>start:start>=mark.start&&start<mark.end){result.append(mark.r.message).append('\n');}return result.toString();}
    long stackRevision=-1,stackSourceRevision=-1;String stackRoot="";int stackSourceSize=-1;List<int[]> cachedStacks=Collections.emptyList();static final Pattern STACK_LINES=Pattern.compile("(?m)^\\s*at .+\\(("+SourceLinks.REFERENCE+")\\)\\s*$");
    List<int[]> stackLinks(){if(owner==null||owner.sourceRoot.isEmpty())return Collections.emptyList();if(stackRevision==documentRevision&&stackRoot.equals(owner.sourceRoot)&&stackSourceSize==owner.sourceIndex.size()&&stackSourceRevision==owner.sourceRevision)return cachedStacks;List<int[]> values=new ArrayList<>();for(Mark mark:stackMarks)if(!folded.contains(mark.r))for(StackRef ref:mark.stacks)if(owner.sourceExists(ref.source))values.add(new int[]{mark.body+ref.start,mark.body+ref.end});stackRevision=documentRevision;stackRoot=owner.sourceRoot;stackSourceSize=owner.sourceIndex.size();stackSourceRevision=owner.sourceRevision;cachedStacks=values;return values;}
    void stackOccurrence(int direction){List<int[]> values=stackLinks();if(values.isEmpty())return;int caret=text.getCaretPosition(),index=direction>0?0:values.size()-1;for(int i=0;i<values.size();i++){if(direction>0&&values.get(i)[0]>caret){index=i;break;}if(direction<0&&values.get(i)[0]<caret)index=i;}int[] range=values.get(index);follow=false;text.setCaretPosition(range[0]);try{text.scrollRectToVisible(text.modelToView(range[0]));rememberHorizontal();String line=text.getDocument().getText(range[0],range[1]-range[0]);Matcher m=LINKS.matcher(line);if(m.find())link.accept(m.group());}catch(Exception ignored){}interact.run();}
    class Gutter extends JComponent {Gutter(){setPreferredSize(new Dimension(36,10));addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){int offset=text.viewToModel(new Point(0,e.getY()));for(Mark mark:marks)if(offset>=mark.start&&offset<mark.end){toggleFold(mark.r);break;}}});}protected void paintComponent(Graphics g){g.setColor(Desktop.BG);g.fillRect(0,0,getWidth(),getHeight());g.setColor(Desktop.MUTED);Rectangle visible=scroll.getViewport().getViewRect();int from=text.viewToModel(new Point(0,Math.max(0,visible.y-30))),to=text.viewToModel(new Point(0,visible.y+visible.height+30));int low=0,high=marks.size();while(low<high){int mid=(low+high)>>>1;if(marks.get(mid).end<=from)low=mid+1;else high=mid;}for(int index=low;index<marks.size();index++){Mark mark=marks.get(index);if(mark.start>to)break;if(!mark.r.message.contains("\n"))continue;try{Rectangle rect=text.modelToView(mark.start);if(rect==null||rect.y<visible.y-30||rect.y>visible.y+visible.height+30)continue;int y=rect.y+7;if(folded.contains(mark.r))g.fillPolygon(new int[]{6,6,12},new int[]{y-4,y+4,y},3);else g.fillPolygon(new int[]{4,12,8},new int[]{y-2,y-2,y+3},3);}catch(Exception ignored){}}}}
}
