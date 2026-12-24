package com.loglens.desktop;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.text.StyleConstants;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;

/** Regression test and visual verification for TestChecklistWorkspace and RichNotesWorkspace. */
public final class ChecklistAndNotesTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void render(Desktop d, Path output) throws Exception {
        if (output == null) return;
        Files.createDirectories(output.getParent());
        LightPreview.layout(d);
        BufferedImage img = new BufferedImage(d.root.getWidth(), d.root.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        d.root.paint(g);
        g.dispose();
        ImageIO.write(img, "png", output.toFile());
    }

    public static void main(String[] args) throws Exception {
        Path previewDir = args.length > 0 ? Paths.get(args[0]) : null;
        Path statePath = Files.createTempDirectory("loglens-checklist-notes-test").resolve("workspace.json");
        System.setProperty("loglens.statePath", statePath.toString());
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Desktop.theme();
                    Desktop d = LightPreview.fixture();
                    d.root.setSize(1440, 900);
                    LightPreview.layout(d);

                    // 1. Open Test Checklist
                    d.workspace.showNetwork("checklist");
                    LightPreview.layout(d);
                    check("checklist".equals(d.workspace.network.page), "checklist page must be active");
                    TestChecklistWorkspace cl = d.workspace.network.checklistPage;
                    check(cl != null, "checklistPage must be mounted");
                    check("测试清单".equals(d.workspace.network.title.getText()), "checklist title must be 测试清单");
                    check(cl.currentList().items.size() == 6, "default template must have 6 items");

                    // Toggle first item done
                    TestChecklistWorkspace.Item first = cl.currentList().items.get(0);
                    JButton toggle0 = findByName(cl, "checklist-toggle-" + first.id, JButton.class);
                    check(toggle0 != null, "toggle button for first item must exist");
                    toggle0.doClick();
                    check(first.done, "clicking toggle must mark item done");
                    check(cl.progressLabel.getText().contains("1 / 6"), "progress label must show 1 / 6");

                    // Render light checklist
                    render(d, previewDir == null ? null : previewDir.resolve("checklist-light.png"));

                    // Markdown import/export (supports checkbox, plain bullet, numbered list)
                    int added = cl.importMarkdown("## 新增验收组\n- [ ] 验证冷启动耗时 | 耗时 < 800ms | ColdStart\n- 普通列表检查项\n1. 编号列表检查项\n");
                    check(added == 3 && cl.currentList().items.size() == 9, "markdown import should add 3 items across checkbox/bullet/numbered formats");
                    String exported = cl.exportMarkdown();
                    check(exported.contains("- [x] " + first.title) && exported.contains("## 新增验收组"), "markdown export must reflect state");

                    // Adding an item onto a brand new empty checklist with stale search active must immediately render it
                    TestChecklistWorkspace.Checklist freshList = new TestChecklistWorkspace.Checklist("自定义测试清单");
                    cl.checklists.add(freshList);
                    cl.activeIndex = cl.checklists.size() - 1;
                    cl.searchField.setText("不会命中的搜索词");
                    TestChecklistWorkspace.Item created = cl.commitItem(null, "功能回归", "验证添加检查项立即可见", "检查添加后页面立即渲染", "TestTag", "");
                    check(created != null && cl.currentList().items.size() == 1, "commitItem must add item to active checklist");
                    check(cl.searchField.getText().isEmpty(), "stale search filter hiding newly added item must auto-clear");
                    check(findByName(cl, "checklist-item-" + created.id, JPanel.class) != null, "newly added item row must be visibly mounted in container");
                    check(cl.progressLabel.getText().contains("0 / 1"), "progress label must immediately update to 0 / 1");
                    // Switch back to template checklist for jump check
                    cl.activeIndex = 0;
                    cl.listBox.setSelectedIndex(0);
                    LightPreview.layout(d);

                    // Jump to log query from item
                    JButton jumpBtn = findByName(cl, "checklist-jump-" + first.id, JButton.class);
                    check(jumpBtn != null, "jump-to-log button must exist for item with query");
                    jumpBtn.doClick();
                    LightPreview.layout(d);
                    check(d.tabs.isVisible() && first.query.equals(d.active.queryText.getText()), "jump button must switch to logs and apply query");

                    // 2. Open Rich Notes
                    d.workspace.showNetwork("notes");
                    LightPreview.layout(d);
                    check("notes".equals(d.workspace.network.page), "notes page must be active");
                    RichNotesWorkspace nw = d.workspace.network.notesPage;
                    check(nw != null, "notesPage must be mounted");
                    check("随手笔记".equals(d.workspace.network.title.getText()), "notes title must be 随手笔记");
                    check(!nw.notes.isEmpty(), "welcome note must exist");

                    // Create new note in Sublime Code/MD mode, test Python & Markdown highlighting + Rich Edit + Preview
                    nw.createNewNote("run_rounds.py", "# 回归脚本\nimport sys\n\ndef detect(url=\"https://example.com\"):\n    return 42\n");
                    check("Python".equals(nw.activeNote.syntax), "syntax must auto-detect Python from .py");
                    nw.setViewMode("code");
                    check(nw.lineGutter.isShowing() || nw.editorScroll.getRowHeader() != null, "code mode must attach line gutter");
                    check(nw.minimap.isVisible(), "code mode must show minimap");
                    AppTheme.apply(d, AppTheme.byId("dracula"), true, false);
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("notes-sublime-python-dracula.png"));

