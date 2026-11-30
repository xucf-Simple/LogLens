package com.loglens.desktop;

import com.jediterm.terminal.TerminalColor;
import com.jediterm.terminal.SubstringFinder;
import com.jediterm.terminal.ui.JediTermSearchComponent;
import com.jediterm.terminal.ui.JediTermSearchComponentListener;
import com.jediterm.terminal.ui.JediTermWidget;
import com.jediterm.terminal.ui.TerminalActionPresentation;
import com.jediterm.terminal.ui.settings.DefaultSettingsProvider;
import com.loglens.core.Json;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

final class TerminalWorkspace extends JPanel {
    private static final class TerminalFind extends SearchSurface implements JediTermSearchComponent {
        private final JTextField input = new JTextField(22);
        private final JLabel count = new JLabel(" ");
        private final JCheckBox matchCase = new JCheckBox("区分大小写");
        private final List<JediTermSearchComponentListener> listeners = new ArrayList<>();
        private final JButton previous = button("previous","上一个匹配 · Shift+Enter",this::previous);
        private final JButton next = button("next","下一个匹配 · Enter",this::next);

        TerminalFind() {
            setName("terminal-find");
            styleInput(input,"查找终端输出");
            count.setForeground(Desktop.MUTED);
            matchCase.setOpaque(false);matchCase.setFont(matchCase.getFont().deriveFont(11f));
            add(queryRow(input,button("close","关闭查找 · Esc",()->
                listeners.forEach(JediTermSearchComponentListener::hideSearchComponent))));
            add(commands(count,previous,next,matchCase),BorderLayout.SOUTH);
            Desktop.changed(input,this::updateSearch);
            matchCase.addActionListener(event->updateSearch());
            bind(input,WHEN_FOCUSED,"F3","next-match",this::next);
            bind(input,WHEN_FOCUSED,"shift F3","previous-match",this::previous);
            onResultUpdated(null);
        }

        private void updateSearch() {
            for (JediTermSearchComponentListener listener : listeners)
                listener.searchSettingsChanged(input.getText(),!matchCase.isSelected());
        }

        private void previous() { listeners.forEach(JediTermSearchComponentListener::selectPrevFindResult); }
        private void next() { listeners.forEach(JediTermSearchComponentListener::selectNextFindResult); }

        @Override public JComponent getComponent() { return this; }
        @Override public void requestFocus() { input.requestFocusInWindow();input.selectAll(); }
        @Override public void addListener(JediTermSearchComponentListener listener) { listeners.add(listener); }
        @Override public void addKeyListener(KeyListener listener) {
            input.addKeyListener(new KeyAdapter(){
                @Override public void keyPressed(KeyEvent event) {
                    if(event.getKeyCode()==KeyEvent.VK_ENTER&&event.isShiftDown())previous();
                    else listener.keyPressed(event);
                }
            });
        }
        @Override public void onResultUpdated(SubstringFinder.FindResult result) {
            int size=result==null?0:result.getItems().size();
            previous.setEnabled(size>0);next.setEnabled(size>0);
            if(input.getText().isEmpty())count.setText(" ");
            else if(size==0)count.setText("没有匹配");
            else {
                int at=result.selectedItem().getIndex();
                count.setText(at+" / "+size+" 个结果");
            }
        }
    }

    private static final int MAX_PANES = 16;
    private final Desktop owner;
    private final JTabbedPane tabs = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
    private final JLabel status = new JLabel("  ");
    private final LinkedHashSet<Pane> panes = new LinkedHashSet<>();
    private final List<String> shells = TerminalShell.available();
    private final javax.swing.Timer saveTimer = new javax.swing.Timer(750, e -> save());
    private Pane active;
    private String preferredShell, directory, phrase;
    private int fontSize;
    private boolean light, integration, restore, initialized, closed, restoring;
    private int nextTab = 1;

