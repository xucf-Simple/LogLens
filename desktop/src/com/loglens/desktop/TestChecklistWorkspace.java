package com.loglens.desktop;

import com.loglens.core.Json;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/**
 * Interactive QA & regression test checklist with category filter pills,
 * grouped items, one-click log filter jump, Markdown import/export, and local persistence.
 */
final class TestChecklistWorkspace extends JPanel {
    static final class Item {
        String id;
        String category;
        String title;
        String description;
        String query;
        String note;
        boolean done;
        String updatedAt;

        Item(String category, String title, String description, String query) {
            this.id = UUID.randomUUID().toString();
            this.category = category == null || category.trim().isEmpty() ? "默认分组" : category.trim();
            this.title = title == null ? "" : title.trim();
            this.description = description == null ? "" : description.trim();
            this.query = query == null ? "" : query.trim();
            this.note = "";
            this.done = false;
            this.updatedAt = "";
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("category", category);
            m.put("title", title);
            m.put("description", description);
            m.put("query", query);
            m.put("note", note);
            m.put("done", done);
            m.put("updatedAt", updatedAt);
            return m;
        }

        static Item fromMap(Map<?, ?> m) {
            Item it = new Item(
                Objects.toString(m.get("category"), "默认分组"),
                Objects.toString(m.get("title"), ""),
                Objects.toString(m.get("description"), ""),
                Objects.toString(m.get("query"), "")
            );
            if (m.get("id") instanceof String && !((String) m.get("id")).isEmpty()) it.id = (String) m.get("id");
            it.note = Objects.toString(m.get("note"), "");
            it.done = Boolean.TRUE.equals(m.get("done"));
            it.updatedAt = Objects.toString(m.get("updatedAt"), "");
            return it;
        }
    }

    static final class Checklist {
        String id;
        String name;
        final List<Item> items = new ArrayList<>();

        Checklist(String name) {
            this.id = UUID.randomUUID().toString();
            this.name = name == null || name.trim().isEmpty() ? "未命名清单" : name.trim();
        }

        Map<String, Object> toMap() {
            List<Object> list = new ArrayList<>();
            for (Item it : items) list.add(it.toMap());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("name", name);
            m.put("items", list);
            return m;
        }

        static Checklist fromMap(Map<?, ?> m) {
            Checklist c = new Checklist(Objects.toString(m.get("name"), "测试验收清单"));
            if (m.get("id") instanceof String && !((String) m.get("id")).isEmpty()) c.id = (String) m.get("id");
            if (m.get("items") instanceof List) {
                for (Object obj : (List<?>) m.get("items")) {
                    if (obj instanceof Map) c.items.add(Item.fromMap((Map<?, ?>) obj));
                }
            }
            return c;
        }
    }

    final NetworkWorkspace network;
    final Desktop owner;
    final List<Checklist> checklists = new ArrayList<>();
    int activeIndex = 0;
    String activeCategory = "ALL";
    boolean onlyPending = false;
    String searchKeyword = "";

    final JComboBox<String> listBox = new JComboBox<>();
    final JButton newListBtn = new JButton("新建");
    final JButton renameListBtn = new JButton("重命名");
    final JButton deleteListBtn = new JButton("删除");
    final JButton addItemBtn = new JButton("+ 添加检查项");
    final JButton importMdBtn = new JButton("导入 MD");
    final JButton exportMdBtn = new JButton("导出");
    final JButton resetAllBtn = new JButton("重置");
    final JToggleButton onlyPendingBtn = new JToggleButton("仅未完成");
    final JTextField searchField = new JTextField(15);

    final JLabel progressLabel = new JLabel();
    final JProgressBar progressBar = new JProgressBar(0, 100);
    final JPanel pillsRow = new JPanel(new NetworkWorkspace.WrapLayout());
    final JPanel itemsContainer = new JPanel();
    final JScrollPane itemsScroll;
    final JPanel cardSurface = new JPanel(new BorderLayout(0, 0));
    final JPanel cardHeader = new JPanel(new BorderLayout(0, 10));
    private boolean syncingCombo;