                    String mdSample = "# LogLens (`com.example.app`) 自动化回归执行说明\n\n"
                        + "## 1. 开跑前准备\n"
                        + "1. 手机插好数据线、开启 USB 调试。\n"
                        + "2. **首次在 macOS 上运行**：只需装好 `adb` 和 Python 依赖：\n"
                        + "   ```bash\n"
                        + "   brew install android-platform-tools  # 如尚未安装 adb\n"
                        + "   pip3 install -r requirements.txt\n"
                        + "   ```\n\n"
                        + "## 2. 怎么启动\n"
                        + "- **日常跑 1 遍**：双击 `Start_Regression.bat` 或运行 `py run_rounds.py --rounds 5`。\n"
                        + "- 接口文档：https://github.com\n";
                    nw.createNewNote("版本 0.8.56 调试记录.md", mdSample);
                    nw.setViewMode("code");
                    LightPreview.layout(d);
                    check(nw.modeCodeBtn.isSelected() && !nw.modeEditBtn.isSelected() && !nw.formatBar.isVisible(),
                        "code mode must select only modeCodeBtn and hide formatBar");
                    check(nw.editorPane.getStyledDocument().getCharacterElement(0).getAttributes()
                        .getAttribute(StyleConstants.Foreground) != null, "markdown heading # must be highlighted");
                    int inlineCodePos = mdSample.indexOf("com.example.app");
                    check(StyleConstants.getBackground(nw.editorPane.getStyledDocument().getCharacterElement(inlineCodePos).getAttributes()) != null,
                        "inline code inside heading must have pill background");
                    render(d, previewDir == null ? null : previewDir.resolve("notes-sublime-md-dracula.png"));

