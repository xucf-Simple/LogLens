package com.loglens.desktop;

import javax.swing.*;
import javax.swing.tree.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.*;
import java.io.IOException;
import java.util.*;

final class ApiCollectionSidebar extends JPanel {
    private static final DataFlavor REQUEST = new DataFlavor(
        DataFlavor.javaJVMLocalObjectMimeType + ";class=java.util.Map", "LogLens request");

    private static final int ROW_HEIGHT = 32;
    private static final int ACTION_SIZE = 24;
    private static final int ACTION_INSET = 7;
    private static final Icon CREATE_REQUEST = new StudioIcon("compose");
    private static final Color DIRTY_DOT = new Color(0xAD731F);
    private final NetworkWorkspace workspace;
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    private final DefaultTreeModel model = new DefaultTreeModel(root);
    final JTree tree = new JTree(model) {
        @Override
        public boolean getScrollableTracksViewportWidth() { return true; }

        @Override public void doLayout() {
            super.doLayout();
            layoutRowAction();
        }

        @Override protected void paintComponent(Graphics graphics) {
            TreePath active = path(requestNodes.get(editorRequest));
            Rectangle bounds = active == null ? null : getPathBounds(active);
            if (bounds != null) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(LightWorkspace.NAV_SELECTION);
                g.fillRoundRect(0, bounds.y + 1, getWidth(), bounds.height - 2, 12, 12);
                g.dispose();
            }
            super.paintComponent(graphics);
        }

