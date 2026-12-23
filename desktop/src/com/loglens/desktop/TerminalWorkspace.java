package com.loglens.desktop;

import com.jediterm.terminal.TerminalColor;
import com.jediterm.terminal.TextStyle;
import com.jediterm.terminal.SubstringFinder;
import com.jediterm.terminal.emulator.ColorPalette;
import com.jediterm.terminal.model.SelectionUtil;
import com.jediterm.terminal.model.StyleState;
import com.jediterm.terminal.model.TerminalLine;
import com.jediterm.terminal.model.TerminalSelection;
import com.jediterm.terminal.model.TerminalTextBuffer;
import com.jediterm.terminal.ui.JediTermSearchComponent;
import com.jediterm.terminal.ui.JediTermSearchComponentListener;
import com.jediterm.terminal.ui.JediTermWidget;
import com.jediterm.terminal.ui.TerminalAction;
import com.jediterm.terminal.ui.TerminalActionPresentation;
import com.jediterm.terminal.ui.TerminalPanel;
import com.jediterm.terminal.ui.settings.DefaultSettingsProvider;
import com.jediterm.terminal.ui.settings.SettingsProvider;
import com.loglens.core.Json;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.io.File;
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
    private static final int MIN_FONT_SIZE = 10, MAX_FONT_SIZE = 28, DEFAULT_FONT_SIZE = 14;
    private static final int MIN_BUFFER_LINES = 2000, MAX_BUFFER_LINES = 50000, DEFAULT_BUFFER_LINES = 10000;

    private final Desktop owner;
    private final JTabbedPane tabs = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT) {
        @Override public void setTitleAt(int index, String title) {
            super.setTitleAt(index, title);
            if (index >= 0 && index < getTabCount()) {
                Component c = getTabComponentAt(index);
                if (c instanceof TabHeader) ((TabHeader) c).setTitle(title);
            }
        }
    };
    private final JPanel toolbar;
    private final List<JSeparator> toolbarDividers = new ArrayList<>();
    private final JLabel status = new JLabel("  ");
    private final LinkedHashSet<Pane> panes = new LinkedHashSet<>();
    private final List<String> shells = TerminalShell.available();
    private final javax.swing.Timer saveTimer = new javax.swing.Timer(750, e -> save());
    Pane active;
    String preferredShell, directory, phrase, fontFamily, cjkFontFamily;
    int fontSize, bufferLines;
    boolean followAppTheme, light, integration, restore, ctrlVPaste, copyOnSelect;
    private boolean initialized, closed, restoring;
    private int nextTab = 1;

    TerminalWorkspace(Desktop owner) {
        super(new BorderLayout(0, 6));
        this.owner = owner;
        setName("tool-page-terminal");
        setOpaque(false);
        preferredShell = owner.prefs.get("terminalShell", shells.isEmpty() ? "" : shells.get(0));
        if (!shells.contains(preferredShell) && !shells.isEmpty()) preferredShell = shells.get(0);
        directory = owner.prefs.get("terminalDirectory", System.getProperty("user.home"));
        phrase = owner.prefs.get("terminalTrigger", "");
        fontFamily = owner.prefs.get("terminalFontFamily", TerminalSupport.defaultMonoFont());
        cjkFontFamily = owner.prefs.get("terminalCjkFontFamily", TerminalSupport.defaultCjkFont());
        fontSize = Math.max(MIN_FONT_SIZE, Math.min(MAX_FONT_SIZE, owner.prefs.getInt("terminalFontSize", DEFAULT_FONT_SIZE)));
        bufferLines = Math.max(MIN_BUFFER_LINES, Math.min(MAX_BUFFER_LINES, owner.prefs.getInt("terminalBufferLines", DEFAULT_BUFFER_LINES)));
        followAppTheme = owner.prefs.getBoolean("terminalFollowTheme", true);
        light = owner.prefs.getBoolean("terminalLight", false);
        integration = owner.prefs.getBoolean("terminalIntegration", true);
        restore = owner.prefs.getBoolean("terminalRestore", true);
        ctrlVPaste = owner.prefs.getBoolean("terminalCtrlVPaste", Platform.windows());
        copyOnSelect = owner.prefs.getBoolean("terminalCopyOnSelect", false);
        saveTimer.setRepeats(false);

        JButton newTabBtn = button("新建标签", "add", () -> newLocalTab(preferredShell, directory));
        newTabBtn.setToolTipText("使用默认 Shell 新建终端标签 · " + (Platform.windows() ? "Ctrl+Shift+T" : "Cmd+Shift+T"));
        JButton shellPickerBtn = button("Shell", "chevron", null);
        shellPickerBtn.setName("terminal-shell-picker");
        shellPickerBtn.setToolTipText("选择本机 Shell 或直接打开当前设备的 ADB Shell");
        shellPickerBtn.addActionListener(e -> showShellPicker(shellPickerBtn));
        JButton topBtn = button("顶部", "previous", this::jumpTop);
        topBtn.setToolTipText("跳转到最前面（滚动历史顶部） · Ctrl+Home");
        JButton bottomBtn = button("底部", "end", this::jumpBottom);
        bottomBtn.setToolTipText("跳转到最后面（最新输出） · Ctrl+End");
        JButton jumpBtn = button("跳转…", "search", this::showJumpDialog);
        jumpBtn.setToolTipText("跳转到指定行号、百分比或上/下一条命令 · Ctrl+G");
        JButton findBtn = button("查找", "search", this::openFind);
        findBtn.setToolTipText("查找终端输出 · " + (Platform.windows() ? "Ctrl+Shift+F" : "Cmd+F"));
        JButton clearBtn = button("清屏", "clear", this::clearActiveBuffer);
        clearBtn.setToolTipText("清空滚动记录 · " + (Platform.windows() ? "Ctrl+Shift+K" : "Cmd+K"));
        JButton deviceBtn = button("注入设备", "send", this::insertSelectedDevice);
        deviceBtn.setToolTipText("将顶部当前选中的在线 Android 设备以 adb -s <序列号> 填入光标处");

        toolbar = ToolLayout.row(
            newTabBtn, shellPickerBtn, divider(),
            button("左右分屏", "split", () -> split(JSplitPane.HORIZONTAL_SPLIT)),
            button("上下分屏", "split", () -> split(JSplitPane.VERTICAL_SPLIT)),
            button("关闭分屏", "close", this::closeSelected), divider(),
            topBtn, bottomBtn, jumpBtn, findBtn, clearBtn, deviceBtn, divider(),
            button("tmux", "network", this::openTmux),
            button("终端设置", "settings", this::settings)
        );
        add(toolbar, BorderLayout.NORTH);
        tabs.setName("terminal-tabs");
        tabs.putClientProperty("loglens.skipRetheme", Boolean.TRUE);
        tabs.putClientProperty("JTabbedPane.tabType", "underlined");
        tabs.putClientProperty("JTabbedPane.hasFullBorder", false);
        tabs.putClientProperty("JTabbedPane.showContentSeparator", true);
        add(tabs);
        status.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        status.setForeground(Desktop.MUTED);
        status.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        add(status, BorderLayout.SOUTH);
        tabs.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isMiddleMouseButton(e)) {
                    int at = tabs.indexAtLocation(e.getX(), e.getY());
                    if (at >= 0) closeTab(tabs.getComponentAt(at));
                    return;
                }
                tabMenu(e);
            }
            @Override public void mouseReleased(MouseEvent e) { tabMenu(e); }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    int at = tabs.indexAtLocation(e.getX(), e.getY());
                    if (at >= 0) renameTab(tabs.getComponentAt(at));
                }
            }
        });
        tabs.addChangeListener(e -> {
            Pane pane = firstPane(tabs.getSelectedComponent());
            if (pane != null && (active == null || !SwingUtilities.isDescendingFrom(active, tabs.getSelectedComponent())))
                activate(pane);
            refreshTabHeaders();
            scheduleSave();
        });
        bind("shift T", "new-terminal-tab", () -> newLocalTab(preferredShell, directory));
        bind("shift W", "close-terminal-pane", this::closeSelected);
        bind("HOME", "terminal-jump-top", this::jumpTop);
        bind("END", "terminal-jump-bottom", this::jumpBottom);
        bind("G", "terminal-jump-dialog", this::showJumpDialog);
        bind("shift UP", "terminal-prev-command", () -> jumpCommand(-1));
        bind("shift DOWN", "terminal-next-command", () -> jumpCommand(1));
        applyTheme();
    }

    private JSeparator divider() {
        JSeparator sep = new JSeparator(SwingConstants.VERTICAL);
        sep.setPreferredSize(new Dimension(2, 18));
        toolbarDividers.add(sep);
        return sep;
    }

    private static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    private void showShellPicker(Component anchor) {
        JPopupMenu menu = new JPopupMenu();
        if (shells.isEmpty()) {
            JMenuItem none = new JMenuItem("未检测到本机 Shell");
            none.setEnabled(false);
            menu.add(none);
        } else {
            for (String sh : shells) {
                String label = sh.equals(preferredShell) ? sh + "（默认）" : sh;
                Desktop.item(menu, label, () -> newLocalTab(sh, directory));
            }
        }
        menu.addSeparator();
        Desktop.DeviceInfo dev = selectedOnlineAndroid();
        if (dev != null) {
            Desktop.item(menu, "ADB Shell · " + dev.serial, () -> newAdbShellTab(dev));
        } else {
            JMenuItem adbItem = new JMenuItem("ADB Shell（需先在顶部连接在线 Android 设备）");
            adbItem.setEnabled(false);
            menu.add(adbItem);
        }
        menu.show(anchor, 0, anchor.getHeight());
    }

    private Desktop.DeviceInfo selectedOnlineAndroid() {
        Desktop.Session session = owner.active;
        Object item = session == null ? null : session.device.getSelectedItem();
        Desktop.DeviceInfo dev = item instanceof Desktop.DeviceInfo ? (Desktop.DeviceInfo) item : null;
        if (dev != null && dev.online && !dev.serial.equals("file") && !dev.ios()) return dev;
        for (Desktop.DeviceInfo d : owner.available) {
            if (d.online && !d.serial.equals("file") && !d.ios()) return d;
        }
        return null;
    }

    private void newAdbShellTab(Desktop.DeviceInfo dev) {
        String adbPath = owner.adb != null && owner.adb.path != null && !owner.adb.path.trim().isEmpty()
            ? owner.adb.path : "adb";
        List<String> cmd = Arrays.asList(adbPath, "-s", dev.serial, "shell");
        Pane pane = newPane("ADB Shell", directory, "", "", cmd);
        if (pane != null) addTab(pane, "ADB · " + dev.serial);
    }

    private void renameTab(Component selected) {
        int index = tabs.indexOfComponent(selected);
        if (index < 0) return;
        String name = JOptionPane.showInputDialog(this, "终端标签名称", tabs.getTitleAt(index));
        if (name != null && !name.trim().isEmpty()) {
            tabs.setTitleAt(index, name.trim());
            scheduleSave();
        }
    }

    private void installTabHeader(Component component, String title) {
        int index = tabs.indexOfComponent(component);
        if (index < 0) return;
        tabs.setTabComponentAt(index, new TabHeader(component, title));
        refreshTabHeaders();
    }

    private void refreshTabHeaders() {
        int sel = tabs.getSelectedIndex();
        for (int i = 0; i < tabs.getTabCount(); i++) {
            Component c = tabs.getTabComponentAt(i);
            if (c instanceof TabHeader) ((TabHeader) c).refreshStyle(i == sel);
        }
    }

    void applyTheme() {
        AppTheme.Spec spec = AppTheme.current();
        toolbar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, spec.border),
            BorderFactory.createEmptyBorder(0, 0, 6, 0)));
        for (JSeparator sep : toolbarDividers) sep.setForeground(spec.border);
        tabs.setBackground(spec.bg);
        tabs.setForeground(spec.text);
        tabs.putClientProperty("FlatLaf.style",
            "tabHeight: 30; tabSelectionHeight: 2; " +
            "underlineColor: " + hex(spec.accent) + "; " +
            "inactiveUnderlineColor: " + hex(spec.accent) + "; " +
            "selectedForeground: " + hex(spec.text) + "; " +
            "foreground: " + hex(spec.muted) + "; " +
            "hoverColor: " + hex(spec.navSelection) + "; " +
            "contentAreaColor: " + hex(spec.border));
        status.setForeground(spec.muted);
        refreshTabHeaders();
        for (Pane pane : panes) {
            pane.applySettings(fontFamily, cjkFontFamily, fontSize, bufferLines, followAppTheme, light, ctrlVPaste, copyOnSelect);
            pane.updateBorder(pane == active);
        }
        revalidate();
        repaint();
    }

    private final class TabHeader extends JPanel {
        private final Component tabContent;
        private final JLabel glyph = new JLabel(">_");
        private final JLabel titleLabel;
        private final JButton closeBtn = new JButton(new StudioIcon("close"));

        TabHeader(Component tabContent, String title) {
            super(new FlowLayout(FlowLayout.LEFT, 4, 0));
            this.tabContent = tabContent;
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 0));
            glyph.setFont(new Font(Font.MONOSPACED, Font.BOLD, 11));
            titleLabel = new JLabel(title);
            titleLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            closeBtn.setBorderPainted(false);
            closeBtn.setContentAreaFilled(false);
            closeBtn.setFocusPainted(false);
            closeBtn.setFocusable(false);
            closeBtn.setMargin(new Insets(0, 0, 0, 0));
            closeBtn.setPreferredSize(new Dimension(18, 18));
            closeBtn.setToolTipText("关闭标签");
            closeBtn.addActionListener(e -> closeTab(tabContent));
            closeBtn.addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) {
                    closeBtn.setContentAreaFilled(true);
                    closeBtn.setForeground(AppTheme.current().text);
                }
                @Override public void mouseExited(MouseEvent e) {
                    closeBtn.setContentAreaFilled(false);
                    closeBtn.setForeground(AppTheme.current().muted);
                }
            });
            MouseAdapter forward = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isMiddleMouseButton(e)) { closeTab(tabContent); return; }
                    if (e.isPopupTrigger()) { showTabPopup(e); return; }
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        int idx = tabs.indexOfComponent(tabContent);
                        if (idx >= 0) tabs.setSelectedIndex(idx);
                    }
                }
                @Override public void mouseReleased(MouseEvent e) {
                    if (e.isPopupTrigger()) showTabPopup(e);
                }
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) renameTab(tabContent);
                }
            };
            addMouseListener(forward);
            glyph.addMouseListener(forward);
            titleLabel.addMouseListener(forward);
            add(glyph);
            add(titleLabel);
            add(closeBtn);
            refreshStyle(false);
        }

        private void showTabPopup(MouseEvent e) {
            Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), tabs);
            MouseEvent forwarded = new MouseEvent(tabs, e.getID(), e.getWhen(), e.getModifiers(),
                p.x, p.y, e.getClickCount(), true);
            tabMenu(forwarded);
        }

        void setTitle(String title) {
            titleLabel.setText(title);
        }

        void refreshStyle(boolean selected) {
            AppTheme.Spec spec = AppTheme.current();
            glyph.setForeground(selected ? spec.accent : spec.muted);
            titleLabel.setForeground(selected ? spec.text : spec.muted);
            titleLabel.setFont(titleLabel.getFont().deriveFont(selected ? Font.BOLD : Font.PLAIN));
            closeBtn.setForeground(spec.muted);
            closeBtn.setBackground(spec.navSelection);
        }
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
        Desktop.item(menu, "重命名标签…", () -> renameTab(selected));
        Desktop.item(menu, "左右分屏", () -> {
            tabs.setSelectedComponent(selected);
            split(JSplitPane.HORIZONTAL_SPLIT);
        });
        Desktop.item(menu, "上下分屏", () -> {
            tabs.setSelectedComponent(selected);
            split(JSplitPane.VERTICAL_SPLIT);
        });
        menu.addSeparator();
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
        return newPane(shell, cwd, session, window, Collections.emptyList());
    }

    private Pane newPane(String shell, String cwd, String session, String window, List<String> customCommand) {
        if (panes.size() >= MAX_PANES) {
            status.setText("同时最多打开 " + MAX_PANES + " 个终端");
            return null;
        }
        Pane pane = new Pane(shell, cwd, session, window, customCommand);
        panes.add(pane);
        if (!owner.qa) pane.start();
        return pane;
    }

    private void addTab(Component component, String title) {
        tabs.addTab(title, component);
        installTabHeader(component, title);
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
        if (tab >= 0) {
            String title = tabs.getTitleAt(tab);
            tabs.setComponentAt(tab, split);
            installTabHeader(split, title);
        }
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
            if (outerTab >= 0) {
                String title = tabs.getTitleAt(outerTab);
                tabs.setComponentAt(outerTab, other);
                installTabHeader(other, title);
            }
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

    // ==================== Navigation, Zoom, Find, Clear, Device ====================

    void jumpTop() {
        if (active == null) return;
        active.jumpTop();
        active.widget.requestFocusInWindow();
    }

    void jumpBottom() {
        if (active == null) return;
        active.jumpBottom();
        active.widget.requestFocusInWindow();
    }

    void jumpCommand(int direction) {
        if (active == null) return;
        active.jumpCommand(direction);
        active.widget.requestFocusInWindow();
    }

    void showJumpDialog() {
        if (active == null || GraphicsEnvironment.isHeadless()) return;
        Pane pane = active;
        BoundedRangeModel model = pane.panel.getVerticalScrollModel();
        int min = model.getMinimum();
        int max = Math.max(min, model.getMaximum() - model.getExtent());
        int totalLines = pane.totalLines();
        int currentLine = Math.max(1, (model.getValue() - min) + 1);

        JTextField input = new JTextField(Integer.toString(currentLine), 18);
        input.selectAll();
        JLabel hint = ToolLayout.note("输入行号（1 ~ " + totalLines + "）或百分比（如 50%），也可以直接点击下方快捷按钮：");
        JPanel quick = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        quick.setOpaque(false);
        final String[] directAction = {null};
        JDialog[] holder = {null};
        JButton toTop = new JButton("最前面（顶部）");
        JButton toBottom = new JButton("最后面（底部）");
        JButton prevCmd = new JButton("上一条命令");
        JButton nextCmd = new JButton("下一条命令");
        toTop.addActionListener(e -> { directAction[0] = "top"; if (holder[0] != null) holder[0].dispose(); });
        toBottom.addActionListener(e -> { directAction[0] = "bottom"; if (holder[0] != null) holder[0].dispose(); });
        prevCmd.addActionListener(e -> { directAction[0] = "prev"; if (holder[0] != null) holder[0].dispose(); });
        nextCmd.addActionListener(e -> { directAction[0] = "next"; if (holder[0] != null) holder[0].dispose(); });
        quick.add(toTop); quick.add(toBottom); quick.add(prevCmd); quick.add(nextCmd);

        JPanel body = new JPanel(new BorderLayout(0, 8));
        body.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        body.add(hint, BorderLayout.NORTH);
        body.add(input, BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout(0, 8));
        south.setOpaque(false);
        south.add(quick, BorderLayout.NORTH);
        JButton ok = new JButton("跳转");
        JButton cancel = new JButton("取消");
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.setOpaque(false);
        actions.add(ok); actions.add(cancel);
        south.add(actions, BorderLayout.SOUTH);
        body.add(south, BorderLayout.SOUTH);

        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this), "跳转到终端位置", Dialog.ModalityType.APPLICATION_MODAL);
        holder[0] = dialog;
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setContentPane(body);
        ok.addActionListener(e -> { directAction[0] = "expr:" + input.getText(); dialog.dispose(); });
        cancel.addActionListener(e -> dialog.dispose());
        input.addActionListener(e -> { directAction[0] = "expr:" + input.getText(); dialog.dispose(); });
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);

        if (directAction[0] == null) return;
        if ("top".equals(directAction[0])) pane.jumpTop();
        else if ("bottom".equals(directAction[0])) pane.jumpBottom();
        else if ("prev".equals(directAction[0])) pane.jumpCommand(-1);
        else if ("next".equals(directAction[0])) pane.jumpCommand(1);
        else if (directAction[0].startsWith("expr:")) {
            String expr = directAction[0].substring(5);
            Integer target = TerminalSupport.parseJumpTarget(expr, min, max, totalLines);
            if (target == null) {
                status.setText("无法识别跳转位置「" + expr.trim() + "」，请输入行号或百分比（如 50%）");
            } else {
                model.setValue(target);
                status.setText("已跳转到第 " + ((target - min) + 1) + " / " + totalLines + " 行");
            }
        }
        pane.widget.requestFocusInWindow();
    }

    void openFind() {
        if (active == null) return;
        active.runAction("查找输出");
    }

    void clearActiveBuffer() {
        if (active == null) return;
        active.panel.clearBuffer();
        active.commandMarkers.clear();
        active.message = "已清空滚动记录";
        refreshStatus(active);
        active.widget.requestFocusInWindow();
    }

    void zoomFont(int delta) {
        int next = delta == 0 ? DEFAULT_FONT_SIZE : Math.max(MIN_FONT_SIZE, Math.min(MAX_FONT_SIZE, fontSize + delta));
        if (next == fontSize) return;
        fontSize = next;
        if (!owner.qa) owner.prefs.putInt("terminalFontSize", fontSize);
        applyTypographyToAll();
        status.setText("终端字号已调整为 " + fontSize + " pt（" + fontFamily + " + " + cjkFontFamily + "）");
    }

    void applyTypographyToAll() {
        for (Pane pane : panes) pane.applySettings(fontFamily, cjkFontFamily, fontSize, bufferLines, followAppTheme, light, ctrlVPaste, copyOnSelect);
    }

    void insertSelectedDevice() {
        if (active == null) { status.setText("请先新建一个终端标签"); return; }
        Desktop.Session session = owner.active;
        Object item = session == null ? null : session.device.getSelectedItem();
        Desktop.DeviceInfo dev = item instanceof Desktop.DeviceInfo ? (Desktop.DeviceInfo) item : null;
        if (dev == null || !dev.online || dev.serial.equals("file") || dev.ios()) {
            status.setText("顶部未选择在线 Android 设备；请先连接并选择设备");
            return;
        }
        active.writeText("adb -s " + dev.serial + " ");
        status.setText("已填入设备命令前缀：adb -s " + dev.serial);
        active.widget.requestFocusInWindow();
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

    void openSettings() { settings(); }

    private void settings() {
        JComboBox<String> shell = new JComboBox<>(shells.toArray(new String[0]));
        shell.setSelectedItem(preferredShell);
        JTextField path = new JTextField(directory, 26), match = new JTextField(phrase, 26);

        List<String> monoList = TerminalSupport.availableMonoFonts();
        if (!monoList.contains(fontFamily)) monoList.add(0, fontFamily);
        JComboBox<String> monoBox = new JComboBox<>(monoList.toArray(new String[0]));
        monoBox.setSelectedItem(fontFamily);

        List<String> cjkList = TerminalSupport.availableCjkFonts();
        if (!cjkList.contains(cjkFontFamily)) cjkList.add(0, cjkFontFamily);
        JComboBox<String> cjkBox = new JComboBox<>(cjkList.toArray(new String[0]));
        cjkBox.setSelectedItem(cjkFontFamily);

        JSpinner size = new JSpinner(new SpinnerNumberModel(fontSize, MIN_FONT_SIZE, MAX_FONT_SIZE, 1));
        JSpinner bufSpinner = new JSpinner(new SpinnerNumberModel(bufferLines, MIN_BUFFER_LINES, MAX_BUFFER_LINES, 1000));
        JComboBox<String> colorSchemeBox = new JComboBox<>(new String[]{
            "跟随全局主题（推荐 · Android Studio 配色）",
            "始终浅色（Android Studio Light）",
            "始终深色（Android Studio Dark）"
        });
        colorSchemeBox.setSelectedIndex(followAppTheme ? 0 : (light ? 1 : 2));
        JCheckBox ctrlV = new JCheckBox("启用 Ctrl+V 直接粘贴（同时保留 Ctrl+Shift+V / Shift+Insert）", ctrlVPaste);
        JCheckBox autoCopy = new JCheckBox("鼠标选中文本后自动复制", copyOnSelect);
        JCheckBox hooks = new JCheckBox("启用 Shell Integration（命令状态、目录追踪与上/下命令跳转）", integration);
        JCheckBox recover = new JCheckBox("下次打开时恢复标签和分屏", restore);

        JLabel previewEn = new JLabel("PS C:\\> adb push ");
        JLabel previewZh = new JLabel("\"D:\\测试包_v1.2.zip\" /sdcard/下载");
        JPanel previewBox = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 6));
        previewBox.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(ToolLayout.LINE), BorderFactory.createEmptyBorder(4, 10, 4, 10)));
        previewBox.add(previewEn); previewBox.add(previewZh);

        Runnable updatePreview = () -> {
            int sz = (Integer) size.getValue();
            int mode = colorSchemeBox.getSelectedIndex();
            boolean follow = mode == 0;
            boolean isLight = mode == 1;
            String mf = Objects.toString(monoBox.getSelectedItem(), fontFamily);
            String cf = Objects.toString(cjkBox.getSelectedItem(), cjkFontFamily);
            Color bg = Settings.resolveBg(follow, isLight);
            Color fg = Settings.resolveFg(follow, isLight);
            Color accent = Settings.isDarkEffective(follow, isLight) ? new Color(0x56A8F5) : new Color(0x0451A5);
            previewBox.setBackground(bg);
            previewEn.setForeground(accent); previewZh.setForeground(fg);
            previewEn.setFont(new Font(mf, Font.PLAIN, sz));
            previewZh.setFont(new Font(cf, Font.PLAIN, sz));
        };
        monoBox.addActionListener(e -> updatePreview.run());
        cjkBox.addActionListener(e -> updatePreview.run());
        size.addChangeListener(e -> updatePreview.run());
        colorSchemeBox.addActionListener(e -> updatePreview.run());
        updatePreview.run();

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        int r = 0;
        g.gridx = 0; g.gridy = r; g.weightx = 0; form.add(new JLabel("默认 Shell"), g);
        g.gridx = 1; g.weightx = 1; form.add(shell, g); r++;
        g.gridx = 0; g.gridy = r; g.weightx = 0; form.add(new JLabel("起始工作目录"), g);
        g.gridx = 1; g.weightx = 1; form.add(path, g); r++;
        g.gridx = 0; g.gridy = r; g.weightx = 0; form.add(new JLabel("主字体（英文/代码）"), g);
        g.gridx = 1; g.weightx = 1; form.add(monoBox, g); r++;
        g.gridx = 0; g.gridy = r; g.weightx = 0; form.add(new JLabel("中文回退字体"), g);
        g.gridx = 1; g.weightx = 1; form.add(cjkBox, g); r++;
        JPanel sizeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0)); sizeRow.setOpaque(false);
        sizeRow.add(size); sizeRow.add(new JLabel("滚动缓冲行数")); sizeRow.add(bufSpinner);
        g.gridx = 0; g.gridy = r; g.weightx = 0; form.add(new JLabel("字体大小"), g);
        g.gridx = 1; g.weightx = 1; form.add(sizeRow, g); r++;
        g.gridx = 0; g.gridy = r; g.weightx = 0; form.add(new JLabel("终端配色"), g);
        g.gridx = 1; g.weightx = 1; form.add(colorSchemeBox, g); r++;
        g.gridx = 0; g.gridy = r; g.gridwidth = 2; form.add(previewBox, g); r++;
        g.gridwidth = 1;
        g.gridx = 0; g.gridy = r; g.weightx = 0; form.add(new JLabel("输出触发关键词"), g);
        g.gridx = 1; g.weightx = 1; form.add(match, g); r++;
        g.gridx = 0; g.gridy = r; g.gridwidth = 2; form.add(ctrlV, g); r++;
        g.gridx = 0; g.gridy = r; g.gridwidth = 2; form.add(autoCopy, g); r++;
        g.gridx = 0; g.gridy = r; g.gridwidth = 2; form.add(hooks, g); r++;
        g.gridx = 0; g.gridy = r; g.gridwidth = 2; form.add(recover, g);

        if (JOptionPane.showConfirmDialog(this, form, "终端设置", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        preferredShell = Objects.toString(shell.getSelectedItem(), "");
        directory = workingDirectory(path.getText()).toString();
        phrase = match.getText().trim();
        fontFamily = Objects.toString(monoBox.getSelectedItem(), TerminalSupport.defaultMonoFont());
        cjkFontFamily = Objects.toString(cjkBox.getSelectedItem(), TerminalSupport.defaultCjkFont());
        fontSize = (Integer) size.getValue();
        bufferLines = (Integer) bufSpinner.getValue();
        int mode = colorSchemeBox.getSelectedIndex();
        followAppTheme = mode == 0;
        light = mode == 1;
        ctrlVPaste = ctrlV.isSelected();
        copyOnSelect = autoCopy.isSelected();
        integration = hooks.isSelected();
        restore = recover.isSelected();
        for (Pane pane : panes) pane.output.setPhrase(phrase);
        applyTypographyToAll();
        if (!owner.qa) {
            owner.prefs.put("terminalShell", preferredShell); owner.prefs.put("terminalDirectory", directory);
            owner.prefs.put("terminalTrigger", phrase);
            owner.prefs.put("terminalFontFamily", fontFamily); owner.prefs.put("terminalCjkFontFamily", cjkFontFamily);
            owner.prefs.putInt("terminalFontSize", fontSize); owner.prefs.putInt("terminalBufferLines", bufferLines);
            owner.prefs.putBoolean("terminalFollowTheme", followAppTheme);
            owner.prefs.putBoolean("terminalLight", light); owner.prefs.putBoolean("terminalIntegration", integration);
            owner.prefs.putBoolean("terminalRestore", restore);
            owner.prefs.putBoolean("terminalCtrlVPaste", ctrlVPaste); owner.prefs.putBoolean("terminalCopyOnSelect", copyOnSelect);
        }
        save();
        status.setText("终端设置已保存并立即应用（" + fontFamily + " + " + cjkFontFamily + " · " + fontSize + "pt）");
    }

    private static Path workingDirectory(String value) {
        if (value != null && !value.isEmpty()) {
            try {
                Path path = Paths.get(value);
                if (path.isAbsolute() && Files.isDirectory(path)) return path;
            } catch (InvalidPathException ignored) {}
        }
        Path configured = StoragePaths.terminalDir();
        if (Files.isDirectory(configured)) return configured;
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
            if (view != null) {
                String title = Objects.toString(tab.get("title"), "终端 " + nextTab++);
                tabs.addTab(title, view);
                installTabHeader(view, title);
            }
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

    // ==================== Pane & CJK-Aware TerminalPanel ====================

    final class Pane extends JPanel {
        final String shell, session, window, group;
        final List<String> customCommand;
        final Settings settings;
        final JediTermWidget widget;
        final CjkTerminalPanel panel;
        final TerminalOutput output;
        final ArrayDeque<TerminalLine> commandMarkers = new ArrayDeque<>();
        private TerminalShell connector;
        private volatile String observedDirectory = "";
        String cwd, message = "正在启动";
        private volatile boolean disposed;
        private long lastAlert;

        Pane(String shell, String cwd, String session, String window, List<String> customCommand) {
            super(new BorderLayout());
            putClientProperty("loglens.skipRetheme", Boolean.TRUE);
            this.shell = shell;
            this.cwd = cwd;
            this.session = session;
            this.window = window;
            this.customCommand = customCommand == null ? Collections.emptyList() : new ArrayList<>(customCommand);
            this.group = session.isEmpty() ? "" : TerminalTmux.groupName();
            this.settings = new Settings(fontFamily, cjkFontFamily, fontSize, bufferLines, followAppTheme, light, ctrlVPaste, copyOnSelect);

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
                    recordCommandMarker();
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

            final CjkTerminalPanel[] createdPanel = {null};
            widget = new JediTermWidget(80, 24, settings) {
                @Override protected TerminalPanel createTerminalPanel(SettingsProvider provider, StyleState styleState, TerminalTextBuffer textBuffer) {
                    CjkTerminalPanel p = new CjkTerminalPanel(settings, styleState, textBuffer, Pane.this);
                    createdPanel[0] = p;
                    return p;
                }
                @Override protected JediTermSearchComponent createSearchComponent() {
                    return new TerminalFind();
                }
            };
            panel = createdPanel[0];
            widget.addHyperlinkFilter(TerminalSupport.urlHyperlinkFilter(owner::openLink));
            widget.setMinimumSize(new Dimension(90, 72));
            panel.addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { if (!disposed) activate(Pane.this); }
            });
            panel.addCustomKeyListener(new KeyAdapter() {
                @Override public void keyPressed(KeyEvent e) { handleShortcut(e); }
            });
            installFileDrop();
            widget.addListener(w -> SwingUtilities.invokeLater(() -> {
                if (disposed || connector == null || connector.isConnected()) return;
                message = "终端已退出";
                refreshStatus(this);
                releaseTmux();
            }));
            add(widget);
            Color canvasBg = settings.bgColor();
            setBackground(canvasBg);
            widget.setBackground(canvasBg);
            panel.setBackground(canvasBg);
            updateBorder(false);
        }

        private void handleShortcut(KeyEvent e) {
            boolean primary = Platform.windows()
                ? (e.isControlDown() && !e.isAltDown() && !e.isMetaDown())
                : (e.isMetaDown() && !e.isAltDown() && !e.isControlDown());
            if (!primary) return;
            int code = e.getKeyCode();
            boolean shift = e.isShiftDown();
            if (!shift && code == KeyEvent.VK_C) {
                TerminalSelection sel = panel.getSelection();
                if (sel != null) {
                    String selected = SelectionUtil.getSelectionText(sel, panel.getTerminalTextBuffer());
                    if (selected != null && !selected.isEmpty()) {
                        runAction("复制");
                        message = "已复制选中终端文本";
                        refreshStatus(this);
                        e.consume();
                    }
                }
                return;
            }
            if (!shift && code == KeyEvent.VK_V && settings.ctrlVPaste) {
                runAction("粘贴");
                e.consume();
                return;
            }
            if (!shift && code == KeyEvent.VK_HOME) { jumpTop(); e.consume(); return; }
            if (!shift && code == KeyEvent.VK_END) { jumpBottom(); e.consume(); return; }
            if (!shift && code == KeyEvent.VK_G) { showJumpDialog(); e.consume(); return; }
            if (shift && code == KeyEvent.VK_UP) { jumpCommand(-1); e.consume(); return; }
            if (shift && code == KeyEvent.VK_DOWN) { jumpCommand(1); e.consume(); return; }
            if (!shift && (code == KeyEvent.VK_EQUALS || code == KeyEvent.VK_ADD)) { zoomFont(1); e.consume(); return; }
            if (!shift && (code == KeyEvent.VK_MINUS || code == KeyEvent.VK_SUBTRACT)) { zoomFont(-1); e.consume(); return; }
            if (!shift && code == KeyEvent.VK_0) { zoomFont(0); e.consume(); }
        }

        private void installFileDrop() {
            TransferHandler drop = new TransferHandler() {
                @Override public boolean canImport(TransferSupport support) {
                    return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
                }
                @Override @SuppressWarnings("unchecked")
                public boolean importData(TransferSupport support) {
                    if (!canImport(support)) return false;
                    try {
                        List<File> files = (List<File>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                        String formatted = TerminalSupport.formatDroppedFiles(files);
                        if (!formatted.isEmpty()) {
                            writeText(formatted + " ");
                            message = "已插入拖入路径（" + files.size() + " 项）";
                            refreshStatus(Pane.this);
                            widget.requestFocusInWindow();
                            return true;
                        }
                    } catch (Exception ex) {
                        status.setText("读取拖入文件失败：" + ex.getMessage());
                    }
                    return false;
                }
            };
            setTransferHandler(drop);
            widget.setTransferHandler(drop);
            panel.setTransferHandler(drop);
        }

        void writeText(String text) {
            if (text == null || text.isEmpty() || connector == null || !connector.isConnected()) return;
            try { connector.write(text); }
            catch (Exception ex) { status.setText("写入终端失败：" + ex.getMessage()); }
        }

        boolean runAction(String name) {
            for (TerminalAction a : widget.getActions()) {
                if (name.equals(a.getName())) { a.actionPerformed(null); return true; }
            }
            for (TerminalAction a : panel.getActions()) {
                if (name.equals(a.getName())) { a.actionPerformed(null); return true; }
            }
            return false;
        }

        int totalLines() {
            TerminalTextBuffer buf = panel.getTerminalTextBuffer();
            buf.lock();
            try { return Math.max(1, buf.getHistoryLinesCount() + buf.getScreenLinesCount()); }
            finally { buf.unlock(); }
        }

        void jumpTop() {
            BoundedRangeModel m = panel.getVerticalScrollModel();
            m.setValue(m.getMinimum());
            message = "已跳转到最前面（第 1 / " + totalLines() + " 行）";
            refreshStatus(this);
        }

        void jumpBottom() {
            BoundedRangeModel m = panel.getVerticalScrollModel();
            m.setValue(Math.max(m.getMinimum(), m.getMaximum() - m.getExtent()));
            message = "已跳转到最后面（最新输出）";
            refreshStatus(this);
        }

        void recordCommandMarker() {
            TerminalTextBuffer buf = panel.getTerminalTextBuffer();
            buf.lock();
            try {
                int y = Math.max(0, Math.min(buf.getScreenLinesCount() - 1, widget.getTerminal().getCursorY() - 1));
                TerminalLine line = buf.getLine(y);
                if (line != null && (commandMarkers.isEmpty() || commandMarkers.peekLast() != line)) {
                    commandMarkers.addLast(line);
                    while (commandMarkers.size() > 200) commandMarkers.removeFirst();
                }
            } catch (Exception ignored) {
            } finally { buf.unlock(); }
        }

        void jumpCommand(int direction) {
            if (commandMarkers.isEmpty()) {
                status.setText("暂无可跳转的命令记录（需要启用 Shell Integration 并执行过命令）");
                return;
            }
            TerminalTextBuffer buf = panel.getTerminalTextBuffer();
            List<Integer> positions = new ArrayList<>();
            buf.lock();
            try {
                int minIdx = -buf.getHistoryLinesCount();
                int maxIdx = buf.getScreenLinesCount() - 1;
                Set<TerminalLine> wanted = Collections.newSetFromMap(new IdentityHashMap<TerminalLine, Boolean>());
                wanted.addAll(commandMarkers);
                for (int idx = minIdx; idx <= maxIdx; idx++) {
                    if (wanted.contains(buf.getLine(idx))) positions.add(idx);
                }
            } finally { buf.unlock(); }
            if (positions.isEmpty()) {
                status.setText("历史命令标记已滚出缓冲范围");
                return;
            }
            BoundedRangeModel m = panel.getVerticalScrollModel();
            int cur = m.getValue();
            int maxScroll = Math.max(m.getMinimum(), m.getMaximum() - m.getExtent());
            Integer target = null;
            if (direction < 0) {
                for (int i = positions.size() - 1; i >= 0; i--) {
                    if (positions.get(i) < cur) { target = positions.get(i); break; }
                }
                if (target == null) target = positions.get(0);
            } else {
                for (int pos : positions) {
                    if (pos > cur) { target = pos; break; }
                }
                if (target == null) target = maxScroll;
            }
            m.setValue(Math.max(m.getMinimum(), Math.min(maxScroll, target)));
            message = direction < 0 ? "已跳转到上一条命令" : "已跳转到下一条命令";
            refreshStatus(this);
        }

        void applySettings(String mono, String cjk, int size, int bufLines, boolean followTheme, boolean isLight, boolean ctrlV, boolean autoCopy) {
            settings.update(mono, cjk, size, bufLines, followTheme, isLight, ctrlV, autoCopy);
            Color canvasBg = settings.bgColor();
            setBackground(canvasBg);
            widget.setBackground(canvasBg);
            panel.setBackground(canvasBg);
            panel.refreshTypography();
        }

        void updateBorder(boolean focused) {
            AppTheme.Spec spec = AppTheme.current();
            boolean inSplit = getParent() instanceof JSplitPane;
            Color color = (focused && inSplit) ? spec.accent : spec.border;
            setBorder(BorderFactory.createLineBorder(color));
        }

        void start() {
            final boolean useHooks = integration && session.isEmpty() && customCommand.isEmpty();
            final Path start = workingDirectory(cwd);
            new SwingWorker<TerminalShell, Void>() {
                @Override protected TerminalShell doInBackground() throws Exception {
                    List<String> command = !customCommand.isEmpty()
                        ? customCommand
                        : (session.isEmpty() ? Collections.emptyList() : TerminalTmux.attach(session, window, group));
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
                        connector.resize(panel.getTerminalSizeFromComponent());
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
        TerminalWorkspace getWorkspace() { return TerminalWorkspace.this; }
        void close() {
            disposed = true;
            widget.close();
            releaseTmux();
        }

        private void releaseTmux() {
            if (!group.isEmpty()) CompletableFuture.runAsync(() -> TerminalTmux.release(group));
        }
    }

    static final class CjkTerminalPanel extends TerminalPanel {
        final Settings settings;
        final StyleState styleState;
        final Pane ownerPane;
        private final Map<Integer, Font> cjkCache = new HashMap<>();

        CjkTerminalPanel(Settings settings, StyleState styleState, TerminalTextBuffer textBuffer, Pane ownerPane) {
            super(settings, textBuffer, styleState);
            this.settings = settings;
            this.styleState = styleState;
            this.ownerPane = ownerPane;
            enableInputMethods(true);
        }

        @Override protected Font getFontToDisplay(char[] text, int start, int end, TextStyle style) {
            Font base = super.getFontToDisplay(text, start, end, style);
            int awtStyle = Font.PLAIN;
            if (style != null) {
                if (style.hasOption(TextStyle.Option.BOLD)) awtStyle |= Font.BOLD;
                if (style.hasOption(TextStyle.Option.ITALIC)) awtStyle |= Font.ITALIC;
            }
            return TerminalSupport.resolveDisplayFont(base, settings.cjkFontFamily, awtStyle,
                settings.getTerminalFontSize(), text, start, end, cjkCache);
        }

        void refreshTypography() {
            cjkCache.clear();
            if (styleState != null) styleState.setDefaultStyle(settings.getDefaultStyle());
            reinitFontAndResize();
            repaint();
        }

        @Override public List<TerminalAction> getActions() {
            List<TerminalAction> actions = new ArrayList<>(super.getActions());
            if (ownerPane != null) {
                actions.add(new TerminalAction(new TerminalActionPresentation("跳到最前面（顶部）",
                    KeyStroke.getKeyStroke((Platform.windows() ? "ctrl " : "meta ") + "HOME")), e -> { ownerPane.jumpTop(); return true; }).separatorBefore(true));
                actions.add(new TerminalAction(new TerminalActionPresentation("跳到最后面（底部）",
                    KeyStroke.getKeyStroke((Platform.windows() ? "ctrl " : "meta ") + "END")), e -> { ownerPane.jumpBottom(); return true; }));
                actions.add(new TerminalAction(new TerminalActionPresentation("跳转到指定位置…",
                    KeyStroke.getKeyStroke((Platform.windows() ? "ctrl " : "meta ") + "G")), e -> { ownerPane.widget.requestFocusInWindow(); SwingUtilities.invokeLater(() -> ownerPane.getWorkspace().showJumpDialog()); return true; }));
                actions.add(new TerminalAction(new TerminalActionPresentation("上一条命令",
                    KeyStroke.getKeyStroke((Platform.windows() ? "ctrl " : "meta ") + "shift UP")), e -> { ownerPane.jumpCommand(-1); return true; }));
                actions.add(new TerminalAction(new TerminalActionPresentation("下一条命令",
                    KeyStroke.getKeyStroke((Platform.windows() ? "ctrl " : "meta ") + "shift DOWN")), e -> { ownerPane.jumpCommand(1); return true; }));
            }
            return actions;
        }
    }

    static final class Settings extends DefaultSettingsProvider {
        private static final ColorPalette ANDROID_STUDIO_LIGHT_PALETTE = palette(new int[]{
            0x000000, 0xCD3131, 0x00A600, 0xA67F00, 0x0451A5, 0xA626A4, 0x0598BC, 0x555555,
            0x666666, 0xE53935, 0x0E9F6E, 0xC58600, 0x2F6FEB, 0xC738B9, 0x0891B2, 0x8C959F
        });
        private static final ColorPalette ANDROID_STUDIO_DARK_PALETTE = palette(new int[]{
            0x1E1F22, 0xF75464, 0x6AAB73, 0xE0BB65, 0x56A8F5, 0xC77DBB, 0x2AACB8, 0xBCBEC4,
            0x5F636B, 0xFF6B68, 0x7AC785, 0xF0C674, 0x70B8FF, 0xDC8CE0, 0x48C7D4, 0xFFFFFF
        });

        private static ColorPalette palette(int[] rgb) {
            final com.jediterm.core.Color[] colors = new com.jediterm.core.Color[16];
            for (int i = 0; i < 16; i++) {
                colors[i] = new com.jediterm.core.Color((rgb[i] >> 16) & 0xFF, (rgb[i] >> 8) & 0xFF, rgb[i] & 0xFF);
            }
            return new ColorPalette() {
                @Override protected com.jediterm.core.Color getForegroundByColorIndex(int index) {
                    return colors[Math.max(0, Math.min(15, index))];
                }
                @Override protected com.jediterm.core.Color getBackgroundByColorIndex(int index) {
                    return colors[Math.max(0, Math.min(15, index))];
                }
            };
        }

        private static com.jediterm.core.Color jeditermColor(Color c) {
            return new com.jediterm.core.Color(c.getRed(), c.getGreen(), c.getBlue());
        }

        private static TerminalColor termColor(Color c) {
            return TerminalColor.rgb(c.getRed(), c.getGreen(), c.getBlue());
        }

        static boolean isDarkEffective(boolean followTheme, boolean isLight) {
            return followTheme ? AppTheme.current().dark : !isLight;
        }

        static Color resolveBg(boolean followTheme, boolean isLight) {
            AppTheme.Spec spec = AppTheme.current();
            if (followTheme) return spec.dark ? spec.termBg : spec.bg;
            return isLight ? new Color(0xFF, 0xFF, 0xFF) : new Color(0x1E, 0x1F, 0x22);
        }

        static Color resolveFg(boolean followTheme, boolean isLight) {
            AppTheme.Spec spec = AppTheme.current();
            if (followTheme) return spec.dark ? spec.termFg : spec.text;
            return isLight ? new Color(0x1F, 0x23, 0x28) : new Color(0xBC, 0xBE, 0xC4);
        }

        String fontFamily, cjkFontFamily;
        int size, bufferLines;
        boolean followAppTheme, light, ctrlVPaste, copyOnSelect;
        private final TerminalColor dynamicFg = new TerminalColor(() -> jeditermColor(fgColor()));
        private final TerminalColor dynamicBg = new TerminalColor(() -> jeditermColor(bgColor()));
        private final TextStyle dynamicDefaultStyle = new TextStyle(dynamicFg, dynamicBg);

        Settings(String fontFamily, String cjkFontFamily, int size, int bufferLines, boolean followAppTheme, boolean light, boolean ctrlVPaste, boolean copyOnSelect) {
            update(fontFamily, cjkFontFamily, size, bufferLines, followAppTheme, light, ctrlVPaste, copyOnSelect);
        }

        void update(String fontFamily, String cjkFontFamily, int size, int bufferLines, boolean followAppTheme, boolean light, boolean ctrlVPaste, boolean copyOnSelect) {
            this.fontFamily = fontFamily == null || fontFamily.trim().isEmpty() ? TerminalSupport.defaultMonoFont() : fontFamily.trim();
            this.cjkFontFamily = cjkFontFamily == null || cjkFontFamily.trim().isEmpty() ? TerminalSupport.defaultCjkFont() : cjkFontFamily.trim();
            this.size = Math.max(MIN_FONT_SIZE, Math.min(MAX_FONT_SIZE, size));
            this.bufferLines = Math.max(MIN_BUFFER_LINES, Math.min(MAX_BUFFER_LINES, bufferLines));
            this.followAppTheme = followAppTheme;
            this.light = light;
            this.ctrlVPaste = ctrlVPaste;
            this.copyOnSelect = copyOnSelect;
        }

        boolean effectiveDark() { return isDarkEffective(followAppTheme, light); }
        Color bgColor() { return resolveBg(followAppTheme, light); }
        Color fgColor() { return resolveFg(followAppTheme, light); }

        @Override public float getTerminalFontSize() { return size; }
        @Override public Font getTerminalFont() { return new Font(fontFamily, Font.PLAIN, size); }
        @Override public float getLineSpacing() { return 1.12f; }
        @Override public ColorPalette getTerminalColorPalette() {
            return effectiveDark() ? ANDROID_STUDIO_DARK_PALETTE : ANDROID_STUDIO_LIGHT_PALETTE;
        }
        @Override public TerminalColor getDefaultForeground() {
            return dynamicFg;
        }
        @Override public TerminalColor getDefaultBackground() {
            return dynamicBg;
        }
        @Override public TextStyle getDefaultStyle() {
            return dynamicDefaultStyle;
        }
        @Override public boolean useInverseSelectionColor() { return false; }
        @Override public TextStyle getSelectionColor() {
            AppTheme.Spec spec = AppTheme.current();
            Color selBg = followAppTheme ? spec.selectionBg
                : (effectiveDark() ? new Color(0x21, 0x42, 0x83) : new Color(0xA6, 0xD2, 0xFF));
            return new TextStyle(null, termColor(selBg));
        }
        @Override public TextStyle getFoundPatternColor() {
            AppTheme.Spec spec = AppTheme.current();
            Color matchFg = effectiveDark() ? new Color(0x1E, 0x1F, 0x22) : new Color(0x1F, 0x23, 0x28);
            return new TextStyle(termColor(matchFg), termColor(spec.matchCurrent));
        }
        @Override public TextStyle getHyperlinkColor() {
            AppTheme.Spec spec = AppTheme.current();
            Color link = followAppTheme ? spec.syntaxLink
                : (effectiveDark() ? new Color(0x56, 0xA8, 0xF5) : new Color(0x04, 0x51, 0xA5));
            return new TextStyle(termColor(link), getDefaultBackground());
        }
        @Override public int getBufferMaxLinesCount() { return bufferLines; }
        @Override public boolean copyOnSelect() { return copyOnSelect; }
        @Override public boolean useAntialiasing() { return true; }
        @Override public TerminalActionPresentation getCopyActionPresentation() {
            return new TerminalActionPresentation("复制", Platform.windows()
                ? Arrays.asList(KeyStroke.getKeyStroke("ctrl shift C"), KeyStroke.getKeyStroke("ctrl INSERT"))
                : Collections.singletonList(KeyStroke.getKeyStroke("meta C")));
        }
        @Override public TerminalActionPresentation getPasteActionPresentation() {
            return new TerminalActionPresentation("粘贴", Platform.windows()
                ? Arrays.asList(KeyStroke.getKeyStroke("ctrl shift V"), KeyStroke.getKeyStroke("shift INSERT"))
                : Collections.singletonList(KeyStroke.getKeyStroke("meta V")));
        }
        @Override public TerminalActionPresentation getFindActionPresentation() {
            return new TerminalActionPresentation("查找输出",
                KeyStroke.getKeyStroke((Platform.windows() ? "ctrl shift " : "meta ") + "F"));
        }
        @Override public TerminalActionPresentation getClearBufferActionPresentation() {
            return new TerminalActionPresentation("清空滚动记录",
                KeyStroke.getKeyStroke((Platform.windows() ? "ctrl shift " : "meta ") + "K"));
        }
    }
}
