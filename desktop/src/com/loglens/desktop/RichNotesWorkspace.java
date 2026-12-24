package com.loglens.desktop;

import com.loglens.core.Json;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.*;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.undo.UndoManager;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Notes & Scratchpad workspace combining:
 * 1) Sublime Text-style Code / Markdown editor (line-number gutter, current-line highlight,
 *    interactive minimap, syntax highlighting for Markdown/Python/Java/JSON/Shell, clickable URLs, Ctrl+F find, Line/Col status)
 * 2) Rich-text WYSIWYG editor (bold/italic/underline/strike, headings, colors, highlights, lists, todo checkboxes, pasted screenshots)
 * 3) Clean read-only Preview (renders Markdown tables/headings/links/code or rich-text runs).
 */
final class RichNotesWorkspace extends JPanel {
    private static final String ATTR_CUSTOM_FG = "loglens.customFg";
    private static final String ATTR_CUSTOM_BG = "loglens.customBg";
    private static final String ATTR_CODE = "loglens.code";
    private static final String ATTR_IMAGE_B64 = "loglens.imageB64";
    private static final String ATTR_HEADING = "loglens.heading";
    private static final String ATTR_LINK = "loglens.link";
    private static final String ATTR_TABLE = "loglens.table";
    private static final String ATTR_CALLOUT = "loglens.callout";

    static final String[] SYNTAX_MODES = {"Markdown", "Python", "Java", "JSON", "Shell", "纯文本"};
    static final String CHROME_BOOKMARKLET = "javascript:void(location.href='loglens://notes?url='+encodeURIComponent(location.href)+'&title='+encodeURIComponent(document.title));";

    static final class Note {
        String id;
        String title;
        String syntax = "Markdown";
        String sourcePath = "";
        String webUrl = "";
        long sourceMtime = 0L;
        boolean localDirty = false;
        boolean sourceUsesCrlf = false;
        String syncedPlain = null;
        long dismissedConflictMtime = 0L;
        boolean pinned;
        long createdAt;
        long updatedAt;
        List<Map<String, Object>> runs = new ArrayList<>();
        String plainPreview = "";

        boolean isWebDoc() {
            return webUrl != null && !webUrl.trim().isEmpty();
        }

        boolean hasSourceFile() {
            return !isWebDoc() && sourcePath != null && !sourcePath.trim().isEmpty();
        }

        boolean isBinarySourceFile() {
            if (!hasSourceFile()) return false;
            String lower = sourcePath.toLowerCase(Locale.ROOT);
            return lower.endsWith(".docx") || lower.endsWith(".html") || lower.endsWith(".htm");
        }

        Note(String title) {
            this.id = UUID.randomUUID().toString();
            this.title = title == null || title.trim().isEmpty() ? "未命名笔记" : title.trim();
            this.syntax = guessSyntax(this.title);
            long now = System.currentTimeMillis();
            this.createdAt = now;
            this.updatedAt = now;
        }

