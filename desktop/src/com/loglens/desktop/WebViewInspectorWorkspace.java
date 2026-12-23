package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-app chrome://inspect/#devices workspace powered by pure-ADB CDP discovery,
 * Origin-stripping loopback CDP relay, and embedded cross-platform JBR-JCEF Chromium DevTools.
 */
final class WebViewInspectorWorkspace extends JPanel {
    private static final class DevToolsTab {
        final WebViewDiscovery.Target target;
        final JPanel panel;
        final JcefRuntime.BrowserHandle browser;
        final String devToolsUrl;
        JFrame detachedFrame;

        DevToolsTab(WebViewDiscovery.Target target, JPanel panel, JcefRuntime.BrowserHandle browser, String devToolsUrl) {
            this.target = target;
            this.panel = panel;
            this.browser = browser;
            this.devToolsUrl = devToolsUrl;
        }
    }

    private static final class TrackWidthList extends JPanel implements Scrollable {
        TrackWidthList() { setLayout(new BoxLayout(this, BoxLayout.Y_AXIS)); setOpaque(false); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return Math.max(80, r.height - 32); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    final Desktop owner;
    final NetworkWorkspace network;
    final WebViewDiscovery discovery;
    final CdpWsProxy cdpProxy = new CdpWsProxy();
    final JTabbedPane tabs = new JTabbedPane();
    final JComboBox<Desktop.DeviceInfo> devicePicker = new JComboBox<>();
    final JTextField filterField = new JTextField(16);
    final JCheckBox hideBlankCheck = new JCheckBox("隐藏空白页", true);
    final JButton refreshBtn = ToolLayout.action("刷新", this::scanNow);
    final JButton forwardBtn = ToolLayout.action("端口转发", this::openForwardDialog);
    final JCheckBox autoRefresh = new JCheckBox("自动 (3s)", true);
    final JLabel summaryLabel = new JLabel("等待扫描 Android 设备上的 WebView / Chrome 页面…");
    final JLabel runtimeBadge = new JLabel();
    final JPanel listContainer = new TrackWidthList();
    JScrollPane listScroll;
    final JPanel mainCard = new JPanel(new BorderLayout(0, 0));
    final JPanel cardSubHeader = new JPanel(new BorderLayout(10, 0));
    final List<WebViewDiscovery.ReverseRule> reverseRules = new ArrayList<>();
    final List<DevToolsTab> openDevTools = new ArrayList<>();
    final Set<String> expandedBlankGroups = new HashSet<>();
    final JPanel tabTrailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 2));
    final JButton tabReloadBtn = compactTabAction("刷新", "restart", "刷新当前 DevTools 调试视图", this::reloadActiveDevTools);
    final JButton tabPopoutBtn = compactTabAction("独立窗口", "export", "拆出到独立大窗口（适合双屏对照）", this::detachActiveDevTools);
    final JButton tabSidebarBtn = compactTabAction("侧边栏", "split", "展开或收起左侧导航栏", this::toggleLeftSidebar);