    TestChecklistWorkspace(NetworkWorkspace network) {
        super(new BorderLayout(0, 12));
        this.network = network;
        this.owner = network.owner;
        setName("tool-page-checklist");
        setOpaque(true);

        // Top toolbar: left (selector + list ops + primary add) / right (search + filter + MD/reset)
        JPanel topBar = new JPanel(new BorderLayout(10, 6));
        topBar.setOpaque(false);
        JPanel topLeft = new JPanel(new NetworkWorkspace.WrapLayout());
        topLeft.setOpaque(false);
        JPanel topRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        topRight.setOpaque(false);

        listBox.setName("checklist-selector");
        listBox.setPreferredSize(new Dimension(160, 30));
        listBox.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        listBox.addActionListener(e -> {
            if (!syncingCombo && listBox.getSelectedIndex() >= 0) {
                activeIndex = listBox.getSelectedIndex();
                activeCategory = "ALL";
                rebuildContent();
                saveState();
            }
        });

        newListBtn.setToolTipText("新建测试清单");
        renameListBtn.setToolTipText("重命名当前清单");
        deleteListBtn.setToolTipText("删除当前清单");
        importMdBtn.setToolTipText("从 Markdown 或普通文本列表批量导入检查项");
        exportMdBtn.setToolTipText("复制 Markdown 验收报告或导出 .md 文件");
        resetAllBtn.setToolTipText("将当前清单所有检查项重置为未完成");

        searchField.setPreferredSize(new Dimension(155, 30));
        searchField.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        searchField.putClientProperty("JTextField.placeholderText", "搜索检查项…");
        searchField.putClientProperty("JTextField.showClearButton", true);
        Desktop.changed(searchField, () -> {
            searchKeyword = searchField.getText().trim().toLowerCase(Locale.ROOT);
            rebuildItems();
        });
        onlyPendingBtn.setFocusable(false);
        onlyPendingBtn.setToolTipText("仅显示未完成的检查项");
        onlyPendingBtn.addActionListener(e -> {
            onlyPending = onlyPendingBtn.isSelected();
            rebuildItems();
        });
        for (AbstractButton b : new AbstractButton[]{newListBtn, renameListBtn, deleteListBtn, onlyPendingBtn, importMdBtn, exportMdBtn, resetAllBtn}) {
            b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            b.setMargin(new Insets(4, 9, 4, 9));
        }
        addItemBtn.setName("checklist-add-item");
        addItemBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        addItemBtn.setMargin(new Insets(4, 11, 4, 11));

        topLeft.add(listBox);
        topLeft.add(newListBtn);
        topLeft.add(renameListBtn);
        topLeft.add(deleteListBtn);
        topLeft.add(addItemBtn);

        topRight.add(searchField);
        topRight.add(onlyPendingBtn);
        topRight.add(importMdBtn);
        topRight.add(exportMdBtn);
        topRight.add(resetAllBtn);

        topBar.add(topLeft, BorderLayout.CENTER);
        topBar.add(topRight, BorderLayout.EAST);

        // Main rounded card surface (matching the user's dark/light checklist card design)
        cardSurface.setOpaque(true);
        cardHeader.setOpaque(true);

        JPanel titleRow = new JPanel(new BorderLayout(12, 0));
        titleRow.setOpaque(false);
        progressLabel.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 14));
        progressBar.setPreferredSize(new Dimension(180, 8));
        progressBar.setStringPainted(false);
        JPanel progWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 4));
        progWrap.setOpaque(false);
        progWrap.add(progressLabel);
        progWrap.add(progressBar);
        titleRow.add(pillsRow, BorderLayout.CENTER);
        titleRow.add(progWrap, BorderLayout.EAST);
        pillsRow.setOpaque(false);
        cardHeader.add(titleRow, BorderLayout.CENTER);

        itemsContainer.setLayout(new BoxLayout(itemsContainer, BoxLayout.Y_AXIS));
        itemsContainer.setOpaque(false);
        itemsContainer.setBorder(new EmptyBorder(10, 18, 14, 18));
        itemsScroll = new JScrollPane(itemsContainer);
        itemsScroll.setBorder(null);
        itemsScroll.setOpaque(false);
        itemsScroll.getViewport().setOpaque(false);
        itemsScroll.getVerticalScrollBar().setUnitIncrement(22);

        cardSurface.add(cardHeader, BorderLayout.NORTH);
        cardSurface.add(itemsScroll, BorderLayout.CENTER);

        add(topBar, BorderLayout.NORTH);
        add(cardSurface, BorderLayout.CENTER);

        // Wire actions
        newListBtn.addActionListener(e -> createChecklist());
        renameListBtn.addActionListener(e -> renameChecklist());
        deleteListBtn.addActionListener(e -> deleteChecklist());
        addItemBtn.addActionListener(e -> addOrEditItem(null));
        importMdBtn.addActionListener(e -> importMarkdownDialog());
        exportMdBtn.addActionListener(e -> showExportMenu());
        resetAllBtn.addActionListener(e -> resetAllItems());

        loadState();
        applyTheme();
    }

    Checklist currentList() {
        if (checklists.isEmpty()) {
            checklists.add(defaultTemplate());
            activeIndex = 0;
        }
        if (activeIndex < 0 || activeIndex >= checklists.size()) activeIndex = 0;
        return checklists.get(activeIndex);
    }

    private static Checklist defaultTemplate() {
        Checklist c = new Checklist("埋点与回归测试清单");
        c.items.add(new Item(
            "PDF 阅读页埋点",
            "PDF 阅读页停留约 20s 后返回",
            "检索 ScannerPdfReadingActivity：确认有 1 条 eventType:1 和 1 条 eventType:2，退出 eventValue 接近 20000",
            "ScannerPdfReadingActivity"
        ));
        c.items.add(new Item(
            "PDF 阅读页埋点",
            "PDF 阅读页切后台再返回",
            "确认恢复前台后重新计时，后台停留时长不计入阅读时长",
            "ScannerPdfReadingActivity"
        ));
        c.items.add(new Item(
            "继承变更页面与 UI 适配",
            "TXT 阅读、图片预览、扫描、工具页埋点验证",
            "扫描/工具箱/实验首页可走 Debug 路由；普通首页及 Tools Tab 核对日志类名为 ScannerHomeActivity",
            "ScannerHomeActivity"
        ));
        c.items.add(new Item(
            "继承变更页面与 UI 适配",
            "检查 UI 遮挡与反色（状态栏 / 导航栏 / 键盘）",
            "重点看：PDF 搜索键盘弹出、TXT 夜间模式、扫描页状态栏与导航栏",
            ""
        ));
        c.items.add(new Item(
            "冷启动入口",
            "桌面冷启动验收 UF_PortalInfo",
            "检索 eventType:0#eventName:UF_PortalInfo，核对 portal、times、launch_duration 字段是否正常上报",
            "UF_PortalInfo"
        ));
        c.items.add(new Item(
            "转长图与图片回归",
            "回归转长图及图片相关问题",
            "按群里反馈场景复测：生成清晰度、拼接/裁切完整性、保存及预览是否正常",
            ""
        ));
        return c;
    }

    private void syncCombo() {
        syncingCombo = true;
        try {
            listBox.removeAllItems();
            for (Checklist c : checklists) listBox.addItem(c.name);
            if (!checklists.isEmpty()) listBox.setSelectedIndex(activeIndex);
            deleteListBtn.setEnabled(checklists.size() > 1);
        } finally {
            syncingCombo = false;
        }
    }

    void rebuildContent() {
        syncCombo();
        rebuildPills();
        rebuildItems();
    }

    private void rebuildPills() {
        pillsRow.removeAll();
        Checklist list = currentList();
        List<String> categories = new ArrayList<>();
        for (Item it : list.items) {
            if (!categories.contains(it.category)) categories.add(it.category);
        }
        if (!"ALL".equals(activeCategory) && !categories.contains(activeCategory)) {
            activeCategory = "ALL";
        }
        pillsRow.add(categoryPill("ALL", "All (" + list.items.size() + ")"));
        for (String cat : categories) {
            pillsRow.add(categoryPill(cat, cat));
        }
        pillsRow.revalidate();
        pillsRow.repaint();
    }

    private JToggleButton categoryPill(String catId, String label) {
        JToggleButton pill = new JToggleButton(label);
        pill.setName("checklist-pill-" + ("ALL".equals(catId) ? "all" : Integer.toHexString(catId.hashCode())));
        pill.setSelected(catId.equals(activeCategory));
        pill.setFocusable(false);
        pill.setFont(new Font("Microsoft YaHei UI", pill.isSelected() ? Font.BOLD : Font.PLAIN, 12));
        pill.setMargin(new Insets(5, 14, 5, 14));
        AppTheme.Spec theme = AppTheme.current();
        String bg = AppTheme.hex(theme.dark ? theme.inputBg : Color.WHITE);
        String fg = AppTheme.hex(theme.muted);
        String border = AppTheme.hex(theme.border);
        String selBg = AppTheme.hex(theme.accent);
        String selFg = "#FFFFFF";
        pill.putClientProperty("FlatLaf.style", "arc: 999; background: " + bg + "; foreground: " + fg
            + "; borderColor: " + border + "; selectedBackground: " + selBg + "; selectedForeground: " + selFg);
        pill.addActionListener(e -> {
            activeCategory = catId;
            rebuildPills();
            rebuildItems();
        });
        return pill;
    }

    private void rebuildItems() {
        itemsContainer.removeAll();
        Checklist list = currentList();
        int doneCount = 0;
        for (Item it : list.items) if (it.done) doneCount++;
        int total = list.items.size();
        int pct = total == 0 ? 0 : (int) Math.round(doneCount * 100.0 / total);
        progressLabel.setText("已完成 " + doneCount + " / " + total + " (" + pct + "%)");
        progressBar.setValue(pct);

        Map<String, List<Item>> grouped = new LinkedHashMap<>();
        for (Item it : list.items) {
            if (!"ALL".equals(activeCategory) && !it.category.equals(activeCategory)) continue;
            if (onlyPending && it.done) continue;
            if (!searchKeyword.isEmpty()) {
                String hay = (it.category + "\n" + it.title + "\n" + it.description + "\n" + it.query + "\n" + it.note).toLowerCase(Locale.ROOT);
                if (!hay.contains(searchKeyword)) continue;
            }
            grouped.computeIfAbsent(it.category, k -> new ArrayList<>()).add(it);
        }

        if (grouped.isEmpty()) {
            JLabel empty = new JLabel(list.items.isEmpty()
                ? "当前清单暂无检查项，点击上方「+ 添加检查项」或「导入 MD」开始。"
                : "没有符合当前筛选条件的检查项（可检查搜索框或「仅未完成」筛选）。");
            empty.setForeground(Desktop.MUTED);
            empty.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
            empty.setBorder(new EmptyBorder(24, 12, 24, 12));
            empty.setAlignmentX(LEFT_ALIGNMENT);
            itemsContainer.add(empty);
        } else {
            boolean firstGroup = true;
            for (Map.Entry<String, List<Item>> entry : grouped.entrySet()) {
                if (!firstGroup) {
                    JSeparator sep = new JSeparator();
                    sep.setAlignmentX(LEFT_ALIGNMENT);
                    sep.setForeground(Desktop.BORDER);
                    sep.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
                    itemsContainer.add(Box.createVerticalStrut(10));
                    itemsContainer.add(sep);
                    itemsContainer.add(Box.createVerticalStrut(10));
                }
                firstGroup = false;

                JLabel groupHeader = new JLabel(entry.getKey());
                groupHeader.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
                groupHeader.setForeground(Desktop.MUTED);
                groupHeader.setBorder(new EmptyBorder(4, 6, 6, 6));
                groupHeader.setAlignmentX(LEFT_ALIGNMENT);
                itemsContainer.add(groupHeader);

                for (Item item : entry.getValue()) {
                    itemsContainer.add(createItemRow(item));
                    itemsContainer.add(Box.createVerticalStrut(4));
                }
            }
        }
        itemsContainer.add(Box.createVerticalGlue());
        itemsContainer.revalidate();
        itemsContainer.repaint();
    }

    private JPanel createItemRow(Item item) {
        JPanel row = new JPanel(new BorderLayout(12, 0)) {
            @Override public Dimension getMaximumSize() {
                Dimension pref = getPreferredSize();
                return new Dimension(Integer.MAX_VALUE, Math.max(48, pref.height));
            }
        };
        row.setName("checklist-item-" + item.id);
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.setOpaque(true);
        AppTheme.Spec theme = AppTheme.current();
        Color normalBg = theme.panel;
        Color hoverBg = theme.rowHighlight;
        row.setBackground(normalBg);
        row.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Left circular check toggle
        JButton checkBtn = new JButton() {
            @Override protected void paintComponent(Graphics raw) {
                Graphics2D g = (Graphics2D) raw.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int s = 18;
                int x = (getWidth() - s) / 2;
                int y = (getHeight() - s) / 2;
                if (item.done) {
                    Color green = theme.dark ? new Color(0x34D399) : new Color(0x10B981);
                    g.setColor(green);
                    g.fillOval(x, y, s, s);
                    g.setColor(theme.dark ? new Color(0x0B1310) : Color.WHITE);
                    g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.drawPolyline(new int[]{x + 4, x + 8, x + 14}, new int[]{y + 9, y + 13, y + 6}, 3);
                } else {
                    g.setColor(Desktop.MUTED);
                    g.setStroke(new BasicStroke(1.5f));
                    g.drawOval(x, y, s, s);
                }
                g.dispose();
            }
        };
        checkBtn.setName("checklist-toggle-" + item.id);
        checkBtn.setPreferredSize(new Dimension(28, 28));
        checkBtn.setContentAreaFilled(false);
        checkBtn.setBorderPainted(false);
        checkBtn.setFocusPainted(false);
        checkBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        checkBtn.setToolTipText(item.done ? "点击取消完成" : "点击标记为已验收");
        checkBtn.addActionListener(e -> toggleItem(item));

        JPanel checkWrap = new JPanel(new BorderLayout());
        checkWrap.setOpaque(false);
        checkWrap.add(checkBtn, BorderLayout.NORTH);

        // Center text stack
        JPanel textCol = new JPanel();
        textCol.setLayout(new BoxLayout(textCol, BoxLayout.Y_AXIS));
        textCol.setOpaque(false);

        JLabel titleLbl = new JLabel(item.title);
        titleLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 14));
        titleLbl.setForeground(item.done ? Desktop.MUTED : Desktop.TEXT);
        titleLbl.setAlignmentX(LEFT_ALIGNMENT);
        textCol.add(titleLbl);

        if (!item.description.isEmpty()) {
            JTextArea descLbl = new JTextArea(item.description);
            descLbl.setEditable(false);
            descLbl.setFocusable(false);
            descLbl.setOpaque(false);
            descLbl.setBorder(null);
            descLbl.setLineWrap(true);
            descLbl.setWrapStyleWord(true);
            descLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            descLbl.setForeground(Desktop.MUTED);
            descLbl.setAlignmentX(LEFT_ALIGNMENT);
            textCol.add(Box.createVerticalStrut(3));
            textCol.add(descLbl);
        }

        if (!item.note.isEmpty() || !item.updatedAt.isEmpty()) {
            String meta = (item.updatedAt.isEmpty() ? "" : "验收时间：" + item.updatedAt)
                + (!item.updatedAt.isEmpty() && !item.note.isEmpty() ? "  ·  " : "")
                + (item.note.isEmpty() ? "" : "备注：" + item.note);
            JLabel noteLbl = new JLabel(meta);
            noteLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            noteLbl.setForeground(item.done ? (theme.dark ? new Color(0x34D399) : new Color(0x059669)) : Desktop.BLUE);
            noteLbl.setBorder(new EmptyBorder(3, 0, 0, 0));
            noteLbl.setAlignmentX(LEFT_ALIGNMENT);
            textCol.add(noteLbl);
        }

        // Right inline actions
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.setOpaque(false);
        String ghostBtnStyle = theme.dark
            ? "arc: 7; background: " + AppTheme.hex(theme.panel) + "; foreground: " + AppTheme.hex(theme.muted) + "; borderColor: " + AppTheme.hex(theme.border) + "; hoverBackground: " + AppTheme.hex(theme.rowHighlight)
            : "arc: 7; background: #FFFFFF; foreground: #475569; borderColor: #E2E8F0; hoverBackground: #F1F5F9";
        String jumpBtnStyle = theme.dark
            ? "arc: 7; background: " + AppTheme.hex(AppTheme.blend(theme.panel, theme.accent, 0.2f)) + "; foreground: " + AppTheme.hex(theme.accent) + "; borderWidth: 0"
            : "arc: 7; background: #EFF6FF; foreground: #2563EB; borderColor: #DBEAFE; hoverBackground: #DBEAFE";
        String delBtnStyle = theme.dark
            ? "arc: 7; background: " + AppTheme.hex(theme.panel) + "; foreground: " + AppTheme.hex(theme.red) + "; borderColor: " + AppTheme.hex(theme.border)
            : "arc: 7; background: #FFFFFF; foreground: #DC2626; borderColor: #FEE2E2; hoverBackground: #FEF2F2";
        if (!item.query.isEmpty()) {
            JButton jumpBtn = new JButton("检索日志");
            jumpBtn.setName("checklist-jump-" + item.id);
            jumpBtn.setFocusable(false);
            jumpBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            jumpBtn.setMargin(new Insets(4, 10, 4, 10));
            jumpBtn.putClientProperty("FlatLaf.style", jumpBtnStyle);
            jumpBtn.setToolTipText("跳转实时日志并筛选：" + item.query);
            jumpBtn.addActionListener(e -> jumpToLogQuery(item.query));
            actions.add(jumpBtn);
        }
        JButton editBtn = new JButton("编辑");
        editBtn.setFocusable(false);
        editBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        editBtn.setMargin(new Insets(4, 10, 4, 10));
        editBtn.putClientProperty("FlatLaf.style", ghostBtnStyle);
        editBtn.addActionListener(e -> addOrEditItem(item));

        JButton delBtn = new JButton("删除");
        delBtn.setFocusable(false);
        delBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        delBtn.setMargin(new Insets(4, 10, 4, 10));
        delBtn.putClientProperty("FlatLaf.style", delBtnStyle);
        delBtn.addActionListener(e -> {
            currentList().items.remove(item);
            rebuildContent();
            saveState();
        });
        actions.add(editBtn);
        actions.add(delBtn);

        row.add(checkWrap, BorderLayout.WEST);
        row.add(textCol, BorderLayout.CENTER);
        row.add(actions, BorderLayout.EAST);

        MouseAdapter hoverListener = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { row.setBackground(hoverBg); }
            @Override public void mouseExited(MouseEvent e) { row.setBackground(normalBg); }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 1 && e.getSource() == textCol) toggleItem(item);
            }
        };
        row.addMouseListener(hoverListener);
        textCol.addMouseListener(hoverListener);
        return row;
    }

    private void toggleItem(Item item) {
        item.done = !item.done;
        item.updatedAt = item.done ? new SimpleDateFormat("MM-dd HH:mm").format(new Date()) : "";
        if (owner != null && owner.workspace != null) {
            owner.workspace.toolActivity.add("checklist", item.done ? "完成检查项" : "取消完成", item.title);
        }
        rebuildItems();
        saveState();
    }

    private void jumpToLogQuery(String query) {
        if (owner == null || owner.workspace == null) return;
        owner.workspace.showLogs();
        if (owner.active != null) {
            owner.active.queryText.setText(query);
            owner.active.filter();
            owner.active.queryText.requestFocusInWindow();
        }
    }

    private void createChecklist() {
        String name = JOptionPane.showInputDialog(this, "请输入新清单名称：", "新建测试清单", JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.trim().isEmpty()) return;
        Checklist c = new Checklist(name.trim());
        checklists.add(c);
        activeIndex = checklists.size() - 1;
        activeCategory = "ALL";
        rebuildContent();
        saveState();
    }

    private void renameChecklist() {
        Checklist c = currentList();
        String name = (String) JOptionPane.showInputDialog(this, "修改清单名称：", "重命名清单", JOptionPane.PLAIN_MESSAGE, null, null, c.name);
        if (name == null || name.trim().isEmpty()) return;
        c.name = name.trim();
        rebuildContent();
        saveState();
    }

    private void deleteChecklist() {
        if (checklists.size() <= 1) return;
        Checklist c = currentList();
        if (JOptionPane.showConfirmDialog(this, "确定删除清单「" + c.name + "」？", "删除清单", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        checklists.remove(activeIndex);
        activeIndex = Math.max(0, activeIndex - 1);
        activeCategory = "ALL";
        rebuildContent();
        saveState();
    }

    private void resetAllItems() {
        Checklist c = currentList();
        if (c.items.isEmpty()) return;
        for (Item it : c.items) {
            it.done = false;
            it.updatedAt = "";
        }
        rebuildItems();
        saveState();
    }

    Item commitItem(Item existing, String category, String title, String description, String query, String note) {
        String cleanTitle = title == null ? "" : title.trim();
        String cleanDesc = description == null ? "" : description.trim();
        if (cleanTitle.isEmpty()) return null;
        String cleanCat = (category == null || category.trim().isEmpty()) ? "常规验收" : category.trim();
        String cleanQuery = query == null ? "" : query.trim();
        String cleanNote = note == null ? "" : note.trim();

        Item target;
        if (existing == null) {
            target = new Item(cleanCat, cleanTitle, cleanDesc, cleanQuery);
            target.note = cleanNote;
            currentList().items.add(target);
        } else {
            existing.category = cleanCat;
            existing.title = cleanTitle;
            existing.description = cleanDesc;
            existing.query = cleanQuery;
            existing.note = cleanNote;
            target = existing;
        }

        // Ensure the newly added/edited item is immediately visible (never hidden by stale category/search filter)
        if (!"ALL".equals(activeCategory) && !target.category.equals(activeCategory)) {
            activeCategory = "ALL";
        }
        if (!searchKeyword.isEmpty()) {
            String hay = (target.category + "\n" + target.title + "\n" + target.description + "\n" + target.query + "\n" + target.note).toLowerCase(Locale.ROOT);
            if (!hay.contains(searchKeyword)) {
                searchField.setText("");
                searchKeyword = "";
            }
        }
        if (onlyPending && target.done) {
            onlyPending = false;
            onlyPendingBtn.setSelected(false);
        }

        rebuildContent();
        saveState();
        if (existing == null) {
            SwingUtilities.invokeLater(() -> {
                JScrollBar sb = itemsScroll.getVerticalScrollBar();
                if (sb != null) sb.setValue(sb.getMaximum());
            });
        }
        return target;
    }

    private void addOrEditItem(Item existing) {
        Window win = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(win, existing == null ? "添加检查项" : "编辑检查项", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        // Existing categories for quick selection
        LinkedHashSet<String> catSet = new LinkedHashSet<>();
        for (Item it : currentList().items) catSet.add(it.category);
        if (catSet.isEmpty()) catSet.add("常规验收");
        JComboBox<String> catBox = new JComboBox<>(catSet.toArray(new String[0]));
        catBox.setEditable(true);
        catBox.setSelectedItem(existing != null ? existing.category : ("ALL".equals(activeCategory) ? catSet.iterator().next() : activeCategory));

        JTextField titleField = new JTextField(existing != null ? existing.title : "", 26);
        titleField.putClientProperty("JTextField.placeholderText", "必填，例如：冷启动埋点 UF_PortalInfo 校验");
        JTextArea descArea = new JTextArea(existing != null ? existing.description : "", 3, 26);
        descArea.setLineWrap(true);
        descArea.setWrapStyleWord(true);
        JTextField queryField = new JTextField(existing != null ? existing.query : "", 26);
        queryField.putClientProperty("JTextField.placeholderText", "可选，点击「检索日志」时自动填入筛选栏");
        JTextField noteField = new JTextField(existing != null ? existing.note : "", 26);
        noteField.putClientProperty("JTextField.placeholderText", "可选，记录测试结论或问题单号");

        JLabel errorLabel = new JLabel(" ");
        errorLabel.setForeground(Desktop.RED);
        errorLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new EmptyBorder(14, 16, 8, 16));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 6, 5, 6);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;

        String[] labels = {"检查项标题 *：", "分组名称：", "验收说明：", "联动日志检索：", "备注结果："};
        JComponent[] fields = {titleField, catBox, new JScrollPane(descArea), queryField, noteField};
        for (int i = 0; i < labels.length; i++) {
            c.gridx = 0; c.gridy = i; c.weightx = 0; c.fill = GridBagConstraints.NONE;
            JLabel lbl = new JLabel(labels[i]);
            if (i == 0) lbl.setFont(lbl.getFont().deriveFont(Font.BOLD));
            form.add(lbl, c);
            c.gridx = 1; c.weightx = 1.0; c.fill = i == 2 ? GridBagConstraints.BOTH : GridBagConstraints.HORIZONTAL;
            c.weighty = i == 2 ? 1.0 : 0;
            form.add(fields[i], c);
        }
        c.gridx = 0; c.gridy = labels.length; c.gridwidth = 2; c.weightx = 1.0; c.weighty = 0; c.fill = GridBagConstraints.HORIZONTAL;
        form.add(errorLabel, c);

        JButton okBtn = new JButton(existing == null ? "添加" : "保存");
        JButton addMoreBtn = new JButton("保存并继续添加");
        JButton cancelBtn = new JButton("取消");
        okBtn.putClientProperty("FlatLaf.style", "arc: 8; background: " + AppTheme.hex(AppTheme.current().accent) + "; foreground: #FFFFFF; borderWidth: 0");

        java.util.function.BooleanSupplier submit = () -> {
            String title = titleField.getText().trim();
            String desc = descArea.getText().trim();
            if (title.isEmpty()) {
                if (!desc.isEmpty()) {
                    // Use first line of description if user typed into description instead of title
                    String firstLine = desc.split("\\r?\\n", 2)[0].trim();
                    title = firstLine.length() > 60 ? firstLine.substring(0, 60) + "…" : firstLine;
                } else {
                    errorLabel.setText("请先填写「检查项标题」后再保存");
                    titleField.requestFocusInWindow();
                    return false;
                }
            }
            String cat = Objects.toString(catBox.getEditor().getItem(), "常规验收");
            Item saved = commitItem(existing, cat, title, desc, queryField.getText(), noteField.getText());
            if (saved == null) {
                errorLabel.setText("请先填写「检查项标题」后再保存");
                titleField.requestFocusInWindow();
                return false;
            }
            if (owner != null) owner.globalMessage((existing == null ? "已添加检查项：" : "已更新检查项：") + saved.title);
            return true;
        };

        okBtn.addActionListener(e -> {
            if (submit.getAsBoolean()) dialog.dispose();
        });
        addMoreBtn.addActionListener(e -> {
            if (submit.getAsBoolean()) {
                titleField.setText("");
                descArea.setText("");
                queryField.setText("");
                noteField.setText("");
                errorLabel.setForeground(new Color(0x15, 0x80, 0x3D));
                errorLabel.setText("✓ 已添加，可继续录入下一条检查项");
                titleField.requestFocusInWindow();
            }
        });
        cancelBtn.addActionListener(e -> dialog.dispose());
        titleField.addActionListener(e -> okBtn.doClick());
        Desktop.changed(titleField, () -> {
            if (!titleField.getText().trim().isEmpty()) {
                errorLabel.setForeground(Desktop.RED);
                errorLabel.setText(" ");
            }
        });

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
        btnRow.setBorder(new EmptyBorder(0, 12, 6, 12));
        btnRow.add(cancelBtn);
        if (existing == null) btnRow.add(addMoreBtn);
        btnRow.add(okBtn);

        JPanel content = new JPanel(new BorderLayout());
        content.add(form, BorderLayout.CENTER);
        content.add(btnRow, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(okBtn);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(520, 320));
        dialog.setLocationRelativeTo(this);
        SwingUtilities.invokeLater(titleField::requestFocusInWindow);
        dialog.setVisible(true);
    }

    private void importMarkdownDialog() {
        JTextArea area = new JTextArea(12, 48);
        area.setLineWrap(true);
        area.setText("## 分组名称\n- [ ] 检查项标题 | 验收说明 | 检索关键词\n- 也支持普通列表或每行一条文本");
        int res = JOptionPane.showConfirmDialog(this, new JScrollPane(area), "从 Markdown / 文本批量导入检查项", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;
        int added = importMarkdown(area.getText());
        if (added > 0) {
            activeCategory = "ALL";
            if (!searchKeyword.isEmpty()) { searchField.setText(""); searchKeyword = ""; }
            rebuildContent();
            saveState();
            if (owner != null) owner.globalMessage("已导入 " + added + " 条检查项");
        } else {
            JOptionPane.showMessageDialog(this, "未识别到可导入的检查项内容，请至少输入一行非空检查项标题。", "导入提示", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    int importMarkdown(String md) {
        if (md == null || md.trim().isEmpty()) return 0;
        Checklist list = currentList();
        String currentCat = "导入检查项";
        int added = 0;
        for (String rawLine : md.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.matches("^[-*_]{3,}$")) continue;
            if (line.startsWith("#")) {
                String cat = line.replaceFirst("^#+\\s*", "").trim();
                if (!cat.isEmpty()) currentCat = cat;
            } else if (line.matches("^[-*]\\s*\\[[ xX]\\]\\s+.*")) {
                boolean done = line.matches("^[-*]\\s*\\[[xX]\\].*");
                String body = line.replaceFirst("^[-*]\\s*\\[[ xX]\\]\\s+", "").trim();
                String[] parts = body.split("\\s*\\|\\s*", 3);
                Item item = new Item(currentCat, parts[0], parts.length > 1 ? parts[1] : "", parts.length > 2 ? parts[2] : "");
                item.done = done;
                list.items.add(item);
                added++;
            } else {
                String body = line.replaceFirst("^([-*•]|\\d+[.)、])\\s*", "").trim();
                if (!body.isEmpty()) {
                    String[] parts = body.split("\\s*\\|\\s*", 3);
                    Item item = new Item(currentCat, parts[0], parts.length > 1 ? parts[1] : "", parts.length > 2 ? parts[2] : "");
                    list.items.add(item);
                    added++;
                }
            }
        }
        return added;
    }

    String exportMarkdown() {
        Checklist list = currentList();
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(list.name).append("\n\n");
        String lastCat = null;
        for (Item it : list.items) {
            if (!it.category.equals(lastCat)) {
                sb.append("## ").append(it.category).append("\n");
                lastCat = it.category;
            }
            sb.append(it.done ? "- [x] " : "- [ ] ").append(it.title);
            if (!it.description.isEmpty()) sb.append(" — ").append(it.description);
            if (!it.note.isEmpty()) sb.append(" (备注: ").append(it.note).append(")");
            sb.append("\n");
        }
        return sb.toString();
    }

    private void showExportMenu() {
        JPopupMenu menu = new JPopupMenu();
        Desktop.item(menu, "复制为 Markdown 验收报告", () -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(exportMarkdown()), null);
            if (owner != null) owner.globalMessage("已复制测试清单 Markdown 报告到剪贴板");
        });
        Desktop.item(menu, "导出为 .md 文件…", () -> {
            JFileChooser fc = new JFileChooser(StoragePaths.checklistsDir().toFile());
            fc.setSelectedFile(new java.io.File(currentList().name + ".md"));
            if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                try {
                    Files.write(fc.getSelectedFile().toPath(), exportMarkdown().getBytes(StandardCharsets.UTF_8));
                    if (owner != null) owner.globalMessage("已导出清单：" + fc.getSelectedFile().getName());
                } catch (IOException ex) {
                    JOptionPane.showMessageDialog(this, "导出失败：" + ex.getMessage());
                }
            }
        });
        menu.show(exportMdBtn, 0, exportMdBtn.getHeight());
    }

    private Path storePath() {
        return StoragePaths.checklistsDir().resolve("checklists.json");
    }

    void saveState() {
        if (owner != null && owner.qa) return;
        try {
            List<Object> lists = new ArrayList<>();
            for (Checklist c : checklists) lists.add(c.toMap());
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("version", 1);
            root.put("activeIndex", activeIndex);
            root.put("checklists", lists);
            StoragePaths.atomic(storePath(), Json.write(root).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    void loadState() {
        checklists.clear();
        Path path = storePath();
        if (owner == null || !owner.qa) {
            try {
                if (Files.isRegularFile(path)) {
                    Object parsed = Json.read(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
                    if (parsed instanceof Map) {
                        Map<?, ?> map = (Map<?, ?>) parsed;
                        if (map.get("activeIndex") instanceof Number) {
                            activeIndex = ((Number) map.get("activeIndex")).intValue();
                        }
                        if (map.get("checklists") instanceof List) {
                            for (Object obj : (List<?>) map.get("checklists")) {
                                if (obj instanceof Map) checklists.add(Checklist.fromMap((Map<?, ?>) obj));
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (checklists.isEmpty()) checklists.add(defaultTemplate());
        if (activeIndex < 0 || activeIndex >= checklists.size()) activeIndex = 0;
        rebuildContent();
    }

    void applyTheme() {
        AppTheme.Spec theme = AppTheme.current();
        setBackground(Desktop.BG);
        cardSurface.setBackground(theme.dark ? theme.panel : Color.WHITE);
        cardSurface.setBorder(BorderFactory.createLineBorder(Desktop.BORDER, 1, true));
        cardHeader.setBackground(theme.dark ? AppTheme.blend(theme.panel, theme.bg, 0.35f) : new Color(0xF8, 0xFA, 0xFC));
        cardHeader.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            new EmptyBorder(12, 18, 12, 18)));
        itemsScroll.setBorder(BorderFactory.createEmptyBorder());
        itemsScroll.setOpaque(false);
        itemsScroll.getViewport().setOpaque(false);
        progressLabel.setForeground(Desktop.TEXT);
        progressBar.setForeground(theme.accent);
        progressBar.setBackground(theme.dark ? theme.bg : new Color(0xEC, 0xF0, 0xF5));
        String topBtnStyle = theme.dark
            ? "arc: 8; background: " + AppTheme.hex(theme.panel) + "; foreground: " + AppTheme.hex(theme.text) + "; borderColor: " + AppTheme.hex(theme.border)
            : "arc: 8; background: #FFFFFF; foreground: #334155; borderColor: #DCE3EC; hoverBackground: #F4F7FB";
        for (AbstractButton b : new AbstractButton[]{newListBtn, renameListBtn, deleteListBtn, importMdBtn, exportMdBtn, resetAllBtn}) {
            b.setFocusable(false);
            b.putClientProperty("FlatLaf.style", topBtnStyle);
        }
        onlyPendingBtn.setFocusable(false);
        onlyPendingBtn.putClientProperty("FlatLaf.style", topBtnStyle
            + "; selectedBackground: " + AppTheme.hex(theme.dark ? AppTheme.blend(theme.panel, theme.accent, 0.25f) : new Color(0xEF, 0xF6, 0xFF))
            + "; selectedForeground: " + AppTheme.hex(theme.dark ? theme.accent : new Color(0x1D, 0x4E, 0xD8)));
        addItemBtn.setFocusable(false);
        addItemBtn.putClientProperty("FlatLaf.style",
            "arc: 8; background: " + AppTheme.hex(theme.accent) + "; foreground: #FFFFFF; borderWidth: 0");
        listBox.putClientProperty("FlatLaf.style",
            "arc: 8; background: " + AppTheme.hex(theme.dark ? theme.panel : Color.WHITE)
            + "; borderColor: " + AppTheme.hex(theme.dark ? theme.border : new Color(0xDC, 0xE3, 0xEC)));
        searchField.putClientProperty("FlatLaf.style",
            "arc: 8; background: " + AppTheme.hex(theme.dark ? theme.inputBg : Color.WHITE)
            + "; borderColor: " + AppTheme.hex(theme.dark ? theme.border : new Color(0xDC, 0xE3, 0xEC)));
        rebuildContent();
        revalidate();
        repaint();
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