        static String guessSyntax(String title) {
            String lower = title == null ? "" : title.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".py")) return "Python";
            if (lower.endsWith(".java") || lower.endsWith(".kt")) return "Java";
            if (lower.endsWith(".json") || lower.endsWith(".jsonc")) return "JSON";
            if (lower.endsWith(".sh") || lower.endsWith(".ps1") || lower.endsWith(".bat")) return "Shell";
            if (lower.endsWith(".txt") || lower.endsWith(".log")) return "纯文本";
            return "Markdown";
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("title", title);
            m.put("syntax", syntax);
            if (sourcePath != null && !sourcePath.isEmpty()) m.put("sourcePath", sourcePath);
            if (sourceMtime > 0L) m.put("sourceMtime", sourceMtime);
            if (localDirty) m.put("localDirty", true);
            if (webUrl != null && !webUrl.isEmpty()) m.put("webUrl", webUrl);
            m.put("pinned", pinned);
            m.put("createdAt", createdAt);
            m.put("updatedAt", updatedAt);
            m.put("plainPreview", plainPreview);
            m.put("runs", runs);
            return m;
        }

        @SuppressWarnings("unchecked")
        static Note fromMap(Map<?, ?> m) {
            Note n = new Note(Objects.toString(m.get("title"), "未命名笔记"));
            if (m.get("id") instanceof String && !((String) m.get("id")).isEmpty()) n.id = (String) m.get("id");
            if (m.get("syntax") instanceof String && !((String) m.get("syntax")).isEmpty()) n.syntax = (String) m.get("syntax");
            if (m.get("sourcePath") instanceof String) n.sourcePath = (String) m.get("sourcePath");
            if (m.get("sourceMtime") instanceof Number) n.sourceMtime = ((Number) m.get("sourceMtime")).longValue();
            n.localDirty = Boolean.TRUE.equals(m.get("localDirty"));
            if (m.get("webUrl") instanceof String) n.webUrl = (String) m.get("webUrl");
            n.pinned = Boolean.TRUE.equals(m.get("pinned"));
            if (m.get("updatedAt") instanceof Number) n.updatedAt = ((Number) m.get("updatedAt")).longValue();
            if (m.get("createdAt") instanceof Number) n.createdAt = ((Number) m.get("createdAt")).longValue();
            else n.createdAt = n.updatedAt;
            n.plainPreview = Objects.toString(m.get("plainPreview"), "");
            if (n.hasSourceFile() && !n.localDirty) {
                n.syncedPlain = normalizeNewlines(n.plainPreview);
            }
            if (m.get("runs") instanceof List) {
                for (Object r : (List<?>) m.get("runs")) {
                    if (r instanceof Map) n.runs.add(new LinkedHashMap<>((Map<String, Object>) r));
                }
            }
            return n;
        }
    }

    final NetworkWorkspace network;
    final Desktop owner;
    final List<Note> notes = new ArrayList<>();
    Note activeNote;
    String viewMode = "code"; // "code" (Sublime) | "edit" (Rich) | "preview" (Rendered)
    int baseFontSize = 14;
    private boolean loadingDoc;
    private boolean applyingHighlight;
    private final List<int[]> fencedCodeRanges = new ArrayList<>();

    // Left note list (collapsible modern Notion/Yuque sidebar)
    final JPanel listSidebar = new JPanel(new BorderLayout(0, 6));
    boolean sidebarVisible = true;
    final JTextField searchNotesField = new JTextField();
    final DefaultListModel<Note> noteListModel = new DefaultListModel<>();
    final JList<Note> noteList = new JList<>(noteListModel);
    final JScrollPane listScroll = new JScrollPane(noteList);
    final JButton newNoteBtn = new JButton();
    final JButton addWebDocBtn = new JButton();
    final JButton importNoteBtn = new JButton();
    final JPanel webDocPanel = new JPanel(new BorderLayout(0, 0));
    final JPanel webDocBar = new JPanel(new BorderLayout(8, 0));
    final JTextField webUrlField = new JTextField();
    final JButton webBackBtn = new JButton("←");
    final JButton webForwardBtn = new JButton("→");
    final JButton webReloadBtn = new JButton("↻");
    final JButton webSnapshotBtn = new JButton("转存本地笔记");
    final JButton webBookmarkletBtn = new JButton("一键书签");
    final JButton webOpenBrowserBtn = new JButton("浏览器打开");
    final JPanel webBrowserHost = new JPanel(new BorderLayout());
    final JLabel webFallbackLabel = new JLabel("", SwingConstants.CENTER);
    private JcefRuntime.BrowserHandle webBrowser;
    private String loadedWebUrl = "";
    final JButton pinNoteBtn = new JButton("置顶");
    final JButton delNoteBtn = new JButton("删除");
    final JButton toggleSidebarBtn = new JButton();
    final JLabel noteCountBadge = new JLabel("0 篇");

    // Top bar, segmented mode switch & inline paper header
    final JPanel topHeaderBar = new JPanel(new BorderLayout(10, 0));
    final JPanel modeSegment = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 2)) {
        @Override protected void paintComponent(Graphics raw) {
            Graphics2D g = (Graphics2D) raw.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            AppTheme.Spec theme = AppTheme.current();
            g.setColor(theme.dark ? AppTheme.blend(theme.bg, Color.BLACK, 0.25f) : new Color(0xEE, 0xF1, 0xF6));
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            g.dispose();
        }
    };
    final JTextField titleField = new JTextField();
    final JLabel docMetaLabel = new JLabel(" ");
    final JPanel docPaperHeader = new JPanel(new BorderLayout(0, 2));
    final JPanel paperSheet = new JPanel(new BorderLayout());
    final JPanel paperBackdrop = new JPanel(new GridBagLayout());
    final JToggleButton modeEditBtn = new JToggleButton("富文本");
    final JToggleButton modeCodeBtn = new JToggleButton("代码 / MD");
    final JToggleButton modePreviewBtn = new JToggleButton("纯净预览");
    final JButton outlineToggleBtn = new JButton("大纲");
    final JComboBox<String> syntaxBox = new JComboBox<>(SYNTAX_MODES);
    final JButton exportBtn = new JButton("导出");
    final JButton refreshSourceBtn = new JButton("刷新");
    final JButton saveSourceBtn = new JButton("保存回原文件");
    final JPanel externalChangeBanner = new JPanel(new BorderLayout(10, 0));
    final JLabel externalChangeLabel = new JLabel("外部文件已更新，当前笔记包含未写回的修改");
    final JButton bannerReloadBtn = new JButton("加载最新文件");
    final JButton bannerKeepBtn = new JButton("保留当前内容");
    final JLabel statusLabel = new JLabel(" ");
    final JLabel cursorLabel = new JLabel("第 1 行，第 1 列");

    // Find bar (Ctrl+F) — matches LogEditor's floating SearchSurface card
    final SearchSurface findBar = new SearchSurface();
    final JTextField findField = new JTextField(20);
    final JLabel findCountLabel = new JLabel("");
    final JButton findPrevBtn;
    final JButton findNextBtn;
    final JButton findOptionsBtn;
    final JButton findCloseBtn;
    boolean findMatchCase = false;
    boolean findWholeWord = false;
    boolean findRegex = false;
    private final List<int[]> findHits = new ArrayList<>();
    private int findHitIdx = -1;
    private final List<Object> findHighlightTags = new ArrayList<>();

    // Single-row borderless vector toolbar (DingTalk / Feishu Docs style)
    final JPanel formatBar = new JPanel(new NetworkWorkspace.WrapLayout());
    private final List<JSeparator> formatSeps = new ArrayList<>();
    final JButton menuBtn = new JButton("菜单");
    final JButton insertBtn = new JButton("插入");
    final JToggleButton formatPainterBtn = toolToggle("", "格式刷：复制选中格式并应用到下一处选区", Font.PLAIN);
    final JButton clearFormatBtn = new JButton();
    final JComboBox<String> fontFamilyBox = new JComboBox<>(new String[]{
        "默认 (微软雅黑)", "微软雅黑", "宋体", "黑体", "楷体", "仿宋", "Arial", "JetBrains Mono", "Consolas"
    });
    final JComboBox<String> blockStyleBox = new JComboBox<>(new String[]{
        "正文", "H1 标题1", "H2 标题2", "H3 标题3", "H4 标题4", "H5 标题5", "H6 标题6", "代码块", "引用块"
    });
    final JComboBox<String> fontSizeBox = new JComboBox<>(new String[]{
        "9", "10", "11", "12", "14", "15", "16", "18", "20", "22", "24", "26", "28", "36", "42", "48", "72"
    });
    final JToggleButton boldBtn = toolToggle("B", "加粗 (Ctrl+B)", Font.BOLD);
    final JToggleButton italicBtn = toolToggle("I", "斜体 (Ctrl+I)", Font.ITALIC);
    final JToggleButton underlineBtn = toolToggle("U", "下划线 (Ctrl+U)", Font.PLAIN);
    final JToggleButton strikeBtn = toolToggle("S", "删除线", Font.PLAIN);
    final JToggleButton codeBtn = toolToggle("</>", "行内代码", Font.PLAIN);
    final JButton fgColorBtn = new JButton();
    final JButton hlColorBtn = new JButton();
    final JButton bulletBtn = new JButton();
    final JButton numberedBtn = new JButton();
    final JButton todoBtn = new JButton();
    final JButton linkBtn = new JButton();
    final JButton lineSpacingBtn = new JButton();
    final JButton alignBtn = new JButton();
    final JButton outdentBtn = new JButton("减缩进");
    final JButton indentBtn = new JButton("加缩进");
    final JButton findBtn = new JButton();
    final JButton undoBtn = new JButton();
    final JButton redoBtn = new JButton();
    private Color lastFgIndicator = new Color(0xE5, 0x39, 0x35);
    private Color lastHlIndicator = new Color(0xFF, 0xF3, 0xB0);
    private final JPanel footerBar = new JPanel(new BorderLayout(12, 0));

    // Format painter & layout options
    private AttributeSet formatPainterAttrs;
    boolean showOutline = false;
    private String pageWidthMode = "standard"; // "standard" | "wide" | "full"
    final JPanel outlinePanel = new JPanel(new BorderLayout(0, 6));
    final DefaultListModel<String> outlineModel = new DefaultListModel<>();
    final JList<String> outlineList = new JList<>(outlineModel);
    final JScrollPane outlineScroll = new JScrollPane(outlineList);
    private final List<Integer> outlineOffsets = new ArrayList<>();
    private boolean syncingFontBoxes;

    // Editor surface + Floating Find Layer + Sublime Gutter + Minimap + Preview pane
    final JPanel editorCard = new JPanel(new BorderLayout());
    final JPanel editorCenterHost = new JPanel(new CardLayout());
    final JLayeredPane editorCanvas = new JLayeredPane() {
        @Override public void doLayout() {
            editorCenterHost.setBounds(0, 0, getWidth(), getHeight());
            int findW = Math.min(SearchSurface.FIND_WIDTH, Math.max(0, getWidth() - 24));
            int findH = findBar.getPreferredSize().height;
            findBar.setBounds(Math.max(8, getWidth() - 16 - findW), 10, findW, findH);
        }
    };
    final JTextPane editorPane = new JTextPane() {
        { setOpaque(false); }
        @Override public boolean getScrollableTracksViewportWidth() {
            boolean mdWrap = "code".equals(viewMode) && activeNote != null && "Markdown".equals(activeNote.syntax);
            return !"code".equals(viewMode) || mdWrap || getUI().getPreferredSize(this).width <= getParent().getWidth();
        }
        @Override protected void paintComponent(Graphics raw) {
            Graphics2D bg = (Graphics2D) raw.create();
            AppTheme.Spec theme = AppTheme.current();
            bg.setColor(getBackground() != null ? getBackground() : Desktop.BG);
            bg.fillRect(0, 0, getWidth(), getHeight());
            if ("code".equals(viewMode)) {
                // Sublime-style full-width tinted backdrop for fenced code blocks
                if (!fencedCodeRanges.isEmpty()) {
                    Color blockBg = theme.dark
                        ? AppTheme.blend(theme.bg, Color.WHITE, 0.065f)
                        : new Color(0xF3, 0xF5, 0xF9);
                    Color blockBar = theme.dark
                        ? AppTheme.blend(theme.accent, theme.bg, 0.45f)
                        : new Color(0xD0, 0xD7, 0xE2);
                    int docLen = getDocument().getLength();
                    int padL = Math.max(8, getMargin() != null ? getMargin().left - 6 : 8);
                    int padR = Math.max(8, getMargin() != null ? getMargin().right - 6 : 8);
                    int bw = Math.max(0, getWidth() - padL - padR);
                    for (int[] range : fencedCodeRanges) {
                        if (range[0] > docLen) continue;
                        int s = Math.max(0, Math.min(range[0], docLen));
                        int e = Math.max(s, Math.min(range[1], docLen));
                        try {
                            Rectangle r1 = modelToView(s);
                            Rectangle r2 = modelToView(e);
                            if (r1 != null && r2 != null && bw > 0) {
                                int y = Math.max(0, r1.y - 2);
                                int h = Math.max(r1.height, (r2.y + r2.height) - r1.y) + 4;
                                bg.setColor(blockBg);
                                bg.fillRoundRect(padL, y, bw, h, 6, 6);
                                bg.setColor(blockBar);
                                bg.fillRoundRect(padL, y, 3, h, 2, 2);
                            }
                        } catch (BadLocationException ignored) {
                        }
                    }
                }
                if (isFocusOwner()) {
                    try {
                        Rectangle r = modelToView(getCaretPosition());
                        if (r != null) {
                            Color hl = theme.rowHighlight;
                            bg.setColor(new Color(hl.getRed(), hl.getGreen(), hl.getBlue(), theme.dark ? 70 : 95));
                            bg.fillRect(0, r.y, getWidth(), r.height);
                        }
                    } catch (BadLocationException ignored) {
                    }
                }
            }
            bg.dispose();
            super.paintComponent(raw);
        }
        @Override protected void paintChildren(Graphics g) {
            super.paintChildren(g);
            paintUnpeeredEmbedded(this, g);
        }
    };
    final JScrollPane editorScroll = new JScrollPane(editorPane);
    final LineNumberGutter lineGutter = new LineNumberGutter();
    final MinimapPanel minimap = new MinimapPanel();
    final JTextPane previewPane = new JTextPane() {
        @Override protected void paintChildren(Graphics g) {
            super.paintChildren(g);
            paintUnpeeredEmbedded(this, g);
        }
    };

    private static void paintUnpeeredEmbedded(Container host, Graphics g) {
        for (Component c : host.getComponents()) {
            if (!(c instanceof JComponent) && !c.isLightweight() && c.isVisible() && c.getWidth() > 0 && c.getHeight() > 0) {
                if (c instanceof Container) {
                    for (Component inner : ((Container) c).getComponents()) {
                        if (inner.isVisible() && inner.getWidth() > 0 && inner.getHeight() > 0) {
                            Graphics ig = g.create(c.getX() + inner.getX(), c.getY() + inner.getY(), inner.getWidth(), inner.getHeight());
                            inner.paint(ig);
                            ig.dispose();
                        }
                    }
                }
            }
        }
    }
    final JScrollPane previewScroll = new JScrollPane(previewPane);
    final UndoManager undoManager = new UndoManager();
    final javax.swing.Timer saveTimer;
    final javax.swing.Timer highlightTimer;
    final javax.swing.Timer externalSyncTimer;
    private boolean syncingList;
    private boolean syncingSyntax;
    private boolean reloadingExternal;
    private boolean windowListenerInstalled;
    private String lastSyncFeedback = "";

    RichNotesWorkspace(NetworkWorkspace network) {
        super(new BorderLayout(0, 0));
        this.network = network;
        this.owner = network.owner;
        this.findCloseBtn = SearchSurface.button("close", "关闭查找 · Esc", this::closeFindBar);
        this.findPrevBtn = SearchSurface.button("previous", "上一个匹配 · Shift+Enter / Shift+F3", () -> jumpFind(-1));
        this.findNextBtn = SearchSurface.button("next", "下一个匹配 · Enter / F3", () -> jumpFind(1));
        this.findOptionsBtn = SearchSurface.button("more", "查找选项", this::showFindOptionsMenu);
        setName("tool-page-notes");
        setOpaque(true);
        putClientProperty("loglens.skipRetheme", Boolean.TRUE);

        saveTimer = new javax.swing.Timer(400, e -> {
            snapshotActiveNote();
            saveState();
        });
        saveTimer.setRepeats(false);

        highlightTimer = new javax.swing.Timer(90, e -> applySublimeSyntaxHighlighting());
        highlightTimer.setRepeats(false);

        externalSyncTimer = new javax.swing.Timer(2000, e -> {
            if (isShowing()) checkActiveExternalFileChange(false);
        });
        externalSyncTimer.setRepeats(true);

        buildLeftSidebar();
        buildRightEditor();

        JPanel frame = new JPanel(new BorderLayout(0, 0));
        frame.setOpaque(false);
        frame.add(listSidebar, BorderLayout.WEST);
        frame.add(editorCard, BorderLayout.CENTER);
        add(frame, BorderLayout.CENTER);

        loadState();
        applyTheme();
    }

    private void buildLeftSidebar() {
        listSidebar.setPreferredSize(new Dimension(234, 400));
        listSidebar.setOpaque(true);

        // Compact modern header: rounded search capsule + accent '+' button + folder import icon
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setOpaque(false);
        top.setBorder(new EmptyBorder(10, 10, 6, 10));

        SearchSurface searchCapsule = SearchSurface.filter(searchNotesField, "搜索笔记…");
        Desktop.changed(searchNotesField, this::refreshNoteList);

        JPanel quickBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        quickBtns.setOpaque(false);
        newNoteBtn.setName("notes-new-btn");
        newNoteBtn.setIcon(new NotesIcon("plus", Color.WHITE));
        newNoteBtn.setToolTipText("新建笔记");
        newNoteBtn.setFocusable(false);
        newNoteBtn.setPreferredSize(new Dimension(30, 30));
        newNoteBtn.setMargin(new Insets(0, 0, 0, 0));
        newNoteBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        newNoteBtn.addActionListener(e -> createNewNote("随手记 " + new SimpleDateFormat("MM-dd HH:mm").format(new Date()), null));

        addWebDocBtn.setName("notes-webdoc-btn");
        addWebDocBtn.setIcon(new StudioIcon("browser"));
        addWebDocBtn.setToolTipText("添加在线文档（钉钉 / 飞书 / 语雀 / Notion / 网页）");
        addWebDocBtn.setFocusable(false);
        addWebDocBtn.setPreferredSize(new Dimension(28, 30));
        addWebDocBtn.setMargin(new Insets(0, 0, 0, 0));
        addWebDocBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addWebDocBtn.addActionListener(e -> showAddWebDocDialog());

        importNoteBtn.setIcon(new NotesIcon("import"));
        importNoteBtn.setToolTipText("导入本地文档 (.docx / .html / .md / .txt / 代码)");
        importNoteBtn.setFocusable(false);
        importNoteBtn.setPreferredSize(new Dimension(28, 30));
        importNoteBtn.setMargin(new Insets(0, 0, 0, 0));
        importNoteBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        importNoteBtn.addActionListener(e -> importTextFile());

        quickBtns.add(newNoteBtn);
        quickBtns.add(addWebDocBtn);
        quickBtns.add(importNoteBtn);
        top.add(searchCapsule, BorderLayout.CENTER);
        top.add(quickBtns, BorderLayout.EAST);

        noteList.setName("notes-list");
        noteList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        noteList.setCellRenderer(new NoteCellRenderer());
        noteList.setFixedCellHeight(62);
        noteList.setBorder(new EmptyBorder(2, 6, 6, 6));
        noteList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !syncingList) {
                Note sel = noteList.getSelectedValue();
                if (sel != null && sel != activeNote) {
                    saveTimer.stop();
                    snapshotActiveNote();
                    saveState();
                    openNote(sel);
                }
            }
        });
        noteList.addMouseListener(new MouseAdapter() {
            private void maybePopup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int idx = noteList.locationToIndex(e.getPoint());
                if (idx >= 0) noteList.setSelectedIndex(idx);
                if (activeNote == null) return;
                LogActionMenu menu = new LogActionMenu();
                addMenuItem(menu, activeNote.pinned ? "取消置顶" : "置顶笔记", null, () -> togglePinActive());
                addMenuItem(menu, "导出为 Markdown…", null, () -> showExportMenu());
                menu.divider();
                JMenuItem del = new JMenuItem("删除笔记");
                del.setForeground(Desktop.RED);
                del.addActionListener(ev -> deleteActiveNote());
                menu.action(del, null);
                menu.show(noteList, e.getX(), e.getY());
            }
            @Override public void mousePressed(MouseEvent e) { maybePopup(e); }
            @Override public void mouseReleased(MouseEvent e) { maybePopup(e); }
        });

        listScroll.setBorder(BorderFactory.createEmptyBorder());
        listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        listScroll.getVerticalScrollBar().setUnitIncrement(18);
        listScroll.getViewport().setOpaque(false);
        listScroll.setOpaque(false);

        // Subtle slim ghost footer for quick Pin / Delete (no heavy boxed buttons)
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        bottom.setOpaque(false);
        bottom.setBorder(new EmptyBorder(2, 6, 4, 6));
        pinNoteBtn.setIcon(new NotesIcon("pin"));
        pinNoteBtn.setFocusable(false);
        pinNoteBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        pinNoteBtn.addActionListener(e -> togglePinActive());
        delNoteBtn.setIcon(new NotesIcon("trash"));
        delNoteBtn.setFocusable(false);
        delNoteBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        delNoteBtn.addActionListener(e -> deleteActiveNote());
        bottom.add(pinNoteBtn);
        bottom.add(delNoteBtn);

        listSidebar.add(top, BorderLayout.NORTH);
        listSidebar.add(listScroll, BorderLayout.CENTER);
        listSidebar.add(bottom, BorderLayout.SOUTH);
    }

    private void buildRightEditor() {
        editorCard.setOpaque(true);

        // Compact Top Bar: sidebar toggle + note count | segmented mode switch + outline + export
        topHeaderBar.setOpaque(true);
        topHeaderBar.setBorder(new EmptyBorder(7, 12, 7, 12));

        JPanel leftControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        leftControls.setOpaque(false);
        toggleSidebarBtn.setIcon(new NotesIcon("sidebar"));
        toggleSidebarBtn.setToolTipText("展开 / 收起左侧笔记列表");
        toggleSidebarBtn.setFocusable(false);
        toggleSidebarBtn.setPreferredSize(new Dimension(28, 28));
        toggleSidebarBtn.setMargin(new Insets(0, 0, 0, 0));
        toggleSidebarBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        toggleSidebarBtn.addActionListener(e -> {
            sidebarVisible = !sidebarVisible;
            listSidebar.setVisible(sidebarVisible);
            revalidate();
            repaint();
        });
        noteCountBadge.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        noteCountBadge.setBorder(new EmptyBorder(2, 8, 2, 8));

        refreshSourceBtn.setName("notes-refresh-source");
        refreshSourceBtn.setIcon(new NotesIcon("refresh"));
        refreshSourceBtn.setFocusable(false);
        refreshSourceBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        refreshSourceBtn.setMargin(new Insets(3, 8, 3, 8));
        refreshSourceBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        refreshSourceBtn.setVisible(false);
        refreshSourceBtn.addActionListener(e -> reloadActiveFromSource(true));

        saveSourceBtn.setName("notes-save-source");
        saveSourceBtn.setIcon(new NotesIcon("save"));
        saveSourceBtn.setFocusable(false);
        saveSourceBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        saveSourceBtn.setMargin(new Insets(3, 8, 3, 8));
        saveSourceBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        saveSourceBtn.setVisible(false);
        saveSourceBtn.addActionListener(e -> saveActiveNoteToSourceFile());

        leftControls.add(toggleSidebarBtn);
        leftControls.add(noteCountBadge);
        leftControls.add(refreshSourceBtn);
        leftControls.add(saveSourceBtn);

        modeSegment.setOpaque(false);
        modeEditBtn.setName("notes-mode-edit");
        modeCodeBtn.setName("notes-mode-code");
        modePreviewBtn.setName("notes-mode-preview");
        for (JToggleButton mb : new JToggleButton[]{modeEditBtn, modeCodeBtn, modePreviewBtn}) {
            mb.setFocusable(false);
            mb.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            mb.setMargin(new Insets(3, 10, 3, 10));
            mb.setBorderPainted(false);
            mb.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        modeEditBtn.addActionListener(e -> setViewMode("edit"));
        modeCodeBtn.addActionListener(e -> setViewMode("code"));
        modePreviewBtn.addActionListener(e -> setViewMode("preview"));
        modeSegment.add(modeEditBtn);
        modeSegment.add(modeCodeBtn);
        modeSegment.add(modePreviewBtn);

        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        rightControls.setOpaque(false);
        outlineToggleBtn.setIcon(new NotesIcon("outline"));
        outlineToggleBtn.setToolTipText("展开 / 收起文档大纲");
        outlineToggleBtn.setFocusable(false);
        outlineToggleBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        outlineToggleBtn.addActionListener(e -> toggleOutline());

        exportBtn.setIcon(new NotesIcon("export"));
        exportBtn.setToolTipText("导出或复制当前笔记");
        exportBtn.setFocusable(false);
        exportBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        exportBtn.addActionListener(e -> showExportMenu());

        rightControls.add(modeSegment);
        rightControls.add(toolbarSeparator());
        rightControls.add(outlineToggleBtn);
        rightControls.add(exportBtn);

        topHeaderBar.add(leftControls, BorderLayout.WEST);
        topHeaderBar.add(rightControls, BorderLayout.EAST);

        // Single-row borderless vector icon toolbar (DingTalk / Feishu Docs style)
        formatBar.setOpaque(true);
        NetworkWorkspace.WrapLayout wl = new NetworkWorkspace.WrapLayout();
        wl.setHgap(2);
        wl.setVgap(3);
        formatBar.setLayout(wl);
        formatBar.setBorder(new EmptyBorder(4, 10, 4, 10));

        menuBtn.setName("notes-menu-btn");
        menuBtn.setIcon(new NotesIcon("menu"));
        menuBtn.setToolTipText("菜单（格式 / 布局 / 视图 / 工具）");
        menuBtn.addActionListener(e -> showMainMenu());

        insertBtn.setName("notes-insert-btn");
        insertBtn.setIcon(new NotesIcon("insert"));
        insertBtn.setToolTipText("插入表格、图片、代码块、分割线或调试模板");
        insertBtn.addActionListener(e -> showInsertMenu());

        undoBtn.setIcon(new NotesIcon("undo"));
        undoBtn.setToolTipText("撤销 (Ctrl+Z)");
        undoBtn.addActionListener(e -> { if (undoManager.canUndo()) undoManager.undo(); });

        redoBtn.setIcon(new NotesIcon("redo"));
        redoBtn.setToolTipText("重做 (Ctrl+Y)");
        redoBtn.addActionListener(e -> { if (undoManager.canRedo()) undoManager.redo(); });

        formatPainterBtn.setName("notes-format-painter");
        formatPainterBtn.setIcon(new NotesIcon("painter"));
        formatPainterBtn.addActionListener(e -> toggleFormatPainter());

        clearFormatBtn.setName("notes-clear-format");
        clearFormatBtn.setIcon(new NotesIcon("eraser"));
        clearFormatBtn.setToolTipText("清除格式");
        clearFormatBtn.addActionListener(e -> clearFormatting());

        fontFamilyBox.setName("notes-font-family");
        fontFamilyBox.addActionListener(e -> applySelectedFontFamily());

        blockStyleBox.setName("notes-block-style");
        blockStyleBox.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        blockStyleBox.setPreferredSize(new Dimension(78, 26));
        blockStyleBox.setToolTipText("段落与标题样式 (正文 / H1~H6 / 代码块 / 引用)");
        blockStyleBox.addActionListener(e -> applyBlockStyle());

        fontSizeBox.setName("notes-font-size");
        fontSizeBox.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        fontSizeBox.setSelectedItem(String.valueOf(baseFontSize));
        fontSizeBox.setPreferredSize(new Dimension(62, 26));
        fontSizeBox.setToolTipText("字号");
        fontSizeBox.addActionListener(e -> applySelectedFontSize());

        boldBtn.setName("notes-bold-btn");
        boldBtn.addActionListener(e -> toggleCharAttr(StyleConstants.Bold));
        italicBtn.addActionListener(e -> toggleCharAttr(StyleConstants.Italic));
        underlineBtn.addActionListener(e -> toggleCharAttr(StyleConstants.Underline));
        strikeBtn.addActionListener(e -> toggleCharAttr(StyleConstants.StrikeThrough));
        codeBtn.addActionListener(e -> toggleInlineCode());

        fgColorBtn.setIcon(new NotesIcon("fg-color"));
        fgColorBtn.setToolTipText("文字颜色");
        fgColorBtn.addActionListener(e -> showColorGridPopup(fgColorBtn, false));

        hlColorBtn.setIcon(new NotesIcon("hl-color"));
        hlColorBtn.setToolTipText("背景高亮色");
        hlColorBtn.addActionListener(e -> showColorGridPopup(hlColorBtn, true));

        bulletBtn.setIcon(new NotesIcon("bullet"));
        bulletBtn.setToolTipText("无序列表（支持回车自动续项）");
        bulletBtn.addActionListener(e -> showBulletStylePopup());

        numberedBtn.setIcon(new NotesIcon("numbered"));
        numberedBtn.setToolTipText("有序列表（支持回车自动递增 1. → 2.）");
        numberedBtn.addActionListener(e -> showNumberedStylePopup());

        todoBtn.setIcon(new NotesIcon("todo"));
        todoBtn.setToolTipText("插入/切换待办勾选框");
        todoBtn.addActionListener(e -> insertPrefix("☐ "));

        linkBtn.setIcon(new NotesIcon("link"));
        linkBtn.setToolTipText("插入超链接");
        linkBtn.addActionListener(e -> insertHyperlinkDialog());

        alignBtn.setIcon(new NotesIcon("align"));
        alignBtn.setToolTipText("水平对齐");
        alignBtn.addActionListener(e -> showAlignMenu());

        lineSpacingBtn.setIcon(new NotesIcon("spacing"));
        lineSpacingBtn.setToolTipText("行距与缩进");
        lineSpacingBtn.addActionListener(e -> showLineSpacingMenu());

        outdentBtn.setToolTipText("减少缩进");
        outdentBtn.addActionListener(e -> adjustParagraphIndent(-24f));
        indentBtn.setToolTipText("增加缩进");
        indentBtn.addActionListener(e -> adjustParagraphIndent(24f));

        findBtn.setIcon(new NotesIcon("find"));
        findBtn.setToolTipText("查找与定位 (Ctrl+F)");
        findBtn.addActionListener(e -> openFindBar());

        // Assemble single-row grouped toolbar with thin vertical separators
        addFormatGroup(menuBtn, insertBtn);
        formatBar.add(toolbarSeparator());
        addFormatGroup(undoBtn, redoBtn, formatPainterBtn, clearFormatBtn);
        formatBar.add(toolbarSeparator());
        formatBar.add(blockStyleBox);
        formatBar.add(fontSizeBox);
        formatBar.add(toolbarSeparator());
        addFormatGroup(boldBtn, italicBtn, underlineBtn, strikeBtn, codeBtn, fgColorBtn, hlColorBtn);
        formatBar.add(toolbarSeparator());
        addFormatGroup(bulletBtn, numberedBtn, todoBtn, linkBtn, alignBtn, lineSpacingBtn, findBtn);

        // Inline paper document header (large H1 title + metadata strip)
        titleField.setName("notes-title-field");
        titleField.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 22));
        titleField.setBorder(new EmptyBorder(2, 0, 2, 0));
        titleField.setOpaque(false);
        titleField.putClientProperty("JTextField.placeholderText", "输入文档标题…");
        Desktop.changed(titleField, () -> {
            if (!loadingDoc && activeNote != null) {
                activeNote.title = titleField.getText().trim().isEmpty() ? "未命名笔记" : titleField.getText().trim();
                activeNote.updatedAt = System.currentTimeMillis();
                noteList.repaint();
                updateStatusBar();
                scheduleSave();
            }
        });
        docMetaLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        docPaperHeader.setOpaque(false);
        docPaperHeader.add(titleField, BorderLayout.NORTH);
        docPaperHeader.add(docMetaLabel, BorderLayout.SOUTH);

        // Floating Find Card (Ctrl+F) — matches LogEditor's SearchSurface
        findBar.setName("notes-find-bar");
        findBar.setVisible(false);
        SearchSurface.styleInput(findField, "查找笔记内容");
        findField.setToolTipText("查找内容 · Enter 下一个 · Shift+Enter 上一个 · Esc 关闭");
        Desktop.changed(findField, this::runFind);
        SearchSurface.bind(findField, JComponent.WHEN_FOCUSED, "ENTER", "notes-find-next", () -> jumpFind(1));
        SearchSurface.bind(findField, JComponent.WHEN_FOCUSED, "shift ENTER", "notes-find-prev", () -> jumpFind(-1));
        SearchSurface.bind(findField, JComponent.WHEN_FOCUSED, "F3", "notes-find-next-f3", () -> jumpFind(1));
        SearchSurface.bind(findField, JComponent.WHEN_FOCUSED, "shift F3", "notes-find-prev-f3", () -> jumpFind(-1));
        SearchSurface.bind(findField, JComponent.WHEN_FOCUSED, "ESCAPE", "notes-find-close", this::closeFindBar);
        findPrevBtn.setEnabled(false);
        findNextBtn.setEnabled(false);
        findCountLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        findBar.add(SearchSurface.queryRow(findField, findCloseBtn), BorderLayout.CENTER);
        findBar.add(SearchSurface.commands(findCountLabel, findPrevBtn, findNextBtn, findOptionsBtn), BorderLayout.SOUTH);

        externalChangeBanner.setName("notes-external-change-banner");
        externalChangeBanner.setOpaque(true);
        externalChangeBanner.setVisible(false);
        externalChangeLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        bannerReloadBtn.setName("notes-conflict-reload");
        bannerReloadBtn.setFocusable(false);
        bannerReloadBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
        bannerReloadBtn.setMargin(new Insets(3, 10, 3, 10));
        bannerReloadBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        bannerReloadBtn.addActionListener(e -> reloadActiveFromSource(true));
        bannerKeepBtn.setName("notes-conflict-keep");
        bannerKeepBtn.setFocusable(false);
        bannerKeepBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        bannerKeepBtn.setMargin(new Insets(3, 10, 3, 10));
        bannerKeepBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        bannerKeepBtn.addActionListener(e -> dismissExternalConflict());
        JPanel bannerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bannerActions.setOpaque(false);
        bannerActions.add(bannerReloadBtn);
        bannerActions.add(bannerKeepBtn);
        externalChangeBanner.add(externalChangeLabel, BorderLayout.CENTER);
        externalChangeBanner.add(bannerActions, BorderLayout.EAST);

        JPanel topStack = new JPanel();
        topStack.setLayout(new BoxLayout(topStack, BoxLayout.Y_AXIS));
        topStack.setOpaque(false);
        topStack.add(topHeaderBar);
        topStack.add(formatBar);
        topStack.add(externalChangeBanner);

        // Editor pane + Gutter + Minimap
        editorPane.setName("notes-editor-pane");
        editorPane.setMargin(new Insets(14, 28, 28, 28));
        editorPane.addCaretListener(e -> {
            syncToolbarState();
            updateCursorLabel();
            lineGutter.repaint();
            if ("code".equals(viewMode)) editorPane.repaint();
        });
        editorPane.addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                String url = linkAtPoint(editorPane, e.getPoint());
                editorPane.setCursor(url != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
                editorPane.setToolTipText(url != null ? "按住 Ctrl 点击打开链接：" + url : null);
            }
        });
        editorPane.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.isControlDown() || SwingUtilities.isLeftMouseButton(e) && !editorPane.isEditable()) {
                    String url = linkAtPoint(editorPane, e.getPoint());
                    if (url != null) { openExternalUrl(url); return; }
                }
                toggleCheckboxAtPoint(e.getPoint());
            }
            private void maybeEditorPopup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                LogActionMenu menu = new LogActionMenu();
                boolean hasSel = editorPane.getSelectionEnd() > editorPane.getSelectionStart();
                JMenuItem copyItem = new JMenuItem("复制");
                copyItem.setEnabled(hasSel);
                copyItem.addActionListener(ev -> editorPane.copy());
                menu.action(copyItem, null);
                addMenuItem(menu, "粘贴（保留原格式）", null, () -> pasteSmart());
                if ("edit".equals(viewMode)) {
                    menu.divider();
                    addMenuItem(menu, "加粗 (Ctrl+B)", null, () -> toggleCharAttr(StyleConstants.Bold));
                    addMenuItem(menu, "斜体 (Ctrl+I)", null, () -> toggleCharAttr(StyleConstants.Italic));
                    addMenuItem(menu, "下划线 (Ctrl+U)", null, () -> toggleCharAttr(StyleConstants.Underline));
                    addMenuItem(menu, "行内代码 (Ctrl+E)", null, () -> toggleInlineCode());
                    addMenuItem(menu, "荧光黄高亮", null, () -> applyColor(Color.decode("#FEF08A"), true));
                    menu.divider();
                    addMenuItem(menu, "插入 3×3 表格", null, () -> insertTable(3, 3));
                    addMenuItem(menu, "插入高亮块", null, () -> insertCallout("info", "提示：在此输入高亮说明内容"));
                }
                menu.divider();
                addMenuItem(menu, "查找文本 (Ctrl+F)", null, () -> openFindBar());
                menu.show(editorPane, e.getX(), e.getY());
            }
            @Override public void mousePressed(MouseEvent e) { maybeEditorPopup(e); }
            @Override public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) { maybeEditorPopup(e); return; }
                if (formatPainterAttrs != null && "edit".equals(viewMode) && editorPane.getSelectionEnd() > editorPane.getSelectionStart()) {
                    setSelectionOrInputAttributes(formatPainterAttrs, false);
                    formatPainterAttrs = null;
                    formatPainterBtn.setSelected(false);
                }
            }
        });
        installShortcuts();

        editorScroll.setBorder(null);
        editorScroll.setRowHeaderView(lineGutter);
        editorScroll.getVerticalScrollBar().setUnitIncrement(22);
        editorScroll.getVerticalScrollBar().addAdjustmentListener(e -> minimap.repaint());
        editorScroll.getViewport().addComponentListener(new ComponentAdapter() {
            private int lastW = -1;
            @Override public void componentResized(ComponentEvent e) {
                int w = editorScroll.getViewport().getWidth();
                if (w > 0 && w != lastW) {
                    lastW = w;
                    editorPane.revalidate();
                }
            }
        });

        // Document paper sheet wraps inline title header + editorScroll
        paperSheet.setOpaque(true);
        paperSheet.add(docPaperHeader, BorderLayout.NORTH);
        paperSheet.add(editorScroll, BorderLayout.CENTER);

        paperBackdrop.setOpaque(true);
        GridBagConstraints pbc = new GridBagConstraints();
        pbc.gridx = 0; pbc.gridy = 0; pbc.weightx = 1.0; pbc.weighty = 1.0; pbc.fill = GridBagConstraints.BOTH;
        paperBackdrop.add(paperSheet, pbc);

        JPanel codeSplit = new JPanel(new BorderLayout());
        codeSplit.setOpaque(false);
        codeSplit.add(paperBackdrop, BorderLayout.CENTER);
        codeSplit.add(minimap, BorderLayout.EAST);

        // Document Outline panel (toggled from top bar 大纲 or 菜单 -> 视图 -> 大纲)
        outlinePanel.setPreferredSize(new Dimension(200, 100));
        outlinePanel.setVisible(false);
        JLabel outlineTitle = new JLabel("文档大纲");
        outlineTitle.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        outlineTitle.setBorder(new EmptyBorder(10, 12, 6, 12));
        outlineList.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        outlineList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int idx = outlineList.getSelectedIndex();
                if (idx >= 0 && idx < outlineOffsets.size()) {
                    int off = Math.min(outlineOffsets.get(idx), editorPane.getDocument().getLength());
                    editorPane.setCaretPosition(off);
                    try {
                        Rectangle r = editorPane.modelToView(off);
                        if (r != null) editorPane.scrollRectToVisible(r);
                    } catch (BadLocationException ignored) {
                    }
                    editorPane.requestFocusInWindow();
                }
            }
        });
        outlinePanel.add(outlineTitle, BorderLayout.NORTH);
        outlineScroll.setBorder(BorderFactory.createEmptyBorder());
        outlinePanel.add(outlineScroll, BorderLayout.CENTER);

        JPanel editorBodySplit = new JPanel(new BorderLayout());
        editorBodySplit.setOpaque(false);
        editorBodySplit.add(codeSplit, BorderLayout.CENTER);
        editorBodySplit.add(outlinePanel, BorderLayout.EAST);

        // Clean read-only preview pane
        previewPane.setName("notes-preview-pane");
        previewPane.setEditable(false);
        previewPane.setMargin(new Insets(24, 42, 32, 42));
        previewPane.addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                String url = linkAtPoint(previewPane, e.getPoint());
                previewPane.setCursor(url != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
                previewPane.setToolTipText(url != null ? "点击打开链接：" + url : null);
            }
        });
        previewPane.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                String url = linkAtPoint(previewPane, e.getPoint());
                if (url != null) openExternalUrl(url);
            }
        });
        previewScroll.setBorder(null);
        previewScroll.getVerticalScrollBar().setUnitIncrement(22);

        buildWebDocPanel();
        editorCenterHost.setOpaque(false);
        editorCenterHost.add(editorBodySplit, "editor");
        editorCenterHost.add(previewScroll, "preview");
        editorCenterHost.add(webDocPanel, "webdoc");

        editorCanvas.setOpaque(false);
        editorCanvas.add(editorCenterHost, JLayeredPane.DEFAULT_LAYER);
        editorCanvas.add(findBar, JLayeredPane.MODAL_LAYER);

        // Slim clean footer
        footerBar.setOpaque(true);
        footerBar.setBorder(new EmptyBorder(5, 14, 5, 14));
        statusLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        cursorLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));

        JPanel footerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        footerRight.setOpaque(false);
        syntaxBox.setName("notes-syntax-box");
        syntaxBox.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        syntaxBox.setPreferredSize(new Dimension(104, 22));
        syntaxBox.addActionListener(e -> {
            if (!syncingSyntax && activeNote != null && syntaxBox.getSelectedItem() != null) {
                activeNote.syntax = syntaxBox.getSelectedItem().toString();
                if ("code".equals(viewMode)) applySublimeSyntaxHighlighting();
                scheduleSave();
            }
        });
        footerRight.add(cursorLabel);
        footerRight.add(syntaxBox);
        footerBar.add(statusLabel, BorderLayout.WEST);
        footerBar.add(footerRight, BorderLayout.EAST);

        editorCard.add(topStack, BorderLayout.NORTH);
        editorCard.add(editorCanvas, BorderLayout.CENTER);
        editorCard.add(footerBar, BorderLayout.SOUTH);
    }

    private void buildWebDocPanel() {
        webDocPanel.setName("notes-webdoc-panel");
        webDocPanel.setOpaque(true);

        JPanel navBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        navBtns.setOpaque(false);
        for (JButton b : new JButton[]{webBackBtn, webForwardBtn, webReloadBtn}) {
            b.setFocusable(false);
            b.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
            b.setMargin(new Insets(3, 8, 3, 8));
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            navBtns.add(b);
        }
        webBackBtn.setToolTipText("后退");
        webForwardBtn.setToolTipText("前进");
        webReloadBtn.setToolTipText("刷新在线文档");
        webBackBtn.addActionListener(e -> { if (webBrowser != null) webBrowser.goBack(); });
        webForwardBtn.addActionListener(e -> { if (webBrowser != null) webBrowser.goForward(); });
        webReloadBtn.addActionListener(e -> { if (webBrowser != null) webBrowser.reload(); });

        webUrlField.setName("notes-webdoc-url");
        webUrlField.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        webUrlField.putClientProperty("JTextField.placeholderText", "https://alidocs.dingtalk.com/...");
        webUrlField.addActionListener(e -> navigateWebUrlField());

        JPanel rightBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        rightBtns.setOpaque(false);
        for (JButton b : new JButton[]{webSnapshotBtn, webBookmarkletBtn, webOpenBrowserBtn}) {
            b.setFocusable(false);
            b.setFont(new Font("Microsoft YaHei UI", b == webSnapshotBtn ? Font.BOLD : Font.PLAIN, 12));
            b.setMargin(new Insets(3, 9, 3, 9));
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            rightBtns.add(b);
        }
        webSnapshotBtn.setName("notes-webdoc-snapshot");
        webSnapshotBtn.setToolTipText("提取当前已登录页面的正文、标题、代码块与表格，另存为可离线编辑的本地笔记");
        webSnapshotBtn.addActionListener(e -> snapshotWebDocToLocalNote());
        webBookmarkletBtn.setToolTipText("复制 Chrome 一键收藏书签，在浏览器里点一下即可把当前文档收进 LogLens");
        webBookmarkletBtn.addActionListener(e -> copyChromeBookmarklet());
        webOpenBrowserBtn.setToolTipText("在系统默认浏览器中打开此文档");
        webOpenBrowserBtn.addActionListener(e -> {
            if (activeNote != null && activeNote.isWebDoc()) openExternalUrl(activeNote.webUrl);
        });

        webDocBar.setOpaque(true);
        webDocBar.setBorder(new EmptyBorder(6, 10, 6, 10));
        webDocBar.add(navBtns, BorderLayout.WEST);
        webDocBar.add(webUrlField, BorderLayout.CENTER);
        webDocBar.add(rightBtns, BorderLayout.EAST);

        webFallbackLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        webBrowserHost.setOpaque(true);
        webBrowserHost.add(webFallbackLabel, BorderLayout.CENTER);

        webDocPanel.add(webDocBar, BorderLayout.NORTH);
        webDocPanel.add(webBrowserHost, BorderLayout.CENTER);
    }

    private void navigateWebUrlField() {
        String raw = webUrlField.getText() == null ? "" : webUrlField.getText().trim();
        String url = normalizeWebUrl(raw);
        if (url == null) {
            if (owner != null) owner.globalMessage("请输入以 http:// 或 https:// 开头的有效网址");
            return;
        }
        if (activeNote != null && activeNote.isWebDoc()) {
            activeNote.webUrl = url;
            activeNote.plainPreview = url;
            activeNote.updatedAt = System.currentTimeMillis();
            saveState();
            refreshNoteList();
        }
        loadInWebBrowser(url);
    }

    private void loadInWebBrowser(String url) {
        if (url == null || url.isEmpty()) return;
        webUrlField.setText(url);
        webUrlField.setCaretPosition(0);
        if (!JcefRuntime.isAvailable()) {
            webFallbackLabel.setText("<html><div style='text-align:center;'>在线文档链接：" + url
                + "<br/><span style='color:#64748B;'>当前环境未启用内置 JCEF 浏览器，可点击右上角「浏览器打开」查看。</span></div></html>");
            return;
        }
        if (webBrowser == null) {
            webBrowser = JcefRuntime.createBrowser(url, 900, () -> SwingUtilities.invokeLater(() -> {
                if (webBrowser == null || activeNote == null || !activeNote.isWebDoc()) return;
                String curUrl = webBrowser.getURL();
                if (curUrl != null && !curUrl.isEmpty() && !curUrl.startsWith("about:")) {
                    webUrlField.setText(curUrl);
                    webUrlField.setCaretPosition(0);
                }
            }));
            if (webBrowser != null) {
                webBrowserHost.removeAll();
                webBrowserHost.add(webBrowser.component(), BorderLayout.CENTER);
                webBrowser.setWindowVisibility(isShowing() && activeNote != null && activeNote.isWebDoc());
                webBrowserHost.revalidate();
                webBrowserHost.repaint();
                loadedWebUrl = url;
                return;
            } else {
                webFallbackLabel.setText("内置浏览器启动失败：" + JcefRuntime.lastError() + "，可点击右上角「浏览器打开」。");
                return;
            }
        }
        webBrowser.setWindowVisibility(isShowing() && activeNote != null && activeNote.isWebDoc());
        if (!url.equals(loadedWebUrl)) {
            loadedWebUrl = url;
            webBrowser.loadURL(url);
        }
    }

    static String normalizeWebUrl(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        if (!s.regionMatches(true, 0, "http://", 0, 7) && !s.regionMatches(true, 0, "https://", 0, 8)) {
            if (s.contains(".") && !s.contains(" ")) s = "https://" + s;
            else return null;
        }
        try {
            URI u = new URI(s);
            if (u.getHost() == null || u.getHost().isEmpty()) return null;
            return s;
        } catch (Exception ex) {
            return null;
        }
    }

    static String hostLabel(String url) {
        try {
            URI u = new URI(url);
            if (u.getHost() != null && !u.getHost().isEmpty()) return u.getHost();
        } catch (Exception ignored) {
        }
        return "在线文档";
    }

    Note openWebDoc(String rawUrl, String title) {
        String url = normalizeWebUrl(rawUrl);
        if (url == null) return null;
        for (Note existing : notes) {
            if (url.equalsIgnoreCase(existing.webUrl)) {
                if (title != null && !title.trim().isEmpty() && existing.title.equals(hostLabel(url))) {
                    existing.title = title.trim();
                    saveState();
                }
                openNote(existing);
                return existing;
            }
        }
        snapshotActiveNote();
        String label = (title == null || title.trim().isEmpty()) ? hostLabel(url) : title.trim();
        Note n = new Note(label);
        n.webUrl = url;
        n.plainPreview = url;
        n.syntax = "Markdown";
        long maxCreated = 0;
        for (Note existing : notes) maxCreated = Math.max(maxCreated, existing.createdAt);
        if (n.createdAt <= maxCreated) {
            n.createdAt = maxCreated + 1;
            n.updatedAt = n.createdAt;
        }
        notes.add(0, n);
        openNote(n);
        saveState();
        if (owner != null) owner.globalMessage("已添加在线文档：" + label + "（首次打开登录一次即可持久保持登录态）");
        return n;
    }

    void showAddWebDocDialog() {
        JTextField urlInput = new JTextField(38);
        urlInput.putClientProperty("JTextField.placeholderText", "粘贴钉钉 / 飞书 / 语雀 / Notion / Google Docs 链接…");
        try {
            Object clip = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (clip instanceof String && normalizeWebUrl((String) clip) != null) {
                urlInput.setText(((String) clip).trim());
            }
        } catch (Exception ignored) {
        }
        JTextField titleInput = new JTextField(38);
        titleInput.putClientProperty("JTextField.placeholderText", "可选，如：短剧池化必读（留空自动取域名）");

        JButton copyBmBtn = new JButton("复制 Chrome 一键收藏书签");
        copyBmBtn.setFocusable(false);
        JLabel bmHint = new JLabel("在 Chrome 书签栏新建书签并把网址设为复制的内容，以后看任何文档点一下就收进 LogLens。");
        bmHint.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        bmHint.setForeground(Desktop.MUTED);
        copyBmBtn.addActionListener(e -> {
            copyChromeBookmarklet();
            bmHint.setText("已复制书签代码！在 Chrome 书签栏右键「添加网页」，粘贴到“网址”栏即可。");
        });

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 4, 5, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; g.weightx = 0; form.add(new JLabel("在线文档网址"), g);
        g.gridx = 1; g.weightx = 1; form.add(urlInput, g);
        g.gridx = 0; g.gridy = 1; g.weightx = 0; form.add(new JLabel("笔记标题（可选）"), g);
        g.gridx = 1; g.weightx = 1; form.add(titleInput, g);
        g.gridx = 0; g.gridy = 2; g.gridwidth = 2;
        JLabel loginTip = new JLabel("内置浏览器共享本机持久登录目录：钉钉 / 飞书等只需登录一次，重启 LogLens 自动免登。");
        loginTip.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        loginTip.setForeground(Desktop.MUTED);
        form.add(loginTip, g);
        g.gridy = 3;
        JPanel bmRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
        bmRow.setOpaque(false);
        bmRow.add(copyBmBtn);
        form.add(bmRow, g);
        g.gridy = 4; form.add(bmHint, g);

        int res = JOptionPane.showConfirmDialog(this, form, "添加在线文档到随手笔记", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;
        Note created = openWebDoc(urlInput.getText(), titleInput.getText());
        if (created == null) {
            JOptionPane.showMessageDialog(this, "请输入有效的 http:// 或 https:// 在线文档地址。", "网址格式无效", JOptionPane.WARNING_MESSAGE);
        }
    }

    void copyChromeBookmarklet() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(CHROME_BOOKMARKLET), null);
            if (owner != null) owner.globalMessage("已复制 Chrome 一键书签脚本，添加到书签栏网址即可一键发送在线文档到 LogLens");
        } catch (Exception ignored) {
        }
    }

    void snapshotWebDocToLocalNote() {
        if (activeNote == null || !activeNote.isWebDoc()) return;
        final String baseTitle = activeNote.title;
        final String sourceUrl = activeNote.webUrl;
        if (webBrowser == null) {
            createNewNote(baseTitle + "（本地副本）", "来源链接：" + sourceUrl + "\n\n（当前无内置浏览器渲染内容，可在浏览器全选 Ctrl+C 后切到此笔记 Ctrl+V 保留表格与格式粘贴）");
            return;
        }
        if (owner != null) owner.globalMessage("正在提取在线文档内容并生成本地笔记…");
        webBrowser.getSource(html -> SwingUtilities.invokeLater(() -> {
            NoteDocImporter.ParsedDoc parsed = NoteDocImporter.parseHtml(html, baseTitle);
            if (parsed.runs.isEmpty() && webBrowser != null) {
                webBrowser.getText(txt -> SwingUtilities.invokeLater(() -> {
                    createNewNote(baseTitle + "（本地副本）", "来源：" + sourceUrl + "\n\n" + (txt == null ? "" : txt.trim()));
                }));
                return;
            }
            createRichNoteFromParsed(baseTitle + "（本地副本）", parsed, "");
            if (owner != null) owner.globalMessage("已将在线文档转存为本地离线笔记（保留标题、代码块与表格）");
        }));
    }

    Note createRichNoteFromParsed(String title, NoteDocImporter.ParsedDoc parsed, String sourcePath) {
        snapshotActiveNote();
        String finalTitle = (title == null || title.trim().isEmpty())
            ? (parsed.title.isEmpty() ? "导入文档" : parsed.title)
            : title.trim();
        String normalized = sourcePath == null ? "" : sourcePath;
        long mtime = safeFileMtime(normalized);
        if (!normalized.isEmpty()) {
            for (Note existing : notes) {
                if (normalized.equalsIgnoreCase(existing.sourcePath)) {
                    existing.title = finalTitle;
                    existing.runs = new ArrayList<>(parsed.runs);
                    existing.plainPreview = parsed.plainPreview;
                    existing.sourceMtime = mtime;
                    existing.syncedPlain = normalizeNewlines(parsed.plainPreview);
                    existing.localDirty = false;
                    existing.dismissedConflictMtime = 0L;
                    existing.updatedAt = System.currentTimeMillis();
                    viewMode = "edit";
                    syncChromeForViewMode();
                    openNote(existing);
                    saveState();
                    return existing;
                }
            }
        }
        Note n = new Note(finalTitle);
        n.sourcePath = normalized;
        n.sourceMtime = mtime;
        n.syncedPlain = normalizeNewlines(parsed.plainPreview);
        n.localDirty = false;
        n.syntax = "Markdown";
        n.runs = new ArrayList<>(parsed.runs);
        n.plainPreview = parsed.plainPreview;
        long maxCreated = 0;
        for (Note existing : notes) maxCreated = Math.max(maxCreated, existing.createdAt);
        if (n.createdAt <= maxCreated) {
            n.createdAt = maxCreated + 1;
            n.updatedAt = n.createdAt;
        }
        notes.add(0, n);
        viewMode = "edit";
        syncChromeForViewMode();
        openNote(n);
        saveState();
        return n;
    }

    Note openExternalDocument(Path file) throws java.io.IOException {
        if (file == null || !Files.isRegularFile(file)) throw new java.io.IOException("文件不存在");
        String name = file.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        String normalized = file.toAbsolutePath().normalize().toString();
        if (lower.endsWith(".docx")) {
            NoteDocImporter.ParsedDoc parsed = NoteDocImporter.parseDocx(file);
            return createRichNoteFromParsed(parsed.title.isEmpty() ? name : parsed.title, parsed, normalized);
        }
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            String raw = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            NoteDocImporter.ParsedDoc parsed = NoteDocImporter.parseHtml(raw, name.replaceFirst("(?i)\\.html?$", ""));
            return createRichNoteFromParsed(parsed.title.isEmpty() ? name : parsed.title, parsed, normalized);
        }
        String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        if (content.startsWith("\ufeff")) content = content.substring(1);
        return openExternalFile(file, content);
    }

    private JSeparator toolbarSeparator() {
        JSeparator sep = new JSeparator(SwingConstants.VERTICAL);
        sep.setPreferredSize(new Dimension(2, 16));
        formatSeps.add(sep);
        return sep;
    }

    private void addFormatGroup(AbstractButton... buttons) {
        for (AbstractButton b : buttons) {
            b.setFocusable(false);
            b.setBorderPainted(false);
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            boolean iconOnly = b.getText() == null || b.getText().isEmpty();
            if (iconOnly) {
                b.setPreferredSize(new Dimension(26, 26));
                b.setMargin(new Insets(0, 0, 0, 0));
            } else if (b == boldBtn || b == italicBtn || b == underlineBtn || b == strikeBtn) {
                b.setPreferredSize(new Dimension(26, 26));
                b.setMargin(new Insets(0, 0, 0, 0));
                if (b == italicBtn) b.setFont(new Font("Georgia", Font.ITALIC, 14));
                else b.setFont(new Font("Microsoft YaHei UI", b == boldBtn ? Font.BOLD : Font.PLAIN, 13));
            } else if (b == codeBtn) {
                b.setPreferredSize(new Dimension(32, 26));
                b.setMargin(new Insets(0, 1, 0, 1));
                b.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
            } else {
                b.setMargin(new Insets(2, 5, 2, 6));
                b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            }
            formatBar.add(b);
        }
    }

    private void installShortcuts() {
        InputMap im = editorPane.getInputMap(JComponent.WHEN_FOCUSED);
        ActionMap am = editorPane.getActionMap();
        im.put(KeyStroke.getKeyStroke("control F"), "notes-find");
        am.put("notes-find", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { openFindBar(); }
        });
        im.put(KeyStroke.getKeyStroke("F3"), "notes-find-next-key");
        am.put("notes-find-next-key", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if (findBar.isVisible()) jumpFind(1); }
        });
        im.put(KeyStroke.getKeyStroke("shift F3"), "notes-find-prev-key");
        am.put("notes-find-prev-key", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if (findBar.isVisible()) jumpFind(-1); }
        });
        previewPane.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("control F"), "notes-preview-find");
        previewPane.getActionMap().put("notes-preview-find", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { openFindBar(); }
        });
        im.put(KeyStroke.getKeyStroke("control B"), "rich-bold");
        am.put("rich-bold", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if ("edit".equals(viewMode)) toggleCharAttr(StyleConstants.Bold); }
        });
        im.put(KeyStroke.getKeyStroke("control I"), "rich-italic");
        am.put("rich-italic", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if ("edit".equals(viewMode)) toggleCharAttr(StyleConstants.Italic); }
        });
        im.put(KeyStroke.getKeyStroke("control U"), "rich-underline");
        am.put("rich-underline", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if ("edit".equals(viewMode)) toggleCharAttr(StyleConstants.Underline); }
        });
        im.put(KeyStroke.getKeyStroke("control E"), "rich-code");
        am.put("rich-code", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if ("edit".equals(viewMode)) toggleInlineCode(); }
        });
        KeyStroke saveKey = KeyStroke.getKeyStroke("control S");
        KeyStroke saveKeyMac = KeyStroke.getKeyStroke("meta S");
        KeyStroke refreshKey = KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0);
        Action saveAction = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (activeNote != null && activeNote.hasSourceFile()) {
                    saveActiveNoteToSourceFile();
                } else {
                    snapshotActiveNote();
                    saveState();
                    showSyncFeedback("已保存随手笔记");
                }
            }
        };
        Action refreshAction = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (activeNote != null && activeNote.hasSourceFile()) reloadActiveFromSource(true);
            }
        };
        im.put(saveKey, "notes-save-source");
        im.put(saveKeyMac, "notes-save-source");
        am.put("notes-save-source", saveAction);
        im.put(refreshKey, "notes-refresh-source");
        am.put("notes-refresh-source", refreshAction);
        previewPane.getInputMap(JComponent.WHEN_FOCUSED).put(refreshKey, "notes-refresh-source");
        previewPane.getActionMap().put("notes-refresh-source", refreshAction);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(saveKey, "notes-save-source");
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(saveKeyMac, "notes-save-source");
        getActionMap().put("notes-save-source", saveAction);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(refreshKey, "notes-refresh-source");
        getActionMap().put("notes-refresh-source", refreshAction);
        im.put(KeyStroke.getKeyStroke("control Z"), "rich-undo");
        am.put("rich-undo", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if (undoManager.canUndo()) undoManager.undo(); }
        });
        im.put(KeyStroke.getKeyStroke("control Y"), "rich-redo");
        am.put("rich-redo", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if (undoManager.canRedo()) undoManager.redo(); }
        });
        im.put(KeyStroke.getKeyStroke("control V"), "rich-paste");
        am.put("rich-paste", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { pasteSmart(); }
        });
        im.put(KeyStroke.getKeyStroke("ENTER"), "notes-smart-enter");
        am.put("notes-smart-enter", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { handleSmartEnter(); }
        });
    }

    private static final String[] BULLET_PREFIXES = {
        "• ", "❖ ", "▪ ", "➔ ", "★ ", "➤ ", "🔥 ", "📌 ", "✨ ", "- [ ] ", "- [x] ", "- [X] ", "☐ ", "☑ ", "- ", "* ", "+ "
    };
    private static final Pattern ORD_DOT = Pattern.compile("^(\\s*)(0*)(\\d+)\\.\\s(.*)$");
    private static final Pattern ORD_PAREN = Pattern.compile("^(\\s*)(0*)(\\d+)\\)\\s(.*)$");
    private static final Pattern ORD_ALPHA = Pattern.compile("^(\\s*)([A-Za-z])\\.\\s(.*)$");
    private static final Pattern ORD_ROMAN = Pattern.compile("^(\\s*)(I|II|III|IV|V|VI|VII|VIII|IX|X|XI|XII|XIII|XIV|XV|XVI|XVII|XVIII|XIX|XX)\\.\\s(.*)$");
    private static final Pattern ORD_CN_DOT = Pattern.compile("^(\\s*)([一二三四五六七八九十]+)\\.\\s(.*)$");
    private static final Pattern ORD_CN_PAREN = Pattern.compile("^(\\s*)\\(([一二三四五六七八九十]+)\\)\\s(.*)$");
    private static final String[] ROMAN_SEQ = {
        "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X",
        "XI", "XII", "XIII", "XIV", "XV", "XVI", "XVII", "XVIII", "XIX", "XX"
    };
    private static final String[] CN_DIGITS = {"", "一", "二", "三", "四", "五", "六", "七", "八", "九"};

    private static int parseChineseNum(String s) {
        if (s == null || s.isEmpty()) return -1;
        if ("十".equals(s)) return 10;
        int ten = s.indexOf('十');
        if (ten < 0) {
            for (int i = 1; i <= 9; i++) if (CN_DIGITS[i].equals(s)) return i;
            return -1;
        }
        int tens = ten == 0 ? 1 : parseChineseNum(s.substring(0, ten));
        int ones = ten == s.length() - 1 ? 0 : parseChineseNum(s.substring(ten + 1));
        if (tens < 1 || tens > 9 || ones < 0 || ones > 9) return -1;
        return tens * 10 + ones;
    }

    private static String toChineseNum(int n) {
        if (n <= 0 || n >= 100) return Integer.toString(n);
        if (n < 10) return CN_DIGITS[n];
        int tens = n / 10, ones = n % 10;
        return (tens == 1 ? "十" : CN_DIGITS[tens] + "十") + (ones == 0 ? "" : CN_DIGITS[ones]);
    }

    /**
     * Parses a line for any unordered/task/ordered list prefix.
     * Returns [matchedPrefix, nextLinePrefix, bodyAfterPrefix], or null if not a list line.
     */
    static String[] parseListContinuation(String line) {
        if (line == null || line.isEmpty()) return null;
        int ws = 0;
        while (ws < line.length() && (line.charAt(ws) == ' ' || line.charAt(ws) == '\t')) ws++;
        String indent = line.substring(0, ws);
        String tail = line.substring(ws);
        for (String bp : BULLET_PREFIXES) {
            if (tail.startsWith(bp)) {
                String nextMarker = ("☑ ".equals(bp)) ? "☐ "
                    : ("- [x] ".equals(bp) || "- [X] ".equals(bp)) ? "- [ ] " : bp;
                return new String[]{indent + bp, indent + nextMarker, tail.substring(bp.length())};
            }
        }
        Matcher m;
        if ((m = ORD_DOT.matcher(line)).matches()) {
            String zeros = m.group(2), digits = m.group(3);
            int next = Integer.parseInt(zeros + digits) + 1;
            int width = zeros.isEmpty() ? 0 : (zeros.length() + digits.length());
            String num = width > 0 ? String.format(Locale.ROOT, "%0" + width + "d", next) : Integer.toString(next);
            String fullPrefix = m.group(1) + zeros + digits + ". ";
            return new String[]{fullPrefix, m.group(1) + num + ". ", m.group(4)};
        }
        if ((m = ORD_PAREN.matcher(line)).matches()) {
            String zeros = m.group(2), digits = m.group(3);
            int next = Integer.parseInt(zeros + digits) + 1;
            int width = zeros.isEmpty() ? 0 : (zeros.length() + digits.length());
            String num = width > 0 ? String.format(Locale.ROOT, "%0" + width + "d", next) : Integer.toString(next);
            String fullPrefix = m.group(1) + zeros + digits + ") ";
            return new String[]{fullPrefix, m.group(1) + num + ") ", m.group(4)};
        }
        if ((m = ORD_ROMAN.matcher(line)).matches()) {
            String cur = m.group(2);
            for (int i = 0; i < ROMAN_SEQ.length; i++) {
                if (ROMAN_SEQ[i].equals(cur)) {
                    String next = i + 1 < ROMAN_SEQ.length ? ROMAN_SEQ[i + 1] : Integer.toString(i + 2);
                    return new String[]{m.group(1) + cur + ". ", m.group(1) + next + ". ", m.group(3)};
                }
            }
        }
        if ((m = ORD_ALPHA.matcher(line)).matches()) {
            char ch = m.group(2).charAt(0);
            char next = (ch == 'Z') ? 'A' : (ch == 'z') ? 'a' : (char) (ch + 1);
            return new String[]{m.group(1) + ch + ". ", m.group(1) + next + ". ", m.group(3)};
        }
        if ((m = ORD_CN_DOT.matcher(line)).matches()) {
            int n = parseChineseNum(m.group(2));
            if (n > 0) {
                return new String[]{m.group(1) + m.group(2) + ". ", m.group(1) + toChineseNum(n + 1) + ". ", m.group(3)};
            }
        }
        if ((m = ORD_CN_PAREN.matcher(line)).matches()) {
            int n = parseChineseNum(m.group(2));
            if (n > 0) {
                return new String[]{m.group(1) + "(" + m.group(2) + ") ", m.group(1) + "(" + toChineseNum(n + 1) + ") ", m.group(3)};
            }
        }
        return null;
    }

    void handleSmartEnter() {
        if (!editorPane.isEditable()) return;
        StyledDocument doc = editorPane.getStyledDocument();
        try {
            int selStart = editorPane.getSelectionStart();
            int selEnd = editorPane.getSelectionEnd();
            if (selEnd > selStart) {
                doc.remove(selStart, selEnd - selStart);
            }
            int caret = editorPane.getCaretPosition();
            Element para = doc.getParagraphElement(caret);
            int lineStart = para.getStartOffset();
            int lineEnd = Math.min(doc.getLength(), para.getEndOffset());
            String rawLine = doc.getText(lineStart, Math.max(0, lineEnd - lineStart));
            if (rawLine.endsWith("\n")) rawLine = rawLine.substring(0, rawLine.length() - 1);

            String[] parsed = parseListContinuation(rawLine);
            if (parsed != null) {
                String prefix = parsed[0];
                String nextPrefix = parsed[1];
                String body = parsed[2];
                // Caret is before/inside the prefix itself -> normal newline
                if (caret < lineStart + prefix.length()) {
                    doc.insertString(caret, "\n", defaultCharAttrs());
                    return;
                }
                // Empty list item (user pressed Enter on "2. " or "• ") -> exit list cleanly
                if (body.trim().isEmpty()) {
                    doc.remove(lineStart, Math.min(prefix.length(), doc.getLength() - lineStart));
                    editorPane.setCaretPosition(lineStart);
                    return;
                }
                // Continue list with next marker
                doc.insertString(caret, "\n" + nextPrefix, defaultCharAttrs());
                return;
            }
            // Non-list line: preserve leading indentation in code mode, plain newline in edit mode
            String indent = "";
            if ("code".equals(viewMode)) {
                int ws = 0;
                while (ws < rawLine.length() && (rawLine.charAt(ws) == ' ' || rawLine.charAt(ws) == '\t')) ws++;
                indent = rawLine.substring(0, Math.min(ws, Math.max(0, caret - lineStart)));
            }
            doc.insertString(caret, "\n" + indent, defaultCharAttrs());
        } catch (BadLocationException ignored) {
        }
    }

    private JTextPane activeFindTarget() {
        return "preview".equals(viewMode) ? previewPane : editorPane;
    }

    void openFindBar() {
        JTextPane target = activeFindTarget();
        String sel = target.getSelectedText();
        if (sel != null && !sel.isEmpty() && !sel.contains("\n") && sel.length() <= 80) {
            findField.setText(sel);
        }
        findBar.setVisible(true);
        editorCanvas.revalidate();
        editorCanvas.repaint();
        findField.requestFocusInWindow();
        findField.selectAll();
        runFind();
    }

    void closeFindBar() {
        findBar.setVisible(false);
        findHits.clear();
        findHitIdx = -1;
        clearFindHighlights();
        findPrevBtn.setEnabled(false);
        findNextBtn.setEnabled(false);
        findCountLabel.setText("");
        editorCanvas.revalidate();
        editorCanvas.repaint();
        activeFindTarget().requestFocusInWindow();
    }

    private void clearFindHighlights() {
        for (JTextPane pane : new JTextPane[]{editorPane, previewPane}) {
            Highlighter hl = pane.getHighlighter();
            for (Object tag : findHighlightTags) {
                try { hl.removeHighlight(tag); } catch (Exception ignored) {}
            }
        }
        findHighlightTags.clear();
    }

    private void showFindOptionsMenu() {
        LogActionMenu menu = new LogActionMenu();
        addMenuCheck(menu, "区分大小写", findMatchCase, () -> { findMatchCase = !findMatchCase; runFind(); });
        addMenuCheck(menu, "全词匹配", findWholeWord, () -> { findWholeWord = !findWholeWord; runFind(); });
        addMenuCheck(menu, "正则表达式", findRegex, () -> { findRegex = !findRegex; runFind(); });
        menu.divider();
        addMenuItem(menu, "清空查找内容", null, () -> { findField.setText(""); findField.requestFocusInWindow(); });
        menu.showFrom(findOptionsBtn, true);
    }

    void runFind() {
        findHits.clear();
        findHitIdx = -1;
        clearFindHighlights();
        findCountLabel.setForeground(Desktop.MUTED);
        String needle = findField.getText();
        if (needle == null || needle.isEmpty()) {
            findCountLabel.setText("");
            findPrevBtn.setEnabled(false);
            findNextBtn.setEnabled(false);
            return;
        }
        JTextPane target = activeFindTarget();
        try {
            String content = target.getDocument().getText(0, target.getDocument().getLength());
            int flags = findMatchCase ? 0 : (Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            String expr = findRegex ? needle : Pattern.quote(needle);
            if (findWholeWord) expr = "\\b" + expr + "\\b";
            Pattern pattern = Pattern.compile(expr, flags);
            Matcher m = pattern.matcher(content);
            while (m.find()) {
                if (m.end() > m.start()) {
                    findHits.add(new int[]{m.start(), m.end()});
                    if (findHits.size() >= 2000) break;
                } else {
                    if (m.end() >= content.length()) break;
                }
            }
            if (!findHits.isEmpty()) {
                findHitIdx = 0;
                paintFindHighlights(target);
                revealCurrentFindHit(target, false);
            } else {
                findCountLabel.setText("0 / 0");
            }
            boolean hasHits = !findHits.isEmpty();
            findPrevBtn.setEnabled(hasHits);
            findNextBtn.setEnabled(hasHits);
        } catch (java.util.regex.PatternSyntaxException ex) {
            findCountLabel.setForeground(Desktop.RED);
            findCountLabel.setText("正则无效");
            findPrevBtn.setEnabled(false);
            findNextBtn.setEnabled(false);
        } catch (BadLocationException ignored) {
        }
    }

    private void paintFindHighlights(JTextPane target) {
        clearFindHighlights();
        AppTheme.Spec theme = AppTheme.current();
        Color otherCol = theme.dark ? theme.matchOther : LogEditor.MATCH_OTHER;
        Color curCol = theme.dark ? theme.matchCurrent : LogEditor.MATCH_CURRENT;
        Highlighter hl = target.getHighlighter();
        Highlighter.HighlightPainter otherPainter = new DefaultHighlighter.DefaultHighlightPainter(otherCol);
        Highlighter.HighlightPainter curPainter = new DefaultHighlighter.DefaultHighlightPainter(curCol);
        for (int i = 0; i < findHits.size(); i++) {
            int[] r = findHits.get(i);
            try {
                Object tag = hl.addHighlight(r[0], r[1], i == findHitIdx ? curPainter : otherPainter);
                findHighlightTags.add(tag);
            } catch (BadLocationException ignored) {
            }
        }
    }

    void jumpFind(int delta) {
        if (findHits.isEmpty()) return;
        findHitIdx = Math.floorMod(findHitIdx + delta, findHits.size());
        JTextPane target = activeFindTarget();
        paintFindHighlights(target);
        revealCurrentFindHit(target, true);
    }

    private void revealCurrentFindHit(JTextPane target, boolean focusSelection) {
        int[] r = findHits.get(findHitIdx);
        findCountLabel.setForeground(Desktop.MUTED);
        findCountLabel.setText((findHitIdx + 1) + " / " + findHits.size());
        if (focusSelection) {
            target.select(r[0], r[1]);
        }
        try {
            Rectangle rect = target.modelToView(r[0]);
            if (rect != null) target.scrollRectToVisible(rect);
        } catch (BadLocationException ignored) {
        }
    }

    private void pasteSmart() {
        try {
            Transferable t = Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
            if (pasteTransferable(t)) return;
        } catch (Exception ignored) {
        }
        editorPane.paste();
    }

    /**
     * Pastes clipboard content while preserving original formatting:
     * - Images in rich edit mode
     * - HTML rich formatting (bold, italic, underline, strike, headings, colors, code, links, lists) in rich edit mode
     * - Exact plain-text whitespace/indentation/newlines in all modes without inheriting stray styles.
     */
    boolean pasteTransferable(Transferable t) {
        if (t == null || "preview".equals(viewMode)) return false;
        try {
            if (!"code".equals(viewMode) && t.isDataFlavorSupported(DataFlavor.imageFlavor)) {
                Image img = (Image) t.getTransferData(DataFlavor.imageFlavor);
                if (img != null) {
                    insertBufferedImage(toBufferedImage(img));
                    return true;
                }
            }
            if (!"code".equals(viewMode)) {
                DataFlavor htmlFlavor = findHtmlFlavor(t);
                if (htmlFlavor != null) {
                    Object raw = t.getTransferData(htmlFlavor);
                    String html = raw instanceof String ? (String) raw : null;
                    if (html != null && !html.trim().isEmpty()) {
                        if (pasteHtmlPreservingFormat(html)) return true;
                    }
                }
            }
            if (t.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                String text = (String) t.getTransferData(DataFlavor.stringFlavor);
                if (text != null) {
                    StyledDocument doc = editorPane.getStyledDocument();
                    int start = editorPane.getSelectionStart();
                    int end = editorPane.getSelectionEnd();
                    if (end > start) doc.remove(start, end - start);
                    doc.insertString(start, text.replace("\r\n", "\n"), defaultCharAttrs());
                    editorPane.setCaretPosition(Math.min(doc.getLength(), start + text.replace("\r\n", "\n").length()));
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static DataFlavor findHtmlFlavor(Transferable t) {
        for (DataFlavor f : t.getTransferDataFlavors()) {
            if ("text".equalsIgnoreCase(f.getPrimaryType())
                && "html".equalsIgnoreCase(f.getSubType())
                && String.class.equals(f.getRepresentationClass())) {
                return f;
            }
        }
        return null;
    }

    private boolean pasteHtmlPreservingFormat(String rawHtml) {
        try {
            NoteDocImporter.ParsedDoc parsed = NoteDocImporter.parseHtml(rawHtml, "");
            if (parsed.runs.isEmpty()) return false;
            StyledDocument target = editorPane.getStyledDocument();
            int insertPos = editorPane.getSelectionStart();
            int selEnd = editorPane.getSelectionEnd();
            if (selEnd > insertPos) target.remove(insertPos, selEnd - insertPos);

            boolean rich = !"code".equals(viewMode);
            int cursor = insertParsedRuns(target, insertPos, parsed.runs, rich);
            editorPane.setCaretPosition(Math.min(target.getLength(), cursor));
            if (rich) {
                editorPane.revalidate();
                editorPane.repaint();
            }
            return cursor > insertPos;
        } catch (Exception ignored) {
            return false;
        }
    }

    private int insertParsedRuns(StyledDocument target, int insertPos, List<Map<String, Object>> runs, boolean richMode) throws BadLocationException {
        int cursor = insertPos;
        AppTheme.Spec theme = AppTheme.current();
        for (Map<String, Object> run : runs) {
            if (richMode && run.get("table") != null) {
                List<List<String>> rows = parseTableRows(run.get("table"));
                if (rows != null && !rows.isEmpty()) {
                    if (cursor > 0 && !"\n".equals(target.getText(cursor - 1, 1))) {
                        target.insertString(cursor, "\n", defaultCharAttrs());
                        cursor++;
                    }
                    RichTableBlock tb = new RichTableBlock(rows, true);
                    SimpleAttributeSet ta = new SimpleAttributeSet();
                    StyleConstants.setComponent(ta, tb);
                    ta.addAttribute(ATTR_TABLE, tb);
                    target.insertString(cursor, " ", ta);
                    cursor++;
                    continue;
                }
            } else if (!richMode && run.get("table") != null) {
                List<List<String>> rows = parseTableRows(run.get("table"));
                if (rows != null && !rows.isEmpty()) {
                    RichTableBlock tmp = new RichTableBlock(rows, false);
                    String md = "\n" + tmp.toMarkdown() + "\n";
                    target.insertString(cursor, md, defaultCharAttrs());
                    cursor += md.length();
                    continue;
                }
            }
            String text = Objects.toString(run.get("t"), "");
            if (text.isEmpty()) continue;
            SimpleAttributeSet attrs = defaultCharAttrs();
            if (richMode) {
                if (Boolean.TRUE.equals(run.get("b"))) StyleConstants.setBold(attrs, true);
                if (Boolean.TRUE.equals(run.get("i"))) StyleConstants.setItalic(attrs, true);
                if (Boolean.TRUE.equals(run.get("u"))) StyleConstants.setUnderline(attrs, true);
                if (Boolean.TRUE.equals(run.get("s"))) StyleConstants.setStrikeThrough(attrs, true);
                if (Boolean.TRUE.equals(run.get("code"))) {
                    attrs.addAttribute(ATTR_CODE, true);
                    StyleConstants.setFontFamily(attrs, "JetBrains Mono");
                    StyleConstants.setForeground(attrs, inlineCodeFg(theme));
                    StyleConstants.setBackground(attrs, inlineCodeBg(theme));
                }
                if (run.get("h") instanceof Number) {
                    int h = ((Number) run.get("h")).intValue();
                    attrs.addAttribute(ATTR_HEADING, h);
                    StyleConstants.setBold(attrs, true);
                    StyleConstants.setFontSize(attrs, h == 1 ? baseFontSize + 9 : h == 2 ? baseFontSize + 5 : baseFontSize + 2);
                }
                if (run.get("lnk") instanceof String && !((String) run.get("lnk")).isEmpty()) {
                    attrs.addAttribute(ATTR_LINK, run.get("lnk").toString());
                    StyleConstants.setForeground(attrs, theme.syntaxLink);
                    StyleConstants.setUnderline(attrs, true);
                }
            }
            target.insertString(cursor, text, attrs);
            cursor += text.length();
        }
        return cursor;
    }

    private static void collectHtmlLeaves(Element el, List<Element> out) {
        if (el.isLeaf()) {
            out.add(el);
        } else {
            for (int i = 0; i < el.getElementCount(); i++) collectHtmlLeaves(el.getElement(i), out);
        }
    }

    private static boolean hasAncestorTag(Element el, HTML.Tag... tags) {
        for (Element cur = el; cur != null; cur = cur.getParentElement()) {
            Object name = cur.getAttributes().getAttribute(StyleConstants.NameAttribute);
            for (HTML.Tag t : tags) if (t.equals(name)) return true;
        }
        return false;
    }

    private static int headingLevel(Element el) {
        for (Element cur = el; cur != null; cur = cur.getParentElement()) {
            Object name = cur.getAttributes().getAttribute(StyleConstants.NameAttribute);
            if (HTML.Tag.H1.equals(name)) return 1;
            if (HTML.Tag.H2.equals(name)) return 2;
            if (HTML.Tag.H3.equals(name) || HTML.Tag.H4.equals(name)) return 3;
        }
        return 0;
    }

    private static boolean isNeutralBlackOrWhite(Color c) {
        int r = c.getRed(), g = c.getGreen(), b = c.getBlue();
        boolean dark = r < 45 && g < 45 && b < 45;
        boolean white = r > 235 && g > 235 && b > 235;
        return dark || white;
    }

    private void syncChromeForViewMode() {
        boolean isCode = "code".equals(viewMode);
        boolean isEdit = "edit".equals(viewMode);
        boolean isPreview = "preview".equals(viewMode);

        modeCodeBtn.setSelected(isCode);
        modeEditBtn.setSelected(isEdit);
        modePreviewBtn.setSelected(isPreview);
        styleModeButton(modeCodeBtn, isCode);
        styleModeButton(modeEditBtn, isEdit);
        styleModeButton(modePreviewBtn, isPreview);

        boolean web = activeNote != null && activeNote.isWebDoc();
        formatBar.setVisible(isEdit && !web);
        syntaxBox.setVisible(isCode && !web);
        titleField.setEditable(!isPreview);
        editorPane.setEditable(!isPreview);
        editorPane.getCaret().setVisible(!isPreview);
        editorScroll.setRowHeaderView(isCode ? lineGutter : null);
        minimap.setVisible(isCode);
        updatePaperLayout();
    }

    void setViewMode(String mode) {
        if (!"code".equals(mode) && !"edit".equals(mode) && !"preview".equals(mode)) mode = "code";
        String prev = this.viewMode;
        if (!"preview".equals(prev) && !loadingDoc && activeNote != null) {
            snapshotActiveNote();
        }
        this.viewMode = mode;
        boolean isCode = "code".equals(mode);
        boolean isPreview = "preview".equals(mode);
        syncChromeForViewMode();

        CardLayout cl = (CardLayout) editorCenterHost.getLayout();
        if (activeNote != null && activeNote.isWebDoc()) {
            cl.show(editorCenterHost, "webdoc");
        } else if (isPreview) {
            renderPreviewDocument();
            cl.show(editorCenterHost, "preview");
        } else {
            cl.show(editorCenterHost, "editor");
            if (isCode) {
                editorPane.setFont(new Font("JetBrains Mono", Font.PLAIN, baseFontSize));
                applySublimeSyntaxHighlighting();
            } else {
                fencedCodeRanges.clear();
                editorPane.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, baseFontSize));
                if (activeNote != null) openNote(activeNote);
            }
        }
        updateStatusBar();
        revalidate();
        repaint();
    }

    private void updatePaperLayout() {
        boolean isCode = "code".equals(viewMode);
        AppTheme.Spec theme = AppTheme.current();
        if (isCode) {
            paperBackdrop.setBackground(Desktop.BG);
            paperBackdrop.setBorder(null);
            paperSheet.setBackground(Desktop.BG);
            paperSheet.setBorder(null);
            titleField.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 14));
            docMetaLabel.setVisible(false);
            docPaperHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
                new EmptyBorder(6, 14, 6, 14)));
            editorPane.setMargin(new Insets(10, 14, 20, 14));
        } else {
            Color canvas = theme.dark ? theme.panel : new Color(0xF5, 0xF6, 0xF8);
            int padX = "standard".equals(pageWidthMode) ? 44 : "wide".equals(pageWidthMode) ? 20 : 0;
            int padY = "full".equals(pageWidthMode) ? 0 : 18;
            paperBackdrop.setBackground(canvas);
            paperBackdrop.setBorder(new EmptyBorder(padY, padX, padY, padX));
            paperSheet.setBackground(Desktop.BG);
            paperSheet.setBorder("full".equals(pageWidthMode) ? null : BorderFactory.createLineBorder(Desktop.BORDER, 1, true));
            titleField.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 22));
            docMetaLabel.setVisible(true);
            docPaperHeader.setBorder(BorderFactory.createCompoundBorder(
                new EmptyBorder(20, 32, 0, 32),
                BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
                    new EmptyBorder(0, 0, 12, 0))));
            editorPane.setMargin(new Insets(16, 32, 32, 32));
        }
    }

    private void styleModeButton(JToggleButton btn, boolean active) {
        AppTheme.Spec theme = AppTheme.current();
        if (active) {
            Color pillBg = theme.dark ? theme.navSelection : Color.WHITE;
            String hexBg = AppTheme.hex(pillBg);
            String hexFg = AppTheme.hex(theme.text);
            btn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
            btn.putClientProperty("FlatLaf.style", "arc: 7; background: " + hexBg
                + "; selectedBackground: " + hexBg
                + "; foreground: " + hexFg
                + "; selectedForeground: " + hexFg + "; borderWidth: 0");
        } else {
            String hexMuted = AppTheme.hex(theme.muted);
            btn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            btn.putClientProperty("FlatLaf.style", "arc: 7; background: #00000000"
                + "; selectedBackground: #00000000"
                + "; foreground: " + hexMuted
                + "; selectedForeground: " + hexMuted
                + "; hoverBackground: " + AppTheme.hex(theme.navSelection) + "; borderWidth: 0");
        }
    }

    private static JToggleButton toolToggle(String label, String tip, int style) {
        JToggleButton b = new JToggleButton(label);
        b.setToolTipText(tip);
        b.setFont(new Font("Microsoft YaHei UI", style, 12));
        return b;
    }

    // ==================== Sublime Syntax Highlighter ====================

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s)\\]>\"']+");
    private static final Pattern MD_HEADING_PARTS = Pattern.compile("^(\\s*#{1,6})(\\s+.*)$");
    private static final Pattern MD_FENCE = Pattern.compile("^\\s*(```+|~~~+)(.*)$");
    private static final Pattern MD_HR = Pattern.compile("^\\s*(?:[-*_]\\s*){3,}$");
    private static final Pattern MD_QUOTE = Pattern.compile("^(\\s*>+\\s?)(.*)$");
    private static final Pattern MD_LIST_PREFIX = Pattern.compile("^(\\s*(?:[-*+]\\s+\\[[ xX]\\]\\s+|[-*+]\\s+|\\d+[.)]\\s+))");
    private static final Pattern MD_BOLD = Pattern.compile("(\\*\\*|__)([^\\n]+?)\\1");
    private static final Pattern MD_ITALIC = Pattern.compile("(?<!\\*)\\*(?!\\*)([^\\s*][^\\n*]*?)(?<!\\*)\\*(?!\\*)");
    private static final Pattern MD_STRIKE = Pattern.compile("~~([^\\n]+?)~~");
    private static final Pattern MD_LINK = Pattern.compile("\\[([^\\]\\n]+)\\]\\(([^)\\s\\n]+)\\)");
    private static final Pattern MD_CODE = Pattern.compile("(`+)([^`\\n]+?)\\1");
    private static final Pattern MD_TABLE = Pattern.compile("^\\s*\\|.*\\|\\s*$");
    private static final Pattern CODE_COMMENT = Pattern.compile("(?m)(?:#|//).*$");
    private static final Pattern CODE_STRING = Pattern.compile("\"\"\"[\\s\\S]*?\"\"\"|'''[\\s\\S]*?'''|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'");
    private static final Pattern CODE_KW = Pattern.compile("\\b(?:import|from|as|def|class|return|if|elif|else|for|while|in|not|and|or|try|except|finally|raise|with|yield|async|await|True|False|None|public|private|static|final|void|int|long|boolean|String|new|this|super|switch|case|break|continue|function|const|let|var|export|echo|fi|done|then|brew|pip|pip3|python|python3|py|adb|git|curl|npm|yarn|cd|ls|rm|cp|mv|mkdir|install|run|sudo|chmod|sh|bash)\\b");
    private static final Pattern CODE_FLAG = Pattern.compile("(?<=\\s)(--?[A-Za-z0-9][A-Za-z0-9_-]*)");
    private static final Pattern CODE_NUMBER = Pattern.compile("\\b\\d+(?:\\.\\d+)?\\b");
    private static final Pattern JSON_KEY = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"\\s*:");

    void applySublimeSyntaxHighlighting() {
        if (!"code".equals(viewMode) || applyingHighlight || loadingDoc) return;
        applyingHighlight = true;
        try {
            fencedCodeRanges.clear();
            StyledDocument doc = editorPane.getStyledDocument();
            int len = doc.getLength();
            if (len == 0) {
                minimap.repaint();
                return;
            }
            String text = doc.getText(0, len);
            AppTheme.Spec theme = AppTheme.current();
            String syntax = activeNote != null ? activeNote.syntax : "Markdown";

            SimpleAttributeSet base = new SimpleAttributeSet();
            StyleConstants.setFontFamily(base, "JetBrains Mono");
            StyleConstants.setFontSize(base, baseFontSize);
            StyleConstants.setForeground(base, Desktop.TEXT);
            StyleConstants.setBold(base, false);
            StyleConstants.setItalic(base, false);
            StyleConstants.setUnderline(base, false);
            StyleConstants.setStrikeThrough(base, false);
            doc.setCharacterAttributes(0, len, base, true);

            if ("Markdown".equals(syntax)) {
                highlightMarkdownDocument(doc, text, theme);
            } else if ("JSON".equals(syntax)) {
                colorMatches(doc, CODE_NUMBER.matcher(text), theme.syntaxNumber, false, false);
                colorMatches(doc, CODE_STRING.matcher(text), theme.syntaxValue, false, false);
                Matcher km = JSON_KEY.matcher(text);
                while (km.find()) {
                    SimpleAttributeSet a = new SimpleAttributeSet();
                    StyleConstants.setForeground(a, theme.syntaxKey);
                    doc.setCharacterAttributes(km.start(), km.end(1) - km.start() + 1, a, false);
                }
            } else if (!"纯文本".equals(syntax)) {
                colorMatches(doc, CODE_NUMBER.matcher(text), theme.syntaxNumber, false, false);
                colorMatches(doc, CODE_KW.matcher(text), theme.syntaxEvent, true, false);
                colorMatches(doc, CODE_FLAG.matcher(text), theme.syntaxBool, false, false);
                colorMatches(doc, CODE_STRING.matcher(text), theme.syntaxValue, false, false);
                colorMatches(doc, CODE_COMMENT.matcher(text), theme.muted, false, true);
            }

            // Clickable http/https links in all code/markdown modes
            Matcher um = URL_PATTERN.matcher(text);
            while (um.find()) {
                SimpleAttributeSet a = new SimpleAttributeSet();
                StyleConstants.setForeground(a, theme.syntaxLink);
                StyleConstants.setUnderline(a, true);
                a.addAttribute(ATTR_LINK, um.group());
                doc.setCharacterAttributes(um.start(), um.end() - um.start(), a, false);
            }
            lineGutter.repaint();
            minimap.repaint();
            editorPane.repaint();
        } catch (BadLocationException ignored) {
        } finally {
            applyingHighlight = false;
        }
    }

    private void highlightMarkdownDocument(StyledDocument doc, String text, AppTheme.Spec theme) {
        // Sublime Mariana / GitHub inspired semantic palette for both Dark and Light themes
        Color headingHashCol = theme.dark ? new Color(0xEC, 0x5F, 0x67) : new Color(0xC9, 0x3B, 0x4E);
        Color headingTextCol = theme.dark ? new Color(0xF8, 0xFA, 0xFC) : new Color(0x16, 0x24, 0x3D);
        Color listMarkerCol  = theme.dark ? new Color(0xFA, 0xC8, 0x63) : new Color(0xC2, 0x6D, 0x0A);
        Color boldCol        = theme.dark ? new Color(0xC6, 0x95, 0xC6) : new Color(0x6D, 0x28, 0xD9);
        Color boldDelimCol   = theme.dark ? new Color(0x9E, 0x73, 0xA8) : new Color(0x9A, 0x76, 0xC9);
        Color italicCol      = theme.dark ? new Color(0x5F, 0xB3, 0xB3) : new Color(0x0F, 0x76, 0x6E);
        Color codeFgCol      = theme.dark ? new Color(0x99, 0xC7, 0x94) : new Color(0xB4, 0x23, 0x47);
        Color codeBgCol      = theme.dark ? AppTheme.blend(theme.bg, Color.WHITE, 0.11f) : new Color(0xED, 0xF1, 0xF7);
        Color codeTickCol    = theme.dark ? new Color(0x7A, 0x88, 0x99) : new Color(0x8C, 0x97, 0xA8);
        Color fenceCol       = theme.dark ? new Color(0x7F, 0x8C, 0x9C) : new Color(0x7A, 0x86, 0x99);
        Color fenceLangCol   = theme.dark ? new Color(0x66, 0x99, 0xCC) : new Color(0x25, 0x63, 0xEB);
        Color blockCodeFg    = theme.dark ? new Color(0x66, 0x99, 0xCC) : new Color(0x1E, 0x3A, 0x5F);
        Color quoteBarCol    = theme.dark ? theme.accent : new Color(0x3B, 0x82, 0xF6);

        boolean inFence = false;
        String fenceMarker = "";
        String fenceLang = "";
        int fenceBlockStart = -1;
        int pos = 0;
        int totalLen = text.length();

        while (pos <= totalLen) {
            int nl = text.indexOf('\n', pos);
            int lineEnd = nl < 0 ? totalLen : nl;
            String line = text.substring(pos, lineEnd);

            Matcher fm = MD_FENCE.matcher(line);
            if (!inFence && fm.matches()) {
                inFence = true;
                fenceMarker = fm.group(1).substring(0, 3);
                fenceLang = fm.group(2).trim().toLowerCase(Locale.ROOT);
                fenceBlockStart = pos;
                applyAttr(doc, pos, fm.end(1), fenceCol, false, false, false, null);
                if (fm.end(2) > fm.start(2)) {
                    applyAttr(doc, pos + fm.start(2), fm.end(2) - fm.start(2), fenceLangCol, true, true, false, null);
                }
            } else if (inFence && line.trim().startsWith(fenceMarker)) {
                applyAttr(doc, pos, line.length(), fenceCol, false, false, false, null);
                fencedCodeRanges.add(new int[]{fenceBlockStart, Math.max(fenceBlockStart, lineEnd)});
                inFence = false;
                fenceMarker = "";
                fenceLang = "";
                fenceBlockStart = -1;
            } else if (inFence) {
                highlightCodeLine(doc, pos, line, fenceLang, theme, blockCodeFg);
            } else {
                // Normal Markdown line
                if (MD_HR.matcher(line).matches()) {
                    applyAttr(doc, pos, line.length(), theme.muted, false, false, false, null);
                } else if (MD_TABLE.matcher(line).matches()) {
                    applyAttr(doc, pos, line.length(), isMarkdownTableSep(line) ? theme.muted : Desktop.TEXT, false, false, false, null);
                    for (int i = 0; i < line.length(); i++) {
                        if (line.charAt(i) == '|') applyAttr(doc, pos + i, 1, listMarkerCol, true, false, false, null);
                    }
                    highlightMarkdownInline(doc, pos, line, theme, boldCol, boldDelimCol, italicCol, codeFgCol, codeBgCol, codeTickCol);
                } else {
                    Matcher hm = MD_HEADING_PARTS.matcher(line);
                    Matcher qm = MD_QUOTE.matcher(line);
                    if (hm.matches()) {
                        applyAttr(doc, pos + hm.start(1), hm.end(1) - hm.start(1), headingHashCol, true, false, false, null);
                        applyAttr(doc, pos + hm.start(2), hm.end(2) - hm.start(2), headingTextCol, true, false, false, null);
                        highlightMarkdownInline(doc, pos + hm.start(2), hm.group(2), theme, boldCol, boldDelimCol, italicCol, codeFgCol, codeBgCol, codeTickCol);
                    } else if (qm.matches()) {
                        applyAttr(doc, pos + qm.start(1), qm.end(1) - qm.start(1), quoteBarCol, true, false, false, null);
                        applyAttr(doc, pos + qm.start(2), qm.end(2) - qm.start(2), theme.muted, false, true, false, null);
                        highlightMarkdownInline(doc, pos + qm.start(2), qm.group(2), theme, boldCol, boldDelimCol, italicCol, codeFgCol, codeBgCol, codeTickCol);
                    } else {
                        Matcher lm = MD_LIST_PREFIX.matcher(line);
                        if (lm.find()) {
                            applyAttr(doc, pos + lm.start(1), lm.end(1) - lm.start(1), listMarkerCol, true, false, false, null);
                        }
                        highlightMarkdownInline(doc, pos, line, theme, boldCol, boldDelimCol, italicCol, codeFgCol, codeBgCol, codeTickCol);
                    }
                }
            }

            if (nl < 0) break;
            pos = nl + 1;
        }
        if (inFence && fenceBlockStart >= 0) {
            fencedCodeRanges.add(new int[]{fenceBlockStart, Math.max(fenceBlockStart, totalLen)});
        }
    }

    private static void highlightMarkdownInline(
        StyledDocument doc, int baseOffset, String line, AppTheme.Spec theme,
        Color boldCol, Color boldDelimCol, Color italicCol,
        Color codeFgCol, Color codeBgCol, Color codeTickCol
    ) {
        if (line.isEmpty()) return;
        // 1. Italic
        Matcher im = MD_ITALIC.matcher(line);
        while (im.find()) {
            applyAttr(doc, baseOffset + im.start(), im.end() - im.start(), italicCol, false, true, false, null);
        }
        // 2. Strikethrough
        Matcher sm = MD_STRIKE.matcher(line);
        while (sm.find()) {
            SimpleAttributeSet a = new SimpleAttributeSet();
            StyleConstants.setForeground(a, theme.muted);
            StyleConstants.setStrikeThrough(a, true);
            doc.setCharacterAttributes(baseOffset + sm.start(), sm.end() - sm.start(), a, false);
        }
        // 3. Bold (**...** / __...__)
        Matcher bm = MD_BOLD.matcher(line);
        while (bm.find()) {
            int dLen = bm.group(1).length();
            applyAttr(doc, baseOffset + bm.start(), dLen, boldDelimCol, true, false, false, null);
            applyAttr(doc, baseOffset + bm.start(2), bm.end(2) - bm.start(2), boldCol, true, false, false, null);
            applyAttr(doc, baseOffset + bm.end() - dLen, dLen, boldDelimCol, true, false, false, null);
        }
        // 4. Markdown links [text](url)
        Matcher lm = MD_LINK.matcher(line);
        while (lm.find()) {
            applyAttr(doc, baseOffset + lm.start(1), lm.end(1) - lm.start(1), theme.syntaxLink, false, false, false, null);
            SimpleAttributeSet uAttr = new SimpleAttributeSet();
            StyleConstants.setForeground(uAttr, theme.muted);
            StyleConstants.setUnderline(uAttr, true);
            String href = lm.group(2);
            if (href.startsWith("http://") || href.startsWith("https://")) uAttr.addAttribute(ATTR_LINK, href);
            doc.setCharacterAttributes(baseOffset + lm.start(2), lm.end(2) - lm.start(2), uAttr, false);
        }
        // 5. Inline code (`...`) LAST so it shines cleanly inside headings & bold text
        Matcher cm = MD_CODE.matcher(line);
        while (cm.find()) {
            int ticks = cm.group(1).length();
            applyAttr(doc, baseOffset + cm.start(), ticks, codeTickCol, false, false, false, codeBgCol);
            applyAttr(doc, baseOffset + cm.start(2), cm.end(2) - cm.start(2), codeFgCol, false, false, false, codeBgCol);
            applyAttr(doc, baseOffset + cm.end() - ticks, ticks, codeTickCol, false, false, false, codeBgCol);
        }
    }

    private static void highlightCodeLine(StyledDocument doc, int baseOffset, String line, String lang, AppTheme.Spec theme, Color defaultFg) {
        if (line.isEmpty()) return;
        applyAttr(doc, baseOffset, line.length(), defaultFg, false, false, false, null);
        if ("json".equals(lang) || "jsonc".equals(lang)) {
            colorLineMatches(doc, baseOffset, CODE_NUMBER.matcher(line), theme.syntaxNumber, false, false);
            colorLineMatches(doc, baseOffset, CODE_STRING.matcher(line), theme.syntaxValue, false, false);
            Matcher km = JSON_KEY.matcher(line);
            while (km.find()) {
                applyAttr(doc, baseOffset + km.start(), km.end(1) - km.start() + 1, theme.syntaxKey, false, false, false, null);
            }
            return;
        }
        colorLineMatches(doc, baseOffset, CODE_NUMBER.matcher(line), theme.syntaxNumber, false, false);
        colorLineMatches(doc, baseOffset, CODE_KW.matcher(line), theme.syntaxEvent, true, false);
        colorLineMatches(doc, baseOffset, CODE_FLAG.matcher(line), theme.syntaxBool, false, false);
        colorLineMatches(doc, baseOffset, CODE_STRING.matcher(line), theme.syntaxValue, false, false);
        colorLineMatches(doc, baseOffset, CODE_COMMENT.matcher(line), theme.muted, false, true);
    }

    private static void colorLineMatches(StyledDocument doc, int baseOffset, Matcher m, Color fg, boolean bold, boolean italic) {
        while (m.find()) {
            applyAttr(doc, baseOffset + m.start(), m.end() - m.start(), fg, bold, italic, false, null);
        }
    }

    private static void applyAttr(StyledDocument doc, int start, int length, Color fg, boolean bold, boolean italic, boolean underline, Color bg) {
        if (length <= 0) return;
        SimpleAttributeSet a = new SimpleAttributeSet();
        if (fg != null) StyleConstants.setForeground(a, fg);
        if (bold) StyleConstants.setBold(a, true);
        if (italic) StyleConstants.setItalic(a, true);
        if (underline) StyleConstants.setUnderline(a, true);
        if (bg != null) StyleConstants.setBackground(a, bg);
        doc.setCharacterAttributes(start, length, a, false);
    }

    private static void colorMatches(StyledDocument doc, Matcher m, Color fg, boolean bold, boolean italic) {
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setForeground(a, fg);
        if (bold) StyleConstants.setBold(a, true);
        if (italic) StyleConstants.setItalic(a, true);
        while (m.find()) {
            doc.setCharacterAttributes(m.start(), m.end() - m.start(), a, false);
        }
    }

    private static String linkAtPoint(JTextPane pane, Point pt) {
        int off = pane.viewToModel(pt);
        if (off < 0 || off >= pane.getDocument().getLength()) return null;
        AttributeSet a = pane.getStyledDocument().getCharacterElement(off).getAttributes();
        Object link = a.getAttribute(ATTR_LINK);
        return link != null ? link.toString() : null;
    }

    private void openExternalUrl(String url) {
        try {
            java.awt.Desktop.getDesktop().browse(new URI(url));
        } catch (Exception ex) {
            if (owner != null) owner.globalMessage("无法打开链接：" + ex.getMessage());
        }
    }

    // ==================== Preview Renderer ====================

    private static Color inlineCodeFg(AppTheme.Spec theme) {
        return theme.dark ? theme.syntaxEvent : new Color(0xC7, 0x25, 0x4E);
    }

    private static Color inlineCodeBg(AppTheme.Spec theme) {
        return theme.dark ? AppTheme.blend(theme.bg, theme.accent, 0.24f) : new Color(0xF0, 0xF2, 0xF6);
    }

    private static boolean hasRichRuns(Note note) {
        if (note == null || note.runs.isEmpty()) return false;
        for (Map<String, Object> r : note.runs) {
            if (Boolean.TRUE.equals(r.get("b"))
                || Boolean.TRUE.equals(r.get("i"))
                || Boolean.TRUE.equals(r.get("u"))
                || Boolean.TRUE.equals(r.get("s"))
                || Boolean.TRUE.equals(r.get("code"))
                || r.get("h") != null
                || r.get("fg") != null
                || r.get("bg") != null
                || r.get("img") != null
                || r.get("table") != null
                || r.get("callout") != null) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<List<String>> parseTableRows(Object raw) {
        if (!(raw instanceof List)) return null;
        List<List<String>> rows = new ArrayList<>();
        for (Object r : (List<?>) raw) {
            if (r instanceof List) {
                List<String> row = new ArrayList<>();
                for (Object c : (List<?>) r) row.add(Objects.toString(c, ""));
                if (!row.isEmpty()) rows.add(row);
            }
        }
        return rows.isEmpty() ? null : rows;
    }

    private void renderPreviewDocument() {
        StyledDocument doc = new DefaultStyledDocument();
        AppTheme.Spec theme = AppTheme.current();
        String syntax = activeNote != null ? activeNote.syntax : "Markdown";
        String raw = activeNote != null ? activeNote.plainPreview : "";
        try {
            if ("Markdown".equals(syntax) && !hasRichRuns(activeNote)) {
                renderMarkdownToPreview(doc, raw, theme);
            } else if (!"Markdown".equals(syntax)) {
                SimpleAttributeSet a = new SimpleAttributeSet();
                StyleConstants.setFontFamily(a, "JetBrains Mono");
                StyleConstants.setFontSize(a, baseFontSize);
                StyleConstants.setForeground(a, Desktop.TEXT);
                doc.insertString(0, raw, a);
                decoratePreviewLinks(doc, raw, theme);
            } else {
                // Render rich-text runs cleanly (including visual tables & callout blocks)
                for (Map<String, Object> run : activeNote.runs) {
                    if (run.get("table") != null) {
                        List<List<String>> rows = parseTableRows(run.get("table"));
                        if (rows != null) {
                            RichTableBlock tb = new RichTableBlock(rows, false);
                            SimpleAttributeSet ta = new SimpleAttributeSet();
                            StyleConstants.setComponent(ta, tb);
                            ta.addAttribute(ATTR_TABLE, tb);
                            doc.insertString(doc.getLength(), " ", ta);
                            continue;
                        }
                    }
                    if (run.get("callout") instanceof Map) {
                        Map<?, ?> cm = (Map<?, ?>) run.get("callout");
                        String tone = Objects.toString(cm.get("tone"), "info");
                        String ctext = Objects.toString(cm.get("text"), "");
                        RichCalloutBlock cb = new RichCalloutBlock(tone, ctext, false);
                        SimpleAttributeSet ca = new SimpleAttributeSet();
                        StyleConstants.setComponent(ca, cb);
                        ca.addAttribute(ATTR_CALLOUT, cb);
                        doc.insertString(doc.getLength(), " ", ca);
                        continue;
                    }
                    String text = Objects.toString(run.get("t"), "");
                    SimpleAttributeSet a = defaultCharAttrs();
                    if (Boolean.TRUE.equals(run.get("b"))) StyleConstants.setBold(a, true);
                    if (Boolean.TRUE.equals(run.get("i"))) StyleConstants.setItalic(a, true);
                    if (Boolean.TRUE.equals(run.get("u"))) StyleConstants.setUnderline(a, true);
                    if (Boolean.TRUE.equals(run.get("s"))) StyleConstants.setStrikeThrough(a, true);
                    if (Boolean.TRUE.equals(run.get("code"))) {
                        StyleConstants.setFontFamily(a, "JetBrains Mono");
                        StyleConstants.setForeground(a, inlineCodeFg(theme));
                        StyleConstants.setBackground(a, inlineCodeBg(theme));
                    }
                    if (run.get("h") instanceof Number) {
                        int h = ((Number) run.get("h")).intValue();
                        StyleConstants.setBold(a, true);
                        StyleConstants.setFontSize(a, h == 1 ? baseFontSize + 9 : h == 2 ? baseFontSize + 5 : baseFontSize + 2);
                    }
                    if (run.get("fg") instanceof String && !((String) run.get("fg")).isEmpty()) {
                        StyleConstants.setForeground(a, Color.decode(run.get("fg").toString()));
                    }
                    if (run.get("bg") instanceof String && !((String) run.get("bg")).isEmpty()) {
                        Color bgCol = Color.decode(run.get("bg").toString());
                        StyleConstants.setBackground(a, bgCol);
                        if (!(run.get("fg") instanceof String && !((String) run.get("fg")).isEmpty()) && isLightColor(bgCol)) {
                            StyleConstants.setForeground(a, new Color(0x1F, 0x23, 0x29));
                        }
                    }
                    if (run.get("img") instanceof String && !((String) run.get("img")).isEmpty()) {
                        byte[] bytes = Base64.getDecoder().decode(run.get("img").toString());
                        BufferedImage bi = ImageIO.read(new ByteArrayInputStream(bytes));
                        if (bi != null) StyleConstants.setIcon(a, new ImageIcon(bi));
                    }
                    int start = doc.getLength();
                    doc.insertString(start, text, a);
                }
                decoratePreviewLinks(doc, doc.getText(0, doc.getLength()), theme);
            }
        } catch (Exception ignored) {
        }
        previewPane.setStyledDocument(doc);
        previewPane.setCaretPosition(0);
    }

    private static List<String> splitPipeRow(String line) {
        String s = line.trim();
        if (s.startsWith("|")) s = s.substring(1);
        if (s.endsWith("|")) s = s.substring(0, s.length() - 1);
        String[] parts = s.split("\\|", -1);
        List<String> row = new ArrayList<>();
        for (String p : parts) row.add(p.trim());
        return row;
    }

    private static boolean isMarkdownTableSep(String line) {
        String s = line.trim();
        return s.startsWith("|") && s.endsWith("|") && s.replaceAll("[|\\s:-]", "").isEmpty() && s.contains("-");
    }

    private void renderMarkdownToPreview(StyledDocument doc, String raw, AppTheme.Spec theme) throws BadLocationException {
        boolean inCodeBlock = false;
        String[] lines = raw.split("\\r?\\n", -1);
        for (int idx = 0; idx < lines.length; idx++) {
            String line = lines[idx];
            if (line.trim().startsWith("```")) {
                inCodeBlock = !inCodeBlock;
                continue;
            }
            if (inCodeBlock) {
                SimpleAttributeSet a = defaultCharAttrs();
                StyleConstants.setFontFamily(a, "JetBrains Mono");
                StyleConstants.setFontSize(a, Math.max(12, baseFontSize - 1));
                StyleConstants.setForeground(a, theme.syntaxValue);
                StyleConstants.setBackground(a, inlineCodeBg(theme));
                doc.insertString(doc.getLength(), "  " + line + "\n", a);
                continue;
            }
            // Render Markdown pipe tables as visual RichTableBlock
            if (line.trim().startsWith("|") && line.trim().endsWith("|")
                && idx + 1 < lines.length && isMarkdownTableSep(lines[idx + 1])) {
                List<List<String>> tableRows = new ArrayList<>();
                tableRows.add(splitPipeRow(line));
                idx += 2;
                while (idx < lines.length && lines[idx].trim().startsWith("|") && lines[idx].trim().endsWith("|")) {
                    tableRows.add(splitPipeRow(lines[idx]));
                    idx++;
                }
                idx--;
                RichTableBlock tb = new RichTableBlock(tableRows, false);
                SimpleAttributeSet ta = new SimpleAttributeSet();
                StyleConstants.setComponent(ta, tb);
                doc.insertString(doc.getLength(), " ", ta);
                doc.insertString(doc.getLength(), "\n", defaultCharAttrs());
                continue;
            }
            if (line.startsWith("> ")) {
                RichCalloutBlock cb = new RichCalloutBlock("info", line.substring(2), false);
                SimpleAttributeSet ca = new SimpleAttributeSet();
                StyleConstants.setComponent(ca, cb);
                doc.insertString(doc.getLength(), " ", ca);
                doc.insertString(doc.getLength(), "\n", defaultCharAttrs());
                continue;
            }
            if (line.startsWith("### ")) appendStyledLine(doc, line.substring(4), 3);
            else if (line.startsWith("## ")) appendStyledLine(doc, line.substring(3), 2);
            else if (line.startsWith("# ")) appendStyledLine(doc, line.substring(2), 1);
            else if (line.matches("^[-*]\\s*\\[ \\]\\s+.*")) appendInlineMarkdown(doc, "☐ " + line.replaceFirst("^[-*]\\s*\\[ \\]\\s+", ""));
            else if (line.matches("^[-*]\\s*\\[[xX]\\]\\s+.*")) appendInlineMarkdown(doc, "☑ " + line.replaceFirst("^[-*]\\s*\\[[xX]\\]\\s+", ""));
            else if (line.matches("^\\s*[-*]\\s+.*")) appendInlineMarkdown(doc, "  • " + line.replaceFirst("^\\s*[-*]\\s+", ""));
            else appendInlineMarkdown(doc, line);
        }
        decoratePreviewLinks(doc, doc.getText(0, doc.getLength()), theme);
    }

    private static void decoratePreviewLinks(StyledDocument doc, String text, AppTheme.Spec theme) {
        Matcher um = URL_PATTERN.matcher(text);
        while (um.find()) {
            SimpleAttributeSet a = new SimpleAttributeSet();
            StyleConstants.setForeground(a, theme.syntaxLink);
            StyleConstants.setUnderline(a, true);
            a.addAttribute(ATTR_LINK, um.group());
            doc.setCharacterAttributes(um.start(), um.end() - um.start(), a, false);
        }
    }

    // ==================== Rich-Text Formatting Actions ====================

    private AttributeSet activeTypingAttributes() {
        int start = editorPane.getSelectionStart();
        int end = editorPane.getSelectionEnd();
        if (end > start) {
            return editorPane.getStyledDocument().getCharacterElement(start).getAttributes();
        }
        StyledEditorKit kit = (StyledEditorKit) editorPane.getEditorKit();
        return kit.getInputAttributes();
    }

    private void toggleCharAttr(Object key) {
        if (!"edit".equals(viewMode)) return;
        boolean next = !Boolean.TRUE.equals(activeTypingAttributes().getAttribute(key));
        SimpleAttributeSet delta = new SimpleAttributeSet();
        delta.addAttribute(key, next);
        setSelectionOrInputAttributes(delta, false);
        if (!editorPane.isFocusOwner()) editorPane.requestFocusInWindow();
    }

    void toggleInlineCode() {
        if (!"edit".equals(viewMode)) return;
        boolean next = !Boolean.TRUE.equals(activeTypingAttributes().getAttribute(ATTR_CODE));
        SimpleAttributeSet delta = new SimpleAttributeSet();
        if (next) {
            AppTheme.Spec theme = AppTheme.current();
            delta.addAttribute(ATTR_CODE, Boolean.TRUE);
            StyleConstants.setFontFamily(delta, "JetBrains Mono");
            StyleConstants.setForeground(delta, inlineCodeFg(theme));
            StyleConstants.setBackground(delta, inlineCodeBg(theme));
        } else {
            delta.addAttribute(ATTR_CODE, Boolean.FALSE);
            StyleConstants.setFontFamily(delta, "Microsoft YaHei UI");
            StyleConstants.setForeground(delta, Desktop.TEXT);
            StyleConstants.setBackground(delta, editorPane.getBackground());
        }
        setSelectionOrInputAttributes(delta, false);
        if (!editorPane.isFocusOwner()) editorPane.requestFocusInWindow();
    }

    private void toggleFormatPainter() {
        if (formatPainterBtn.isSelected()) {
            formatPainterAttrs = new SimpleAttributeSet(editorPane.getCharacterAttributes());
            formatPainterBtn.setToolTipText("格式刷已开启：拖动选中目标文本即可应用格式");
        } else {
            formatPainterAttrs = null;
            formatPainterBtn.setToolTipText("格式刷：复制选中格式并应用到下一处选区");
        }
    }

    void clearFormatting() {
        int start = editorPane.getSelectionStart();
        int end = editorPane.getSelectionEnd();
        SimpleAttributeSet clean = defaultCharAttrs();
        clean.addAttribute(ATTR_HEADING, 0);
        if (end > start) {
            editorPane.getStyledDocument().setCharacterAttributes(start, end - start, clean, true);
        }
        StyledEditorKit kit = (StyledEditorKit) editorPane.getEditorKit();
        MutableAttributeSet input = kit.getInputAttributes();
        input.removeAttributes(input);
        input.addAttributes(clean);
        syncToolbarState();
        editorPane.requestFocusInWindow();
    }

    private void applySelectedFontFamily() {
        if (loadingDoc || syncingFontBoxes || fontFamilyBox.getSelectedItem() == null) return;
        String sel = fontFamilyBox.getSelectedItem().toString();
        String family = sel.contains("默认") || "微软雅黑".equals(sel) ? "Microsoft YaHei UI"
            : "宋体".equals(sel) ? "SimSun"
            : "黑体".equals(sel) ? "SimHei"
            : "楷体".equals(sel) ? "KaiTi"
            : "仿宋".equals(sel) ? "FangSong"
            : sel;
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        StyleConstants.setFontFamily(attrs, family);
        setSelectionOrInputAttributes(attrs, false);
        editorPane.requestFocusInWindow();
    }

    private void applySelectedFontSize() {
        if (loadingDoc || syncingFontBoxes || fontSizeBox.getSelectedItem() == null) return;
        try {
            int sz = Integer.parseInt(fontSizeBox.getSelectedItem().toString());
            SimpleAttributeSet attrs = new SimpleAttributeSet();
            StyleConstants.setFontSize(attrs, sz);
            setSelectionOrInputAttributes(attrs, false);
            editorPane.requestFocusInWindow();
        } catch (NumberFormatException ignored) {
        }
    }

    private void applyBlockStyle() {
        if (loadingDoc || syncingFontBoxes) return;
        applyHeadingLevel(blockStyleBox.getSelectedIndex());
    }

    void applyHeadingLevel(int idx) {
        StyledDocument doc = editorPane.getStyledDocument();
        int start = editorPane.getSelectionStart();
        int end = editorPane.getSelectionEnd();
        Element root = doc.getDefaultRootElement();
        int firstPara = root.getElementIndex(start);
        int lastPara = root.getElementIndex(Math.max(start, end - (end > start ? 1 : 0)));

        for (int p = firstPara; p <= lastPara; p++) {
            Element el = root.getElement(p);
            int pStart = el.getStartOffset();
            int pLen = Math.max(0, el.getEndOffset() - pStart - 1);
            SimpleAttributeSet attrs = new SimpleAttributeSet();
            if (idx >= 1 && idx <= 6) {
                int[] sizes = {0, baseFontSize + 12, baseFontSize + 8, baseFontSize + 5, baseFontSize + 3, baseFontSize + 1, baseFontSize};
                attrs.addAttribute(ATTR_HEADING, idx);
                StyleConstants.setFontSize(attrs, sizes[idx]);
                StyleConstants.setBold(attrs, true);
                StyleConstants.setFontFamily(attrs, "Microsoft YaHei UI");
            } else if (idx == 7) { // 代码块
                attrs.addAttribute(ATTR_CODE, true);
                attrs.addAttribute(ATTR_HEADING, 0);
                StyleConstants.setFontFamily(attrs, "JetBrains Mono");
                StyleConstants.setFontSize(attrs, Math.max(12, baseFontSize - 1));
                StyleConstants.setForeground(attrs, inlineCodeFg(AppTheme.current()));
                StyleConstants.setBackground(attrs, inlineCodeBg(AppTheme.current()));
            } else if (idx == 8) { // 引用块
                attrs.addAttribute(ATTR_HEADING, 0);
                StyleConstants.setItalic(attrs, true);
                StyleConstants.setForeground(attrs, Desktop.MUTED);
                SimpleAttributeSet paraAttr = new SimpleAttributeSet();
                StyleConstants.setLeftIndent(paraAttr, 20f);
                doc.setParagraphAttributes(pStart, Math.max(1, pLen), paraAttr, false);
            } else { // 正文
                attrs.addAttribute(ATTR_HEADING, 0);
                attrs.removeAttribute(ATTR_CODE);
                StyleConstants.setFontFamily(attrs, "Microsoft YaHei UI");
                StyleConstants.setFontSize(attrs, baseFontSize);
                StyleConstants.setBold(attrs, false);
                StyleConstants.setItalic(attrs, false);
                StyleConstants.setForeground(attrs, Desktop.TEXT);
            }
            if (pLen > 0) doc.setCharacterAttributes(pStart, pLen, attrs, false);
        }
        refreshOutline();
        editorPane.requestFocusInWindow();
    }

    private static void addMenuItem(LogActionMenu menu, String label, String icon, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> action.run());
        menu.action(item, icon);
    }

    private static void addMenuCheck(LogActionMenu menu, String label, boolean selected, Runnable action) {
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(label, selected);
        item.addActionListener(e -> action.run());
        menu.action(item, null);
    }

    private void showMainMenu() {
        LogActionMenu menu = new LogActionMenu();

        JMenu fmt = new JMenu("格式");
        JMenu txt = new JMenu("文本");
        Desktop.item(txt.getPopupMenu(), "加粗 (Ctrl+B)", () -> toggleCharAttr(StyleConstants.Bold));
        Desktop.item(txt.getPopupMenu(), "斜体 (Ctrl+I)", () -> toggleCharAttr(StyleConstants.Italic));
        Desktop.item(txt.getPopupMenu(), "下划线 (Ctrl+U)", () -> toggleCharAttr(StyleConstants.Underline));
        Desktop.item(txt.getPopupMenu(), "删除线", () -> toggleCharAttr(StyleConstants.StrikeThrough));
        Desktop.item(txt.getPopupMenu(), "行内代码 (Ctrl+E)", this::toggleInlineCode);
        txt.getPopupMenu().addSeparator();
        Desktop.item(txt.getPopupMenu(), "清除格式", this::clearFormatting);
        fmt.add(txt);

        JMenu al = new JMenu("水平对齐");
        Desktop.item(al.getPopupMenu(), "左对齐", () -> applyAlignment(StyleConstants.ALIGN_LEFT));
        Desktop.item(al.getPopupMenu(), "居中对齐", () -> applyAlignment(StyleConstants.ALIGN_CENTER));
        Desktop.item(al.getPopupMenu(), "右对齐", () -> applyAlignment(StyleConstants.ALIGN_RIGHT));
        fmt.add(al);

        JMenu ind = new JMenu("缩进");
        Desktop.item(ind.getPopupMenu(), "增加缩进", () -> adjustParagraphIndent(24f));
        Desktop.item(ind.getPopupMenu(), "减少缩进", () -> adjustParagraphIndent(-24f));
        fmt.add(ind);

        JMenu ls = new JMenu("行距");
        for (float f : new float[]{1.0f, 1.25f, 1.5f, 1.75f, 2.0f}) {
            Desktop.item(ls.getPopupMenu(), String.valueOf(f), () -> applyLineSpacing(f - 1.0f));
        }
        fmt.add(ls);

        JMenu gs = new JMenu("全局字号");
        for (int sz : new int[]{12, 14, 15, 16, 18}) {
            Desktop.check(gs.getPopupMenu(), sz + " pt", baseFontSize == sz, () -> {
                baseFontSize = sz;
                if (activeNote != null) { snapshotActiveNote(); openNote(activeNote); }
            });
        }
        fmt.add(gs);
        menu.action(fmt, null);

        JMenu layout = new JMenu("布局");
        JMenu widthMenu = new JMenu("页面宽度");
        Desktop.check(widthMenu.getPopupMenu(), "标准阅读宽度", "standard".equals(pageWidthMode), () -> setPageWidthMode("standard"));
        Desktop.check(widthMenu.getPopupMenu(), "适中宽屏", "wide".equals(pageWidthMode), () -> setPageWidthMode("wide"));
        Desktop.check(widthMenu.getPopupMenu(), "自适应全宽", "full".equals(pageWidthMode), () -> setPageWidthMode("full"));
        layout.add(widthMenu);
        menu.action(layout, null);

        JMenu view = new JMenu("视图");
        Desktop.check(view.getPopupMenu(), "文档大纲", showOutline, this::toggleOutline);
        Desktop.check(view.getPopupMenu(), "显示标题栏", titleField.isVisible(), () -> {
            titleField.setVisible(!titleField.isVisible());
            revalidate();
        });
        menu.action(view, null);

        menu.divider();
        JMenu tools = new JMenu("工具");
        Desktop.item(tools.getPopupMenu(), "Markdown 一键排版美化", this::convertMarkdownInDocument);
        Desktop.item(tools.getPopupMenu(), "粘贴并保留原格式 (Ctrl+V)", this::pasteSmart);
        Desktop.item(tools.getPopupMenu(), "查找文本 (Ctrl+F)", this::openFindBar);
        menu.action(tools, null);

        menu.showFrom(menuBtn, false);
    }

    private void showInsertMenu() {
        LogActionMenu menu = new LogActionMenu();
        JMenu basic = new JMenu("基础元素");
        Desktop.item(basic.getPopupMenu(), "正文", () -> applyHeadingLevel(0));
        for (int h = 1; h <= 6; h++) {
            final int level = h;
            Desktop.item(basic.getPopupMenu(), "H" + h + " 标题" + h, () -> applyHeadingLevel(level));
        }
        basic.getPopupMenu().addSeparator();
        Desktop.item(basic.getPopupMenu(), "超链接…", this::insertHyperlinkDialog);
        Desktop.item(basic.getPopupMenu(), "待办框", () -> insertPrefix("☐ "));
        Desktop.item(basic.getPopupMenu(), "无序列表", () -> insertPrefix("• "));
        Desktop.item(basic.getPopupMenu(), "有序列表", () -> insertNumberedSequence("1. 2. 3."));
        Desktop.item(basic.getPopupMenu(), "代码块", () -> applyHeadingLevel(7));
        Desktop.item(basic.getPopupMenu(), "引用块", () -> applyHeadingLevel(8));
        menu.action(basic, null);

        menu.divider();
        addMenuItem(menu, "图片（本地选择 / Ctrl+V 粘贴截图）…", null, this::insertImageFromFile);
        addMenuItem(menu, "表格（3×3 可编辑表格）", null, () -> insertTable(3, 3));
        JMenu tableSizes = new JMenu("更多表格尺寸");
        Desktop.item(tableSizes.getPopupMenu(), "2×2 精简表格", () -> insertTable(2, 2));
        Desktop.item(tableSizes.getPopupMenu(), "3×4 四列表格", () -> insertTable(3, 4));
        Desktop.item(tableSizes.getPopupMenu(), "4×4 标准表格", () -> insertTable(4, 4));
        Desktop.item(tableSizes.getPopupMenu(), "5×3 多行清单表", () -> insertTable(5, 3));
        menu.action(tableSizes, null);
        addMenuItem(menu, "高亮块（蓝色提示卡片）", null, () -> insertCallout("info", "提示：在此输入高亮说明内容"));
        JMenu calloutTones = new JMenu("更多高亮块样式");
        Desktop.item(calloutTones.getPopupMenu(), "蓝色 · 信息提示", () -> insertCallout("info", "提示：在此输入高亮说明内容"));
        Desktop.item(calloutTones.getPopupMenu(), "黄色 · 重点警告", () -> insertCallout("warn", "注意：在此输入关键注意事项"));
        Desktop.item(calloutTones.getPopupMenu(), "绿色 · 验收通过", () -> insertCallout("success", "结论：在此输入验收通过说明"));
        Desktop.item(calloutTones.getPopupMenu(), "红色 · 阻塞风险", () -> insertCallout("danger", "风险：在此输入阻塞问题与异常说明"));
        menu.action(calloutTones, null);
        addMenuItem(menu, "分割线", null, () -> insertPlain("\n────────────────────────────────────────\n"));
        menu.divider();
        addMenuItem(menu, "当前日期", null, () -> insertPlain(new SimpleDateFormat("yyyy-MM-dd").format(new Date()) + " "));
        addMenuItem(menu, "当前时间戳", null, () -> insertPlain(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()) + " "));

        JMenu emoji = new JMenu("常用符号 / 表情");
        for (String sym : new String[]{"✅ 已通过", "❌ 失败", "⚠️ 注意", "🔥 重点", "📌 待跟进", "💡 思路", "🚀 发布"}) {
            Desktop.item(emoji.getPopupMenu(), sym, () -> insertPlain(sym + " "));
        }
        menu.action(emoji, null);
        menu.showFrom(insertBtn, false);
    }

    private static final String[][] HIGHLIGHT_PRESETS = {
        {"#FEF08A", "荧光黄"}, {"#BBF7D0", "薄荷绿"}, {"#BFDBFE", "冰川蓝"},
        {"#FBCFE8", "樱花粉"}, {"#FED7AA", "暖橘色"}, {"#E9D5FF", "薰衣草"}
    };

    private static final String[][] COLOR_GRID = {
        {"#B91C1C", "#EF4444", "#F59E0B", "#EAB308", "#84CC16", "#10B981", "#06B6D4", "#2563EB", "#1E3A8A", "#7C3AED"},
        {"#FFFFFF", "#111827", "#E5E7EB", "#475569", "#3B82F6", "#EA580C", "#9CA3AF", "#FBBF24", "#38BDF8", "#65A30D"},
        {"#F3F4F6", "#6B7280", "#D1D5DB", "#CBD5E1", "#DBEAFE", "#FFEDD5", "#E5E7EB", "#FEF3C7", "#E0F2FE", "#ECFCCB"},
        {"#E5E7EB", "#4B5563", "#9CA3AF", "#94A3B8", "#93C5FD", "#FDBA74", "#D1D5DB", "#FDE68A", "#BAE6FD", "#BEF264"},
        {"#D1D5DB", "#374151", "#6B7280", "#64748B", "#60A5FA", "#FB923C", "#9CA3AF", "#FCD34D", "#7DD3FC", "#A3E635"},
        {"#9CA3AF", "#1F2937", "#4B5563", "#334155", "#2563EB", "#C2410C", "#6B7280", "#D97706", "#0284C7", "#4D7C0F"},
        {"#6B7280", "#030712", "#1F2937", "#1E293B", "#1D4ED8", "#7C2D12", "#4B5563", "#92400E", "#075985", "#365314"}
    };

    private JButton popupOptionButton(String label) {
        JButton b = new JButton(label);
        b.setFocusable(false);
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        b.setForeground(Desktop.TEXT);
        b.setMargin(new Insets(5, 8, 5, 8));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        AppTheme.Spec theme = AppTheme.current();
        String hover = theme.dark ? AppTheme.hex(theme.rowHighlight) : "#eaf0e3";
        String borderCol = theme.dark ? AppTheme.hex(theme.border) : "#dfe7dc";
        b.putClientProperty("FlatLaf.style", "arc: 8; background: #00000000; borderWidth: 1; borderColor: " + borderCol
            + "; hoverBackground: " + hover + "; pressedBackground: " + hover);
        return b;
    }

    private void showColorGridPopup(JButton anchor, boolean background) {
        LogActionMenu popup = new LogActionMenu();
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setOpaque(false);
        root.setBorder(new EmptyBorder(4, 4, 4, 4));

        JPanel topBox = new JPanel();
        topBox.setLayout(new BoxLayout(topBox, BoxLayout.Y_AXIS));
        topBox.setOpaque(false);

        JButton resetBtn = popupOptionButton(background ? "清除背景高亮" : "恢复默认文字色");
        resetBtn.setHorizontalAlignment(SwingConstants.LEFT);
        resetBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        resetBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        resetBtn.addActionListener(e -> {
            popup.setVisible(false);
            applyColor(null, background);
        });
        topBox.add(resetBtn);

        if (background) {
            JLabel quickLbl = new JLabel("常用荧光高亮");
            quickLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            quickLbl.setForeground(Desktop.MUTED);
            quickLbl.setBorder(new EmptyBorder(6, 2, 3, 0));
            quickLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
            topBox.add(quickLbl);

            JPanel quickRow = new JPanel(new GridLayout(1, HIGHLIGHT_PRESETS.length, 6, 0));
            quickRow.setOpaque(false);
            quickRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            for (String[] preset : HIGHLIGHT_PRESETS) {
                Color c = Color.decode(preset[0]);
                JButton sw = new JButton("ab");
                sw.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
                sw.setForeground(new Color(0x1F, 0x23, 0x29));
                sw.setBackground(c);
                sw.setOpaque(true);
                sw.setFocusable(false);
                sw.setMargin(new Insets(3, 2, 3, 2));
                sw.setToolTipText(preset[1] + " (" + preset[0] + ")");
                sw.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                sw.putClientProperty("FlatLaf.style", "arc: 6; background: " + preset[0] + "; borderWidth: 1; borderColor: #cbd5e1");
                sw.addActionListener(e -> {
                    popup.setVisible(false);
                    applyColor(c, true);
                });
                quickRow.add(sw);
            }
            topBox.add(quickRow);
        }
        root.add(topBox, BorderLayout.NORTH);

        JPanel grid = new JPanel(new GridLayout(COLOR_GRID.length, 10, 4, 4));
        grid.setOpaque(false);
        for (String[] row : COLOR_GRID) {
            for (String hex : row) {
                Color c = Color.decode(hex);
                JButton swatch = new JButton();
                swatch.setPreferredSize(new Dimension(20, 20));
                swatch.setBackground(c);
                swatch.setOpaque(true);
                swatch.setFocusable(false);
                swatch.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                swatch.setBorder(BorderFactory.createLineBorder(Desktop.BORDER, 1));
                swatch.setToolTipText(hex);
                swatch.addActionListener(e -> {
                    popup.setVisible(false);
                    applyColor(c, background);
                });
                grid.add(swatch);
            }
        }
        root.add(grid, BorderLayout.CENTER);

        JButton moreBtn = popupOptionButton("更多自定义颜色…");
        moreBtn.addActionListener(e -> {
            popup.setVisible(false);
            Color chosen = JColorChooser.showDialog(this, background ? "选择背景高亮色" : "选择文字颜色", Desktop.TEXT);
            if (chosen != null) applyColor(chosen, background);
        });
        root.add(moreBtn, BorderLayout.SOUTH);

        popup.add(root);
        popup.showFrom(anchor, false);
    }

    private void showBulletStylePopup() {
        LogActionMenu popup = new LogActionMenu();
        JPanel grid = new JPanel(new GridLayout(0, 3, 6, 6));
        grid.setOpaque(false);
        grid.setBorder(new EmptyBorder(4, 4, 4, 4));
        String[][] styles = {
            {"• 实心圆点", "• "}, {"❖ 菱形符号", "❖ "}, {"▪ 方形符号", "▪ "},
            {"➔ 箭头列表", "➔ "}, {"★ 星标列表", "★ "}, {"➤ 实心箭头", "➤ "},
            {"🔥 重点条目", "🔥 "}, {"📌 待办跟进", "📌 "}, {"✨ 亮点说明", "✨ "}
        };
        for (String[] st : styles) {
            JButton b = popupOptionButton(st[0]);
            b.setHorizontalAlignment(SwingConstants.LEFT);
            b.addActionListener(e -> {
                popup.setVisible(false);
                insertPrefix(st[1]);
            });
            grid.add(b);
        }
        popup.add(grid);
        popup.showFrom(bulletBtn, false);
    }

    private void showNumberedStylePopup() {
        LogActionMenu popup = new LogActionMenu();
        JPanel grid = new JPanel(new GridLayout(0, 3, 6, 6));
        grid.setOpaque(false);
        grid.setBorder(new EmptyBorder(4, 4, 4, 4));
        String[] styles = {"1. 2. 3.", "1) 2) 3)", "A. B. C.", "I. II. III.", "01. 02. 03.", "一. 二. 三.", "(一) (二) (三)"};
        for (String st : styles) {
            JButton b = popupOptionButton(st);
            b.addActionListener(e -> {
                popup.setVisible(false);
                insertNumberedSequence(st);
            });
            grid.add(b);
        }
        popup.add(grid);
        popup.showFrom(numberedBtn, false);
    }

    private void insertNumberedSequence(String pattern) {
        String first = pattern.startsWith("1)") ? "1) "
            : pattern.startsWith("A.") ? "A. "
            : pattern.startsWith("I.") ? "I. "
            : pattern.startsWith("01.") ? "01. "
            : pattern.startsWith("一.") ? "一. "
            : pattern.startsWith("(一)") ? "(一) "
            : "1. ";
        insertPrefix(first, true);
    }

    private void insertHyperlinkDialog() {
        JTextField labelField = new JTextField(editorPane.getSelectedText() != null ? editorPane.getSelectedText() : "", 24);
        JTextField urlField = new JTextField("https://", 24);
        JPanel p = new JPanel(new GridLayout(0, 1, 4, 4));
        p.add(new JLabel("显示文字："));
        p.add(labelField);
        p.add(new JLabel("链接地址 (URL)："));
        p.add(urlField);
        if (JOptionPane.showConfirmDialog(this, p, "插入超链接", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String url = urlField.getText().trim();
        if (url.isEmpty()) return;
        String text = labelField.getText().trim().isEmpty() ? url : labelField.getText().trim();
        try {
            StyledDocument doc = editorPane.getStyledDocument();
            int s = editorPane.getSelectionStart();
            int e = editorPane.getSelectionEnd();
            if (e > s) doc.remove(s, e - s);
            SimpleAttributeSet a = defaultCharAttrs();
            a.addAttribute(ATTR_LINK, url);
            StyleConstants.setForeground(a, AppTheme.current().syntaxLink);
            StyleConstants.setUnderline(a, true);
            doc.insertString(s, text, a);
        } catch (BadLocationException ignored) {
        }
        editorPane.requestFocusInWindow();
    }

    private void showLineSpacingMenu() {
        LogActionMenu menu = new LogActionMenu();
        for (float f : new float[]{1.0f, 1.25f, 1.5f, 1.75f, 2.0f}) {
            addMenuItem(menu, "行距 " + f + " 倍", null, () -> applyLineSpacing(f - 1.0f));
        }
        menu.divider();
        addMenuItem(menu, "增加缩进", null, () -> adjustParagraphIndent(24f));
        addMenuItem(menu, "减少缩进", null, () -> adjustParagraphIndent(-24f));
        menu.showFrom(lineSpacingBtn, false);
    }

    private void applyLineSpacing(float extra) {
        SimpleAttributeSet para = new SimpleAttributeSet();
        StyleConstants.setLineSpacing(para, extra);
        applyParagraphAttrs(para);
    }

    private void showAlignMenu() {
        LogActionMenu menu = new LogActionMenu();
        addMenuItem(menu, "左对齐", null, () -> applyAlignment(StyleConstants.ALIGN_LEFT));
        addMenuItem(menu, "居中对齐", null, () -> applyAlignment(StyleConstants.ALIGN_CENTER));
        addMenuItem(menu, "右对齐", null, () -> applyAlignment(StyleConstants.ALIGN_RIGHT));
        menu.showFrom(alignBtn, false);
    }

    private void applyAlignment(int align) {
        SimpleAttributeSet para = new SimpleAttributeSet();
        StyleConstants.setAlignment(para, align);
        applyParagraphAttrs(para);
    }

    private void adjustParagraphIndent(float delta) {
        StyledDocument doc = editorPane.getStyledDocument();
        Element para = doc.getParagraphElement(editorPane.getSelectionStart());
        float cur = StyleConstants.getLeftIndent(para.getAttributes());
        SimpleAttributeSet next = new SimpleAttributeSet();
        StyleConstants.setLeftIndent(next, Math.max(0f, Math.min(240f, cur + delta)));
        applyParagraphAttrs(next);
    }

    private void applyParagraphAttrs(AttributeSet para) {
        StyledDocument doc = editorPane.getStyledDocument();
        int start = editorPane.getSelectionStart();
        int end = editorPane.getSelectionEnd();
        doc.setParagraphAttributes(start, Math.max(1, end - start), para, false);
        editorPane.requestFocusInWindow();
    }

    private void setPageWidthMode(String mode) {
        pageWidthMode = mode;
        updatePaperLayout();
        int padX = "standard".equals(mode) ? 110 : "wide".equals(mode) ? 56 : 24;
        previewPane.setMargin(new Insets(24, Math.max(32, padX), 32, Math.max(32, padX)));
        revalidate();
        repaint();
    }

    void toggleOutline() {
        showOutline = !showOutline;
        outlinePanel.setVisible(showOutline);
        if (showOutline) refreshOutline();
        revalidate();
        repaint();
    }

    void refreshOutline() {
        if (!showOutline) return;
        outlineModel.clear();
        outlineOffsets.clear();
        StyledDocument doc = editorPane.getStyledDocument();
        Element root = doc.getDefaultRootElement();
        try {
            for (int i = 0; i < root.getElementCount(); i++) {
                Element para = root.getElement(i);
                int s = para.getStartOffset();
                int e = Math.min(para.getEndOffset() - 1, doc.getLength());
                if (e <= s) continue;
                String line = doc.getText(s, e - s).trim();
                if (line.isEmpty()) continue;
                Object hObj = para.getElement(0).getAttributes().getAttribute(ATTR_HEADING);
                int h = hObj instanceof Number ? ((Number) hObj).intValue() : 0;
                if (h > 0) {
                    String indent = String.join("", Collections.nCopies(Math.max(0, h - 1), "  "));
                    outlineModel.addElement(indent + line);
                    outlineOffsets.add(s);
                } else if (line.startsWith("#")) {
                    outlineModel.addElement(line);
                    outlineOffsets.add(s);
                }
            }
        } catch (BadLocationException ignored) {
        }
    }

    private static boolean isLightColor(Color c) {
        if (c == null) return false;
        double lum = 0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue();
        return lum > 165.0;
    }

    void applyColor(Color color, boolean background) {
        MutableAttributeSet attr = new SimpleAttributeSet();
        AttributeSet cur = activeTypingAttributes();
        Object existingFg = cur != null ? cur.getAttribute(ATTR_CUSTOM_FG) : null;
        boolean hasCustomFg = existingFg instanceof String && !((String) existingFg).isEmpty();
        if (background) {
            if (color == null) {
                attr.addAttribute(ATTR_CUSTOM_BG, "");
                StyleConstants.setBackground(attr, editorPane.getBackground());
                if (!hasCustomFg) StyleConstants.setForeground(attr, Desktop.TEXT);
            } else {
                attr.addAttribute(ATTR_CUSTOM_BG, AppTheme.hex(color));
                StyleConstants.setBackground(attr, color);
                if (!hasCustomFg && isLightColor(color)) {
                    StyleConstants.setForeground(attr, new Color(0x1F, 0x23, 0x29));
                }
                lastHlIndicator = color;
                hlColorBtn.repaint();
            }
        } else {
            if (color == null) {
                attr.addAttribute(ATTR_CUSTOM_FG, "");
                StyleConstants.setForeground(attr, Desktop.TEXT);
            } else {
                attr.addAttribute(ATTR_CUSTOM_FG, AppTheme.hex(color));
                StyleConstants.setForeground(attr, color);
                lastFgIndicator = color;
                fgColorBtn.repaint();
            }
        }
        setSelectionOrInputAttributes(attr, false);
        if (!editorPane.isFocusOwner()) editorPane.requestFocusInWindow();
    }

    private void setSelectionOrInputAttributes(AttributeSet attr, boolean replace) {
        int start = editorPane.getSelectionStart();
        int end = editorPane.getSelectionEnd();
        StyledDocument doc = editorPane.getStyledDocument();
        if (end > start) {
            doc.setCharacterAttributes(start, end - start, attr, replace);
        }
        StyledEditorKit kit = (StyledEditorKit) editorPane.getEditorKit();
        MutableAttributeSet input = kit.getInputAttributes();
        if (replace) input.removeAttributes(input);
        input.addAttributes(attr);
        if (Boolean.FALSE.equals(attr.getAttribute(ATTR_CODE))) {
            input.removeAttribute(ATTR_CODE);
        }
        syncToolbarStateFrom(end > start ? doc.getCharacterElement(start).getAttributes() : input);
    }

    RichTableBlock insertTable(int rows, int cols) {
        int r = Math.max(2, Math.min(20, rows));
        int c = Math.max(2, Math.min(10, cols));
        List<List<String>> data = new ArrayList<>();
        List<String> header = new ArrayList<>();
        for (int j = 0; j < c; j++) header.add("列 " + (j + 1));
        data.add(header);
        for (int i = 1; i < r; i++) {
            List<String> row = new ArrayList<>();
            for (int j = 0; j < c; j++) row.add("");
            data.add(row);
        }
        if ("code".equals(viewMode)) {
            RichTableBlock tmp = new RichTableBlock(data, false);
            insertPlain("\n" + tmp.toMarkdown() + "\n");
            return null;
        }
        RichTableBlock block = new RichTableBlock(data, true);
        insertEmbeddedBlock(block, ATTR_TABLE);
        return block;
    }

    RichCalloutBlock insertCallout(String tone, String text) {
        if ("code".equals(viewMode)) {
            insertPlain("\n> " + (text == null ? "" : text) + "\n");
            return null;
        }
        RichCalloutBlock block = new RichCalloutBlock(tone, text, true);
        insertEmbeddedBlock(block, ATTR_CALLOUT);
        return block;
    }

    private void insertEmbeddedBlock(JComponent block, String attrKey) {
        try {
            StyledDocument doc = editorPane.getStyledDocument();
            int pos = editorPane.getCaretPosition();
            if (pos > 0 && !"\n".equals(doc.getText(pos - 1, 1))) {
                doc.insertString(pos, "\n", defaultCharAttrs());
                pos++;
            }
            SimpleAttributeSet attrs = new SimpleAttributeSet();
            StyleConstants.setComponent(attrs, block);
            attrs.addAttribute(attrKey, block);
            doc.insertString(pos, " ", attrs);
            doc.insertString(pos + 1, "\n", defaultCharAttrs());
            editorPane.setCaretPosition(Math.min(doc.getLength(), pos + 2));
            editorPane.revalidate();
            editorPane.repaint();
            scheduleSave();
        } catch (BadLocationException ignored) {
        }
    }

    private void removeEmbeddedBlock(JComponent block, String attrKey) {
        StyledDocument doc = editorPane.getStyledDocument();
        Element root = doc.getDefaultRootElement();
        try {
            for (int i = 0; i < root.getElementCount(); i++) {
                Element para = root.getElement(i);
                for (int j = 0; j < para.getElementCount(); j++) {
                    Element run = para.getElement(j);
                    if (run.getAttributes().getAttribute(attrKey) == block) {
                        int s = run.getStartOffset();
                        int len = Math.max(1, run.getEndOffset() - s);
                        if (s + len < doc.getLength() && "\n".equals(doc.getText(s + len, 1))) len++;
                        doc.remove(s, Math.min(len, doc.getLength() - s));
                        editorPane.revalidate();
                        editorPane.repaint();
                        scheduleSave();
                        return;
                    }
                }
            }
        } catch (BadLocationException ignored) {
        }
    }

    private int blockContentWidth() {
        int hostW = editorScroll.getViewport().getWidth();
        if (hostW <= 0) hostW = paperSheet.getWidth();
        if (hostW <= 0) hostW = 740;
        Insets m = editorPane.getMargin();
        int pad = m == null ? 64 : (m.left + m.right + 16);
        return Math.max(380, Math.min(760, hostW - pad));
    }

    private void insertPrefix(String prefix) {
        insertPrefix(prefix, false);
    }

    private void insertPrefix(String prefix, boolean sequential) {
        try {
            StyledDocument doc = editorPane.getStyledDocument();
            int selStart = editorPane.getSelectionStart();
            int selEnd = editorPane.getSelectionEnd();
            Element root = doc.getDefaultRootElement();
            int firstPara = root.getElementIndex(selStart);
            int lastPara = root.getElementIndex(selEnd > selStart ? selEnd - 1 : selStart);
            if (firstPara == lastPara) {
                Element para = root.getElement(firstPara);
                int lineStart = para.getStartOffset();
                String existing = doc.getText(lineStart, Math.min(prefix.length(), doc.getLength() - lineStart));
                if (existing.equals(prefix)) {
                    doc.remove(lineStart, prefix.length());
                } else {
                    doc.insertString(lineStart, prefix, defaultCharAttrs());
                }
            } else {
                String current = prefix;
                for (int idx = firstPara; idx <= lastPara; idx++) {
                    Element para = root.getElement(idx);
                    int lineStart = para.getStartOffset();
                    doc.insertString(lineStart, current, defaultCharAttrs());
                    if (sequential) {
                        String[] next = parseListContinuation(current + "x");
                        if (next != null) current = next[1];
                    }
                }
            }
        } catch (BadLocationException ignored) {
        }
        editorPane.requestFocusInWindow();
    }

    private void insertPlain(String text) {
        try {
            StyledDocument doc = editorPane.getStyledDocument();
            doc.insertString(editorPane.getCaretPosition(), text, defaultCharAttrs());
        } catch (BadLocationException ignored) {
        }
        editorPane.requestFocusInWindow();
    }

    private void toggleCheckboxAtPoint(Point pt) {
        int offset = editorPane.viewToModel(pt);
        if (offset < 0) return;
        StyledDocument doc = editorPane.getStyledDocument();
        Element para = doc.getParagraphElement(offset);
        int start = para.getStartOffset();
        if (offset - start > 3) return;
        try {
            String ch = doc.getText(start, 1);
            if ("☐".equals(ch)) {
                doc.remove(start, 1);
                doc.insertString(start, "☑", defaultCharAttrs());
            } else if ("☑".equals(ch)) {
                doc.remove(start, 1);
                doc.insertString(start, "☐", defaultCharAttrs());
            }
        } catch (BadLocationException ignored) {
        }
    }

    private void insertImageFromFile() {
        JFileChooser fc = new JFileChooser(StoragePaths.directory("Screenshots").toFile());
        fc.setFileFilter(new FileNameExtensionFilter("图片文件 (PNG, JPG, GIF)", "png", "jpg", "jpeg", "gif"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            BufferedImage img = ImageIO.read(fc.getSelectedFile());
            if (img != null) insertBufferedImage(img);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "读取图片失败：" + ex.getMessage());
        }
    }

    private void insertBufferedImage(BufferedImage img) throws Exception {
        int maxW = 540;
        Image scaled = img.getWidth() > maxW
            ? img.getScaledInstance(maxW, Math.max(1, img.getHeight() * maxW / img.getWidth()), Image.SCALE_SMOOTH)
            : img;
        BufferedImage finalImg = toBufferedImage(scaled);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(finalImg, "png", baos);
        String b64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        SimpleAttributeSet attrs = new SimpleAttributeSet();
        StyleConstants.setIcon(attrs, new ImageIcon(finalImg));
        attrs.addAttribute(ATTR_IMAGE_B64, b64);
        StyledDocument doc = editorPane.getStyledDocument();
        int pos = editorPane.getCaretPosition();
        doc.insertString(pos, " ", attrs);
        doc.insertString(pos + 1, "\n", defaultCharAttrs());
    }

    private static BufferedImage toBufferedImage(Image img) {
        if (img instanceof BufferedImage) return (BufferedImage) img;
        int w = Math.max(1, img.getWidth(null));
        int h = Math.max(1, img.getHeight(null));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return out;
    }

    private void changeBaseFontSize(int delta) {
        baseFontSize = Math.max(11, Math.min(26, baseFontSize + delta));
        if (activeNote != null) {
            snapshotActiveNote();
            openNote(activeNote);
        }
    }

    private void syncToolbarState() {
        syncToolbarStateFrom(activeTypingAttributes());
    }

    private void syncToolbarStateFrom(AttributeSet a) {
        if (a == null) return;
        boldBtn.setSelected(StyleConstants.isBold(a));
        italicBtn.setSelected(StyleConstants.isItalic(a));
        underlineBtn.setSelected(StyleConstants.isUnderline(a));
        strikeBtn.setSelected(StyleConstants.isStrikeThrough(a));
        codeBtn.setSelected(Boolean.TRUE.equals(a.getAttribute(ATTR_CODE)));
    }

    /** Converts plain Markdown lines in the current document into styled rich text. */
    void convertMarkdownInDocument() {
        try {
            String raw = editorPane.getDocument().getText(0, editorPane.getDocument().getLength());
            StyledDocument doc = new DefaultStyledDocument();
            for (String line : raw.split("\\r?\\n", -1)) {
                if (line.startsWith("### ")) {
                    appendStyledLine(doc, line.substring(4), 3);
                } else if (line.startsWith("## ")) {
                    appendStyledLine(doc, line.substring(3), 2);
                } else if (line.startsWith("# ")) {
                    appendStyledLine(doc, line.substring(2), 1);
                } else if (line.matches("^[-*]\\s*\\[ \\]\\s+.*")) {
                    appendInlineMarkdown(doc, "☐ " + line.replaceFirst("^[-*]\\s*\\[ \\]\\s+", ""));
                } else if (line.matches("^[-*]\\s*\\[[xX]\\]\\s+.*")) {
                    appendInlineMarkdown(doc, "☑ " + line.replaceFirst("^[-*]\\s*\\[[xX]\\]\\s+", ""));
                } else if (line.startsWith("- ") || line.startsWith("* ")) {
                    appendInlineMarkdown(doc, "• " + line.substring(2));
                } else {
                    appendInlineMarkdown(doc, line);
                }
            }
            installDocument(doc);
            snapshotActiveNote();
            saveState();
        } catch (Exception ignored) {
        }
    }

    private void appendStyledLine(StyledDocument doc, String text, int heading) throws BadLocationException {
        SimpleAttributeSet attrs = defaultCharAttrs();
        attrs.addAttribute(ATTR_HEADING, heading);
        StyleConstants.setBold(attrs, true);
        StyleConstants.setFontSize(attrs, heading == 1 ? baseFontSize + 9 : heading == 2 ? baseFontSize + 5 : baseFontSize + 2);
        doc.insertString(doc.getLength(), text + "\n", attrs);
    }

    private static final Pattern INLINE_MD = Pattern.compile("(\\*\\*[^*]+\\*\\*|`[^`]+`)");

    private void appendInlineMarkdown(StyledDocument doc, String line) throws BadLocationException {
        Matcher m = INLINE_MD.matcher(line);
        int idx = 0;
        while (m.find()) {
            if (m.start() > idx) doc.insertString(doc.getLength(), line.substring(idx, m.start()), defaultCharAttrs());
            String tok = m.group();
            SimpleAttributeSet attrs = defaultCharAttrs();
            if (tok.startsWith("**")) {
                StyleConstants.setBold(attrs, true);
                doc.insertString(doc.getLength(), tok.substring(2, tok.length() - 2), attrs);
            } else {
                AppTheme.Spec theme = AppTheme.current();
                attrs.addAttribute(ATTR_CODE, true);
                StyleConstants.setFontFamily(attrs, "JetBrains Mono");
                StyleConstants.setForeground(attrs, inlineCodeFg(theme));
                StyleConstants.setBackground(attrs, inlineCodeBg(theme));
                doc.insertString(doc.getLength(), tok.substring(1, tok.length() - 1), attrs);
            }
            idx = m.end();
        }
        if (idx < line.length()) doc.insertString(doc.getLength(), line.substring(idx), defaultCharAttrs());
        doc.insertString(doc.getLength(), "\n", defaultCharAttrs());
    }

    private SimpleAttributeSet defaultCharAttrs() {
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setFontFamily(a, "code".equals(viewMode) ? "JetBrains Mono" : "Microsoft YaHei UI");
        StyleConstants.setFontSize(a, baseFontSize);
        StyleConstants.setForeground(a, Desktop.TEXT);
        return a;
    }

    private void installDocument(StyledDocument doc) {
        loadingDoc = true;
        try {
            undoManager.discardAllEdits();
            doc.addUndoableEditListener(undoManager);
            doc.addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { onDocEdited(); }
                @Override public void removeUpdate(DocumentEvent e) { onDocEdited(); }
                @Override public void changedUpdate(DocumentEvent e) {
                    if (!applyingHighlight && !loadingDoc) onDocEdited();
                }
            });
            editorPane.setStyledDocument(doc);
            editorPane.setCaretPosition(0);
            updateStatusBar();
            updateCursorLabel();
        } finally {
            loadingDoc = false;
        }
        if ("code".equals(viewMode)) applySublimeSyntaxHighlighting();
    }

    private void onDocEdited() {
        if (loadingDoc || applyingHighlight) return;
        lastSyncFeedback = "";
        if (activeNote != null && activeNote.hasSourceFile()) {
            try {
                StyledDocument d = editorPane.getStyledDocument();
                String cur = normalizeNewlines(d.getText(0, d.getLength()));
                activeNote.localDirty = activeNote.syncedPlain == null || !cur.equals(activeNote.syncedPlain);
            } catch (BadLocationException ignored) {
                activeNote.localDirty = true;
            }
            updateSourceActionButtons();
        }
        updateStatusBar();
        lineGutter.repaint();
        minimap.repaint();
        if ("code".equals(viewMode)) highlightTimer.restart();
        scheduleSave();
    }

    private void updateCursorLabel() {
        int pos = Math.min(editorPane.getCaretPosition(), editorPane.getDocument().getLength());
        Element root = editorPane.getDocument().getDefaultRootElement();
        int line = root.getElementIndex(pos);
        int col = pos - root.getElement(line).getStartOffset();
        cursorLabel.setText("第 " + (line + 1) + " 行，第 " + (col + 1) + " 列");
        cursorLabel.setForeground(Desktop.MUTED);
    }

    private void updateStatusBar() {
        int chars = editorPane.getDocument().getLength();
        int lines = editorPane.getDocument().getDefaultRootElement().getElementCount();
        String when = activeNote == null ? "" : new SimpleDateFormat("HH:mm").format(new Date(activeNote.updatedAt));
        String fullWhen = activeNote == null ? "" : new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(activeNote.updatedAt));
        String modeDesc = "code".equals(viewMode)
            ? "代码 / Markdown · Ctrl+F 查找 · Ctrl+点击打开链接"
            : "preview".equals(viewMode)
                ? "纯净预览 · 点击链接跳转"
                : "富文本编辑 · 支持 Ctrl+V 保留原格式与贴图";
        String syncPart = (lastSyncFeedback != null && !lastSyncFeedback.isEmpty()) ? "   ·   " + lastSyncFeedback : "";
        statusLabel.setText(modeDesc + "   ·   " + lines + " 行 · " + chars + " 字" + syncPart);
        statusLabel.setForeground(Desktop.MUTED);
        docMetaLabel.setText((when.isEmpty() ? "" : "更新于 " + fullWhen + "   ·   ") + chars + " 字   ·   " + ("preview".equals(viewMode) ? "只读预览" : "富文本 · 回车自动续接列表"));
        docMetaLabel.setForeground(Desktop.MUTED);
        noteCountBadge.setText(notes.size() + " 篇");
    }

    private void scheduleSave() {
        if (loadingDoc) return;
        if (activeNote != null) activeNote.updatedAt = System.currentTimeMillis();
        noteList.repaint();
        saveTimer.restart();
    }

    void snapshotActiveNote() {
        if (activeNote == null || activeNote.isWebDoc()) return;
        snapshotDocumentToNote(editorPane.getStyledDocument(), activeNote, !"code".equals(viewMode));
    }

    void snapshotDocumentToNote(StyledDocument doc, Note target, boolean richMode) {
        if (target == null || doc == null) return;
        List<Map<String, Object>> serialized = new ArrayList<>();
        StringBuilder plainOut = new StringBuilder();
        boolean hasEmbedded = false;
        try {
            Element root = doc.getDefaultRootElement();
            for (int i = 0; i < root.getElementCount(); i++) {
                Element para = root.getElement(i);
                for (int j = 0; j < para.getElementCount(); j++) {
                    Element run = para.getElement(j);
                    int s = run.getStartOffset();
                    int e = Math.min(run.getEndOffset(), doc.getLength());
                    if (e <= s) continue;
                    String text = doc.getText(s, e - s);
                    AttributeSet a = run.getAttributes();
                    Map<String, Object> item = new LinkedHashMap<>();
                    if (richMode && a.getAttribute(ATTR_TABLE) instanceof RichTableBlock) {
                        RichTableBlock tb = (RichTableBlock) a.getAttribute(ATTR_TABLE);
                        hasEmbedded = true;
                        item.put("t", " ");
                        item.put("table", tb.toData());
                        plainOut.append(tb.toMarkdown());
                        serialized.add(item);
                        continue;
                    }
                    if (richMode && a.getAttribute(ATTR_CALLOUT) instanceof RichCalloutBlock) {
                        RichCalloutBlock cb = (RichCalloutBlock) a.getAttribute(ATTR_CALLOUT);
                        hasEmbedded = true;
                        Map<String, Object> cm = new LinkedHashMap<>();
                        cm.put("tone", cb.tone);
                        cm.put("text", cb.getText());
                        item.put("t", " ");
                        item.put("callout", cm);
                        plainOut.append("> ").append(cb.getText().replace("\n", "\n> "));
                        serialized.add(item);
                        continue;
                    }
                    item.put("t", text);
                    plainOut.append(text);
                    if (richMode) {
                        if (StyleConstants.isBold(a)) item.put("b", true);
                        if (StyleConstants.isItalic(a)) item.put("i", true);
                        if (StyleConstants.isUnderline(a)) item.put("u", true);
                        if (StyleConstants.isStrikeThrough(a)) item.put("s", true);
                        if (Boolean.TRUE.equals(a.getAttribute(ATTR_CODE))) item.put("code", true);
                        Object hd = a.getAttribute(ATTR_HEADING);
                        if (hd instanceof Number && ((Number) hd).intValue() > 0) item.put("h", ((Number) hd).intValue());
                        String ff = StyleConstants.getFontFamily(a);
                        if (ff != null && !"Microsoft YaHei UI".equals(ff)) item.put("ff", ff);
                        int fs = StyleConstants.getFontSize(a);
                        if (fs > 0 && fs != baseFontSize && !(hd instanceof Number && ((Number) hd).intValue() > 0)) item.put("fs", fs);
                        Object lnk = a.getAttribute(ATTR_LINK);
                        if (lnk instanceof String && !((String) lnk).isEmpty()) item.put("lnk", lnk);
                        Object fg = a.getAttribute(ATTR_CUSTOM_FG);
                        if (fg instanceof String && !((String) fg).isEmpty()) item.put("fg", fg);
                        Object bg = a.getAttribute(ATTR_CUSTOM_BG);
                        if (bg instanceof String && !((String) bg).isEmpty()) item.put("bg", bg);
                        Object img = a.getAttribute(ATTR_IMAGE_B64);
                        if (img instanceof String && !((String) img).isEmpty()) item.put("img", img);
                    }
                    serialized.add(item);
                }
            }
            target.plainPreview = hasEmbedded ? plainOut.toString() : doc.getText(0, doc.getLength());
            target.runs = serialized;
        } catch (BadLocationException ignored) {
        }
    }

    StyledDocument buildDocumentForNote(Note note, boolean richMode, boolean editableBlocks) {
        StyledDocument doc = new DefaultStyledDocument();
        AppTheme.Spec theme = AppTheme.current();
        try {
            if (!richMode || note.runs.isEmpty()) {
                if (!note.plainPreview.isEmpty()) {
                    SimpleAttributeSet base = new SimpleAttributeSet();
                    StyleConstants.setFontFamily(base, richMode ? "Microsoft YaHei UI" : "JetBrains Mono");
                    StyleConstants.setFontSize(base, baseFontSize);
                    StyleConstants.setForeground(base, Desktop.TEXT);
                    doc.insertString(0, note.plainPreview, base);
                }
            } else {
                for (Map<String, Object> run : note.runs) {
                    if (run.get("table") != null) {
                        List<List<String>> rows = parseTableRows(run.get("table"));
                        if (rows != null) {
                            RichTableBlock tb = new RichTableBlock(rows, editableBlocks);
                            SimpleAttributeSet ta = new SimpleAttributeSet();
                            StyleConstants.setComponent(ta, tb);
                            ta.addAttribute(ATTR_TABLE, tb);
                            doc.insertString(doc.getLength(), " ", ta);
                            continue;
                        }
                    }
                    if (run.get("callout") instanceof Map) {
                        Map<?, ?> cm = (Map<?, ?>) run.get("callout");
                        String tone = Objects.toString(cm.get("tone"), "info");
                        String ctext = Objects.toString(cm.get("text"), "");
                        RichCalloutBlock cb = new RichCalloutBlock(tone, ctext, editableBlocks);
                        SimpleAttributeSet ca = new SimpleAttributeSet();
                        StyleConstants.setComponent(ca, cb);
                        ca.addAttribute(ATTR_CALLOUT, cb);
                        doc.insertString(doc.getLength(), " ", ca);
                        continue;
                    }
                    String text = Objects.toString(run.get("t"), "");
                    SimpleAttributeSet a = new SimpleAttributeSet();
                    StyleConstants.setFontFamily(a, "Microsoft YaHei UI");
                    StyleConstants.setFontSize(a, baseFontSize);
                    StyleConstants.setForeground(a, Desktop.TEXT);
                    if (Boolean.TRUE.equals(run.get("b"))) StyleConstants.setBold(a, true);
                    if (Boolean.TRUE.equals(run.get("i"))) StyleConstants.setItalic(a, true);
                    if (Boolean.TRUE.equals(run.get("u"))) StyleConstants.setUnderline(a, true);
                    if (Boolean.TRUE.equals(run.get("s"))) StyleConstants.setStrikeThrough(a, true);
                    if (Boolean.TRUE.equals(run.get("code"))) {
                        a.addAttribute(ATTR_CODE, true);
                        StyleConstants.setFontFamily(a, "JetBrains Mono");
                        StyleConstants.setForeground(a, inlineCodeFg(theme));
                        StyleConstants.setBackground(a, inlineCodeBg(theme));
                    }
                    if (run.get("h") instanceof Number) {
                        int h = ((Number) run.get("h")).intValue();
                        a.addAttribute(ATTR_HEADING, h);
                        StyleConstants.setBold(a, true);
                        int[] sizes = {0, baseFontSize + 12, baseFontSize + 8, baseFontSize + 5, baseFontSize + 3, baseFontSize + 1, baseFontSize};
                        StyleConstants.setFontSize(a, h >= 1 && h <= 6 ? sizes[h] : baseFontSize);
                    }
                    if (run.get("ff") instanceof String) StyleConstants.setFontFamily(a, run.get("ff").toString());
                    if (run.get("fs") instanceof Number) StyleConstants.setFontSize(a, ((Number) run.get("fs")).intValue());
                    if (run.get("lnk") instanceof String && !((String) run.get("lnk")).isEmpty()) {
                        a.addAttribute(ATTR_LINK, run.get("lnk").toString());
                        StyleConstants.setForeground(a, theme.syntaxLink);
                        StyleConstants.setUnderline(a, true);
                    }
                    if (run.get("fg") instanceof String && !((String) run.get("fg")).isEmpty()) {
                        String hex = run.get("fg").toString();
                        a.addAttribute(ATTR_CUSTOM_FG, hex);
                        StyleConstants.setForeground(a, Color.decode(hex));
                    }
                    if (run.get("bg") instanceof String && !((String) run.get("bg")).isEmpty()) {
                        String hex = run.get("bg").toString();
                        Color bgCol = Color.decode(hex);
                        a.addAttribute(ATTR_CUSTOM_BG, hex);
                        StyleConstants.setBackground(a, bgCol);
                        if (!(run.get("fg") instanceof String && !((String) run.get("fg")).isEmpty()) && isLightColor(bgCol)) {
                            StyleConstants.setForeground(a, new Color(0x1F, 0x23, 0x29));
                        }
                    }
                    if (run.get("img") instanceof String && !((String) run.get("img")).isEmpty()) {
                        String b64 = run.get("img").toString();
                        byte[] bytes = Base64.getDecoder().decode(b64);
                        BufferedImage bi = ImageIO.read(new ByteArrayInputStream(bytes));
                        if (bi != null) {
                            StyleConstants.setIcon(a, new ImageIcon(bi));
                            a.addAttribute(ATTR_IMAGE_B64, b64);
                        }
                    }
                    doc.insertString(doc.getLength(), text, a);
                }
            }
        } catch (Exception ignored) {
        }
        return doc;
    }

    void openNote(Note note) {
        activeNote = note;
        boolean web = note.isWebDoc();
        modeSegment.setVisible(!web);
        outlineToggleBtn.setVisible(!web);
        exportBtn.setVisible(!web);
        footerBar.setVisible(!web);
        if (web) {
            formatBar.setVisible(false);
            externalChangeBanner.setVisible(false);
            refreshSourceBtn.setVisible(false);
            saveSourceBtn.setVisible(false);
            CardLayout cl = (CardLayout) editorCenterHost.getLayout();
            cl.show(editorCenterHost, "webdoc");
            noteCountBadge.setText(notes.size() + " 篇");
            refreshNoteList();
            loadInWebBrowser(note.webUrl);
            revalidate();
            repaint();
            return;
        }
        if (webBrowser != null) {
            webBrowser.setWindowVisibility(false);
        }
        externalChangeBanner.setVisible(false);
        lastSyncFeedback = "";
        boolean prevLoading = loadingDoc;
        loadingDoc = true;
        try {
            titleField.setText(note.title);
            syncingSyntax = true;
            try {
                syntaxBox.setSelectedItem(note.syntax);
            } finally {
                syncingSyntax = false;
            }
        } finally {
            loadingDoc = prevLoading;
        }
        CardLayout cl = (CardLayout) editorCenterHost.getLayout();
        cl.show(editorCenterHost, "preview".equals(viewMode) ? "preview" : "editor");
        syncChromeForViewMode();
        updateSourceActionButtons();
        StyledDocument doc = buildDocumentForNote(note, !"code".equals(viewMode), true);
        installDocument(doc);
        refreshNoteList();
        if ("preview".equals(viewMode)) renderPreviewDocument();
        if (!reloadingExternal && note.hasSourceFile()) {
            checkActiveExternalFileChange(false);
        }
    }

    static String normalizeNewlines(String s) {
        if (s == null || s.isEmpty()) return "";
        String t = s.startsWith("\ufeff") ? s.substring(1) : s;
        return t.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static long safeFileMtime(String pathStr) {
        if (pathStr == null || pathStr.trim().isEmpty()) return 0L;
        try {
            Path p = Paths.get(pathStr);
            if (Files.isRegularFile(p)) return Files.getLastModifiedTime(p).toMillis();
        } catch (Exception ignored) {
        }
        return 0L;
    }

    private void showSyncFeedback(String msg) {
        lastSyncFeedback = msg == null ? "" : msg;
        updateStatusBar();
        if (owner != null && msg != null && !msg.isEmpty()) {
            owner.globalMessage(msg);
        }
    }

    private void updateSourceActionButtons() {
        boolean linked = activeNote != null && activeNote.hasSourceFile();
        refreshSourceBtn.setVisible(linked);
        boolean writable = linked && !activeNote.isBinarySourceFile();
        saveSourceBtn.setVisible(writable);
        if (linked) {
            String src = activeNote.sourcePath;
            refreshSourceBtn.setToolTipText("从本地原文件重新加载 (F5) · " + src);
            if (writable) {
                boolean dirty = activeNote.localDirty;
                saveSourceBtn.setText(dirty ? "保存回原文件 ●" : "保存回原文件");
                saveSourceBtn.setToolTipText("将当前内容写回本地原文件 (Ctrl+S) · " + src);
                AppTheme.Spec theme = AppTheme.current();
                if (dirty) {
                    saveSourceBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
                    saveSourceBtn.setForeground(theme.accent);
                    String tint = AppTheme.hex(AppTheme.blend(theme.bg, theme.accent, theme.dark ? 0.24f : 0.14f));
                    String hover = AppTheme.hex(AppTheme.blend(theme.bg, theme.accent, theme.dark ? 0.34f : 0.22f));
                    saveSourceBtn.putClientProperty("FlatLaf.style",
                        "arc: 6; background: " + tint + "; hoverBackground: " + hover
                        + "; foreground: " + AppTheme.hex(theme.accent) + "; borderWidth: 0");
                } else {
                    saveSourceBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
                    styleGhostButton(saveSourceBtn, Desktop.TEXT);
                }
            }
        }
        topHeaderBar.revalidate();
        topHeaderBar.repaint();
    }

    private void dismissExternalConflict() {
        if (activeNote != null && activeNote.hasSourceFile()) {
            activeNote.dismissedConflictMtime = safeFileMtime(activeNote.sourcePath);
        }
        externalChangeBanner.setVisible(false);
        revalidate();
        repaint();
    }

    boolean reloadActiveFromSource(boolean manual) {
        return checkActiveExternalFileChange(manual);
    }

    boolean checkActiveExternalFileChange(boolean manual) {
        if (reloadingExternal || activeNote == null || !activeNote.hasSourceFile()) {
            if (!manual && externalChangeBanner.isVisible()) {
                externalChangeBanner.setVisible(false);
                revalidate();
                repaint();
            }
            return false;
        }
        Path p;
        try {
            p = Paths.get(activeNote.sourcePath);
        } catch (Exception ex) {
            if (manual) showSyncFeedback("原文件路径无效：" + activeNote.sourcePath);
            return false;
        }
        if (!Files.isRegularFile(p)) {
            if (manual) showSyncFeedback("原文件不存在或已移动：" + p.getFileName());
            return false;
        }
        long diskMtime;
        try {
            diskMtime = Files.getLastModifiedTime(p).toMillis();
        } catch (Exception ex) {
            if (manual) showSyncFeedback("无法读取原文件时间：" + ex.getMessage());
            return false;
        }
        if (!manual && activeNote.sourceMtime > 0L && diskMtime == activeNote.sourceMtime) {
            return false;
        }
        try {
            String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
            boolean isBinary = lower.endsWith(".docx") || lower.endsWith(".html") || lower.endsWith(".htm");
            String freshPlain;
            List<Map<String, Object>> freshRuns = null;
            boolean usesCrlf = false;
            if (lower.endsWith(".docx")) {
                NoteDocImporter.ParsedDoc parsed = NoteDocImporter.parseDocx(p);
                freshPlain = parsed.plainPreview;
                freshRuns = new ArrayList<>(parsed.runs);
            } else if (lower.endsWith(".html") || lower.endsWith(".htm")) {
                String raw = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                NoteDocImporter.ParsedDoc parsed = NoteDocImporter.parseHtml(raw, p.getFileName().toString().replaceFirst("(?i)\\.html?$", ""));
                freshPlain = parsed.plainPreview;
                freshRuns = new ArrayList<>(parsed.runs);
            } else {
                String raw = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                usesCrlf = raw.contains("\r\n");
                freshPlain = normalizeNewlines(raw);
            }

            String curNormalized;
            try {
                StyledDocument curDoc = editorPane.getStyledDocument();
                curNormalized = normalizeNewlines(curDoc.getText(0, curDoc.getLength()));
            } catch (BadLocationException ex) {
                curNormalized = normalizeNewlines(activeNote.plainPreview);
            }
            String freshNormalized = normalizeNewlines(freshPlain);
            if (!isBinary && freshNormalized.equals(curNormalized)) {
                activeNote.sourceMtime = diskMtime;
                activeNote.syncedPlain = freshNormalized;
                activeNote.sourceUsesCrlf = usesCrlf;
                activeNote.localDirty = false;
                activeNote.dismissedConflictMtime = 0L;
                externalChangeBanner.setVisible(false);
                updateSourceActionButtons();
                if (manual) showSyncFeedback("已是最新内容 · " + new SimpleDateFormat("HH:mm:ss").format(new Date()));
                return false;
            }
            if (!manual && activeNote.localDirty) {
                if (activeNote.dismissedConflictMtime != diskMtime) {
                    externalChangeLabel.setText("外部文件「" + p.getFileName() + "」已更新，当前笔记有未写回的本地修改");
                    externalChangeBanner.setVisible(true);
                    revalidate();
                    repaint();
                }
                return false;
            }

            // Perform hot reload preserving caret offset & viewport scroll position
            int prevCaret = editorPane.getCaretPosition();
            Point prevScroll = editorScroll.getViewport().getViewPosition();
            reloadingExternal = true;
            try {
                activeNote.plainPreview = freshPlain;
                if (freshRuns != null) {
                    activeNote.runs = freshRuns;
                } else {
                    activeNote.runs.clear();
                }
                activeNote.sourceMtime = diskMtime;
                activeNote.syncedPlain = freshNormalized;
                activeNote.sourceUsesCrlf = usesCrlf;
                activeNote.localDirty = false;
                activeNote.dismissedConflictMtime = 0L;
                activeNote.updatedAt = System.currentTimeMillis();
                externalChangeBanner.setVisible(false);
                openNote(activeNote);
                int docLen = editorPane.getDocument().getLength();
                editorPane.setCaretPosition(Math.max(0, Math.min(prevCaret, docLen)));
                SwingUtilities.invokeLater(() -> {
                    Dimension viewSize = editorPane.getSize();
                    Dimension extent = editorScroll.getViewport().getExtentSize();
                    int maxY = Math.max(0, viewSize.height - extent.height);
                    int maxX = Math.max(0, viewSize.width - extent.width);
                    editorScroll.getViewport().setViewPosition(new Point(
                        Math.max(0, Math.min(prevScroll.x, maxX)),
                        Math.max(0, Math.min(prevScroll.y, maxY))));
                });
            } finally {
                reloadingExternal = false;
            }
            saveState();
            String now = new SimpleDateFormat("HH:mm:ss").format(new Date());
            showSyncFeedback((manual ? "已手动刷新原文件 · " : "已自动同步外部更新 · ") + now);
            return true;
        } catch (Exception ex) {
            if (manual) showSyncFeedback("刷新原文件失败：" + ex.getMessage());
            return false;
        }
    }

    boolean saveActiveNoteToSourceFile() {
        if (activeNote == null || !activeNote.hasSourceFile()) {
            showSyncFeedback("当前笔记未关联本地文件，可使用右上「导出」保存");
            return false;
        }
        if (activeNote.isBinarySourceFile()) {
            showSyncFeedback("Word / HTML 导入文档不支持直接覆盖原文件，请使用右上「导出」");
            return false;
        }
        Path p;
        try {
            p = Paths.get(activeNote.sourcePath);
        } catch (Exception ex) {
            showSyncFeedback("原文件路径无效：" + activeNote.sourcePath);
            return false;
        }
        try {
            snapshotActiveNote();
            String text;
            try {
                StyledDocument d = editorPane.getStyledDocument();
                text = normalizeNewlines(d.getText(0, d.getLength()));
            } catch (BadLocationException ex) {
                text = normalizeNewlines(activeNote.plainPreview);
            }
            String toWrite = activeNote.sourceUsesCrlf ? text.replace("\n", "\r\n") : text;
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            Files.write(p, toWrite.getBytes(StandardCharsets.UTF_8));
            activeNote.sourceMtime = Files.getLastModifiedTime(p).toMillis();
            activeNote.syncedPlain = text;
            activeNote.plainPreview = text;
            activeNote.localDirty = false;
            activeNote.dismissedConflictMtime = 0L;
            activeNote.updatedAt = System.currentTimeMillis();
            externalChangeBanner.setVisible(false);
            updateSourceActionButtons();
            saveState();
            String now = new SimpleDateFormat("HH:mm:ss").format(new Date());
            showSyncFeedback("已保存回原文件：" + p.getFileName() + " · " + now);
            return true;
        } catch (Exception ex) {
            showSyncFeedback("保存回原文件失败：" + ex.getMessage());
            return false;
        }
    }

    Note openExternalFile(Path file, String content) {
        String normalized = file == null ? "" : file.toAbsolutePath().normalize().toString();
        String name = file == null ? "外部文档" : file.getFileName().toString();
        boolean usesCrlf = content != null && content.contains("\r\n");
        String cleanContent = normalizeNewlines(content == null ? "" : content);
        long diskMtime = safeFileMtime(normalized);
        if (!normalized.isEmpty()) {
            for (Note existing : notes) {
                if (normalized.equalsIgnoreCase(existing.sourcePath)) {
                    snapshotActiveNote();
                    boolean sameContent = cleanContent.equals(normalizeNewlines(existing.plainPreview));
                    viewMode = "code";
                    syncChromeForViewMode();
                    if (sameContent || !existing.localDirty) {
                        existing.plainPreview = cleanContent;
                        existing.runs.clear();
                        existing.sourceMtime = diskMtime;
                        existing.syncedPlain = cleanContent;
                        existing.sourceUsesCrlf = usesCrlf;
                        existing.localDirty = false;
                        existing.dismissedConflictMtime = 0L;
                        if (!sameContent) existing.updatedAt = System.currentTimeMillis();
                        reloadingExternal = true;
                        try {
                            openNote(existing);
                        } finally {
                            reloadingExternal = false;
                        }
                        if (!sameContent) {
                            saveState();
                            showSyncFeedback("已同步外部更新 · " + new SimpleDateFormat("HH:mm:ss").format(new Date()));
                        }
                    } else {
                        reloadingExternal = true;
                        try {
                            openNote(existing);
                        } finally {
                            reloadingExternal = false;
                        }
                        externalChangeLabel.setText("外部文件「" + name + "」已更新，当前笔记有未写回的本地修改");
                        externalChangeBanner.setVisible(true);
                        revalidate();
                        repaint();
                    }
                    return existing;
                }
            }
        }
        snapshotActiveNote();
        Note n = new Note(name);
        n.sourcePath = normalized;
        n.sourceMtime = diskMtime;
        n.syncedPlain = cleanContent;
        n.sourceUsesCrlf = usesCrlf;
        n.localDirty = false;
        long maxCreated = 0;
        for (Note existing : notes) maxCreated = Math.max(maxCreated, existing.createdAt);
        if (n.createdAt <= maxCreated) {
            n.createdAt = maxCreated + 1;
            n.updatedAt = n.createdAt;
        }
        if (!cleanContent.isEmpty()) n.plainPreview = cleanContent;
        notes.add(0, n);
        viewMode = "code";
        syncChromeForViewMode();
        reloadingExternal = true;
        try {
            openNote(n);
        } finally {
            reloadingExternal = false;
        }
        saveState();
        return n;
    }

    void createNewNote(String title, String initialText) {
        snapshotActiveNote();
        Note n = new Note(title);
        long maxCreated = 0;
        for (Note existing : notes) maxCreated = Math.max(maxCreated, existing.createdAt);
        if (n.createdAt <= maxCreated) {
            n.createdAt = maxCreated + 1;
            n.updatedAt = n.createdAt;
        }
        if (initialText != null && !initialText.isEmpty()) n.plainPreview = initialText;
        notes.add(0, n);
        openNote(n);
        saveState();
    }

    private void togglePinActive() {
        if (activeNote == null) return;
        activeNote.pinned = !activeNote.pinned;
        refreshNoteList();
        saveState();
    }

    private void deleteActiveNote() {
        if (activeNote == null || notes.size() <= 1) return;
        if (JOptionPane.showConfirmDialog(this, "确定删除笔记「" + activeNote.title + "」？", "删除笔记", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        notes.remove(activeNote);
        openNote(notes.get(0));
        saveState();
    }

    List<Note> sortedNotes() {
        List<Note> sorted = new ArrayList<>(notes);
        sorted.sort((a, b) -> {
            if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
            int byCreated = Long.compare(b.createdAt, a.createdAt);
            if (byCreated != 0) return byCreated;
            return a.id.compareTo(b.id);
        });
        return sorted;
    }

    private void refreshNoteList() {
        syncingList = true;
        try {
            String kw = searchNotesField.getText().trim().toLowerCase(Locale.ROOT);
            List<Note> sorted = sortedNotes();
            noteListModel.clear();
            for (Note n : sorted) {
                if (!kw.isEmpty()) {
                    String hay = (n.title + "\n" + n.plainPreview).toLowerCase(Locale.ROOT);
                    if (!hay.contains(kw)) continue;
                }
                noteListModel.addElement(n);
            }
            if (activeNote != null) noteList.setSelectedValue(activeNote, true);
            delNoteBtn.setEnabled(notes.size() > 1);
            pinNoteBtn.setText(activeNote != null && activeNote.pinned ? "取消置顶" : "置顶");
        } finally {
            syncingList = false;
        }
    }

    private void importTextFile() {
        JFileChooser fc = new JFileChooser(StoragePaths.notesDir().toFile());
        fc.setFileFilter(new FileNameExtensionFilter("文档 / 网页 / Markdown / 代码 (*.docx, *.html, *.md, *.txt, *.py, *.java, *.json)", "docx", "html", "htm", "txt", "md", "py", "java", "json", "sh", "log"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try {
            openExternalDocument(f.toPath());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "导入失败：" + ex.getMessage());
        }
    }

    private void showExportMenu() {
        LogActionMenu menu = new LogActionMenu();
        addMenuItem(menu, "复制纯文本 / Markdown", null, () -> {
            snapshotActiveNote();
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(activeNote == null ? "" : activeNote.plainPreview), null);
            if (owner != null) owner.globalMessage("已复制笔记正文到剪贴板");
        });
        addMenuItem(menu, "导出为文件…", null, () -> {
            snapshotActiveNote();
            if (activeNote == null) return;
            JFileChooser fc = new JFileChooser(StoragePaths.notesDir().toFile());
            String defName = activeNote.title.contains(".") ? activeNote.title : activeNote.title + ".md";
            fc.setSelectedFile(new File(defName));
            if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                try {
                    Files.write(fc.getSelectedFile().toPath(), activeNote.plainPreview.getBytes(StandardCharsets.UTF_8));
                    if (owner != null) owner.globalMessage("已导出笔记：" + fc.getSelectedFile().getName());
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "导出失败：" + ex.getMessage());
                }
            }
        });
        menu.showFrom(exportBtn, true);
    }

    private Path storePath() {
        return StoragePaths.notesDir().resolve("notes.json");
    }

    void saveState() {
        if (owner != null && owner.qa) return;
        try {
            List<Object> arr = new ArrayList<>();
            for (Note n : notes) arr.add(n.toMap());
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("version", 1);
            root.put("activeId", activeNote == null ? "" : activeNote.id);
            root.put("notes", arr);
            StoragePaths.atomic(storePath(), Json.write(root).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    void loadState() {
        notes.clear();
        String activeId = "";
        if (owner == null || !owner.qa) {
            try {
                Path path = storePath();
                if (Files.isRegularFile(path)) {
                    Object parsed = Json.read(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
                    if (parsed instanceof Map) {
                        Map<?, ?> map = (Map<?, ?>) parsed;
                        activeId = Objects.toString(map.get("activeId"), "");
                        if (map.get("notes") instanceof List) {
                            for (Object obj : (List<?>) map.get("notes")) {
                                if (obj instanceof Map) notes.add(Note.fromMap((Map<?, ?>) obj));
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (notes.isEmpty()) {
            Note welcome = new Note("测试记录与随手笔记.md");
            welcome.plainPreview = "# 随手笔记（Sublime 风格 + 富文本）\n\n"
                + "支持三种视图切换：**代码 / MD**（行号、语法高亮、右侧缩略图、可点击链接）、**富文本编辑**、**纯净预览**。\n\n"
                + "## 1. 常用调试链接\n"
                + "* 接口文档与问题单：https://github.com\n"
                + "* **重点排查**：`eventType=1` 与冷启动耗时 `launch_duration`\n\n"
                + "## 2. 代码片段示例\n"
                + "```python\n"
                + "def check_device(serial):\n"
                + "    print(\"Connected:\", serial)\n"
                + "```\n";
            notes.add(welcome);
            openNote(welcome);
        } else {
            Note found = notes.get(0);
            for (Note n : notes) if (n.id.equals(activeId)) { found = n; break; }
            openNote(found);
        }
        setViewMode(viewMode);
    }

    private void styleGhostButton(AbstractButton b, Color fg) {
        AppTheme.Spec theme = AppTheme.current();
        String hover = AppTheme.hex(theme.navSelection);
        String activeBg = AppTheme.hex(AppTheme.blend(theme.bg, theme.accent, theme.dark ? 0.30f : 0.16f));
        String accent = AppTheme.hex(theme.accent);
        b.setForeground(fg);
        b.putClientProperty("FlatLaf.style",
            "arc: 6; background: #00000000; borderWidth: 0; " +
            "hoverBackground: " + hover + "; " +
            "pressedBackground: " + activeBg + "; " +
            "selectedBackground: " + activeBg + "; " +
            "selectedForeground: " + accent);
    }

    void applyTheme() {
        AppTheme.Spec theme = AppTheme.current();
        setBackground(Desktop.BG);
        setBorder(BorderFactory.createLineBorder(Desktop.BORDER, 1, true));

        // Left sidebar (clean hairline divider, no heavy outer double-box)
        Color sideBg = theme.dark ? theme.panel : new Color(0xFA, 0xFB, 0xFD);
        listSidebar.setBackground(sideBg);
        listSidebar.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Desktop.BORDER));
        noteList.setBackground(sideBg);
        noteList.setForeground(Desktop.TEXT);
        newNoteBtn.putClientProperty("FlatLaf.style", "arc: 8; background: " + AppTheme.hex(theme.accent)
            + "; hoverBackground: " + AppTheme.hex(AppTheme.blend(theme.accent, Color.BLACK, 0.12f))
            + "; borderWidth: 0");
        styleGhostButton(importNoteBtn, Desktop.MUTED);
        styleGhostButton(pinNoteBtn, Desktop.MUTED);
        styleGhostButton(delNoteBtn, Desktop.RED);

        // Top bar & single-row borderless vector toolbar
        editorCard.setBackground(Desktop.BG);
        editorCard.setBorder(null);
        topHeaderBar.setBackground(Desktop.BG);
        topHeaderBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            new EmptyBorder(7, 12, 7, 12)));
        styleGhostButton(toggleSidebarBtn, Desktop.MUTED);
        noteCountBadge.setOpaque(true);
        noteCountBadge.setBackground(theme.dark ? theme.panel : new Color(0xEE, 0xF2, 0xF7));
        noteCountBadge.setForeground(Desktop.MUTED);
        styleGhostButton(outlineToggleBtn, Desktop.MUTED);
        styleGhostButton(exportBtn, Desktop.MUTED);
        styleGhostButton(refreshSourceBtn, Desktop.TEXT);
        updateSourceActionButtons();

        Color bannerBg = theme.dark
            ? AppTheme.blend(theme.bg, new Color(0xF5, 0x9E, 0x0B), 0.18f)
            : new Color(0xFF, 0xFB, 0xEB);
        Color bannerBorder = theme.dark
            ? AppTheme.blend(theme.bg, new Color(0xF5, 0x9E, 0x0B), 0.48f)
            : new Color(0xF5, 0xD0, 0x8A);
        Color bannerFg = theme.dark ? new Color(0xFD, 0xE6, 0x8A) : new Color(0x92, 0x40, 0x0E);
        externalChangeBanner.setBackground(bannerBg);
        externalChangeBanner.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, bannerBorder),
            new EmptyBorder(6, 14, 6, 14)));
        externalChangeLabel.setForeground(bannerFg);
        bannerReloadBtn.setForeground(Color.WHITE);
        bannerReloadBtn.putClientProperty("FlatLaf.style", "arc: 6; background: " + AppTheme.hex(theme.accent)
            + "; foreground: #FFFFFF; borderWidth: 0");
        styleGhostButton(bannerKeepBtn, bannerFg);

        formatBar.setBackground(Desktop.BG);
        formatBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            new EmptyBorder(4, 10, 4, 10)));
        for (JSeparator sep : formatSeps) sep.setForeground(Desktop.BORDER);
        for (AbstractButton b : new AbstractButton[]{
            menuBtn, undoBtn, redoBtn, formatPainterBtn, clearFormatBtn,
            boldBtn, italicBtn, underlineBtn, strikeBtn, codeBtn,
            fgColorBtn, hlColorBtn, bulletBtn, numberedBtn, todoBtn, linkBtn, alignBtn, lineSpacingBtn, findBtn
        }) {
            styleGhostButton(b, Desktop.TEXT);
        }
        styleGhostButton(insertBtn, theme.accent);
        styleGhostButton(addWebDocBtn, theme.accent);
        webDocPanel.setBackground(Desktop.BG);
        webDocBar.setBackground(theme.dark ? Desktop.PANEL : new Color(0xF8, 0xFA, 0xFC));
        webDocBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            new EmptyBorder(6, 10, 6, 10)));
        webUrlField.setBackground(Desktop.BG);
        webUrlField.setForeground(Desktop.TEXT);
        webUrlField.setCaretColor(Desktop.TEXT);
        webUrlField.putClientProperty("FlatLaf.style", "arc: 7; borderColor: " + AppTheme.hex(Desktop.BORDER));
        webBrowserHost.setBackground(Desktop.BG);
        webFallbackLabel.setForeground(Desktop.TEXT);
        for (JButton b : new JButton[]{webBackBtn, webForwardBtn, webReloadBtn, webBookmarkletBtn, webOpenBrowserBtn}) {
            styleGhostButton(b, Desktop.TEXT);
        }
        webSnapshotBtn.setForeground(Color.WHITE);
        webSnapshotBtn.putClientProperty("FlatLaf.style", "arc: 7; background: " + AppTheme.hex(theme.accent) + "; foreground: #FFFFFF; borderWidth: 0");

        String comboStyle = "arc: 6; background: " + AppTheme.hex(theme.bg)
            + "; borderColor: " + AppTheme.hex(theme.border)
            + "; buttonBackground: " + AppTheme.hex(theme.bg);
        blockStyleBox.putClientProperty("FlatLaf.style", comboStyle);
        fontSizeBox.putClientProperty("FlatLaf.style", comboStyle);
        syntaxBox.putClientProperty("FlatLaf.style", comboStyle);

        titleField.setBackground(Desktop.BG);
        titleField.setForeground(Desktop.TEXT);
        titleField.setCaretColor(Desktop.TEXT);
        docMetaLabel.setForeground(Desktop.MUTED);
        editorPane.setBackground(Desktop.BG);
        editorPane.setForeground(Desktop.TEXT);
        editorPane.setCaretColor(Desktop.TEXT);
        editorPane.setSelectionColor(theme.selectionBg);
        editorScroll.setBorder(BorderFactory.createEmptyBorder());
        editorScroll.getViewport().setBackground(Desktop.BG);
        listScroll.setBorder(BorderFactory.createEmptyBorder());
        outlineScroll.setBorder(BorderFactory.createEmptyBorder());
        previewPane.setBackground(Desktop.BG);
        previewPane.setForeground(Desktop.TEXT);
        previewScroll.setBorder(BorderFactory.createEmptyBorder());
        previewScroll.getViewport().setBackground(Desktop.BG);
        outlinePanel.setBackground(sideBg);
        outlinePanel.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, Desktop.BORDER));
        outlineList.setBackground(sideBg);
        outlineList.setForeground(Desktop.TEXT);
        findField.setForeground(Desktop.TEXT);
        findField.setCaretColor(Desktop.TEXT);
        findCountLabel.setForeground(Desktop.MUTED);
        findBar.repaint();
        footerBar.setBackground(Desktop.BG);
        footerBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Desktop.BORDER),
            new EmptyBorder(5, 14, 5, 14)));
        if (activeNote != null && !loadingDoc && !"preview".equals(viewMode)) {
            snapshotActiveNote();
        }
        setViewMode(viewMode);
        if (activeNote != null) openNote(activeNote);
        if (findBar.isVisible()) runFind();
        revalidate();
        repaint();
    }

    void onPageShown() {
        if (webBrowser != null) {
            webBrowser.setWindowVisibility(activeNote != null && activeNote.isWebDoc());
        }
        if (!windowListenerInstalled) {
            Window win = SwingUtilities.getWindowAncestor(this);
            if (win != null) {
                windowListenerInstalled = true;
                win.addWindowListener(new WindowAdapter() {
                    @Override public void windowActivated(WindowEvent e) {
                        if (isShowing()) checkActiveExternalFileChange(false);
                    }
                });
            }
        }
        if (!externalSyncTimer.isRunning()) externalSyncTimer.start();
        checkActiveExternalFileChange(false);
    }

    void onPageHidden() {
        externalSyncTimer.stop();
        if (webBrowser != null) {
            webBrowser.setWindowVisibility(false);
        }
    }

    void close() {
        saveTimer.stop();
        highlightTimer.stop();
        externalSyncTimer.stop();
        snapshotActiveNote();
        saveState();
        if (webBrowser != null) {
            webBrowser.close();
            webBrowser = null;
            loadedWebUrl = "";
        }
    }

    // ==================== Sublime Gutter & Minimap ====================

    final class LineNumberGutter extends JComponent {
        LineNumberGutter() {
            setPreferredSize(new Dimension(46, 10));
        }

        @Override protected void paintComponent(Graphics raw) {
            Graphics2D g = (Graphics2D) raw.create();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            AppTheme.Spec theme = AppTheme.current();
            g.setColor(theme.dark ? AppTheme.blend(theme.bg, theme.panel, 0.45f) : AppTheme.blend(theme.bg, theme.panel, 0.7f));
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(Desktop.BORDER);
            g.drawLine(getWidth() - 1, 0, getWidth() - 1, getHeight());

            Element root = editorPane.getDocument().getDefaultRootElement();
            int lines = root.getElementCount();
            int curLine = root.getElementIndex(Math.min(editorPane.getCaretPosition(), editorPane.getDocument().getLength()));
            Rectangle visible = editorScroll.getViewport().getViewRect();
            g.setFont(new Font("JetBrains Mono", Font.PLAIN, Math.max(11, baseFontSize - 2)));
            FontMetrics fm = g.getFontMetrics();

            for (int i = 0; i < lines; i++) {
                try {
                    Rectangle r = editorPane.modelToView(root.getElement(i).getStartOffset());
                    if (r == null) continue;
                    if (r.y + r.height < visible.y - 20) continue;
                    if (r.y > visible.y + visible.height + 20) break;
                    String num = String.valueOf(i + 1);
                    g.setColor(i == curLine ? Desktop.TEXT : Desktop.MUTED);
                    g.drawString(num, getWidth() - 10 - fm.stringWidth(num), r.y + fm.getAscent() + 2);
                } catch (BadLocationException ignored) {
                }
            }
            g.dispose();
        }
    }

    final class MinimapPanel extends JComponent {
        MinimapPanel() {
            setPreferredSize(new Dimension(96, 10));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("文档缩略图 · 点击或拖动快速定位");
            MouseAdapter drag = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { scrollToY(e.getY()); }
                @Override public void mouseDragged(MouseEvent e) { scrollToY(e.getY()); }
            };
            addMouseListener(drag);
            addMouseMotionListener(drag);
        }

        private void scrollToY(int y) {
            int totalH = Math.max(1, editorPane.getHeight());
            int vpH = editorScroll.getViewport().getHeight();
            int lines = Math.max(1, editorPane.getDocument().getDefaultRootElement().getElementCount());
            float scale = Math.min(3f, Math.max(1f, getHeight() / (float) Math.max(1, lines * 3)));
            float ratio = Math.max(0f, Math.min(1f, y / Math.max(1f, Math.min(getHeight(), lines * scale))));
            int targetY = Math.max(0, Math.min(totalH - vpH, Math.round(ratio * totalH - vpH / 2f)));
            editorScroll.getViewport().setViewPosition(new Point(0, targetY));
        }

        @Override protected void paintComponent(Graphics raw) {
            Graphics2D g = (Graphics2D) raw.create();
            AppTheme.Spec theme = AppTheme.current();
            g.setColor(theme.dark ? AppTheme.blend(theme.bg, theme.panel, 0.35f) : theme.panel);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(Desktop.BORDER);
            g.drawLine(0, 0, 0, getHeight());

            Element root = editorPane.getDocument().getDefaultRootElement();
            int lines = root.getElementCount();
            int maxLines = Math.min(lines, Math.max(1, getHeight() / 3));
            try {
                for (int i = 0; i < maxLines; i++) {
                    Element line = root.getElement(i);
                    int len = Math.min(40, Math.max(0, line.getEndOffset() - line.getStartOffset() - 1));
                    if (len <= 0) continue;
                    String txt = editorPane.getDocument().getText(line.getStartOffset(), len).trim();
                    if (txt.isEmpty()) continue;
                    Color c = txt.startsWith("#") ? theme.syntaxKey
                        : txt.startsWith("def ") || txt.startsWith("import ") || txt.startsWith("class ") ? theme.syntaxEvent
                        : txt.startsWith("//") || txt.startsWith("#") ? theme.muted
                        : AppTheme.blend(theme.bg, theme.text, 0.45f);
                    g.setColor(c);
                    int w = Math.min(getWidth() - 12, Math.max(8, txt.length() * 2));
                    g.fillRect(6, 4 + i * 3, w, 2);
                }
            } catch (BadLocationException ignored) {
            }

            // Viewport indicator
            int docH = Math.max(1, editorPane.getHeight());
            Rectangle vr = editorScroll.getViewport().getViewRect();
            int mapH = Math.max(12, Math.min(getHeight(), lines * 3));
            int vy = Math.round((vr.y / (float) docH) * mapH);
            int vh = Math.max(16, Math.round((vr.height / (float) docH) * mapH));
            g.setColor(new Color(theme.accent.getRed(), theme.accent.getGreen(), theme.accent.getBlue(), 45));
            g.fillRect(1, vy, getWidth() - 2, vh);
            g.dispose();
        }
    }

    static String clipText(FontMetrics fm, String text, int maxW) {
        if (text == null || text.isEmpty() || maxW <= 8) return "";
        if (fm.stringWidth(text) <= maxW) return text;
        String ell = "…";
        int ellW = fm.stringWidth(ell);
        int lo = 0, hi = text.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (fm.stringWidth(text.substring(0, mid)) + ellW <= maxW) lo = mid;
            else hi = mid - 1;
        }
        return lo <= 0 ? ell : text.substring(0, lo) + ell;
    }

    static final class NoteCellRenderer extends JPanel implements ListCellRenderer<Note> {
        private static final Font TITLE_FONT = new Font("Microsoft YaHei UI", Font.BOLD, 12);
        private static final Font PREVIEW_FONT = new Font("Microsoft YaHei UI", Font.PLAIN, 11);
        private static final Font META_FONT = new Font("Microsoft YaHei UI", Font.PLAIN, 10);
        private boolean cellSelected;
        private String renderTitle = "";
        private String renderPreview = "";
        private String renderMeta = "";

        NoteCellRenderer() {
            setOpaque(false);
            setPreferredSize(new Dimension(200, 62));
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Note> list, Note value, int index, boolean isSelected, boolean cellHasFocus) {
            this.cellSelected = isSelected;
            if (value == null) {
                this.renderTitle = "";
                this.renderPreview = "";
                this.renderMeta = "";
                setToolTipText(null);
                return this;
            }
            this.renderTitle = value.title == null || value.title.trim().isEmpty() ? "未命名笔记" : value.title.trim();
            if (value.isWebDoc()) {
                this.renderPreview = "[在线文档] " + hostLabel(value.webUrl);
                setToolTipText(this.renderTitle + " — " + value.webUrl);
            } else {
                String preview = value.plainPreview == null ? "" : value.plainPreview.replaceAll("\\s+", " ").trim();
                this.renderPreview = preview.isEmpty() ? "空白笔记" : preview;
                setToolTipText(this.renderTitle);
            }
            this.renderMeta = (value.pinned ? "置顶 · " : "")
                + new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(value.updatedAt));
            return this;
        }

        @Override
        protected void paintComponent(Graphics raw) {
            Graphics2D g = (Graphics2D) raw.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            AppTheme.Spec theme = AppTheme.current();
            int w = getWidth();
            int h = getHeight();

            if (cellSelected) {
                g.setColor(theme.rowHighlight);
                g.fillRoundRect(2, 2, w - 4, h - 4, 9, 9);
                g.setColor(theme.accent);
                g.fillRoundRect(3, 12, 3, Math.max(14, h - 24), 3, 3);
            }

            int padL = 13;
            int padR = 10;
            int maxW = Math.max(40, w - padL - padR);

            // Line 1: single-line bold title (12px)
            g.setFont(TITLE_FONT);
            FontMetrics fmTitle = g.getFontMetrics();
            g.setColor(cellSelected ? theme.accent : Desktop.TEXT);
            g.drawString(clipText(fmTitle, renderTitle, maxW), padL, 20);

            // Line 2: single-line body preview (11px)
            g.setFont(PREVIEW_FONT);
            FontMetrics fmPreview = g.getFontMetrics();
            g.setColor(Desktop.MUTED);
            g.drawString(clipText(fmPreview, renderPreview, maxW), padL, 37);

            // Line 3: full yyyy-MM-dd HH:mm timestamp (10px)
            g.setFont(META_FONT);
            FontMetrics fmMeta = g.getFontMetrics();
            g.setColor(AppTheme.blend(Desktop.MUTED, theme.bg, theme.dark ? 0.22f : 0.16f));
            g.drawString(clipText(fmMeta, renderMeta, maxW), padL, 52);

            g.dispose();
        }
    }

    /** Crisp 15x15 vector icons tailored for the modern DingTalk/Notion-style notes toolbar. */
    final class NotesIcon implements Icon {
        private final String kind;
        private final Color fixedColor;

        NotesIcon(String kind) { this(kind, null); }
        NotesIcon(String kind, Color fixedColor) { this.kind = kind; this.fixedColor = fixedColor; }

        @Override public int getIconWidth() { return 15; }
        @Override public int getIconHeight() { return 15; }

        @Override
        public void paintIcon(Component c, Graphics raw, int x, int y) {
            Graphics2D g = (Graphics2D) raw.create();
            g.translate(x, y);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            AppTheme.Spec theme = AppTheme.current();
            Color col = fixedColor != null ? fixedColor
                : "insert".equals(kind) ? theme.accent
                : "trash".equals(kind) ? Desktop.RED
                : theme.iconTint;
            g.setColor(col);
            g.setStroke(new BasicStroke(1.35f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (kind) {
                case "plus":
                    g.drawLine(7, 3, 7, 12); g.drawLine(3, 7, 12, 7);
                    break;
                case "import":
                    g.drawRoundRect(2, 4, 11, 8, 2, 2);
                    g.drawLine(2, 4, 5, 2); g.drawLine(5, 2, 7, 4);
                    break;
                case "sidebar":
                    g.drawRoundRect(2, 2, 11, 11, 2, 2);
                    g.drawLine(5, 2, 5, 13);
                    break;
                case "menu":
                    g.drawLine(2, 4, 13, 4); g.drawLine(2, 7, 13, 7); g.drawLine(2, 11, 13, 11);
                    break;
                case "insert":
                    g.drawOval(2, 2, 11, 11);
                    g.drawLine(7, 5, 7, 10); g.drawLine(5, 7, 10, 7);
                    break;
                case "undo":
                    g.drawArc(4, 6, 8, 6, -90, 180);
                    g.drawLine(8, 6, 3, 6); g.drawLine(5, 3, 3, 6); g.drawLine(5, 9, 3, 6);
                    break;
                case "redo":
                    g.drawArc(3, 6, 8, 6, 90, 180);
                    g.drawLine(7, 6, 12, 6); g.drawLine(10, 3, 12, 6); g.drawLine(10, 9, 12, 6);
                    break;
                case "refresh":
                    g.drawArc(2, 2, 10, 10, 40, 290);
                    g.drawLine(12, 2, 12, 6); g.drawLine(8, 6, 12, 6);
                    break;
                case "save":
                    g.drawRoundRect(2, 2, 11, 11, 2, 2);
                    g.drawRect(5, 2, 5, 4);
                    g.drawRect(4, 8, 7, 5);
                    break;
                case "painter":
                    g.drawRoundRect(2, 2, 8, 4, 1, 1);
                    g.drawLine(10, 4, 12, 4); g.drawLine(12, 4, 12, 7); g.drawLine(12, 7, 7, 7); g.drawLine(7, 7, 7, 13);
                    break;
                case "eraser":
                    g.drawPolygon(new int[]{3, 8, 12, 7}, new int[]{9, 3, 6, 12}, 4);
                    g.drawLine(2, 12, 13, 12);
                    break;
                case "fg-color":
                    g.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
                    g.setColor(theme.text);
                    g.drawString("A", 3, 10);
                    g.setColor(lastFgIndicator);
                    g.fillRoundRect(2, 12, 11, 2, 1, 1);
                    break;
                case "hl-color":
                    g.setColor(lastHlIndicator);
                    g.fillRoundRect(1, 2, 13, 11, 3, 3);
                    g.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 9));
                    g.setColor(new Color(0x1F, 0x23, 0x29));
                    g.drawString("ab", 2, 10);
                    break;
                case "bullet":
                    g.fillOval(2, 3, 2, 2); g.fillOval(2, 7, 2, 2); g.fillOval(2, 11, 2, 2);
                    g.drawLine(6, 4, 13, 4); g.drawLine(6, 8, 13, 8); g.drawLine(6, 12, 13, 12);
                    break;
                case "numbered":
                    g.setFont(new Font("Segoe UI", Font.BOLD, 7));
                    g.drawString("1", 1, 6); g.drawString("2", 1, 11);
                    g.drawLine(6, 4, 13, 4); g.drawLine(6, 8, 13, 8); g.drawLine(6, 12, 13, 12);
                    break;
                case "todo":
                    g.drawRoundRect(2, 2, 11, 11, 2, 2);
                    g.drawLine(5, 7, 7, 10); g.drawLine(7, 10, 11, 5);
                    break;
                case "link":
                    g.drawLine(5, 10, 10, 5);
                    g.drawArc(7, 2, 5, 5, -45, 180);
                    g.drawArc(2, 7, 5, 5, 135, 180);
                    break;
                case "align":
                    g.drawLine(2, 4, 13, 4); g.drawLine(2, 8, 10, 8); g.drawLine(2, 12, 13, 12);
                    break;
                case "spacing":
                    g.drawLine(7, 4, 13, 4); g.drawLine(7, 8, 13, 8); g.drawLine(7, 12, 13, 12);
                    g.drawLine(3, 3, 3, 12); g.drawLine(1, 5, 3, 3); g.drawLine(5, 5, 3, 3);
                    g.drawLine(1, 10, 3, 12); g.drawLine(5, 10, 3, 12);
                    break;
                case "find":
                    g.drawOval(2, 2, 8, 8); g.drawLine(9, 9, 13, 13);
                    break;
                case "outline":
                    g.drawLine(2, 4, 13, 4); g.drawLine(5, 8, 13, 8); g.drawLine(5, 12, 13, 12);
                    g.fillOval(2, 7, 2, 2); g.fillOval(2, 11, 2, 2);
                    break;
                case "export":
                    g.drawLine(7, 2, 7, 9); g.drawLine(4, 5, 7, 2); g.drawLine(10, 5, 7, 2);
                    g.drawLine(2, 10, 2, 12); g.drawLine(2, 12, 12, 12); g.drawLine(12, 12, 12, 10);
                    break;
                case "pin":
                    g.drawLine(5, 3, 10, 3); g.drawLine(6, 3, 6, 8); g.drawLine(9, 3, 9, 8);
                    g.drawLine(4, 8, 11, 8); g.drawLine(7, 8, 7, 13);
                    break;
                case "trash":
                    g.drawLine(3, 4, 12, 4); g.drawLine(5, 2, 10, 2);
                    g.drawRect(4, 4, 7, 8);
                    break;
                default:
                    g.drawOval(3, 3, 9, 9);
            }
            g.dispose();
        }
    }

    // ==================== Interactive Embedded Blocks (Table & Callout) ====================

    final class RichTableBlock extends JPanel {
        final DefaultTableModel model;
        final JTable table;
        final boolean editable;
        private final JLabel metaLabel = new JLabel();
        private final JPanel headerBar = new JPanel(new BorderLayout(8, 0));
        private final List<JButton> toolBtns = new ArrayList<>();

        RichTableBlock(List<List<String>> rows, boolean editable) {
            super(new BorderLayout(0, 0));
            this.editable = editable;
            setOpaque(true);
            setAlignmentY(0.85f);

            int colCount = 3;
            if (rows != null && !rows.isEmpty()) {
                colCount = 0;
                for (List<String> r : rows) colCount = Math.max(colCount, r.size());
                colCount = Math.max(1, colCount);
            }
            this.model = new DefaultTableModel(0, colCount) {
                @Override public boolean isCellEditable(int r, int c) { return editable; }
            };
            if (rows != null) {
                for (List<String> r : rows) {
                    Object[] arr = new Object[colCount];
                    for (int c = 0; c < colCount; c++) arr[c] = c < r.size() ? r.get(c) : "";
                    model.addRow(arr);
                }
            }
            if (model.getRowCount() == 0) {
                model.addRow(new Object[]{"列 1", "列 2", "列 3"});
                model.addRow(new Object[]{"", "", ""});
            }

            this.table = new JTable(model);
            table.setTableHeader(null);
            table.setRowHeight(30);
            table.setShowGrid(true);
            table.setIntercellSpacing(new Dimension(1, 1));
            table.setFillsViewportHeight(false);
            table.setRowSelectionAllowed(false);
            table.setCellSelectionEnabled(editable);
            table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
            table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
                @Override
                public Component getTableCellRendererComponent(JTable t, Object val, boolean sel, boolean focus, int row, int col) {
                    JLabel l = (JLabel) super.getTableCellRendererComponent(t, val, sel, focus, row, col);
                    AppTheme.Spec theme = AppTheme.current();
                    l.setBorder(new EmptyBorder(4, 10, 4, 10));
                    l.setFont(new Font("Microsoft YaHei UI", row == 0 ? Font.BOLD : Font.PLAIN, Math.max(12, baseFontSize - 1)));
                    if (sel && editable) {
                        l.setBackground(theme.selectionBg);
                        l.setForeground(Desktop.TEXT);
                    } else if (row == 0) {
                        l.setBackground(theme.dark ? AppTheme.blend(theme.panel, theme.accent, 0.16f) : new Color(0xF3, 0xF6, 0xFA));
                        l.setForeground(Desktop.TEXT);
                    } else {
                        Color even = theme.bg;
                        Color odd = theme.dark ? AppTheme.blend(theme.bg, theme.panel, 0.45f) : new Color(0xFA, 0xFB, 0xFD);
                        l.setBackground((row % 2 == 1) ? even : odd);
                        l.setForeground(Desktop.TEXT);
                    }
                    return l;
                }
            });

            model.addTableModelListener(e -> {
                updateMeta();
                revalidate();
                if (editable) {
                    editorPane.revalidate();
                    editorPane.repaint();
                    scheduleSave();
                }
            });

            if (editable) {
                headerBar.setOpaque(true);
                headerBar.setBorder(new EmptyBorder(4, 10, 4, 8));
                metaLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
                headerBar.add(metaLabel, BorderLayout.WEST);

                JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
                actions.setOpaque(false);
                actions.add(miniTableBtn("+ 行", this::addRow));
                actions.add(miniTableBtn("- 行", this::removeLastRow));
                actions.add(miniTableBtn("+ 列", this::addColumn));
                actions.add(miniTableBtn("- 列", this::removeLastColumn));
                JButton delBtn = miniTableBtn("删除", () -> removeEmbeddedBlock(this, ATTR_TABLE));
                delBtn.putClientProperty("notes.destructive", Boolean.TRUE);
                actions.add(delBtn);
                headerBar.add(actions, BorderLayout.EAST);
                add(headerBar, BorderLayout.NORTH);
            }

            add(table, BorderLayout.CENTER);
            updateMeta();
            applyBlockTheme();
        }

        private JButton miniTableBtn(String label, Runnable action) {
            JButton b = new JButton(label);
            b.setFocusable(false);
            b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            b.setMargin(new Insets(1, 6, 1, 6));
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            b.addActionListener(e -> action.run());
            toolBtns.add(b);
            return b;
        }

        private void stopEditing() {
            if (table.isEditing() && table.getCellEditor() != null) {
                table.getCellEditor().stopCellEditing();
            }
        }

        void addRow() {
            stopEditing();
            Object[] empty = new Object[model.getColumnCount()];
            Arrays.fill(empty, "");
            model.addRow(empty);
        }

        void removeLastRow() {
            stopEditing();
            if (model.getRowCount() > 2) model.removeRow(model.getRowCount() - 1);
        }

        void addColumn() {
            stopEditing();
            int nextCol = model.getColumnCount() + 1;
            Object[] vals = new Object[model.getRowCount()];
            vals[0] = "列 " + nextCol;
            for (int i = 1; i < vals.length; i++) vals[i] = "";
            model.addColumn("C" + nextCol, vals);
        }

        void removeLastColumn() {
            stopEditing();
            if (model.getColumnCount() > 2) model.setColumnCount(model.getColumnCount() - 1);
        }

        private void updateMeta() {
            metaLabel.setText("表格 · " + model.getRowCount() + " 行 × " + model.getColumnCount() + " 列");
        }

        void applyBlockTheme() {
            AppTheme.Spec theme = AppTheme.current();
            setBackground(theme.bg);
            setBorder(BorderFactory.createLineBorder(theme.border, 1, true));
            table.setBackground(theme.bg);
            table.setForeground(theme.text);
            table.setGridColor(theme.border);
            headerBar.setBackground(theme.dark ? theme.panel : new Color(0xF6, 0xF8, 0xFB));
            headerBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, theme.border),
                new EmptyBorder(4, 10, 4, 8)));
            metaLabel.setForeground(Desktop.MUTED);
            String hover = AppTheme.hex(theme.navSelection);
            for (JButton b : toolBtns) {
                boolean destructive = Boolean.TRUE.equals(b.getClientProperty("notes.destructive"));
                b.setForeground(destructive ? Desktop.RED : Desktop.MUTED);
                b.putClientProperty("FlatLaf.style", "arc: 5; background: #00000000; borderWidth: 0; hoverBackground: " + hover);
            }
        }

        List<List<String>> toData() {
            stopEditing();
            List<List<String>> out = new ArrayList<>();
            for (int r = 0; r < model.getRowCount(); r++) {
                List<String> row = new ArrayList<>();
                for (int c = 0; c < model.getColumnCount(); c++) {
                    Object v = model.getValueAt(r, c);
                    row.add(v == null ? "" : v.toString());
                }
                out.add(row);
            }
            return out;
        }

        String toMarkdown() {
            List<List<String>> rows = toData();
            if (rows.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            int cols = rows.get(0).size();
            for (int r = 0; r < rows.size(); r++) {
                sb.append("|");
                for (int c = 0; c < cols; c++) {
                    String cell = c < rows.get(r).size() ? rows.get(r).get(c).replace("|", "\\|").replace("\n", " ") : "";
                    sb.append(" ").append(cell.isEmpty() ? " " : cell).append(" |");
                }
                sb.append("\n");
                if (r == 0) {
                    sb.append("|");
                    for (int c = 0; c < cols; c++) sb.append(" --- |");
                    sb.append("\n");
                }
            }
            return sb.toString().trim();
        }

        @Override public void setBounds(int x, int y, int w, int h) {
            super.setBounds(x, y, w, h);
            doLayout();
        }

        @Override public Dimension getPreferredSize() {
            int w = blockContentWidth();
            int barH = editable ? Math.max(32, headerBar.getPreferredSize().height) : 0;
            int tableH = Math.max(60, model.getRowCount() * table.getRowHeight());
            return new Dimension(w, barH + tableH + 4);
        }

        @Override public Dimension getMaximumSize() {
            return getPreferredSize();
        }
    }

    final class RichCalloutBlock extends JPanel {
        String tone; // "info" | "warn" | "success" | "danger"
        final boolean editable;
        final JTextArea textArea = new JTextArea();
        private final JButton badgeBtn = new JButton();
        private final JButton deleteBtn = new JButton("×");

        RichCalloutBlock(String tone, String text, boolean editable) {
            super(new BorderLayout(10, 0));
            this.tone = normalizeTone(tone);
            this.editable = editable;
            setOpaque(false);
            setAlignmentY(0.85f);
            setBorder(new EmptyBorder(10, 14, 10, 10));

            badgeBtn.setFocusable(false);
            badgeBtn.setBorderPainted(false);
            badgeBtn.setContentAreaFilled(false);
            badgeBtn.setPreferredSize(new Dimension(24, 24));
            badgeBtn.setMargin(new Insets(0, 0, 0, 0));
            badgeBtn.setIcon(new CalloutToneIcon());
            if (editable) {
                badgeBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                badgeBtn.setToolTipText("点击切换高亮块颜色（蓝提示 / 黄警告 / 绿通过 / 红风险）");
                badgeBtn.addActionListener(e -> {
                    cycleTone();
                    repaint();
                    scheduleSave();
                });
            }
            JPanel leftWrap = new JPanel(new BorderLayout());
            leftWrap.setOpaque(false);
            leftWrap.add(badgeBtn, BorderLayout.NORTH);
            add(leftWrap, BorderLayout.WEST);

            textArea.setText(text == null ? "" : text);
            textArea.setEditable(editable);
            textArea.setOpaque(false);
            textArea.setLineWrap(true);
            textArea.setWrapStyleWord(true);
            textArea.setBorder(new EmptyBorder(2, 0, 2, 0));
            textArea.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, baseFontSize));
            if (editable) {
                textArea.getDocument().addDocumentListener(new DocumentListener() {
                    private void changed() {
                        revalidate();
                        editorPane.revalidate();
                        editorPane.repaint();
                        scheduleSave();
                    }
                    @Override public void insertUpdate(DocumentEvent e) { changed(); }
                    @Override public void removeUpdate(DocumentEvent e) { changed(); }
                    @Override public void changedUpdate(DocumentEvent e) { changed(); }
                });
            }
            add(textArea, BorderLayout.CENTER);

            if (editable) {
                deleteBtn.setFocusable(false);
                deleteBtn.setBorderPainted(false);
                deleteBtn.setContentAreaFilled(false);
                deleteBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 14));
                deleteBtn.setMargin(new Insets(0, 4, 0, 4));
                deleteBtn.setToolTipText("删除此高亮块");
                deleteBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                deleteBtn.addActionListener(e -> removeEmbeddedBlock(this, ATTR_CALLOUT));
                JPanel rightWrap = new JPanel(new BorderLayout());
                rightWrap.setOpaque(false);
                rightWrap.add(deleteBtn, BorderLayout.NORTH);
                add(rightWrap, BorderLayout.EAST);
            }
            applyBlockTheme();
        }

        private String normalizeTone(String t) {
            if ("warn".equals(t) || "success".equals(t) || "danger".equals(t)) return t;
            return "info";
        }

        void cycleTone() {
            tone = "info".equals(tone) ? "warn"
                : "warn".equals(tone) ? "success"
                : "success".equals(tone) ? "danger"
                : "info";
            applyBlockTheme();
        }

        String getText() {
            return textArea.getText();
        }

        private Color accentColor() {
            boolean dark = AppTheme.current().dark;
            switch (tone) {
                case "warn": return dark ? new Color(0xFB, 0xBF, 0x24) : new Color(0xD9, 0x77, 0x06);
                case "success": return dark ? new Color(0x34, 0xD3, 0x99) : new Color(0x05, 0x96, 0x69);
                case "danger": return dark ? new Color(0xF8, 0x71, 0x71) : new Color(0xDC, 0x26, 0x26);
                default: return dark ? new Color(0x60, 0xA5, 0xFA) : new Color(0x25, 0x63, 0xEB);
            }
        }

        private Color fillColor() {
            boolean dark = AppTheme.current().dark;
            switch (tone) {
                case "warn": return dark ? new Color(0x36, 0x2C, 0x1A) : new Color(0xFF, 0xFB, 0xEB);
                case "success": return dark ? new Color(0x18, 0x33, 0x2A) : new Color(0xEC, 0xFD, 0xF5);
                case "danger": return dark ? new Color(0x3B, 0x1F, 0x24) : new Color(0xFE, 0xF2, 0xF2);
                default: return dark ? new Color(0x1D, 0x2A, 0x42) : new Color(0xEF, 0xF6, 0xFF);
            }
        }

        private Color borderColor() {
            boolean dark = AppTheme.current().dark;
            switch (tone) {
                case "warn": return dark ? new Color(0x5E, 0x4B, 0x26) : new Color(0xFD, 0xE6, 0x8A);
                case "success": return dark ? new Color(0x26, 0x57, 0x47) : new Color(0xA7, 0xF3, 0xD0);
                case "danger": return dark ? new Color(0x66, 0x31, 0x38) : new Color(0xFE, 0xCA, 0xCA);
                default: return dark ? new Color(0x2E, 0x45, 0x6E) : new Color(0xBF, 0xDB, 0xFE);
            }
        }

        void applyBlockTheme() {
            textArea.setForeground(Desktop.TEXT);
            textArea.setCaretColor(Desktop.TEXT);
            deleteBtn.setForeground(Desktop.MUTED);
            repaint();
        }

        @Override protected void paintComponent(Graphics raw) {
            Graphics2D g = (Graphics2D) raw.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g.setColor(fillColor());
            g.fillRoundRect(0, 0, w - 1, h - 1, 10, 10);
            g.setColor(borderColor());
            g.drawRoundRect(0, 0, w - 1, h - 1, 10, 10);
            g.setColor(accentColor());
            g.fillRoundRect(0, 0, 4, h - 1, 4, 4);
            g.dispose();
            super.paintComponent(raw);
        }

        @Override public void setBounds(int x, int y, int w, int h) {
            super.setBounds(x, y, w, h);
            doLayout();
        }

        @Override public Dimension getPreferredSize() {
            int w = blockContentWidth();
            int innerW = Math.max(160, w - 74);
            textArea.setSize(new Dimension(innerW, Short.MAX_VALUE));
            Dimension taPref = textArea.getPreferredSize();
            int h = Math.max(46, taPref.height + 24);
            return new Dimension(w, h);
        }

        @Override public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        private final class CalloutToneIcon implements Icon {
            @Override public int getIconWidth() { return 18; }
            @Override public int getIconHeight() { return 18; }
            @Override public void paintIcon(Component c, Graphics raw, int x, int y) {
                Graphics2D g = (Graphics2D) raw.create();
                g.translate(x, y);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color ac = accentColor();
                g.setColor(new Color(ac.getRed(), ac.getGreen(), ac.getBlue(), 34));
                g.fillOval(0, 0, 18, 18);
                g.setColor(ac);
                g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                if ("warn".equals(tone)) {
                    g.drawLine(9, 5, 9, 10);
                    g.fillOval(8, 12, 2, 2);
                } else if ("success".equals(tone)) {
                    g.drawLine(5, 9, 8, 12);
                    g.drawLine(8, 12, 13, 6);
                } else if ("danger".equals(tone)) {
                    g.drawLine(6, 6, 12, 12);
                    g.drawLine(12, 6, 6, 12);
                } else {
                    g.fillOval(8, 4, 2, 2);
                    g.drawLine(9, 8, 9, 13);
                }
                g.dispose();
            }
        }
    }

    // ==================== WYSIWYG Insert Log Into Notes Dialog ====================

    void showInsertLogDialog(Component anchor, String fullLog, String bodyOnly, com.loglens.core.Record row) {
        snapshotActiveNote();
        Window win = anchor != null ? SwingUtilities.getWindowAncestor(anchor) : (owner != null ? owner.frame : null);
        JDialog dialog = new JDialog(win, "添加到随手笔记 · 所见即所得", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setName("insert-log-notes-dialog");
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        InsertLogToNotesPanel panel = new InsertLogToNotesPanel(fullLog, bodyOnly, row, dialog::dispose);
        dialog.setContentPane(panel);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setSize(880, 650);
        dialog.setMinimumSize(new Dimension(680, 480));
        dialog.setLocationRelativeTo(win);
        dialog.setVisible(true);
    }

    InsertLogToNotesPanel createInsertLogPanel(String fullLog, String bodyOnly, com.loglens.core.Record row, Runnable onClose) {
        snapshotActiveNote();
        return new InsertLogToNotesPanel(fullLog, bodyOnly, row, onClose == null ? () -> {} : onClose);
    }

    final class InsertLogToNotesPanel extends JPanel {
        final JComboBox<Note> notePicker = new JComboBox<>();
        final JComboBox<String> formatPicker = new JComboBox<>(new String[]{
            "完整日志（时间 · 级别 · Tag · 正文）",
            "仅日志正文",
            "代码块样式（等宽高亮）"
        });
        final JTextArea snippetArea = new JTextArea(3, 40);
        final JTextPane liveEditor = new JTextPane() {
            @Override protected void paintChildren(Graphics g) {
                super.paintChildren(g);
                paintUnpeeredEmbedded(this, g);
            }
        };
        final JScrollPane liveScroll = new JScrollPane(liveEditor);
        final JLabel caretReadout = new JLabel("当前光标：第 1 行，第 1 列");
        final JLabel statusHint = new JLabel("点击下方笔记任意位置放置光标，再点击「插入到光标处」或直接「插入并保存」");
        final JButton newNoteQuickBtn = new JButton("+ 新建笔记");
        final JButton undoQuickBtn = new JButton("撤销");
        final JButton insertAtCaretBtn = new JButton("插入到光标处");
        final JButton openInNotesBtn = new JButton("在随手笔记中打开");
        final JButton cancelBtn = new JButton("取消");
        final JButton saveBtn = new JButton("插入并保存");
        final UndoManager dialogUndo = new UndoManager();
        private javax.swing.undo.CompoundEdit activeCompound;

        private final String fullLogText;
        private final String bodyOnlyText;
        private final Runnable onClose;
        private boolean inserted;
        private boolean syncingPicker;
        Note currentTarget;

        InsertLogToNotesPanel(String fullLog, String bodyOnly, com.loglens.core.Record row, Runnable onClose) {
            super(new BorderLayout(0, 0));
            this.fullLogText = fullLog == null ? "" : fullLog.trim();
            this.bodyOnlyText = (bodyOnly == null || bodyOnly.trim().isEmpty()) ? this.fullLogText : bodyOnly.trim();
            this.onClose = onClose == null ? () -> {} : onClose;
            setName("insert-log-notes-panel");

            AppTheme.Spec theme = AppTheme.current();
            Color surfaceBg = theme.bg;
            Color panelBg = theme.dark ? theme.panel : new Color(0xF7, 0xF9, 0xFC);
            setBackground(surfaceBg);

            // 1. Top controls + Editable Snippet Preview
            JPanel topArea = new JPanel(new BorderLayout(0, 8));
            topArea.setBackground(panelBg);
            topArea.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
                new EmptyBorder(12, 16, 12, 16)));

            JPanel pickerRow = new JPanel(new BorderLayout(10, 0));
            pickerRow.setOpaque(false);

            JPanel leftPick = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            leftPick.setOpaque(false);
            JLabel targetLbl = new JLabel("目标笔记");
            targetLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
            targetLbl.setForeground(Desktop.TEXT);
            notePicker.setName("insert-notes-picker");
            notePicker.setPreferredSize(new Dimension(280, 30));
            notePicker.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            notePicker.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list, Object val, int idx, boolean sel, boolean focus) {
                    JLabel l = (JLabel) super.getListCellRendererComponent(list, val, idx, sel, focus);
                    if (val instanceof Note) {
                        Note n = (Note) val;
                        String date = new SimpleDateFormat("yyyy-MM-dd").format(new Date(n.updatedAt));
                        l.setText((n.pinned ? "[置顶] " : "") + n.title + "  (" + date + ")");
                    }
                    l.setBorder(new EmptyBorder(4, 8, 4, 8));
                    return l;
                }
            });
            styleDialogButton(newNoteQuickBtn, false);
            newNoteQuickBtn.addActionListener(e -> createQuickNote());
            leftPick.add(targetLbl);
            leftPick.add(notePicker);
            leftPick.add(newNoteQuickBtn);

            JPanel rightPick = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            rightPick.setOpaque(false);
            JLabel fmtLbl = new JLabel("格式");
            fmtLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            fmtLbl.setForeground(Desktop.MUTED);
            formatPicker.setName("insert-notes-format");
            formatPicker.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            formatPicker.setPreferredSize(new Dimension(246, 30));
            formatPicker.addActionListener(e -> syncSnippetFromFormat());
            rightPick.add(fmtLbl);
            rightPick.add(formatPicker);

            pickerRow.add(leftPick, BorderLayout.WEST);
            pickerRow.add(rightPick, BorderLayout.EAST);

            // Snippet card
            JPanel snippetCard = new JPanel(new BorderLayout(0, 4));
            snippetCard.setOpaque(false);
            JPanel snippetHead = new JPanel(new BorderLayout());
            snippetHead.setOpaque(false);
            JLabel snipLbl = new JLabel("待插入日志内容（可直接删减或补充后再插）");
            snipLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            snipLbl.setForeground(Desktop.MUTED);
            caretReadout.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
            caretReadout.setForeground(theme.accent);
            snippetHead.add(snipLbl, BorderLayout.WEST);
            snippetHead.add(caretReadout, BorderLayout.EAST);

            snippetArea.setName("insert-notes-snippet");
            snippetArea.setFont(new Font("JetBrains Mono", Font.PLAIN, 12));
            snippetArea.setLineWrap(true);
            snippetArea.setWrapStyleWord(false);
            snippetArea.setBackground(surfaceBg);
            snippetArea.setForeground(Desktop.TEXT);
            snippetArea.setCaretColor(Desktop.TEXT);
            snippetArea.setBorder(new EmptyBorder(6, 8, 6, 8));
            JScrollPane snipScroll = new JScrollPane(snippetArea);
            snipScroll.setPreferredSize(new Dimension(600, 68));
            snipScroll.setBorder(BorderFactory.createLineBorder(Desktop.BORDER, 1, true));
            snipScroll.getViewport().setBackground(surfaceBg);

            snippetCard.add(snippetHead, BorderLayout.NORTH);
            snippetCard.add(snipScroll, BorderLayout.CENTER);

            topArea.add(pickerRow, BorderLayout.NORTH);
            topArea.add(snippetCard, BorderLayout.CENTER);

            // 2. Center Real WYSIWYG Note Canvas
            JPanel centerWrap = new JPanel(new BorderLayout(0, 0));
            centerWrap.setBackground(theme.dark ? AppTheme.blend(theme.bg, Color.BLACK, 0.16f) : new Color(0xF1, 0xF4, 0xF8));
            centerWrap.setBorder(new EmptyBorder(12, 18, 12, 18));

            JPanel paper = new JPanel(new BorderLayout(0, 0));
            paper.setBackground(surfaceBg);
            paper.setBorder(BorderFactory.createLineBorder(Desktop.BORDER, 1, true));

            JPanel paperBar = new JPanel(new BorderLayout(8, 0));
            paperBar.setBackground(panelBg);
            paperBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
                new EmptyBorder(6, 12, 6, 10)));
            JLabel canvasHint = new JLabel("实时笔记视图 · 直接点击任意位置放置光标，所见即所得编辑");
            canvasHint.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            canvasHint.setForeground(Desktop.MUTED);
            styleDialogButton(undoQuickBtn, false);
            undoQuickBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            undoQuickBtn.setMargin(new Insets(2, 8, 2, 8));
            undoQuickBtn.addActionListener(e -> {
                if (dialogUndo.canUndo()) dialogUndo.undo();
                liveEditor.requestFocusInWindow();
            });
            paperBar.add(canvasHint, BorderLayout.WEST);
            paperBar.add(undoQuickBtn, BorderLayout.EAST);

            liveEditor.setName("insert-notes-live-editor");
            liveEditor.setBackground(surfaceBg);
            liveEditor.setForeground(Desktop.TEXT);
            liveEditor.setCaretColor(Desktop.TEXT);
            liveEditor.setSelectionColor(theme.selectionBg);
            liveEditor.setMargin(new Insets(14, 22, 22, 22));
            liveEditor.addCaretListener(e -> updateLiveCaretReadout());
            liveEditor.getInputMap().put(KeyStroke.getKeyStroke("control Z"), "dlg-undo");
            liveEditor.getActionMap().put("dlg-undo", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { if (dialogUndo.canUndo()) dialogUndo.undo(); }
            });
            liveEditor.getInputMap().put(KeyStroke.getKeyStroke("control Y"), "dlg-redo");
            liveEditor.getActionMap().put("dlg-redo", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { if (dialogUndo.canRedo()) dialogUndo.redo(); }
            });

            liveScroll.setBorder(null);
            liveScroll.getViewport().setBackground(surfaceBg);
            liveScroll.getVerticalScrollBar().setUnitIncrement(22);

            paper.add(paperBar, BorderLayout.NORTH);
            paper.add(liveScroll, BorderLayout.CENTER);
            centerWrap.add(paper, BorderLayout.CENTER);

            // 3. Bottom Action Bar
            JPanel bottomBar = new JPanel(new BorderLayout(10, 0));
            bottomBar.setBackground(panelBg);
            bottomBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Desktop.BORDER),
                new EmptyBorder(10, 16, 10, 16)));
            statusHint.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            statusHint.setForeground(Desktop.MUTED);

            JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            actions.setOpaque(false);
            insertAtCaretBtn.setName("insert-notes-at-caret");
            openInNotesBtn.setName("insert-notes-open-page");
            saveBtn.setName("insert-notes-save");
            styleDialogButton(insertAtCaretBtn, false);
            styleDialogButton(openInNotesBtn, false);
            styleDialogButton(cancelBtn, false);
            styleDialogButton(saveBtn, true);

            insertAtCaretBtn.addActionListener(e -> insertSnippetAtCaret());
            openInNotesBtn.addActionListener(e -> commitAndClose(true));
            cancelBtn.addActionListener(e -> this.onClose.run());
            saveBtn.addActionListener(e -> commitAndClose(false));

            actions.add(insertAtCaretBtn);
            actions.add(openInNotesBtn);
            actions.add(cancelBtn);
            actions.add(saveBtn);
            bottomBar.add(statusHint, BorderLayout.CENTER);
            bottomBar.add(actions, BorderLayout.EAST);

            add(topArea, BorderLayout.NORTH);
            add(centerWrap, BorderLayout.CENTER);
            add(bottomBar, BorderLayout.SOUTH);

            // Populate notes picker and load selected note
            reloadNotePicker(activeNote);
            notePicker.addActionListener(e -> {
                if (syncingPicker) return;
                Note chosen = (Note) notePicker.getSelectedItem();
                if (chosen != null && chosen != currentTarget) {
                    loadTargetNote(chosen);
                }
            });
            syncSnippetFromFormat();
            Note initial = (Note) notePicker.getSelectedItem();
            if (initial != null) loadTargetNote(initial);
        }

        private void styleDialogButton(JButton b, boolean primary) {
            AppTheme.Spec theme = AppTheme.current();
            b.setFocusable(false);
            b.setFont(new Font("Microsoft YaHei UI", primary ? Font.BOLD : Font.PLAIN, 12));
            b.setMargin(new Insets(5, 12, 5, 12));
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            if (primary) {
                b.setForeground(Color.WHITE);
                b.putClientProperty("FlatLaf.style", "arc: 8; background: " + AppTheme.hex(theme.accent)
                    + "; hoverBackground: " + AppTheme.hex(AppTheme.blend(theme.accent, Color.BLACK, 0.12f))
                    + "; borderWidth: 0");
            } else {
                b.setForeground(Desktop.TEXT);
                b.putClientProperty("FlatLaf.style", "arc: 8; background: " + AppTheme.hex(theme.bg)
                    + "; borderColor: " + AppTheme.hex(theme.border)
                    + "; hoverBackground: " + AppTheme.hex(theme.navSelection));
            }
        }

        private void reloadNotePicker(Note select) {
            syncingPicker = true;
            try {
                notePicker.removeAllItems();
                List<Note> list = new ArrayList<>();
                for (Note n : sortedNotes()) {
                    if (!n.isWebDoc()) list.add(n);
                }
                for (Note n : list) notePicker.addItem(n);
                if (select != null && list.contains(select)) {
                    notePicker.setSelectedItem(select);
                } else if (!list.isEmpty()) {
                    notePicker.setSelectedIndex(0);
                }
            } finally {
                syncingPicker = false;
            }
        }

        private void createQuickNote() {
            String defName = "日志摘录 " + new SimpleDateFormat("MM-dd HH:mm").format(new Date());
            String title = JOptionPane.showInputDialog(this, "输入新建笔记标题：", defName);
            if (title == null) return;
            Note created = new Note(title.trim().isEmpty() ? defName : title.trim());
            long maxCreated = 0;
            for (Note existing : notes) maxCreated = Math.max(maxCreated, existing.createdAt);
            if (created.createdAt <= maxCreated) {
                created.createdAt = maxCreated + 1;
                created.updatedAt = created.createdAt;
            }
            notes.add(0, created);
            reloadNotePicker(created);
            loadTargetNote(created);
            refreshNoteList();
            saveState();
        }

        void syncSnippetFromFormat() {
            int idx = formatPicker.getSelectedIndex();
            String text = (idx == 1) ? bodyOnlyText : fullLogText;
            snippetArea.setText(text);
            snippetArea.setCaretPosition(0);
        }

        void loadTargetNote(Note target) {
            this.currentTarget = target;
            this.inserted = false;
            saveBtn.setText("插入并保存");
            statusHint.setForeground(Desktop.MUTED);
            statusHint.setText("点击笔记任意位置放置光标，再点「插入到光标处」或直接「插入并保存」");
            StyledDocument doc = buildDocumentForNote(target, true, false);
            dialogUndo.discardAllEdits();
            doc.addUndoableEditListener(ev -> {
                if (activeCompound != null) activeCompound.addEdit(ev.getEdit());
                else dialogUndo.addEdit(ev.getEdit());
            });
            liveEditor.setStyledDocument(doc);
            int end = doc.getLength();
            liveEditor.setCaretPosition(end);
            updateLiveCaretReadout();
            SwingUtilities.invokeLater(() -> {
                try {
                    Rectangle r = liveEditor.modelToView(Math.min(end, liveEditor.getDocument().getLength()));
                    if (r != null) liveEditor.scrollRectToVisible(r);
                } catch (BadLocationException ignored) {
                }
                liveEditor.requestFocusInWindow();
            });
        }

        private void updateLiveCaretReadout() {
            Document doc = liveEditor.getDocument();
            int pos = Math.max(0, Math.min(liveEditor.getCaretPosition(), doc.getLength()));
            Element root = doc.getDefaultRootElement();
            int line = root.getElementIndex(pos);
            int col = pos - root.getElement(line).getStartOffset();
            caretReadout.setText("当前光标：第 " + (line + 1) + " 行，第 " + (col + 1) + " 列");
        }

        void insertSnippetAtCaret() {
            String snippet = snippetArea.getText();
            if (snippet == null || snippet.isEmpty()) return;
            StyledDocument doc = liveEditor.getStyledDocument();
            activeCompound = new javax.swing.undo.CompoundEdit();
            try {
                int selStart = liveEditor.getSelectionStart();
                int selEnd = liveEditor.getSelectionEnd();
                if (selEnd > selStart) {
                    doc.remove(selStart, selEnd - selStart);
                }
                int pos = Math.max(0, Math.min(liveEditor.getCaretPosition(), doc.getLength()));
                boolean needLeadingNl = pos > 0 && pos == doc.getLength() && !"\n".equals(doc.getText(pos - 1, 1));
                SimpleAttributeSet plain = new SimpleAttributeSet();
                StyleConstants.setFontFamily(plain, "Microsoft YaHei UI");
                StyleConstants.setFontSize(plain, baseFontSize);
                StyleConstants.setForeground(plain, Desktop.TEXT);
                if (needLeadingNl) {
                    doc.insertString(pos, "\n", plain);
                    pos++;
                }
                SimpleAttributeSet attrs = new SimpleAttributeSet(plain);
                if (formatPicker.getSelectedIndex() == 2) {
                    AppTheme.Spec theme = AppTheme.current();
                    attrs.addAttribute(ATTR_CODE, Boolean.TRUE);
                    StyleConstants.setFontFamily(attrs, "JetBrains Mono");
                    StyleConstants.setFontSize(attrs, Math.max(12, baseFontSize - 1));
                    StyleConstants.setForeground(attrs, inlineCodeFg(theme));
                    StyleConstants.setBackground(attrs, inlineCodeBg(theme));
                }
                doc.insertString(pos, snippet, attrs);
                int after = pos + snippet.length();
                if (after < doc.getLength() && !"\n".equals(doc.getText(after, 1))) {
                    doc.insertString(after, "\n", plain);
                    after++;
                }
                liveEditor.setCaretPosition(Math.min(doc.getLength(), after));
                Rectangle r = liveEditor.modelToView(Math.min(after, doc.getLength()));
                if (r != null) liveEditor.scrollRectToVisible(r);
                inserted = true;
                saveBtn.setText("保存并关闭");
                int line = doc.getDefaultRootElement().getElementIndex(pos) + 1;
                statusHint.setForeground(AppTheme.current().accent);
                statusHint.setText("已插入到第 " + line + " 行 · 可继续手改内容，或按 Ctrl+Z 撤销后重选位置");
                updateLiveCaretReadout();
                liveEditor.requestFocusInWindow();
            } catch (BadLocationException ignored) {
            } finally {
                activeCompound.end();
                dialogUndo.addEdit(activeCompound);
                activeCompound = null;
            }
        }

        void commitAndClose(boolean openNotesWorkspace) {
            if (currentTarget == null) { onClose.run(); return; }
            if (!inserted) {
                insertSnippetAtCaret();
            }
            snapshotDocumentToNote(liveEditor.getStyledDocument(), currentTarget, true);
            currentTarget.updatedAt = System.currentTimeMillis();
            if (currentTarget == activeNote) {
                openNote(activeNote);
            } else {
                refreshNoteList();
            }
            saveState();
            if (owner != null) {
                owner.globalMessage("已将日志添加到随手笔记「" + currentTarget.title + "」");
                if (owner.workspace != null) {
                    owner.workspace.toolActivity.add("notes", "日志加入随手笔记 · " + currentTarget.title, "完成");
                }
            }
            onClose.run();
            if (openNotesWorkspace && owner != null && owner.workspace != null) {
                owner.workspace.showNetwork("notes");
                setViewMode("edit");
                openNote(currentTarget);
            }
        }
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