        @Override protected void processMouseEvent(MouseEvent event) {
            int id = event.getID();
            if (SwingUtilities.isLeftMouseButton(event) &&
                (id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED || id == MouseEvent.MOUSE_CLICKED)) {
                Group project = groupActionAt(event.getPoint());
                if (project != null) {
                    if (id == MouseEvent.MOUSE_CLICKED && event.getClickCount() == 1) newRequest(project.id);
                    event.consume();
                    return;
                }
            }
            super.processMouseEvent(event);
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            Group project = groupActionAt(e.getPoint());
            if (project != null) return project.id.isEmpty() ? "新建未分组请求" : "在此项目下新建请求";
            Map<String, Object> item = requestOf(node(rowAt(e)));
            if (item == null) return null;
            String label = property(item, "method", "GET") + " " + displayName(item);
            return item == editorRequest ? label + (editorDirty ? " · 有未保存修改" : " · 当前请求") : label;
        }
    };
    final JTextField search = new JTextField();
    private final Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
    private final Set<String> collapsed = new HashSet<>();
    private final Map<Map<String, Object>, DefaultMutableTreeNode> requestNodes = new IdentityHashMap<>();
    private final JButton rowAction = SearchSurface.button("more", "请求操作", this::runRowAction);
    private final JScrollPane scroll = new JScrollPane(tree);
    private TreePath hovered;
    private Point pointerInViewport;
    private Map<String, Object> editorRequest;
    private boolean editorDirty;

    ApiCollectionSidebar(NetworkWorkspace workspace) {
        super(new BorderLayout(0, 12));
        this.workspace = workspace;
        setName("sidebar-api-collections");
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(13, 8, 8, 8));

        JPanel header = new JPanel(new BorderLayout(0, 8));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));
        JPanel title = new JPanel(new BorderLayout());
        title.setOpaque(false);
        title.add(ToolLayout.label("请求集合", 16, true));
        JButton add = Desktop.icon("add", "新建项目或请求", () -> {});
        add.setName("api-collections-add");
        add.setFocusable(true);
        add.addActionListener(e -> addMenu(groupOf(node(tree.getSelectionPath()))).show(add, 0, add.getHeight()));
        title.add(add, BorderLayout.EAST);
        header.add(title, BorderLayout.NORTH);
        search.setName("api-collections-search");
        header.add(SearchSurface.filter(search,"搜索项目、请求或地址"));
        add(header, BorderLayout.NORTH);

        tree.setName("api-collections-tree");
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setToggleClickCount(1);
        tree.setRowHeight(ROW_HEIGHT);
        tree.setOpaque(false);
        tree.setExpandsSelectedPaths(false);
        tree.putClientProperty("JTree.lineStyle", "None");
        tree.putClientProperty("JTree.wideSelection", true);
        tree.putClientProperty("JTree.wideCellRenderer", true);
        Map<String, Object> treeStyle = new HashMap<>();
        treeStyle.put("selectionBackground", new Color(138, 168, 197, 38));
        treeStyle.put("selectionInactiveBackground", new Color(0, 0, 0, 0));
        treeStyle.put("selectionInsets", new Insets(1, 0, 1, 0));
        treeStyle.put("selectionArc", 12);
        tree.putClientProperty("FlatLaf.style", treeStyle);
        ToolTipManager.sharedInstance().registerComponent(tree);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setCellRenderer(new Renderer());
        rowAction.setName("api-collection-row-action");
        rowAction.setVisible(false);
        tree.add(rowAction);
        rowAction.addMouseListener(new MouseAdapter() {
            @Override public void mouseExited(MouseEvent e) { updatePointer(e); }
        });
        tree.addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseMoved(MouseEvent e) { updatePointer(e); }
        });
        tree.setTransferHandler(new RequestTransfer());
        tree.setDropMode(DropMode.ON_OR_INSERT);
        if (!GraphicsEnvironment.isHeadless()) tree.setDragEnabled(true);
        tree.addTreeExpansionListener(new javax.swing.event.TreeExpansionListener() {
            public void treeExpanded(javax.swing.event.TreeExpansionEvent e) { collapsed.remove(groupOf(node(e.getPath()))); updateHoveredRow(); }
            public void treeCollapsed(javax.swing.event.TreeExpansionEvent e) { collapsed.add(groupOf(node(e.getPath()))); updateHoveredRow(); }
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { updatePointer(e); }
            @Override public void mouseExited(MouseEvent e) { updatePointer(e); }
            public void mousePressed(MouseEvent e) { showMenu(e); }
            public void mouseReleased(MouseEvent e) { showMenu(e); }
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 1) {
                    open(node(rowAt(e)));
                }
            }
        });
        tree.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "open-collection-request");
        tree.getActionMap().put("open-collection-request", new AbstractAction() {
            public void actionPerformed(ActionEvent e) { open(node(tree.getSelectionPath())); }
        });
        SearchSurface.bind(tree, JComponent.WHEN_FOCUSED, "shift F10", "collection-row-menu", this::showKeyboardMenu);
        SearchSurface.bind(tree, JComponent.WHEN_FOCUSED, "CONTEXT_MENU", "collection-row-menu", this::showKeyboardMenu);
        scroll.getViewport().addChangeListener(e -> updateHoveredRow());
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(ROW_HEIGHT);
        add(scroll);

        Desktop.changed(search, this::refresh);
        refresh();
        updateEditorState(workspace.api.isDirty());
    }

    void refresh() {
        DefaultMutableTreeNode selected = node(tree.getSelectionPath());
        Map<String, Object> selectedRequest = requestOf(selected);
        String selectedProject = groupOf(selected);
        String query = search.getText().trim().toLowerCase(Locale.ROOT);
        Set<String> closed = new HashSet<>(collapsed);
        root.removeAllChildren();
        groups.clear();
        requestNodes.clear();
        workspace.collectionProjects.forEach(this::addGroup);
        addGroup("", "未分组");

        DefaultMutableTreeNode sameRequest = null;
        java.util.List<Map<String,Object>> ordered = new ArrayList<>(workspace.collections);
        ordered.sort(Comparator.comparing(item -> !workspace.favorite(item)));
        for (Map<String, Object> item : ordered) {
            String project = workspace.projectOf(item);
            DefaultMutableTreeNode folder = groups.get(project);
            String groupName = ((Group)folder.getUserObject()).label;
            String indexed = groupName + " " + displayName(item) + " " + property(item, "url", "") +
                " " + property(item, "method", "GET");
            if (!indexed.toLowerCase(Locale.ROOT).contains(query)) continue;
            DefaultMutableTreeNode child = new DefaultMutableTreeNode(item, false);
            folder.add(child);
            requestNodes.put(item, child);
            if (item == selectedRequest) sameRequest = child;
        }
        if (!query.isEmpty()) {
            for (DefaultMutableTreeNode folder : groups.values()) {
                Group group = (Group)folder.getUserObject();
                if (folder.getChildCount() == 0 && !group.label.toLowerCase(Locale.ROOT).contains(query)) {
                    root.remove(folder);
                }
            }
        }
        model.reload();
        for (DefaultMutableTreeNode folder : groups.values()) {
            if (folder.getParent() == root && (!query.isEmpty() || !closed.contains(groupOf(folder)))) {
                tree.expandPath(path(folder));
            }
        }
        collapsed.clear();
        collapsed.addAll(closed);
        if (sameRequest != null && tree.isVisible(path(sameRequest))) tree.setSelectionPath(path(sameRequest));
        else if (selected != null && selectedRequest == null) selectGroup(selectedProject, false);
        updateHoveredRow();
    }

    void updateEditorState(boolean dirty) {
        Map<String, Object> request = workspace.loadedCollection;
        boolean hasUnsavedChanges = request != null && dirty;
        if (request == editorRequest && hasUnsavedChanges == editorDirty) return;
        editorRequest = request;
        editorDirty = hasUnsavedChanges;
        tree.repaint();
    }

    private void updatePointer(MouseEvent event) {
        Point point = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), scroll.getViewport());
        pointerInViewport = scroll.getViewport().contains(point) ? point : null;
        updateHoveredRow();
    }

    private void updateHoveredRow() {
        Point position = pointerInViewport == null ? null :
            SwingUtilities.convertPoint(scroll.getViewport(), pointerInViewport, tree);
        TreePath next = position == null ? null : rowAt(position);
        hovered = requestOf(node(next)) == null ? null : next;
        tree.setCursor(position != null && groupActionAt(position) != null
            ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
        layoutRowAction();
    }

    private void layoutRowAction() {
        Rectangle row = hovered == null ? null : tree.getPathBounds(hovered);
        boolean show = row != null && row.intersects(tree.getVisibleRect());
        if (show) rowAction.setBounds(actionBounds(row));
        rowAction.setVisible(show);
    }

    private Rectangle actionBounds(Rectangle row) {
        return new Rectangle(tree.getWidth() - ACTION_SIZE - ACTION_INSET,
            row.y + (row.height - ACTION_SIZE) / 2, ACTION_SIZE, ACTION_SIZE);
    }

    private Group groupActionAt(Point point) {
        TreePath path = rowAt(point);
        DefaultMutableTreeNode target = node(path);
        if (target == null || !(target.getUserObject() instanceof Group)) return null;
        return actionBounds(tree.getPathBounds(path)).contains(point) ? (Group) target.getUserObject() : null;
    }

    private void runRowAction() {
        Map<String, Object> request = requestOf(node(hovered));
        if (request != null) requestMenu(request).show(rowAction, 0, rowAction.getHeight());
    }

    private void showKeyboardMenu() {
        TreePath selected = tree.getSelectionPath();
        if (selected == null) return;
        Rectangle bounds = tree.getPathBounds(selected);
        if (bounds != null) menuFor(node(selected)).show(tree, tree.getWidth() - ACTION_SIZE - ACTION_INSET,
            bounds.y + bounds.height);
    }

    private void addGroup(String id, String label) {
        DefaultMutableTreeNode folder = new DefaultMutableTreeNode(new Group(id, label));
        groups.put(id, folder);
        root.add(folder);
    }

    private void selectGroup(String project, boolean scroll) {
        DefaultMutableTreeNode folder = groups.get(project);
        if (folder == null || folder.getParent() != root) return;
        TreePath selection = path(folder);
        tree.setSelectionPath(selection);
        if (scroll) tree.scrollPathToVisible(selection);
    }

    private void createProject() {
        String title = JOptionPane.showInputDialog(this, "项目名称", "新建请求项目", JOptionPane.PLAIN_MESSAGE);
        if (title == null) return;
        try {
            String project = workspace.createCollectionProject(title);
            search.setText("");
            selectGroup(project, true);
        } catch (IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "新建请求项目", JOptionPane.WARNING_MESSAGE);
        }
    }

    void newRequest(String project) {
        if (!workspace.newRequest(project)) return;
        selectGroup(project, false);
        workspace.message(project.isEmpty() ? "新请求 · 未分组" : "新请求 · " + workspace.collectionProjects.get(project));
        workspace.requestName.requestFocusInWindow();
        workspace.requestName.selectAll();
    }

    private void open(DefaultMutableTreeNode selected) {
        Map<String, Object> request = requestOf(selected);
        if (request != null && !workspace.openCollectionRequest(request, this)) {
            tree.clearSelection();
        }
    }

    private JPopupMenu addMenu(String project) {
        JPopupMenu menu = new JPopupMenu();
        Desktop.item(menu, "新建项目…", this::createProject);
        Desktop.item(menu, project.isEmpty() ? "新建请求" : "在此项目下新建请求", () -> newRequest(project));
        return menu;
    }

    private TreePath rowAt(MouseEvent e) {
        return rowAt(e.getPoint());
    }

    private TreePath rowAt(Point point) {
        TreePath row = tree.getClosestPathForLocation(point.x, point.y);
        Rectangle bounds = row == null ? null : tree.getPathBounds(row);
        return bounds != null && point.y >= bounds.y && point.y < bounds.y + bounds.height ? row : null;
    }

    private void showMenu(MouseEvent e) {
        if (!e.isPopupTrigger()) return;
        TreePath selection = rowAt(e);
        tree.setSelectionPath(selection);
        menuFor(node(selection)).show(tree, e.getX(), e.getY());
    }

    private JPopupMenu menuFor(DefaultMutableTreeNode selected) {
        Map<String, Object> request = requestOf(selected);
        return request == null ? addMenu(groupOf(selected)) : requestMenu(request);
    }

    JPopupMenu requestMenu(Map<String, Object> request) {
        LogActionMenu menu = new LogActionMenu();
        menu.action(requestAction("重命名", () -> renameRequest(request)), "compose");

        JMenu copy = new JMenu("复制");
        copy.add(requestAction("复制深度链接", () -> copyValue(workspace.collectionLink(request), "已复制请求链接")));
        copy.add(requestAction("复制为 Markdown", () -> {
            workspace.requireSavedRequest(request);
            copyValue(requestMarkdown(request), "已复制请求 Markdown");
        }));
        copy.add(requestAction("复制为 cURL", () -> {
            workspace.requireSavedRequest(request);
            copyValue(CurlHarExport.fromDraft(ApiCollections.request(request)), "已复制请求 cURL");
        }));
        copy.add(requestAction("复制工作目录", () -> copyValue(StoragePaths.network().toString(), "已复制集合的本地数据目录")));
        menu.action(copy, "copy");
        menu.action(requestAction("复制为新请求", () -> workspace.copyCollectionRequest(request)), "copy");
        menu.action(requestAction(workspace.favorite(request) ? "取消收藏" : "收藏请求",
            () -> workspace.toggleFavorite(request)), workspace.favorite(request) ? "star-filled" : "star");

        JMenu move = new JMenu("移动到");
        String project = workspace.projectOf(request);
        for (DefaultMutableTreeNode folder : groups.values()) {
            Group group = (Group)folder.getUserObject();
            if (project.equals(group.id)) continue;
            move.add(requestAction(group.label, () -> workspace.moveCollectionRequest(request, group.id, null)));
        }
        if (move.getItemCount() > 0) menu.action(move, "folder");

        menu.divider();
        JMenuItem delete = requestAction("永久删除", () -> confirmDelete(request));
        delete.setForeground(Desktop.RED);
        menu.action(delete, "clear");
        return menu;
    }

    private void renameRequest(Map<String, Object> request) throws Exception {
        String title = (String)JOptionPane.showInputDialog(this, "请求名称", "重命名请求",
            JOptionPane.PLAIN_MESSAGE, null, null, displayName(request));
        if (title != null) workspace.renameCollectionRequest(request, title);
    }

    private void confirmDelete(Map<String, Object> request) throws Exception {
        Object[] choices = {"取消", "永久删除"};
        ApiRequestTabs.Tab tab = workspace.api.openTabs.find(request);
        boolean dirty = tab != null && (tab == workspace.api.openTabs.active ? workspace.api.isDirty() : tab.dirty);
        String message = "从集合永久删除「" + displayName(request) + "」？此操作无法撤销。";
        if (dirty) message += "\n该请求当前未保存的修改也会被丢弃。";
        JTextArea warning = new JTextArea(message, 3, 32);
        warning.setEditable(false);
        warning.setOpaque(false);
        warning.setFont(UIManager.getFont("Label.font"));
        warning.setLineWrap(true);
        warning.setWrapStyleWord(true);
        int selected = JOptionPane.showOptionDialog(this, new JScrollPane(warning), "永久删除请求",
            JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, choices, choices[0]);
        if (selected == 1) workspace.deleteCollectionRequest(request);
    }

    private interface RequestAction { void run() throws Exception; }

    private JMenuItem requestAction(String label, RequestAction action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> {
            try { action.run(); }
            catch (Exception failure) {
                JOptionPane.showMessageDialog(this, failure.getMessage(), label, JOptionPane.WARNING_MESSAGE);
            }
        });
        return item;
    }

    private void copyValue(String value, String message) {
        NetworkWorkspace.copy(value);
        workspace.owner.workspace.toolActivity.add("api",message,"完成");
        workspace.message(message);
    }

    static String requestMarkdown(Map<String, Object> item) {
        Map<String, Object> request = NetworkState.safeDraft(ApiCollections.request(item));
        StringBuilder text = new StringBuilder("# ").append(displayName(item).replaceAll("[\\r\\n]+", " ")).append("\n\n");
        String address = Objects.toString(request.get("method"), "GET") + " " + Objects.toString(request.get("url"), "");
        appendMarkdownBlock(text, address);
        String headers = NetworkWorkspace.headerText(request.get("headers"));
        if (!headers.trim().isEmpty()) {
            text.append("\n## 请求头\n\n");
            appendMarkdownBlock(text, headers);
        }
        String body = Objects.toString(request.get("body"), "");
        if (!body.trim().isEmpty()) {
            text.append("\n## 请求体\n\n");
            appendMarkdownBlock(text, body);
        }
        return text.toString();
    }

    private static void appendMarkdownBlock(StringBuilder text, String value) {
        int longest = 2, run = 0;
        for (int i = 0; i < value.length(); i++) {
            run = value.charAt(i) == '`' ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        char[] marks = new char[longest + 1];
        Arrays.fill(marks, '`');
        String fence = new String(marks);
        text.append(fence).append('\n').append(value).append('\n').append(fence).append('\n');
    }

    private String groupOf(DefaultMutableTreeNode n) {
        if (n != null && n.getUserObject() instanceof Group) return ((Group)n.getUserObject()).id;
        Map<String, Object> request = requestOf(n);
        return request == null ? "" : workspace.projectOf(request);
    }

    private static DefaultMutableTreeNode node(TreePath path) {
        return path == null ? null : (DefaultMutableTreeNode)path.getLastPathComponent();
    }

    private static TreePath path(DefaultMutableTreeNode node) {
        return node == null ? null : new TreePath(node.getPath());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requestOf(DefaultMutableTreeNode node) {
        return node != null && node.getUserObject() instanceof Map ? (Map<String, Object>)node.getUserObject() : null;
    }

    private static String property(Map<String, Object> item, String key, String fallback) {
        Object request = item.get("request");
        return Objects.toString(request instanceof Map ? ((Map<?, ?>)request).get(key) : item.get(key), fallback);
    }

    private static String displayName(Map<String, Object> item) {
        return Objects.toString(item.get("name"), "请求");
    }

    private static final class Group {
        final String id, label;
        Group(String id, String label) { this.id = id; this.label = label; }
    }

    private final class Renderer extends JPanel implements TreeCellRenderer {
        private final Icon folder = new StudioIcon("folder");
        private final Icon openFolder = new StudioIcon("open");
        private final Icon pinned = new StudioIcon("star-filled",new Color(0xAD731F));
        private final JLabel name = new JLabel();
        private final JLabel method = new JLabel();
        private boolean unsaved;
        private boolean projectRow;

        Renderer() {
            super(new BorderLayout(8, 0));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(0, 4, 0, ACTION_SIZE + ACTION_INSET + 6));
            name.putClientProperty("html.disable", true);
            name.setIconTextGap(7);
            method.putClientProperty("html.disable", true);
            method.setHorizontalAlignment(SwingConstants.LEFT);
            method.setPreferredSize(new Dimension(42, ROW_HEIGHT));
            add(method, BorderLayout.WEST);
            add(name, BorderLayout.CENTER);
        }

        @Override
        protected void paintChildren(Graphics graphics) {
            // A renderer is painted offscreen and may not have a displayable peer.
            doLayout();
            super.paintChildren(graphics);
            if (projectRow) CREATE_REQUEST.paintIcon(this, graphics,
                getWidth() - ACTION_INSET - (ACTION_SIZE + CREATE_REQUEST.getIconWidth()) / 2,
                (getHeight() - CREATE_REQUEST.getIconHeight()) / 2);
            if (unsaved) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(DIRTY_DOT);
                g.fillOval(getWidth() - ACTION_SIZE - ACTION_INSET - 6, (getHeight() - 6) / 2, 6, 6);
                g.dispose();
            }
        }

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                       boolean leaf, int row, boolean focus) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode)value;
            Object entry = node.getUserObject();
            boolean group = entry instanceof Group;
            projectRow = group;
            Map<String, Object> item = requestOf(node);
            name.setText(group ? ((Group)entry).label : item == null ? "" : displayName(item));
            name.setIcon(group ? expanded ? openFolder : folder : item != null && workspace.favorite(item) ? pinned : null);
            boolean active = item != null && item == editorRequest;
            unsaved = active && editorDirty;
            name.setFont(tree.getFont().deriveFont(group || active ? Font.BOLD : Font.PLAIN, 12.5f));
            name.setForeground(Desktop.TEXT);
            String m = item == null ? "" : property(item, "method", "GET").toUpperCase(Locale.ROOT);
            method.setFont(tree.getFont().deriveFont(Font.BOLD, 9.5f));
            method.setForeground(ApiJsonEditor.methodColor(m));
            method.setText(m.length() > 4 ? m.substring(0, 3) : m);
            method.setVisible(item != null);
            getAccessibleContext().setAccessibleName(name.getText() + (unsaved ? " · 有未保存修改" : active ? " · 当前请求" : ""));
            return this;
        }
    }

    private final class RequestTransfer extends TransferHandler {
        public int getSourceActions(JComponent c) { return MOVE; }

        protected Transferable createTransferable(JComponent c) {
            Map<String, Object> item = requestOf(node(tree.getSelectionPath()));
            if (item == null) return null;
            return new Transferable() {
                public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[]{REQUEST}; }
                public boolean isDataFlavorSupported(DataFlavor flavor) { return REQUEST.equals(flavor); }
                public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                    if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
                    return item;
                }
            };
        }

        public boolean canImport(TransferSupport support) {
            if (!support.isDrop() || !support.isDataFlavorSupported(REQUEST)) return false;
            JTree.DropLocation drop = (JTree.DropLocation)support.getDropLocation();
            DefaultMutableTreeNode target = node(drop.getPath());
            return target != null && target != root;
        }

        @SuppressWarnings("unchecked")
        public boolean importData(TransferSupport support) {
            if (!canImport(support)) return false;
            JTree.DropLocation drop = (JTree.DropLocation)support.getDropLocation();
            DefaultMutableTreeNode target = node(drop.getPath());
            int position = drop.getChildIndex();
            Map<String, Object> before = requestOf(target);
            if (position >= 0 && position < target.getChildCount()) {
                before = requestOf((DefaultMutableTreeNode)target.getChildAt(position));
            }
            try {
                Map<String, Object> item = (Map<String, Object>)support.getTransferable().getTransferData(REQUEST);
                return workspace.moveCollectionRequest(item, groupOf(target), before);
            } catch (UnsupportedFlavorException | IOException e) {
                return false;
            }
        }
    }
}