    TerminalWorkspace(Desktop owner) {
        super(new BorderLayout(0, 8));
        this.owner = owner;
        setName("tool-page-terminal");
        setOpaque(false);
        preferredShell = owner.prefs.get("terminalShell", shells.isEmpty() ? "" : shells.get(0));
        if (!shells.contains(preferredShell) && !shells.isEmpty()) preferredShell = shells.get(0);
        directory = owner.prefs.get("terminalDirectory", System.getProperty("user.home"));
        phrase = owner.prefs.get("terminalTrigger", "");
        fontSize = Math.max(10, Math.min(24, owner.prefs.getInt("terminalFontSize", 14)));
        light = owner.prefs.getBoolean("terminalLight", false);
        integration = owner.prefs.getBoolean("terminalIntegration", true);
        restore = owner.prefs.getBoolean("terminalRestore", true);
        saveTimer.setRepeats(false);

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        toolbar.setOpaque(false);
        toolbar.add(button("新建标签", "add", () -> newLocalTab(preferredShell, directory)));
        toolbar.add(button("左右分屏", "split", () -> split(JSplitPane.HORIZONTAL_SPLIT)));
        toolbar.add(button("上下分屏", "split", () -> split(JSplitPane.VERTICAL_SPLIT)));
        toolbar.add(button("关闭分屏", "close", this::closeSelected));
        toolbar.add(button("tmux", "network", this::openTmux));
        toolbar.add(button("终端设置", "settings", this::settings));
        add(toolbar, BorderLayout.NORTH);
        add(tabs);
        status.setForeground(Desktop.MUTED);
        status.setBorder(BorderFactory.createEmptyBorder(0, 5, 2, 5));
        add(status, BorderLayout.SOUTH);
        tabs.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { tabMenu(e); }
            @Override public void mouseReleased(MouseEvent e) { tabMenu(e); }
        });
        tabs.addChangeListener(e -> {
            Pane pane = firstPane(tabs.getSelectedComponent());
            if (pane != null && (active == null || !SwingUtilities.isDescendingFrom(active, tabs.getSelectedComponent())))
                activate(pane);
            scheduleSave();
        });
        bind("shift T", "new-terminal-tab", () -> newLocalTab(preferredShell, directory));
        bind("shift W", "close-terminal-pane", this::closeSelected);
    }

    private JButton button(String title, String icon, Runnable run) {
        JButton button = ApiWorkbench.ghost(title, icon, run);
        button.setFocusable(false);
        return button;
    }

    private void tabMenu(MouseEvent e) {
        if (!e.isPopupTrigger()) return;
        int at = tabs.indexAtLocation(e.getX(), e.getY());
        if (at < 0) return;
        Component selected = tabs.getComponentAt(at);
        JPopupMenu menu = new JPopupMenu();
        Desktop.item(menu, "重命名标签…", () -> {
            int index = tabs.indexOfComponent(selected);
            if (index < 0) return;
            String name = JOptionPane.showInputDialog(this, "终端标签名称", tabs.getTitleAt(index));
            if (name != null && !name.trim().isEmpty()) {
                tabs.setTitleAt(index, name.trim());
                scheduleSave();
            }
        });
        Desktop.item(menu, "关闭标签", () -> closeTab(selected));
        menu.show(tabs, e.getX(), e.getY());
    }

    private void closeTab(Component component) {
        int index = tabs.indexOfComponent(component);
        if (index < 0) return;
        List<Pane> closing = new ArrayList<>();
        for (Pane pane : panes) {
            if (component == pane || SwingUtilities.isDescendingFrom(pane, (Container)component)) closing.add(pane);
        }
        if (closing.stream().anyMatch(Pane::live) && JOptionPane.showConfirmDialog(this,
                "结束这个标签中的终端会话？", "关闭终端标签",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
        for (Pane pane : closing) pane.close();
        panes.removeAll(closing);
        tabs.removeTabAt(index);
        if (closing.contains(active)) activate(firstPane(tabs.getSelectedComponent()));
        scheduleSave();
    }

    private void bind(String stroke, String id, Runnable action) {
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(
            KeyStroke.getKeyStroke((Platform.windows() ? "ctrl " : "meta ") + stroke), id);
        getActionMap().put(id, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { action.run(); }
        });
    }

    void entered() {
        if (!initialized) {
            initialized = true;
            if (restore) restoreLayout();
            if (tabs.getTabCount() == 0 && !owner.qa) newLocalTab(preferredShell, directory);
            if (tabs.getTabCount() == 0) status.setText(shells.isEmpty() ? "没有可用的本机 Shell" : "点击「新建标签」启动终端");
        }
        if (active != null) active.widget.requestFocusInWindow();
    }

    private void newLocalTab(String shell, String cwd) {
        if (shell.isEmpty()) {
            status.setText("没有可用的本机 Shell");
            return;
        }
        Pane pane = newPane(shell, cwd, "", "");
        if (pane != null) addTab(pane, shell + " " + nextTab++);
    }

    private Pane newPane(String shell, String cwd, String session, String window) {
        if (panes.size() >= MAX_PANES) {
            status.setText("同时最多打开 " + MAX_PANES + " 个终端");
            return null;
        }
        Pane pane = new Pane(shell, cwd, session, window);
        panes.add(pane);
        if (!owner.qa) pane.start();
        return pane;
    }

    private void addTab(Component component, String title) {
        tabs.addTab(title, component);
        tabs.setSelectedComponent(component);
        activate(firstPane(component));
        if (active != null) active.widget.requestFocusInWindow();
        scheduleSave();
    }

    private void split(int orientation) {
        if (active == null) { newLocalTab(preferredShell, directory); return; }
        Pane previous = active;
        Pane next = newPane(previous.session.isEmpty() ? previous.shell : preferredShell, previous.cwd, "", "");
        if (next == null) return;
        Container parent = previous.getParent();
        int tab = tabs.indexOfComponent(previous);
        boolean first = parent instanceof JSplitPane && ((JSplitPane)parent).getLeftComponent() == previous;
        JSplitPane split = new JSplitPane(orientation);
        split.setBorder(null);
        split.setContinuousLayout(true);
        split.setDividerSize(5);
        split.setResizeWeight(.5);
        split.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> scheduleSave());
        if (tab >= 0) tabs.setComponentAt(tab, split);
        else if (first) ((JSplitPane)parent).setLeftComponent(split);
        else ((JSplitPane)parent).setRightComponent(split);
        split.setLeftComponent(previous);
        split.setRightComponent(next);
        SwingUtilities.invokeLater(() -> split.setDividerLocation(.5));
        activate(next);
        next.widget.requestFocusInWindow();
        scheduleSave();
    }

    private void closeSelected() {
        if (active == null) return;
        Pane pane = active;
        if (pane.live() && JOptionPane.showConfirmDialog(this, "结束这个终端会话？", "关闭终端",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
        int tab = tabs.indexOfComponent(pane);
        Container parent = pane.getParent();
        pane.close();
        panes.remove(pane);
        active = null;
        if (tab >= 0) tabs.removeTabAt(tab);
        else if (parent instanceof JSplitPane) {
            JSplitPane split = (JSplitPane)parent;
            Component other = split.getLeftComponent() == pane ? split.getRightComponent() : split.getLeftComponent();
            Container outer = split.getParent();
            int outerTab = tabs.indexOfComponent(split);
            split.remove(other);
            if (outerTab >= 0) tabs.setComponentAt(outerTab, other);
            else if (((JSplitPane)outer).getLeftComponent() == split) ((JSplitPane)outer).setLeftComponent(other);
            else ((JSplitPane)outer).setRightComponent(other);
        }
        activate(firstPane(tabs.getSelectedComponent()));
        if (active != null) active.widget.requestFocusInWindow();
        scheduleSave();
    }

    private static Pane firstPane(Component component) {
        while (component instanceof JSplitPane) component = ((JSplitPane)component).getLeftComponent();
        return component instanceof Pane ? (Pane)component : null;
    }

    private void activate(Pane pane) {
        if (active != null) active.updateBorder(false);
        active = pane;
        if (pane != null) {
            pane.updateBorder(true);
            refreshStatus(pane);
        } else status.setText("点击「新建标签」启动终端");
    }

    private void refreshStatus(Pane pane) {
        if (active == pane) status.setText(pane.message + (pane.cwd.isEmpty() ? "" : "  ·  " + pane.cwd));
    }

    private void openTmux() {
        status.setText("正在读取 tmux 窗口…");
        new SwingWorker<List<TerminalTmux.Window>, Void>() {
            @Override protected List<TerminalTmux.Window> doInBackground() throws Exception {
                return TerminalTmux.windows();
            }
            @Override protected void done() {
                if (closed || !isShowing()) return;
                try {
                    List<TerminalTmux.Window> windows = get();
                    if (windows.isEmpty()) { status.setText("没有正在运行的 tmux 窗口"); return; }
                    JList<TerminalTmux.Window> list = new JList<>(windows.toArray(new TerminalTmux.Window[0]));
                    list.setSelectedIndex(0);
                    if (JOptionPane.showConfirmDialog(TerminalWorkspace.this, new JScrollPane(list), "在标签中打开 tmux 窗口",
                            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
                    for (TerminalTmux.Window w : list.getSelectedValuesList()) {
                        Pane pane = newPane("tmux", directory, w.session, w.id);
                        if (pane != null) addTab(pane, w.label);
                    }
                } catch (Exception e) { status.setText("tmux · " + NetworkBridge.error(e)); }
            }
        }.execute();
    }

    private void settings() {
        JComboBox<String> shell = new JComboBox<>(shells.toArray(new String[0]));
        shell.setSelectedItem(preferredShell);
        JTextField path = new JTextField(directory, 24), match = new JTextField(phrase, 24);
        JSpinner size = new JSpinner(new SpinnerNumberModel(fontSize, 10, 24, 1));
        JCheckBox theme = new JCheckBox("新终端使用浅色主题", light);
        JCheckBox hooks = new JCheckBox("启用 Shell Integration", integration);
        JCheckBox recover = new JCheckBox("下次打开时恢复标签和分屏", restore);
        JPanel form = new JPanel(new GridLayout(0, 1, 2, 5));
        form.add(new JLabel("默认 Shell")); form.add(shell);
        form.add(new JLabel("起始工作目录")); form.add(path);
        form.add(new JLabel("输出触发关键词")); form.add(match);
        form.add(new JLabel("新终端字号")); form.add(size);
        form.add(theme); form.add(hooks); form.add(recover);
        if (JOptionPane.showConfirmDialog(this, form, "终端设置", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        preferredShell = Objects.toString(shell.getSelectedItem(), "");
        directory = workingDirectory(path.getText()).toString();
        phrase = match.getText().trim();
        fontSize = (Integer)size.getValue();
        light = theme.isSelected(); integration = hooks.isSelected(); restore = recover.isSelected();
        for (Pane pane : panes) pane.output.setPhrase(phrase);
        if (!owner.qa) {
            owner.prefs.put("terminalShell", preferredShell); owner.prefs.put("terminalDirectory", directory);
            owner.prefs.put("terminalTrigger", phrase); owner.prefs.putInt("terminalFontSize", fontSize);
            owner.prefs.putBoolean("terminalLight", light); owner.prefs.putBoolean("terminalIntegration", integration);
            owner.prefs.putBoolean("terminalRestore", restore);
        }
        save();
        status.setText("终端设置已保存");
    }

    private static Path workingDirectory(String value) {
        if (value != null && !value.isEmpty()) {
            try {
                Path path = Paths.get(value);
                if (path.isAbsolute() && Files.isDirectory(path)) return path;
            } catch (InvalidPathException ignored) {}
        }
        return Paths.get(System.getProperty("user.home")).toAbsolutePath();
    }

    private void scheduleSave() {
        if (initialized && !closed && !restoring && !owner.qa) saveTimer.restart();
    }

    private Path statePath() {
        return StoragePaths.workspace().toAbsolutePath().resolveSibling("terminal-layout.json");
    }

    private void save() {
        if (owner.qa || !initialized || restoring) return;
        Path target = statePath(), stage = target.resolveSibling("terminal-layout.tmp");
        try {
            Files.createDirectories(target.getParent());
            Files.write(stage, Json.write(layoutState()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            try { Files.move(stage, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(stage, target, StandardCopyOption.REPLACE_EXISTING); }
        } catch (Exception e) { status.setText("终端布局保存失败 · " + e.getMessage()); }
    }

    Map<String,Object> layoutState() {
        List<Object> state = new ArrayList<>();
        if (restore) for (int i = 0; i < tabs.getTabCount(); i++)
            state.add(WorkspaceState.map("title", tabs.getTitleAt(i), "layout", layout(tabs.getComponentAt(i))));
        return WorkspaceState.map("tabs", state, "selected", tabs.getSelectedIndex());
    }

    private Object layout(Component component) {
        if (component instanceof Pane) {
            Pane pane = (Pane)component;
            return WorkspaceState.map("shell", pane.shell, "cwd", pane.cwd, "session", pane.session, "window", pane.window);
        }
        JSplitPane split = (JSplitPane)component;
        int extent = split.getOrientation() == JSplitPane.HORIZONTAL_SPLIT ? split.getWidth() : split.getHeight();
        double divider = extent > 0 ? (double)split.getDividerLocation() / extent : .5;
        return WorkspaceState.map("split", split.getOrientation(), "divider", divider,
            "first", layout(split.getLeftComponent()), "second", layout(split.getRightComponent()));
    }

    private void restoreLayout() {
        Path path = statePath();
        if (owner.qa || !Files.isRegularFile(path)) return;
        restoring = true;
        try {
            if (Files.size(path) > 128 * 1024) return;
            Object raw = Json.read(new String(Files.readAllBytes(path), java.nio.charset.StandardCharsets.UTF_8));
            if (raw instanceof Map) restoreState((Map<?,?>)raw);
        } catch (Exception e) { status.setText("终端布局恢复失败 · " + e.getMessage()); }
        finally { restoring = false; }
    }

    void restoreState(Map<?,?> state) {
        if (!(state.get("tabs") instanceof List)) return;
        for (Object entry : (List<?>)state.get("tabs")) {
            if (!(entry instanceof Map)) continue;
            Map<?,?> tab = (Map<?,?>)entry;
            Component view = restoreComponent(tab.get("layout"), 0);
            if (view != null) tabs.addTab(Objects.toString(tab.get("title"), "终端 " + nextTab++), view);
        }
        if (state.get("selected") instanceof Number && tabs.getTabCount() > 0) {
            int at = ((Number)state.get("selected")).intValue();
            tabs.setSelectedIndex(Math.max(0, Math.min(at, tabs.getTabCount() - 1)));
        }
        nextTab = Math.max(nextTab, tabs.getTabCount() + 1);
        activate(firstPane(tabs.getSelectedComponent()));
    }

    private Component restoreComponent(Object value, int depth) {
        if (!(value instanceof Map) || depth > MAX_PANES || panes.size() >= MAX_PANES) return null;
        Map<?,?> node = (Map<?,?>)value;
        if (node.get("split") instanceof Number) {
            Component first = restoreComponent(node.get("first"), depth + 1);
            Component second = restoreComponent(node.get("second"), depth + 1);
            if (first == null || second == null) return first == null ? second : first;
            int orientation = ((Number)node.get("split")).intValue();
            JSplitPane split = new JSplitPane(orientation == JSplitPane.VERTICAL_SPLIT
                ? JSplitPane.VERTICAL_SPLIT : JSplitPane.HORIZONTAL_SPLIT, first, second);
            split.setBorder(null); split.setContinuousLayout(true); split.setDividerSize(5);
            double position = node.get("divider") instanceof Number ? ((Number)node.get("divider")).doubleValue() : .5;
            split.setResizeWeight(.5);
            split.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> scheduleSave());
            SwingUtilities.invokeLater(() -> split.setDividerLocation(Math.max(.05, Math.min(.95, position))));
            return split;
        }
        String shell = Objects.toString(node.get("shell"), ""), cwd = Objects.toString(node.get("cwd"), directory);
        String session = Objects.toString(node.get("session"), ""), window = Objects.toString(node.get("window"), "");
        if (shells.contains(shell) || ("tmux".equals(shell) && TerminalTmux.validTarget(session, window)))
            return newPane(shell, cwd, session, window);
        return null;
    }

    void close() {
        closed = true;
        saveTimer.stop();
        save();
        for (Pane pane : panes) pane.close();
    }

    private final class Pane extends JPanel {
        final String shell, session, window, group;
        final JediTermWidget widget;
        final TerminalOutput output;
        private TerminalShell connector;
        private volatile String observedDirectory = "";
        String cwd, message = "正在启动";
        private volatile boolean disposed;
        private long lastAlert;

        Pane(String shell, String cwd, String session, String window) {
            super(new BorderLayout());
            this.shell = shell;
            this.cwd = cwd;
            this.session = session;
            this.window = window;
            this.group = session.isEmpty() ? "" : TerminalTmux.groupName();
            output = new TerminalOutput(path -> {
                if (path.equals(observedDirectory)) return;
                observedDirectory = path;
                SwingUtilities.invokeLater(() -> {
                    if (disposed) return;
                    this.cwd = path;
                    refreshStatus(this);
                    scheduleSave();
                });
            }, code -> SwingUtilities.invokeLater(() -> {
                if (!disposed) {
                    message = code == 0 ? "上一条命令成功" : "上一条命令失败（" + code + "）";
                    refreshStatus(this);
                }
            }), keyword -> {
                long now = System.nanoTime();
                if (now - lastAlert < TimeUnit.SECONDS.toNanos(3)) return;
                lastAlert = now;
                SwingUtilities.invokeLater(() -> {
                    if (!disposed) {
                        message = "触发器匹配 · " + keyword;
                        refreshStatus(this);
                        Toolkit.getDefaultToolkit().beep();
                    }
                });
            });
            output.setPhrase(phrase);
            widget = new JediTermWidget(80, 24, new Settings(fontSize, light)) {
                @Override protected JediTermSearchComponent createSearchComponent() {
                    return new TerminalFind();
                }
            };
            widget.setMinimumSize(new Dimension(90, 72));
            widget.getTerminalPanel().addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { if (!disposed) activate(Pane.this); }
            });
            widget.addListener(w -> SwingUtilities.invokeLater(() -> {
                if (disposed || connector == null || connector.isConnected()) return;
                message = "终端已退出";
                refreshStatus(this);
                releaseTmux();
            }));
            add(widget);
            updateBorder(false);
        }

        void updateBorder(boolean focused) {
            setBorder(BorderFactory.createLineBorder(focused ? new Color(0x739683) : new Color(0xDDE6DF)));
        }

        void start() {
            final boolean useHooks = integration && session.isEmpty();
            final Path start = workingDirectory(cwd);
            new SwingWorker<TerminalShell, Void>() {
                @Override protected TerminalShell doInBackground() throws Exception {
                    List<String> command = session.isEmpty() ? Collections.emptyList() : TerminalTmux.attach(session, window, group);
                    TerminalShell result = TerminalShell.start(shell, start, useHooks, command, output);
                    if (disposed) { result.close(); return null; }
                    return result;
                }
                @Override protected void done() {
                    try {
                        TerminalShell result = get();
                        if (result == null) { releaseTmux(); return; }
                        if (disposed) {
                            CompletableFuture.runAsync(result::close);
                            releaseTmux();
                            return;
                        }
                        connector = result;
                        widget.setTtyConnector(connector);
                        connector.resize(widget.getTerminalPanel().getTerminalSizeFromComponent());
                        widget.start();
                        message = "已连接 · " + shell;
                    } catch (Exception | LinkageError e) {
                        message = "终端启动失败 · " + NetworkBridge.error(e);
                        releaseTmux();
                    }
                    refreshStatus(Pane.this);
                }
            }.execute();
        }

        boolean live() { return connector != null && connector.isConnected(); }
        void close() {
            disposed = true;
            widget.close();
            releaseTmux();
        }

        private void releaseTmux() {
            if (!group.isEmpty()) CompletableFuture.runAsync(() -> TerminalTmux.release(group));
        }
    }

    private static final class Settings extends DefaultSettingsProvider {
        final int size;
        final boolean light;
        Settings(int size, boolean light) { this.size = size; this.light = light; }
        @Override public float getTerminalFontSize() { return size; }
        @Override public Font getTerminalFont() {
            return new Font(Platform.windows() ? "Consolas" : "Menlo", Font.PLAIN, size);
        }
        @Override public TerminalColor getDefaultForeground() {
            return light ? TerminalColor.rgb(33, 42, 45) : TerminalColor.rgb(226, 234, 227);
        }
        @Override public TerminalColor getDefaultBackground() {
            return light ? TerminalColor.rgb(251, 252, 250) : TerminalColor.rgb(25, 32, 31);
        }
        @Override public int getBufferMaxLinesCount() { return 10000; }
        private TerminalActionPresentation action(String title, String key) {
            return new TerminalActionPresentation(title, KeyStroke.getKeyStroke((Platform.windows() ? "ctrl shift " : "meta ") + key));
        }
        @Override public TerminalActionPresentation getCopyActionPresentation() { return action("复制", "C"); }
        @Override public TerminalActionPresentation getPasteActionPresentation() { return action("粘贴", "V"); }
        @Override public TerminalActionPresentation getFindActionPresentation() { return action("查找输出", "F"); }
        @Override public TerminalActionPresentation getClearBufferActionPresentation() { return action("清空滚动记录", "K"); }
    }
}