    private final ExecutorService scanWork = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "loglens-webview-scan");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean scanning = new AtomicBoolean(false);
    private final javax.swing.Timer pollTimer;
    private boolean syncingDevices;
    private boolean pageActive;
    private boolean sidebarAutoCollapsed;
    private boolean sidebarWasExpanded;
    private WebViewDiscovery.DeviceSnapshot lastSnapshot;

    WebViewInspectorWorkspace(NetworkWorkspace network) {
        super(new BorderLayout(0, 8));
        this.network = network;
        this.owner = network.owner;
        this.discovery = new WebViewDiscovery(owner.adb);
        setName("tool-page-webview");
        setOpaque(true);
        setBackground(Desktop.BG);

        tabs.setName("webview-tabs");
        tabs.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabs.putClientProperty("JTabbedPane.tabType", "underlined");
        tabs.putClientProperty("JTabbedPane.hasFullBorder", false);
        tabTrailing.setOpaque(true);
        tabTrailing.setBackground(Desktop.BG);
        tabTrailing.add(tabReloadBtn);
        tabTrailing.add(tabPopoutBtn);
        tabTrailing.add(tabSidebarBtn);
        tabTrailing.setVisible(false);
        tabs.putClientProperty("JTabbedPane.trailingComponent", tabTrailing);
        tabs.addChangeListener(e -> onTabChanged());

        JPanel devicesPage = buildDevicesPage();
        tabs.addTab("设备与页面", devicesPage);
        add(tabs, BorderLayout.CENTER);

        pollTimer = new javax.swing.Timer(3000, e -> {
            if (pageActive && autoRefresh.isSelected() && tabs.getSelectedIndex() == 0 && !owner.qa) {
                scanNow();
            }
        });
        pollTimer.setRepeats(true);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { cdpProxy.close(); } catch (Throwable ignored) {}
            try { discovery.dispose(); } catch (Throwable ignored) {}
            try { JcefRuntime.shutdown(); } catch (Throwable ignored) {}
        }, "loglens-webview-cleanup"));

        syncDevices();
        updateRuntimeBadge();
        renderEmptyState("连接 Android 设备后点击「刷新」，自动发现 Chrome 与 App 内嵌 WebView 页面。", false);
        applyTheme();
    }

    private JPanel buildDevicesPage() {
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setOpaque(false);
        root.setBorder(new EmptyBorder(10, 0, 0, 0));

        // Clean single-row flat toolbar (no heavy nested border box)
        JPanel toolbar = new JPanel(new BorderLayout(10, 0));
        toolbar.setOpaque(false);

        JPanel leftBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        leftBar.setOpaque(false);
        devicePicker.setName("webview-device-picker");
        devicePicker.setPreferredSize(new Dimension(210, 32));
        devicePicker.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object val, int idx, boolean sel, boolean focus) {
                super.getListCellRendererComponent(list, val, idx, sel, focus);
                if (val instanceof Desktop.DeviceInfo) {
                    Desktop.DeviceInfo d = (Desktop.DeviceInfo) val;
                    setText(d.label + (d.online ? " · 在线" : " · 离线"));
                } else {
                    setText("未检测到 Android 设备");
                }
                setBorder(new EmptyBorder(4, 8, 4, 8));
                return this;
            }
        });
        devicePicker.addActionListener(e -> {
            if (!syncingDevices && pageActive) scanNow();
        });

        filterField.putClientProperty("JTextField.placeholderText", "过滤页面标题、包名或 URL…");
        filterField.putClientProperty("JTextField.showClearButton", true);
        filterField.putClientProperty("JTextField.leadingIcon", new StudioIcon("search"));
        filterField.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        filterField.setPreferredSize(new Dimension(236, 32));
        Desktop.changed(filterField, () -> {
            if (lastSnapshot != null) renderSnapshotView(lastSnapshot);
        });

        hideBlankCheck.setOpaque(false);
        hideBlankCheck.setFocusable(false);
        hideBlankCheck.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        hideBlankCheck.setToolTipText("隐藏 about:blank 与空白内联脚本页，突出业务页面");
        hideBlankCheck.addActionListener(e -> {
            if (lastSnapshot != null) renderSnapshotView(lastSnapshot);
        });

        leftBar.add(devicePicker);
        leftBar.add(filterField);
        leftBar.add(hideBlankCheck);
        toolbar.add(leftBar, BorderLayout.CENTER);

        JPanel rightBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        rightBar.setOpaque(false);
        autoRefresh.setOpaque(false);
        autoRefresh.setFocusable(false);
        autoRefresh.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        refreshBtn.setIcon(new StudioIcon("restart"));
        refreshBtn.setIconTextGap(5);
        forwardBtn.setIcon(new StudioIcon("link"));
        forwardBtn.setIconTextGap(5);
        rightBar.add(autoRefresh);
        rightBar.add(forwardBtn);
        rightBar.add(refreshBtn);
        toolbar.add(rightBar, BorderLayout.EAST);

        // Single clean white card with flush subtle status header + edge-to-edge list rows
        mainCard.setOpaque(true);
        cardSubHeader.setOpaque(true);
        summaryLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        runtimeBadge.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        cardSubHeader.add(summaryLabel, BorderLayout.WEST);
        cardSubHeader.add(runtimeBadge, BorderLayout.EAST);

        listScroll = new JScrollPane(listContainer);
        listScroll.setBorder(null);
        listScroll.setOpaque(false);
        listScroll.getViewport().setOpaque(false);
        listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        listScroll.getVerticalScrollBar().setUnitIncrement(24);

        mainCard.add(cardSubHeader, BorderLayout.NORTH);
        mainCard.add(listScroll, BorderLayout.CENTER);

        root.add(toolbar, BorderLayout.NORTH);
        root.add(mainCard, BorderLayout.CENTER);
        return root;
    }

    void onPageShown() {
        pageActive = true;
        syncDevices();
        onTabChanged();
        if (!owner.qa) {
            pollTimer.start();
            scanNow();
        }
    }

    void onPageHidden() {
        pageActive = false;
        pollTimer.stop();
        restoreSidebarIfCollapsed();
        syncBrowserVisibility();
    }

    boolean isInspectingTab() {
        return tabs.getSelectedIndex() > 0;
    }

    private void onTabChanged() {
        boolean inspecting = isInspectingTab();
        tabTrailing.setVisible(inspecting);
        if (pageActive && owner.workspace != null) {
            if (inspecting) {
                if (!sidebarAutoCollapsed && owner.workspace.expanded) {
                    sidebarWasExpanded = true;
                    sidebarAutoCollapsed = true;
                    owner.workspace.expanded = false;
                    owner.workspace.revalidate();
                    owner.workspace.doLayout();
                    owner.workspace.repaint();
                }
            } else {
                restoreSidebarIfCollapsed();
            }
        }
        network.refreshWebViewChrome();
        syncBrowserVisibility();
    }

    private void restoreSidebarIfCollapsed() {
        if (sidebarAutoCollapsed && owner.workspace != null) {
            owner.workspace.expanded = sidebarWasExpanded;
            sidebarAutoCollapsed = false;
            owner.workspace.revalidate();
            owner.workspace.doLayout();
            owner.workspace.repaint();
        }
    }

    private void toggleLeftSidebar() {
        if (owner.workspace == null) return;
        sidebarAutoCollapsed = false;
        owner.workspace.expanded = !owner.workspace.expanded;
        owner.workspace.revalidate();
        owner.workspace.doLayout();
        owner.workspace.repaint();
    }

    private static JButton compactTabAction(String text, String icon, String tip, Runnable action) {
        JButton b = new JButton(text, new StudioIcon(icon));
        b.setFocusable(false);
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        b.setForeground(Desktop.MUTED);
        b.setIconTextGap(4);
        b.setMargin(new Insets(3, 8, 3, 8));
        b.setToolTipText(tip);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { b.setForeground(Desktop.TEXT); }
            @Override public void mouseExited(MouseEvent e) { b.setForeground(Desktop.MUTED); }
        });
        b.addActionListener(e -> action.run());
        return b;
    }

    private DevToolsTab activeDevToolsTab() {
        Component selected = tabs.getSelectedComponent();
        for (DevToolsTab t : openDevTools) {
            if (t.panel == selected) return t;
        }
        return null;
    }

    private void reloadActiveDevTools() {
        DevToolsTab t = activeDevToolsTab();
        if (t != null && t.browser != null) {
            t.browser.loadURL(t.devToolsUrl);
        }
    }

    private void detachActiveDevTools() {
        DevToolsTab entry = activeDevToolsTab();
        if (entry == null || entry.detachedFrame != null) return;
        int idx = tabs.indexOfComponent(entry.panel);
        if (idx >= 0) tabs.removeTabAt(idx);

        JFrame pop = new JFrame("WebView DevTools · " + abbreviate(entry.target.displayTitle(), 48));
        pop.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        pop.setSize(1280, 820);
        pop.setLocationRelativeTo(owner.frame);
        if (owner.frame != null && owner.frame.getIconImage() != null) {
            pop.setIconImage(owner.frame.getIconImage());
        }

        JPanel shell = new JPanel(new BorderLayout(0, 0));
        shell.setBackground(Desktop.BG);

        JPanel popBar = new JPanel(new BorderLayout(8, 0));
        popBar.setOpaque(true);
        AppTheme.Spec theme = AppTheme.current();
        popBar.setBackground(theme.dark ? theme.panel : new Color(0xF8, 0xFA, 0xFC));
        popBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            new EmptyBorder(5, 12, 5, 12)));
        JLabel popTitle = new JLabel(abbreviate(
            (entry.target.packageName.isEmpty() ? entry.target.socketName : entry.target.packageName)
                + " · " + entry.target.displayTitle(), 84));
        popTitle.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        popTitle.setForeground(Desktop.TEXT);
        popBar.add(popTitle, BorderLayout.WEST);

        JPanel popBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        popBtns.setOpaque(false);
        popBtns.add(ToolLayout.action("刷新", () -> {
            if (entry.browser != null) entry.browser.loadURL(entry.devToolsUrl);
        }));
        popBtns.add(ToolLayout.action("收回端内", () -> redockDevTools(entry)));
        popBar.add(popBtns, BorderLayout.EAST);

        shell.add(popBar, BorderLayout.NORTH);
        shell.add(entry.panel, BorderLayout.CENTER);
        pop.setContentPane(shell);
        entry.detachedFrame = pop;

        pop.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                if (entry.detachedFrame == pop) {
                    entry.detachedFrame = null;
                    closeInspectorTab(entry);
                }
            }
        });
        pop.setVisible(true);
        if (entry.browser != null) {
            entry.browser.setWindowVisibility(true);
            if (entry.browser.component() != null) entry.browser.component().setVisible(true);
        }
        onTabChanged();
    }

    private void redockDevTools(DevToolsTab entry) {
        if (entry == null || entry.detachedFrame == null) return;
        JFrame pop = entry.detachedFrame;
        entry.detachedFrame = null;
        pop.getContentPane().remove(entry.panel);
        pop.dispose();

        String shortTitle = abbreviate(entry.target.displayTitle(), 20);
        tabs.addTab(shortTitle, entry.panel);
        int idx = tabs.indexOfComponent(entry.panel);
        tabs.setTabComponentAt(idx, closableTabHeader(shortTitle, entry.target.url, () -> closeInspectorTab(entry)));
        tabs.setSelectedComponent(entry.panel);
        onTabChanged();
    }

    void syncDevices() {
        syncingDevices = true;
        try {
            String prevSerial = selectedSerial();
            if (prevSerial.isEmpty() && owner.active != null && owner.active.serial != null) {
                prevSerial = owner.active.serial;
            }
            devicePicker.removeAllItems();
            Desktop.DeviceInfo toSelect = null;
            for (Desktop.DeviceInfo info : owner.available) {
                if (info == null || info.ios()) continue;
                devicePicker.addItem(info);
                if (info.serial.equals(prevSerial) || (toSelect == null && info.online)) {
                    toSelect = info;
                }
            }
            if (toSelect != null) devicePicker.setSelectedItem(toSelect);
        } finally {
            syncingDevices = false;
        }
    }

    String selectedSerial() {
        Object sel = devicePicker.getSelectedItem();
        return sel instanceof Desktop.DeviceInfo ? ((Desktop.DeviceInfo) sel).serial : "";
    }

    String selectedModel() {
        Object sel = devicePicker.getSelectedItem();
        return sel instanceof Desktop.DeviceInfo ? ((Desktop.DeviceInfo) sel).label : "";
    }

    void scanNow() {
        if (owner.qa) return;
        syncDevices();
        String serial = selectedSerial();
        String model = selectedModel();
        if (serial.isEmpty()) {
            summaryLabel.setText("未检测到在线 Android 设备");
            renderEmptyState("未检测到 Android 设备。请通过 USB 或无线调试连接设备，LogLens 会自动扫描可调试的 WebView 与 Chrome 页面。", false);
            return;
        }
        if (!scanning.compareAndSet(false, true)) return;
        refreshBtn.setEnabled(false);
        summaryLabel.setText("正在扫描 " + model + " 上的可调试页面…");
        scanWork.submit(() -> {
            WebViewDiscovery.DeviceSnapshot snap = discovery.scanDevice(serial, model);
            SwingUtilities.invokeLater(() -> {
                scanning.set(false);
                refreshBtn.setEnabled(true);
                applySnapshot(snap);
            });
        });
    }

    /** Also used by automated tests with fixture snapshots. */
    void applySnapshot(WebViewDiscovery.DeviceSnapshot snap) {
        this.lastSnapshot = snap;
        if (snap == null) return;
        renderSnapshotView(snap);
    }

    private void renderSnapshotView(WebViewDiscovery.DeviceSnapshot snap) {
        if (snap.error != null && !snap.error.isEmpty()) {
            summaryLabel.setText("扫描失败：" + snap.error);
            renderEmptyState("扫描设备失败：" + snap.error, true);
            return;
        }
        int totalTargets = 0;
        for (WebViewDiscovery.BrowserGroup g : snap.groups) totalTargets += g.targets.size();
        if (snap.groups.isEmpty()) {
            summaryLabel.setText(snap.model + " (" + snap.serial + ") · 暂未发现可调试进程");
            renderEmptyState(
                "当前设备暂未发现可调试的 WebView / Chrome 页面。\n\n"
                + "排查建议：\n"
                + "1. 在手机上打开 Chrome 或进入 App 含 H5 / WebView 的界面；\n"
                + "2. 确认目标 App 已开启 WebView.setWebContentsDebuggingEnabled(true)（Debug 包默认开启）；\n"
                + "3. 点击右上角「刷新」或保持「自动 (3s)」开启，页面出现后会自动列出。",
                false
            );
            return;
        }
        summaryLabel.setText(snap.model + " · " + snap.groups.size() + " 个可调试进程 · 共 " + totalTargets + " 个页面（双击任意行即可审查）");
        renderGroups(snap.groups);
    }

    private void renderEmptyState(String text, boolean isError) {
        listContainer.removeAll();
        JPanel box = new JPanel(new GridBagLayout());
        box.setOpaque(false);
        box.setBorder(new EmptyBorder(40, 32, 40, 32));
        box.setAlignmentX(LEFT_ALIGNMENT);

        JTextArea msg = new JTextArea(text);
        msg.setEditable(false);
        msg.setOpaque(false);
        msg.setLineWrap(true);
        msg.setWrapStyleWord(true);
        msg.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        msg.setForeground(isError ? Desktop.RED : Desktop.MUTED);
        msg.setPreferredSize(new Dimension(560, 110));
        box.add(msg);
        listContainer.add(box);
        listContainer.add(Box.createVerticalGlue());
        listContainer.revalidate();
        listContainer.repaint();
    }

    static boolean isBlankOrNoise(WebViewDiscovery.Target t) {
        String u = t.url == null ? "" : t.url.trim().toLowerCase(Locale.ROOT);
        String ti = t.title == null ? "" : t.title.trim().toLowerCase(Locale.ROOT);
        if (u.isEmpty() || u.equals("about:blank") || u.startsWith("about:blank#") || u.startsWith("about:blank?")) return true;
        if (u.startsWith("data:text/html") && (ti.isEmpty() || ti.startsWith("data:text/html"))) return true;
        return false;
    }

    private void renderGroups(List<WebViewDiscovery.BrowserGroup> groups) {
        Point prevViewPos = listScroll != null ? listScroll.getViewport().getViewPosition() : new Point(0, 0);
        String keyword = filterField.getText() == null ? "" : filterField.getText().trim().toLowerCase(Locale.ROOT);
        boolean hideBlank = hideBlankCheck.isSelected();

        listContainer.removeAll();
        AppTheme.Spec theme = AppTheme.current();
        int shownGroups = 0;

        for (int gi = 0; gi < groups.size(); gi++) {
            WebViewDiscovery.BrowserGroup g = groups.get(gi);
            boolean pkgMatches = !keyword.isEmpty() && g.displayHeader().toLowerCase(Locale.ROOT).contains(keyword);

            List<WebViewDiscovery.Target> primary = new ArrayList<>();
            List<WebViewDiscovery.Target> blanks = new ArrayList<>();
            for (WebViewDiscovery.Target t : g.targets) {
                boolean match = keyword.isEmpty() || pkgMatches
                    || (t.title != null && t.title.toLowerCase(Locale.ROOT).contains(keyword))
                    || (t.url != null && t.url.toLowerCase(Locale.ROOT).contains(keyword));
                if (!match) continue;
                if (isBlankOrNoise(t)) blanks.add(t);
                else primary.add(t);
            }
            if (!keyword.isEmpty() && primary.isEmpty() && blanks.isEmpty() && !pkgMatches) continue;
            shownGroups++;

            // Flush section header strip for each App / Browser process
            JPanel sectionHeader = new JPanel(new BorderLayout(10, 0));
            sectionHeader.setOpaque(true);
            sectionHeader.setBackground(theme.dark
                ? AppTheme.blend(theme.panel, theme.bg, 0.45f)
                : new Color(0xF6, 0xF8, 0xFB));
            sectionHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(gi == 0 ? 0 : 1, 0, 1, 0, Desktop.BORDER),
                new EmptyBorder(9, 16, 9, 16)));
            sectionHeader.setAlignmentX(LEFT_ALIGNMENT);
            sectionHeader.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));

            JPanel leftHead = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
            leftHead.setOpaque(false);
            JLabel pkgLbl = new JLabel(g.packageName != null && !g.packageName.isEmpty() ? g.packageName : g.socketName);
            pkgLbl.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 13));
            pkgLbl.setForeground(Desktop.TEXT);
            pkgLbl.setIcon(new StudioIcon("browser"));
            pkgLbl.setIconTextGap(7);
            leftHead.add(pkgLbl);

            String metaText = "";
            if (g.browserVersion != null && !g.browserVersion.isEmpty()) metaText += g.browserVersion;
            if (g.pid > 0) metaText += (metaText.isEmpty() ? "" : " · ") + "PID " + g.pid;
            metaText += (metaText.isEmpty() ? "" : " · ") + g.targets.size() + " 页";
            JLabel metaLbl = new JLabel(metaText);
            metaLbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
            metaLbl.setForeground(Desktop.MUTED);
            leftHead.add(metaLbl);
            sectionHeader.add(leftHead, BorderLayout.WEST);

            // Show "Open URL" only for real browser sockets (chrome_devtools_remote), not embedded App WebViews
            if (g.socketName.startsWith("chrome_devtools_remote")) {
                JPanel openRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
                openRow.setOpaque(false);
                JTextField newUrl = new JTextField(18);
                newUrl.putClientProperty("JTextField.placeholderText", "在手机 Chrome 中打开网址…");
                newUrl.setPreferredSize(new Dimension(210, 28));
                JButton openBtn = ToolLayout.action("打开", () -> {
                    String u = newUrl.getText().trim();
                    if (u.isEmpty()) return;
                    scanWork.submit(() -> {
                        try {
                            discovery.openNewTab(g, u);
                            SwingUtilities.invokeLater(() -> {
                                newUrl.setText("");
                                scanNow();
                            });
                        } catch (Exception ex) {
                            SwingUtilities.invokeLater(() -> owner.globalMessage("打开页面失败：" + ex.getMessage()));
                        }
                    });
                });
                newUrl.addActionListener(e -> openBtn.doClick());
                openRow.add(newUrl);
                openRow.add(openBtn);
                sectionHeader.add(openRow, BorderLayout.EAST);
            }
            listContainer.add(sectionHeader);

            String groupKey = g.serial + "|" + g.socketName;
            boolean showBlanksHere = !hideBlank || expandedBlankGroups.contains(groupKey) || !keyword.isEmpty();

            List<WebViewDiscovery.Target> displayList = new ArrayList<>(primary);
            if (showBlanksHere) displayList.addAll(blanks);

            if (displayList.isEmpty() && blanks.isEmpty()) {
                JLabel none = new JLabel("当前进程暂无已打开的可调试页面");
                none.setForeground(Desktop.MUTED);
                none.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
                none.setBorder(new EmptyBorder(14, 20, 14, 20));
                none.setAlignmentX(LEFT_ALIGNMENT);
                listContainer.add(none);
            } else {
                for (int ti = 0; ti < displayList.size(); ti++) {
                    boolean lastRow = (ti == displayList.size() - 1) && (blanks.isEmpty() || showBlanksHere);
                    listContainer.add(buildTargetRow(displayList.get(ti), theme, !lastRow));
                }
                // Collapsed quiet disclosure bar for hidden about:blank / data: pages
                if (!blanks.isEmpty() && hideBlank && keyword.isEmpty()) {
                    boolean expanded = expandedBlankGroups.contains(groupKey);
                    JPanel toggleRow = new JPanel(new BorderLayout());
                    toggleRow.setOpaque(false);
                    toggleRow.setBorder(new EmptyBorder(6, 16, 8, 16));
                    toggleRow.setAlignmentX(LEFT_ALIGNMENT);
                    toggleRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
                    String labelText = expanded
                        ? "收起 " + blanks.size() + " 个空白 / 内联脚本页"
                        : "显示已折叠的 " + blanks.size() + " 个空白 / 内联脚本页（about:blank）";
                    JButton toggleBtn = ghostLink(labelText, Desktop.MUTED, theme.accent, () -> {
                        if (expanded) expandedBlankGroups.remove(groupKey);
                        else expandedBlankGroups.add(groupKey);
                        if (lastSnapshot != null) renderSnapshotView(lastSnapshot);
                    });
                    toggleRow.add(toggleBtn, BorderLayout.WEST);
                    listContainer.add(toggleRow);
                }
            }
        }

        if (shownGroups == 0) {
            renderEmptyState("未找到匹配「" + filterField.getText().trim() + "」的页面，请调整搜索关键字。", false);
            return;
        }

        listContainer.add(Box.createVerticalGlue());
        listContainer.revalidate();
        listContainer.repaint();
        if (listScroll != null) {
            SwingUtilities.invokeLater(() -> {
                JViewport vp = listScroll.getViewport();
                int maxY = Math.max(0, listContainer.getPreferredSize().height - vp.getHeight());
                vp.setViewPosition(new Point(0, Math.min(prevViewPos.y, maxY)));
            });
        }
    }

    static String abbreviate(String raw, int maxChars) {
        if (raw == null) return "";
        String clean = raw.replaceAll("\\s+", " ").trim()
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            .replace("&quot;", "\"").replace("&#39;", "'");
        if (clean.length() <= maxChars) return clean;
        return clean.substring(0, Math.max(1, maxChars - 1)) + "…";
    }

    private JPanel buildTargetRow(WebViewDiscovery.Target t, AppTheme.Spec theme, boolean bottomDivider) {
        final Color normalBg = theme.dark ? theme.panel : Color.WHITE;
        final Color hoverBg = theme.dark ? AppTheme.blend(theme.panel, theme.accent, 0.09f) : new Color(0xF8, 0xFA, 0xFD);
        final boolean blank = isBlankOrNoise(t);

        JPanel row = new JPanel(new BorderLayout(14, 0));
        row.setOpaque(true);
        row.setBackground(normalBg);
        row.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, bottomDivider ? 1 : 0, 0,
                theme.dark ? AppTheme.blend(theme.panel, theme.border, 0.65f) : new Color(0xEF, 0xF2, 0xF7)),
            new EmptyBorder(10, 18, 10, 16)));
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));

        // Left status indicator dot (green for real page, muted slate for about:blank)
        JComponent dot = new JComponent() {
            @Override public Dimension getPreferredSize() { return new Dimension(8, 36); }
            @Override protected void paintComponent(Graphics raw) {
                Graphics2D g = (Graphics2D) raw.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(blank
                    ? (theme.dark ? new Color(0x64, 0x74, 0x8B) : new Color(0xCB, 0xD5, 0xE1))
                    : new Color(0x16, 0xA3, 0x4A));
                g.fillOval(0, 6, 7, 7);
                g.dispose();
            }
        };
        row.add(dot, BorderLayout.WEST);

        // Center: title + subtle meta + URL
        JPanel info = new JPanel(new BorderLayout(0, 3));
        info.setOpaque(false);
        info.setMinimumSize(new Dimension(60, 36));

        JPanel titleLine = new JPanel(new BorderLayout(8, 0));
        titleLine.setOpaque(false);

        String fullTitle = t.displayTitle();
        JLabel title = new JLabel(abbreviate(fullTitle, 64));
        title.setFont(new Font("Microsoft YaHei UI", blank ? Font.PLAIN : Font.BOLD, 13));
        title.setForeground(blank ? Desktop.MUTED : Desktop.TEXT);
        title.setToolTipText(abbreviate(fullTitle, 320));
        title.setMinimumSize(new Dimension(40, 18));
        titleLine.add(title, BorderLayout.CENTER);

        StringBuilder metaText = new StringBuilder(t.type);
        if (t.width > 0 && t.height > 0) metaText.append(" · ").append(t.width).append("×").append(t.height);
        JLabel meta = new JLabel(metaText.toString());
        meta.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        meta.setForeground(Desktop.MUTED);
        titleLine.add(meta, BorderLayout.EAST);

        String fullUrl = (t.url == null || t.url.isEmpty()) ? "about:blank" : t.url;
        JLabel urlLbl = new JLabel(abbreviate(fullUrl, 96));
        urlLbl.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        urlLbl.setForeground(theme.dark ? new Color(0x8B, 0x95, 0xA5) : new Color(0x64, 0x74, 0x8B));
        urlLbl.setToolTipText(abbreviate(fullUrl, 400));
        urlLbl.setMinimumSize(new Dimension(40, 15));

        info.add(titleLine, BorderLayout.NORTH);
        info.add(urlLbl, BorderLayout.SOUTH);
        row.add(info, BorderLayout.CENTER);

        // Right: refined, restrained actions (soft tinted "审查" pill + quiet ghost "前置" / "关闭")
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        actions.setOpaque(false);

        JButton inspectBtn = new JButton("审查");
        inspectBtn.setName("webview-inspect-" + t.id);
        inspectBtn.setFocusable(false);
        inspectBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        inspectBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        inspectBtn.setMargin(new Insets(4, 13, 4, 13));
        inspectBtn.putClientProperty("FlatLaf.style", theme.dark
            ? "arc: 7; background: " + AppTheme.hex(AppTheme.blend(theme.panel, theme.accent, 0.22f))
                + "; foreground: " + AppTheme.hex(theme.accent)
                + "; hoverBackground: " + AppTheme.hex(theme.accent)
                + "; hoverForeground: #FFFFFF; borderWidth: 0"
            : "arc: 7; background: #EEF4FF; foreground: #2563EB; hoverBackground: #2563EB; hoverForeground: #FFFFFF; borderWidth: 0");
        inspectBtn.addActionListener(e -> openInspectorTab(t));

        JButton focusBtn = ghostLink("前置", Desktop.MUTED, Desktop.TEXT, () -> scanWork.submit(() -> {
            try { discovery.activateTarget(t); }
            catch (Exception ex) { SwingUtilities.invokeLater(() -> owner.globalMessage("前置失败：" + ex.getMessage())); }
        }));
        JButton closeBtn = ghostLink("关闭", Desktop.MUTED, Desktop.RED, () -> scanWork.submit(() -> {
            try {
                discovery.closeTarget(t);
                SwingUtilities.invokeLater(this::scanNow);
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> owner.globalMessage("关闭页面失败：" + ex.getMessage()));
            }
        }));

        actions.add(inspectBtn);
        actions.add(focusBtn);
        actions.add(closeBtn);
        row.add(actions, BorderLayout.EAST);

        // Smooth row hover highlight + double-click row to inspect directly
        MouseAdapter rowHover = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { row.setBackground(hoverBg); }
            @Override public void mouseExited(MouseEvent e) {
                Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), row);
                if (!row.contains(p)) row.setBackground(normalBg);
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    openInspectorTab(t);
                }
            }
        };
        row.addMouseListener(rowHover);
        info.addMouseListener(rowHover);
        title.addMouseListener(rowHover);
        urlLbl.addMouseListener(rowHover);
        return row;
    }

    private static JButton ghostLink(String text, Color fg, Color hoverFg, Runnable action) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        b.setForeground(fg);
        b.setMargin(new Insets(4, 7, 4, 7));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { b.setForeground(hoverFg); }
            @Override public void mouseExited(MouseEvent e) { b.setForeground(fg); }
        });
        b.addActionListener(e -> action.run());
        return b;
    }

    /** Open (or focus existing) embedded Chromium DevTools tab for the given WebView target. */
    void openInspectorTab(WebViewDiscovery.Target target) {
        if (target == null) return;
        for (DevToolsTab existing : openDevTools) {
            if (existing.target.serial.equals(target.serial) && existing.target.id.equals(target.id)) {
                if (existing.detachedFrame != null) {
                    existing.detachedFrame.toFront();
                    existing.detachedFrame.requestFocus();
                } else {
                    tabs.setSelectedComponent(existing.panel);
                }
                return;
            }
        }
        final String devToolsUrl = resolveDevToolsUrl(target);
        JPanel tabPanel = new JPanel(new BorderLayout(0, 0));
        tabPanel.setOpaque(true);
        tabPanel.setBackground(Desktop.BG);

        // Give ~68% width to right-hand DevTools inspector (~780px on 1366w, ~1050px on 1920w)
        int availW = Math.max(1000, owner.root.getWidth() - 60);
        int preferredInspectorW = Math.max(700, Math.min(1080, (int) Math.round(availW * 0.68)));

        final JcefRuntime.BrowserHandle[] handleBox = new JcefRuntime.BrowserHandle[1];
        JcefRuntime.BrowserHandle handle = JcefRuntime.createBrowser(devToolsUrl, preferredInspectorW, () -> {
            JcefRuntime.BrowserHandle h = handleBox[0];
            if (h != null) {
                h.executeJavaScript(JcefRuntime.devToolsSyncScript(AppTheme.current().dark, preferredInspectorW));
            }
        });
        handleBox[0] = handle;
        DevToolsTab entry = new DevToolsTab(target, tabPanel, handle, devToolsUrl);

        if (handle != null && handle.component() != null) {
            tabPanel.add(handle.component(), BorderLayout.CENTER);
        } else {
            JPanel fallback = new JPanel(new GridBagLayout());
            fallback.setOpaque(false);
            JLabel err = new JLabel("<html><center><b>当前运行环境未启用内置 Chromium (JCEF)</b><br><br>"
                + "原因：" + escapeHtml(JcefRuntime.lastError()) + "<br>"
                + "调试地址：<code>" + escapeHtml(devToolsUrl) + "</code></center></html>");
            err.setForeground(Desktop.MUTED);
            fallback.add(err);
            tabPanel.add(fallback, BorderLayout.CENTER);
        }

        openDevTools.add(entry);
        String shortTitle = abbreviate(target.displayTitle(), 20);
        tabs.addTab(shortTitle, tabPanel);
        int idx = tabs.indexOfComponent(tabPanel);
        tabs.setTabComponentAt(idx, closableTabHeader(shortTitle, target.url, () -> closeInspectorTab(entry)));
        tabs.setSelectedComponent(tabPanel);
        updateRuntimeBadge();
        onTabChanged();
    }

    private String resolveDevToolsUrl(WebViewDiscovery.Target target) {
        try {
            String proxiedWs = cdpProxy.rewriteWsParam(target.localPort, target.wsParam());
            return "devtools://devtools/bundled/inspector.html?ws=" + proxiedWs + "&remoteFrontend=true";
        } catch (Exception ex) {
            return buildDevToolsUrl(target);
        }
    }

    static String buildDevToolsUrl(WebViewDiscovery.Target target) {
        return "devtools://devtools/bundled/inspector.html?ws=" + target.wsParam() + "&remoteFrontend=true";
    }

    private JPanel closableTabHeader(String title, String tooltip, Runnable onClose) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        p.setOpaque(false);
        JLabel lbl = new JLabel(title);
        lbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        lbl.setForeground(Desktop.TEXT);
        lbl.setToolTipText(tooltip);
        JButton close = Desktop.icon("close", "关闭此 DevTools 标签页", onClose);
        p.add(lbl);
        p.add(close);
        MouseAdapter select = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                for (int i = 0; i < tabs.getTabCount(); i++) {
                    if (tabs.getTabComponentAt(i) == p) {
                        tabs.setSelectedIndex(i);
                        break;
                    }
                }
            }
        };
        p.addMouseListener(select);
        lbl.addMouseListener(select);
        return p;
    }

    private void closeInspectorTab(DevToolsTab entry) {
        if (entry == null) return;
        openDevTools.remove(entry);
        if (entry.detachedFrame != null) {
            JFrame f = entry.detachedFrame;
            entry.detachedFrame = null;
            f.dispose();
        }
        int idx = tabs.indexOfComponent(entry.panel);
        if (idx >= 0) tabs.removeTabAt(idx);
        if (entry.browser != null) entry.browser.close();
        onTabChanged();
    }

    /** Prevents heavyweight Chromium canvases from bleeding through other LogLens pages or tabs. */
    private void syncBrowserVisibility() {
        Component selected = tabs.getSelectedComponent();
        for (DevToolsTab t : openDevTools) {
            boolean show = t.detachedFrame != null || (pageActive && isShowing() && t.panel == selected);
            if (t.browser != null) {
                t.browser.setWindowVisibility(show);
                if (t.browser.component() != null) {
                    t.browser.component().setVisible(show);
                }
            }
        }
    }

    private void openForwardDialog() {
        String serial = selectedSerial();
        if (serial.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先连接并选择一个 Android 设备。", "端口转发", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JPanel pane = new JPanel(new BorderLayout(0, 10));
        pane.setBorder(new EmptyBorder(12, 14, 12, 14));
        JLabel hint = new JLabel("<html>将手机端 <code>localhost:设备端口</code> 映射到电脑端 <code>localhost:本机端口</code>（基于 <code>adb reverse</code>）。</html>");
        hint.setForeground(Desktop.MUTED);
        pane.add(hint, BorderLayout.NORTH);

        javax.swing.table.DefaultTableModel model = new javax.swing.table.DefaultTableModel(new Object[]{"启用", "手机端口", "电脑本机端口"}, 0) {
            @Override public Class<?> getColumnClass(int col) { return col == 0 ? Boolean.class : Integer.class; }
        };
        for (WebViewDiscovery.ReverseRule r : reverseRules) {
            model.addRow(new Object[]{r.enabled, r.devicePort, r.localPort});
        }
        if (model.getRowCount() == 0) {
            model.addRow(new Object[]{true, 8080, 8080});
        }
        JTable table = new JTable(model);
        table.setRowHeight(28);
        JScrollPane sc = new JScrollPane(table);
        sc.setPreferredSize(new Dimension(420, 170));
        pane.add(sc, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btns.add(ToolLayout.action("+ 添加规则", () -> model.addRow(new Object[]{true, 3000, 3000})));
        btns.add(ToolLayout.action("删除选中", () -> {
            int r = table.getSelectedRow();
            if (r >= 0) model.removeRow(r);
        }));
        pane.add(btns, BorderLayout.SOUTH);

        int res = JOptionPane.showConfirmDialog(owner.frame, pane, "端口转发 (Port Forwarding) · " + selectedModel(),
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
        reverseRules.clear();
        for (int i = 0; i < model.getRowCount(); i++) {
            boolean en = Boolean.TRUE.equals(model.getValueAt(i, 0));
            int dp = toPort(model.getValueAt(i, 1));
            int lp = toPort(model.getValueAt(i, 2));
            if (dp > 0 && lp > 0) reverseRules.add(new WebViewDiscovery.ReverseRule(dp, lp, en));
        }
        scanWork.submit(() -> {
            try {
                discovery.applyReverseRules(serial, reverseRules);
                SwingUtilities.invokeLater(() -> owner.globalMessage("已应用 " + reverseRules.size() + " 条设备端口转发规则"));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> owner.globalMessage("应用端口转发失败：" + ex.getMessage()));
            }
        });
    }

    private static int toPort(Object v) {
        if (v instanceof Number) return ((Number) v).intValue();
        try { return Integer.parseInt(String.valueOf(v).trim()); } catch (Exception e) { return 0; }
    }

    private void updateRuntimeBadge() {
        AppTheme.Spec theme = AppTheme.current();
        if (JcefRuntime.isAvailable()) {
            runtimeBadge.setText("● 内置离线 DevTools 就绪");
            runtimeBadge.setForeground(theme.dark ? new Color(0x6E, 0xE7, 0xB7) : new Color(0x15, 0x80, 0x3D));
        } else {
            runtimeBadge.setText("● 非 JCEF 运行时");
            runtimeBadge.setForeground(theme.dark ? new Color(0xFB, 0xBF, 0x24) : new Color(0xB4, 0x53, 0x09));
        }
    }

    void applyTheme() {
        AppTheme.Spec theme = AppTheme.current();
        setBackground(Desktop.BG);
        tabs.setBackground(Desktop.BG);
        tabTrailing.setBackground(Desktop.BG);
        for (JButton b : new JButton[]{tabReloadBtn, tabPopoutBtn, tabSidebarBtn}) {
            b.setForeground(Desktop.MUTED);
        }
        // Live-sync Light / Dark theme to any open embedded DevTools tabs
        int prefW = Math.max(700, Math.min(1080, (int) Math.round(Math.max(1000, owner.root.getWidth() - 60) * 0.68)));
        String themeJs = JcefRuntime.devToolsSyncScript(theme.dark, prefW);
        for (DevToolsTab t : openDevTools) {
            if (t.browser != null) t.browser.executeJavaScript(themeJs);
        }
        tabs.putClientProperty("FlatLaf.style", "underlineColor: " + AppTheme.hex(theme.accent)
            + "; inactiveUnderlineColor: " + AppTheme.hex(theme.accent)
            + "; tabSelectionHeight: 2; selectedForeground: " + AppTheme.hex(theme.accent));
        mainCard.setBackground(theme.dark ? theme.panel : Color.WHITE);
        mainCard.setBorder(new ToolLayout.CardBorder());
        cardSubHeader.setBackground(theme.dark ? theme.panel : Color.WHITE);
        cardSubHeader.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
            new EmptyBorder(9, 16, 9, 16)));
        summaryLabel.setForeground(Desktop.MUTED);
        autoRefresh.setForeground(Desktop.TEXT);
        hideBlankCheck.setForeground(Desktop.TEXT);
        String btnStyle = theme.dark
            ? "arc: 8; background: " + AppTheme.hex(theme.panel) + "; foreground: " + AppTheme.hex(theme.text) + "; borderColor: " + AppTheme.hex(theme.border)
            : "arc: 8; background: #FFFFFF; foreground: #334155; borderColor: #DCE3EC; hoverBackground: #F4F7FB";
        String comboStyle = theme.dark
            ? "arc: 8; background: " + AppTheme.hex(theme.panel) + "; foreground: " + AppTheme.hex(theme.text) + "; borderColor: " + AppTheme.hex(theme.border)
            : "arc: 8; background: #FFFFFF; foreground: #334155; borderColor: #DCE3EC";
        refreshBtn.putClientProperty("FlatLaf.style", btnStyle);
        forwardBtn.putClientProperty("FlatLaf.style", btnStyle);
        devicePicker.putClientProperty("FlatLaf.style", comboStyle);
        filterField.putClientProperty("FlatLaf.style", comboStyle);
        updateRuntimeBadge();
        if (lastSnapshot != null && !lastSnapshot.groups.isEmpty()) {
            renderSnapshotView(lastSnapshot);
        }
        revalidate();
        repaint();
    }

    void disposeAll() {
        pollTimer.stop();
        for (DevToolsTab t : new ArrayList<>(openDevTools)) {
            closeInspectorTab(t);
        }
        cdpProxy.close();
        discovery.dispose();
        scanWork.shutdownNow();
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