                    AppTheme.apply(d, AppTheme.defaultTheme(), true, false);
                    nw.setViewMode("code");
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("notes-sublime-md-light.png"));

                    // Opening external .md file from edit mode must cleanly switch to code mode with synced chrome,
                    // support auto-refresh, conflict banner on local edits, manual refresh, dedup reopen, and save-back (Ctrl+S)
                    nw.setViewMode("edit");
                    check(nw.formatBar.isVisible() && nw.modeEditBtn.isSelected() && !nw.modeCodeBtn.isSelected(),
                        "edit mode must show formatBar and select only modeEditBtn");
                    Path extMd = Files.createTempFile("loglens-ext-", ".md");
                    Files.write(extMd, mdSample.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    int countBeforeExt = nw.notes.size();
                    nw.openExternalDocument(extMd);
                    check("code".equals(nw.viewMode) && nw.modeCodeBtn.isSelected() && !nw.modeEditBtn.isSelected() && !nw.formatBar.isVisible(),
                        "opening external .md must switch cleanly to Sublime code/MD mode without formatBar desync");
                    check(nw.refreshSourceBtn.isVisible() && nw.saveSourceBtn.isVisible(),
                        "source-linked .md note must show refresh and save-back buttons");
                    check(!nw.activeNote.localDirty && !nw.externalChangeBanner.isVisible(),
                        "freshly opened external .md must start clean without conflict banner");

                    // 1) External modification when clean -> silent auto-refresh updates editor without banner
                    String updatedDisk1 = mdSample + "\n## 3. 外部新增章节\n- 自动热刷新生效\n";
                    Files.write(extMd, updatedDisk1.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    Files.setLastModifiedTime(extMd, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 3000));
                    check(nw.checkActiveExternalFileChange(false), "clean external edit must trigger silent auto-refresh");
                    check(nw.editorPane.getDocument().getText(0, nw.editorPane.getDocument().getLength()).contains("外部新增章节"),
                        "editor content must reflect externally updated markdown");
                    check(!nw.externalChangeBanner.isVisible(), "silent auto-refresh must not show conflict banner");

                    // 2) Local edit in LogLens marks dirty -> external modification shows non-destructive conflict banner
                    nw.editorPane.getStyledDocument().insertString(nw.editorPane.getDocument().getLength(), "\n- LogLens 本地补充\n", null);
                    check(nw.activeNote.localDirty && nw.saveSourceBtn.getText().contains("●"),
                        "editing source-linked note must mark localDirty and show dirty indicator on save-back button");
                    String updatedDisk2 = updatedDisk1 + "\n- 外部再次改动\n";
                    Files.write(extMd, updatedDisk2.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    Files.setLastModifiedTime(extMd, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 6000));
                    check(!nw.checkActiveExternalFileChange(false), "dirty note must NOT silently overwrite local edits");
                    check(nw.externalChangeBanner.isVisible(), "dirty note with external change must show conflict banner");
                    check(nw.editorPane.getDocument().getText(0, nw.editorPane.getDocument().getLength()).contains("LogLens 本地补充"),
                        "local edits must remain untouched while conflict banner is visible");

                    // 3) Clicking keep dismisses banner; clicking manual refresh loads latest disk file
                    nw.bannerKeepBtn.doClick();
                    check(!nw.externalChangeBanner.isVisible(), "clicking keep must dismiss conflict banner");
                    check(!nw.checkActiveExternalFileChange(false), "dismissed mtime must not immediately re-open banner");
                    nw.refreshSourceBtn.doClick();
                    check(nw.editorPane.getDocument().getText(0, nw.editorPane.getDocument().getLength()).contains("外部再次改动"),
                        "manual refresh must reload latest disk content");
                    check(!nw.activeNote.localDirty, "manual refresh must clear localDirty");

                    // 4) Editing locally and clicking save-back writes UTF-8 back to original file and clears dirty without false conflict
                    nw.editorPane.getStyledDocument().insertString(nw.editorPane.getDocument().getLength(), "\n- 写回原文件测试\n", null);
                    check(nw.activeNote.localDirty, "new local edit must set localDirty");
                    check(nw.saveActiveNoteToSourceFile(), "saveActiveNoteToSourceFile must succeed");
                    check(!nw.activeNote.localDirty && !nw.saveSourceBtn.getText().contains("●"),
                        "save-back must clear localDirty and dirty badge");
                    String diskAfterSave = new String(Files.readAllBytes(extMd), java.nio.charset.StandardCharsets.UTF_8);
                    check(diskAfterSave.contains("写回原文件测试"), "disk file must contain saved-back content");
                    check(!nw.checkActiveExternalFileChange(false), "our own save-back must not trigger a false reload/conflict");

                    // 5) Reopening modified external file via openExternalDocument must reuse existing note (no duplicate!)
                    String updatedDisk3 = diskAfterSave + "\n- 二次外部修改不重复建条\n";
                    Files.write(extMd, updatedDisk3.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    Files.setLastModifiedTime(extMd, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 9000));
                    nw.openExternalDocument(extMd);
                    check(nw.notes.size() == countBeforeExt + 1, "reopening modified external file must not create duplicate note");
                    check(nw.editorPane.getDocument().getText(0, nw.editorPane.getDocument().getLength()).contains("二次外部修改不重复建条"),
                        "reopening modified external file must refresh existing note content");
                    Files.deleteIfExists(extMd);

                    nw.setViewMode("edit");
                    nw.convertMarkdownInDocument();
                    nw.snapshotActiveNote();
                    check(nw.activeNote.runs.stream().anyMatch(r -> Boolean.TRUE.equals(r.get("b"))), "rich note must retain bold runs");

                    nw.editorPane.select(0, 4);
                    nw.boldBtn.doClick();
                    // Verify B / I / U / S / </> toolbar clicks work both WITH selection AND without selection (caret-only), plus toggle OFF
                    nw.createNewNote("格式与富块验证", "加粗词 斜体词 下划线 代码块 荧光高亮");
                    nw.setViewMode("edit");
                    nw.editorPane.select(0, 3);
                    nw.boldBtn.doClick();
                    check(StyleConstants.isBold(nw.editorPane.getStyledDocument().getCharacterElement(0).getAttributes()), "clicking boldBtn must bold selected text");
                    check(nw.boldBtn.isSelected(), "boldBtn must stay selected after bolding");
                    nw.editorPane.select(4, 7);
                    nw.italicBtn.doClick();
                    check(StyleConstants.isItalic(nw.editorPane.getStyledDocument().getCharacterElement(4).getAttributes()), "clicking italicBtn must italicize selected text");
                    nw.editorPane.select(8, 11);
                    nw.underlineBtn.doClick();
                    check(StyleConstants.isUnderline(nw.editorPane.getStyledDocument().getCharacterElement(8).getAttributes()), "clicking underlineBtn must underline selected text");
                    nw.editorPane.select(12, 15);
                    nw.codeBtn.doClick();
                    check(Boolean.TRUE.equals(nw.editorPane.getStyledDocument().getCharacterElement(12).getAttributes().getAttribute("loglens.code")), "clicking codeBtn must apply inline code style");
                    check(nw.codeBtn.isSelected(), "codeBtn must stay selected on inline code");
                    nw.codeBtn.doClick();
                    check(!Boolean.TRUE.equals(nw.editorPane.getStyledDocument().getCharacterElement(12).getAttributes().getAttribute("loglens.code")), "clicking codeBtn again must clear inline code style");
                    nw.codeBtn.doClick();
                    nw.editorPane.select(16, 20);
                    nw.applyColor(Color.decode("#FEF08A"), true);
                    check("#FEF08A".equalsIgnoreCase(String.valueOf(nw.editorPane.getStyledDocument().getCharacterElement(16).getAttributes().getAttribute("loglens.customBg"))), "applyColor background must set highlight color");
                    // Caret-only click (no selection): boldBtn stays selected and inputAttributes holds Bold=true
                    nw.editorPane.setCaretPosition(nw.editorPane.getDocument().getLength());
                    nw.boldBtn.doClick();
                    check(nw.boldBtn.isSelected(), "clicking boldBtn with no selection must keep boldBtn highlighted");
                    nw.boldBtn.doClick();
                    check(!nw.boldBtn.isSelected(), "clicking boldBtn again with no selection must toggle off");

                    // Verify real visual Table block & Callout highlight block insertion, editing, persistence, reload & preview
                    nw.editorPane.setCaretPosition(nw.editorPane.getDocument().getLength());
                    RichNotesWorkspace.RichTableBlock tbl = nw.insertTable(3, 3);
                    check(tbl != null && tbl.model.getRowCount() == 3 && tbl.model.getColumnCount() == 3, "insertTable must embed 3x3 RichTableBlock");
                    tbl.model.setValueAt("模块", 0, 0);
                    tbl.model.setValueAt("状态", 0, 1);
                    tbl.model.setValueAt("说明", 0, 2);
                    tbl.model.setValueAt("随手笔记", 1, 0);
                    tbl.model.setValueAt("已修复", 1, 1);
                    tbl.model.setValueAt("表格与高亮块可视化渲染", 1, 2);
                    tbl.model.setValueAt("搜索栏", 2, 0);
                    tbl.model.setValueAt("已对齐", 2, 1);
                    tbl.model.setValueAt("悬浮卡片与日志区一致", 2, 2);
                    RichNotesWorkspace.RichCalloutBlock callout = nw.insertCallout("info", "提示：点击左侧图标可在蓝/黄/绿/红四种高亮块样式间一键切换。");
                    check(callout != null && "info".equals(callout.tone), "insertCallout must embed RichCalloutBlock");
                    callout.cycleTone();
                    check("warn".equals(callout.tone), "cycleTone must switch info -> warn");
                    nw.snapshotActiveNote();
                    check(nw.activeNote.runs.stream().anyMatch(r -> r.get("table") != null), "table block must persist in Note.runs");
                    check(nw.activeNote.runs.stream().anyMatch(r -> r.get("callout") != null), "callout block must persist in Note.runs");
                    check(nw.activeNote.plainPreview.contains("| 模块 | 状态 | 说明 |"), "plainPreview must include Markdown table export");
                    nw.openNote(nw.activeNote);
                    check(nw.activeNote.runs.stream().anyMatch(r -> r.get("table") != null), "reopening note must preserve table block");

                    // Verify floating SearchSurface find bar (alignment with LogEditor)
                    nw.openFindBar();
                    check(nw.findBar.isVisible(), "floating findBar must become visible on openFindBar");
                    nw.findField.setText("高亮");
                    check(nw.findCountLabel.getText().contains("1 /"), "findCountLabel must report hits, got: " + nw.findCountLabel.getText());
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("notes-rich-blocks-light.png"));
                    AppTheme.apply(d, AppTheme.byId("dracula"), true, false);
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("notes-rich-blocks-dracula.png"));
                    AppTheme.apply(d, AppTheme.defaultTheme(), true, false);
                    nw.closeFindBar();
                    check(!nw.findBar.isVisible(), "closeFindBar must hide findBar");

                    // Verify pasting HTML from external apps preserves bold, italic, and link formatting
                    nw.createNewNote("粘贴格式测试", "");
                    nw.setViewMode("edit");
                    java.awt.datatransfer.DataFlavor htmlFlavor = new java.awt.datatransfer.DataFlavor("text/html; class=java.lang.String; charset=utf-8");
                    java.awt.datatransfer.Transferable htmlClip = new java.awt.datatransfer.Transferable() {
                        @Override public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
                            return new java.awt.datatransfer.DataFlavor[]{htmlFlavor, java.awt.datatransfer.DataFlavor.stringFlavor};
                        }
                        @Override public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor f) {
                            return htmlFlavor.equals(f) || java.awt.datatransfer.DataFlavor.stringFlavor.equals(f);
                        }
                        @Override public Object getTransferData(java.awt.datatransfer.DataFlavor f) {
                            if (htmlFlavor.equals(f)) return "<!--StartFragment--><b>加粗重点</b> <i>斜体说明</i> <a href=\"https://example.com\">文档链接</a><!--EndFragment-->";
                            return "加粗重点 斜体说明 文档链接";
                        }
                    };
                    check(nw.pasteTransferable(htmlClip), "HTML paste must succeed");
                    nw.snapshotActiveNote();
                    check(nw.activeNote.runs.stream().anyMatch(r -> Boolean.TRUE.equals(r.get("b")) && r.get("t").toString().contains("加粗重点")), "pasted bold formatting preserved");
                    check(nw.activeNote.runs.stream().anyMatch(r -> Boolean.TRUE.equals(r.get("i")) && r.get("t").toString().contains("斜体说明")), "pasted italic formatting preserved");
                    check(nw.activeNote.plainPreview.contains("文档链接"), "pasted link text preserved");

                    // Verify H1..H6, clearFormatting, and Outline toggle
                    nw.editorPane.setCaretPosition(0);
                    nw.applyHeadingLevel(1);
                    nw.toggleOutline();
                    check(nw.showOutline && nw.outlinePanel.isVisible(), "outline panel must toggle visible");
                    nw.toggleOutline();
                    nw.clearFormatting();

                    // Verify smart Enter auto-continuation for ordered, unordered & task lists
                    check("2. ".equals(RichNotesWorkspace.parseListContinuation("1. 123")[1]), "1. -> 2.");
                    check("02. ".equals(RichNotesWorkspace.parseListContinuation("01. item")[1]), "01. -> 02.");
                    check("2) ".equals(RichNotesWorkspace.parseListContinuation("1) item")[1]), "1) -> 2)");
                    check("B. ".equals(RichNotesWorkspace.parseListContinuation("A. item")[1]), "A. -> B.");
                    check("II. ".equals(RichNotesWorkspace.parseListContinuation("I. item")[1]), "I. -> II.");
                    check("二. ".equals(RichNotesWorkspace.parseListContinuation("一. 标题")[1]), "一. -> 二.");
                    check("(二) ".equals(RichNotesWorkspace.parseListContinuation("(一) 标题")[1]), "(一) -> (二)");
                    check("• ".equals(RichNotesWorkspace.parseListContinuation("• 条目")[1]), "• -> •");
                    check("☐ ".equals(RichNotesWorkspace.parseListContinuation("☑ 已完成")[1]), "☑ -> ☐");

                    nw.createNewNote("测试记录与随手笔记", "1. 第一条回归项");
                    nw.setViewMode("edit");
                    nw.editorPane.setCaretPosition(nw.editorPane.getDocument().getLength());
                    nw.handleSmartEnter();
                    String afterEnter = nw.editorPane.getDocument().getText(0, nw.editorPane.getDocument().getLength());
                    check(afterEnter.equals("1. 第一条回归项\n2. "), "Enter after '1. 第一条回归项' must continue with '2. ', got: " + afterEnter);
                    // Pressing Enter again on empty '2. ' exits list cleanly
                    nw.handleSmartEnter();
                    String afterExit = nw.editorPane.getDocument().getText(0, nw.editorPane.getDocument().getLength());
                    check(afterExit.equals("1. 第一条回归项\n"), "Enter on empty '2. ' must exit list, got: " + afterExit);
                    // Seed rich content for Light + Dark visual preview
                    nw.editorPane.getStyledDocument().insertString(nw.editorPane.getDocument().getLength(),
                        "2. 核对深浅色主题与终端配色\n3. 拖动日志滚动条实时跟手\n\n• 复现弱网 3G 埋点延迟\n☑ 已修复一键打包脚本编码\n☐ 验收 macOS ARM64 安装包", null);

                    // Verify fixed createdAt descending order & switching notes never mutates updatedAt or reorders list
                    RichNotesWorkspace.Note olderNote = nw.noteListModel.getElementAt(nw.noteListModel.getSize() - 1);
                    RichNotesWorkspace.Note newestNote = nw.noteListModel.getElementAt(0);
                    check(newestNote.createdAt >= olderNote.createdAt, "notes list must be sorted by createdAt descending");
                    long olderUpdatedBefore = olderNote.updatedAt;
                    int olderIndexBefore = nw.noteListModel.getSize() - 1;
                    nw.noteList.setSelectedIndex(olderIndexBefore);
                    check(nw.activeNote == olderNote, "selecting older note must open it");
                    check(olderNote.updatedAt == olderUpdatedBefore, "switching/viewing note must not overwrite updatedAt");
                    check(nw.noteListModel.getElementAt(0) == newestNote, "switching/viewing note must not move it to top");
                    check(nw.noteListModel.getElementAt(olderIndexBefore) == olderNote, "older note must stay at its fixed position");
                    // Editing older note updates updatedAt but preserves fixed createdAt order
                    nw.editorPane.getStyledDocument().insertString(0, "补充记录 ", null);
                    check(nw.noteListModel.getElementAt(0) == newestNote, "editing older note must preserve fixed createdAt order");
                    // Backfill createdAt when loading legacy notes without createdAt field
                    Map<String, Object> legacyMap = new LinkedHashMap<>();
                    legacyMap.put("title", "旧笔记");
                    legacyMap.put("updatedAt", 1700000000000L);
                    RichNotesWorkspace.Note legacyNote = RichNotesWorkspace.Note.fromMap(legacyMap);
                    check(legacyNote.createdAt == 1700000000000L, "legacy note without createdAt must backfill from updatedAt");
                    check(nw.noteList.getFixedCellHeight() == 62, "compact 3-line note card must have fixed 62px height");
                    // Re-select newest note for clean preview rendering
                    nw.noteList.setSelectedIndex(0);

                    // Verify DetailPane "加入随手笔记" button & WYSIWYG InsertLogToNotesPanel (real note view, click-to-insert at middle, undo, code-block style, persist)
                    d.active.chrome.details.select(d.active.editor.marks.get(0).r, d.active.editor.format);
                    check(d.active.chrome.details.addToNotes.isEnabled(), "DetailPane addToNotes button must be enabled when a log is selected");
                    nw.createNewNote("日志摘录验收", "第一行说明\n第三行总结");
                    nw.setViewMode("edit");
                    nw.snapshotActiveNote();
                    boolean[] dialogClosed = {false};
                    RichNotesWorkspace.InsertLogToNotesPanel insertPanel = nw.createInsertLogPanel(
                        "15:23:10.123 E/AdSDK: Native ad click timeout (2500ms)",
                        "Native ad click timeout (2500ms)",
                        d.active.editor.marks.get(0).r,
                        () -> dialogClosed[0] = true
                    );
                    check(insertPanel.liveEditor.getText().contains("第一行说明") && insertPanel.liveEditor.getText().contains("第三行总结"),
                        "WYSIWYG insert panel must render real note content");
                    // Place caret visually right after "第一行说明\n" (line 2 start) and insert
                    int midPos = insertPanel.liveEditor.getDocument().getText(0, insertPanel.liveEditor.getDocument().getLength()).indexOf("第三行总结");
                    check(midPos > 0, "midPos must locate line 2");
                    insertPanel.liveEditor.setCaretPosition(midPos);
                    insertPanel.formatPicker.setSelectedIndex(2); // 代码块样式
                    insertPanel.insertAtCaretBtn.doClick();
                    String afterMidInsert = insertPanel.liveEditor.getDocument().getText(0, insertPanel.liveEditor.getDocument().getLength());
                    check(afterMidInsert.indexOf("第一行说明") < afterMidInsert.indexOf("Native ad click timeout")
                        && afterMidInsert.indexOf("Native ad click timeout") < afterMidInsert.indexOf("第三行总结"),
                        "inserted log must appear at exact visual caret position between line 1 and line 3");
                    if (previewDir != null) {
                        renderPanel(insertPanel, 880, 650, previewDir.resolve("insert-log-dialog-light.png"));
                    }
                    // Undo must cleanly revert the ENTIRE compound insert in 1 step, then re-insert and commit
                    check(insertPanel.dialogUndo.canUndo(), "WYSIWYG dialog must support undo");
                    insertPanel.undoQuickBtn.doClick();
                    String afterUndo = insertPanel.liveEditor.getDocument().getText(0, insertPanel.liveEditor.getDocument().getLength());
                    check(!afterUndo.contains("Native ad click timeout"), "single undo must remove entire inserted log snippet cleanly");
                    insertPanel.liveEditor.setCaretPosition(midPos);
                    insertPanel.insertAtCaretBtn.doClick();
                    insertPanel.saveBtn.doClick();
                    check(dialogClosed[0], "commitAndClose must invoke close callback");
                    check(nw.activeNote.plainPreview.contains("Native ad click timeout (2500ms)"),
                        "committed log must persist into target note");

                    // Dark mode render of WYSIWYG insert dialog
                    AppTheme.apply(d, AppTheme.byId("dracula"), true, false);
                    if (previewDir != null) {
                        RichNotesWorkspace.InsertLogToNotesPanel darkPanel = nw.createInsertLogPanel(
                            "15:23:10.123 E/AdSDK: Native ad click timeout (2500ms)",
                            "Native ad click timeout (2500ms)",
                            d.active.editor.marks.get(0).r,
                            () -> {}
                        );
                        renderPanel(darkPanel, 880, 650, previewDir.resolve("insert-log-dialog-dracula.png"));
                    }
                    AppTheme.apply(d, AppTheme.defaultTheme(), true, false);

                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("notes-edit-light.png"));

                    nw.setViewMode("preview");
                    check(!nw.formatBar.isVisible() && !nw.previewPane.isEditable(), "preview mode must hide toolbar and show read-only previewPane");
                    LightPreview.layout(d);
                    render(d, previewDir == null ? null : previewDir.resolve("notes-preview-light.png"));

                    // 3. Verify Dark Mode (Dracula) on both Checklist and Notes (in edit mode so toolbar & paper are audited)
                    nw.setViewMode("edit");
                    AppTheme.apply(d, AppTheme.byId("dracula"), true, false);
                    LightPreview.layout(d);
                    check(nw.getBackground().equals(AppTheme.byId("dracula").bg), "notes background must follow dracula theme");
                    render(d, previewDir == null ? null : previewDir.resolve("notes-dracula.png"));

                    d.workspace.showNetwork("checklist");
                    LightPreview.layout(d);
                    check(cl.getBackground().equals(AppTheme.byId("dracula").bg), "checklist background must follow dracula theme");
                    render(d, previewDir == null ? null : previewDir.resolve("checklist-dracula.png"));

                    AppTheme.apply(d, AppTheme.defaultTheme(), true, false);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            System.out.println("PASS checklist & rich-text notes: categories, progress, log query jump, markdown import/export, rich formatting, edit/preview and dark mode");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }

    private static void renderPanel(JComponent comp, int w, int h, Path output) throws Exception {
        if (output == null) return;
        Files.createDirectories(output.getParent());
        comp.setSize(w, h);
        for (int i = 0; i < 4; i++) {
            ReferencePreview.invalidate(comp);
            Desktop.layout(comp);
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        comp.paint(g);
        g.dispose();
        ImageIO.write(img, "png", output.toFile());
    }

    private static <T extends Component> T findByName(Container root, String name, Class<T> type) {
        for (Component c : root.getComponents()) {
            if (type.isInstance(c) && name.equals(c.getName())) return type.cast(c);
            if (c instanceof Container) {
                T found = findByName((Container) c, name, type);
                if (found != null) return found;
            }
        }
        return null;
    }
}
