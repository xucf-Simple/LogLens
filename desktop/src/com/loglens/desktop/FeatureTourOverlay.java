package com.loglens.desktop;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;
import java.util.*;
import java.util.List;

/**
 * Full-window interactive Spotlight Feature Tour overlay.
 * Triggered automatically after leaving first-launch Onboarding into the Home workspace,
 * and replayable anytime from Settings > 入门清单 > 里程碑：端内功能导览与使用手册.
 */
final class FeatureTourOverlay extends JComponent {
    static final class TourStep {
        final String id, title, desc;
        final String[] bullets;
        final String preferredPlacement; // "right", "left", "right-bottom"

        TourStep(String id, String title, String desc, String[] bullets, String preferredPlacement) {
            this.id = id;
            this.title = title;
            this.desc = desc;
            this.bullets = bullets;
            this.preferredPlacement = preferredPlacement;
        }
    }

    static final List<TourStep> STEPS = Arrays.asList(
        new TourStep(
            "rail",
            "① 快捷图标栏（侧边主导航）",
            "无论侧边栏是否展开，最左侧始终保留最高频入口，随时一秒切换工作模式。",
            new String[]{
                "顶部按钮可展开/收起侧边栏，收起后自动展示常用工具图标（展示个数可在设置中自定义）",
                "一键切回「实时日志」、查看「活动记录」与「全局搜索 (Ctrl+Shift+F / Ctrl+K)」",
                "底部齿轮入口随时进入「设置」与「入门清单」"
            },
            "right"
        ),
        new TourStep(
            "projects",
            "② 项目分组管理",
            "按产品或业务模块新建项目文件夹（例如 LogLens、Project），把多个日志会话有序归类。",
            new String[]{
                "点击「＋」创建项目（如 LogLens、Project），右键任意会话即可「添加至项目」",
                "点击项目行一键展开/收起，支持按项目单独检索全部会话与操作记录"
            },
            "right"
        ),
        new TourStep(
            "sessions",
            "③ 当前会话与批量管理",
            "同时开启多个独立日志会话，各自保留设备选择、筛选条件和分屏布局，切换不丢缓存。",
            new String[]{
                "常用示例：tag:FATAL | AndroidRuntime（崩溃监控）、tag:OkHttp（接口日志）、package:mine level:warn（应用告警）",
                "点击右上角「⋮」查看历史会话、收藏筛选、调整展示数量，或一键「清除全部会话记录」"
            },
            "right"
        ),
        new TourStep(
            "logs",
            "④ 实时日志工作区",
            "高性能 40,000+ 行实时日志渲染，支持 Android (ADB) 与 iPhone/iPad 双平台流畅排查。",
            new String[]{
                "圆角分组右键菜单：一键「仅看/排除此 Tag」「复制当前行」「添加到随手笔记」「翻译选中文本」，低频操作收拢在「更多操作」",
                "内置书签 (Ctrl+B)、耗时起点 Δt 测算、选中日志期间新日志持续追加与「返回最新 (+N)」未读提醒"
            },
            "logs-center"
        ),
        new TourStep(
            "details",
            "⑤ 日志详情浮层 · JSON 解析与 AI 诊断",
            "双击任意日志行（或按 Alt+Enter / Space）即可展开底部日志详情浮层，支持拖动顶部把手调节高度。",
            new String[]{
                "自动识别并美化 JSON（文本 / 树形 / 表格 / JSONPath），支持一键在「JSON 编辑器」打开",
                "右侧 AI 解析升级为 Markdown 富文本（结论卡 + 全量字段表 + 一键点击筛选芯片），支持在 AI 设置中自定义解析规则",
                "顶部支持「加入随手笔记」（所见即所得点选插入位置），展开后单击或 ↑/↓ 联动切换"
            },
            "above-bottom"
        ),
        new TourStep(
            "tools",
            "⑥ 调试工具箱（全 16 项端内工具 + 外部打开）",
            "覆盖移动端研发与测试全链路，并支持系统「打开方式」、拖拽文件与 loglens:// 协议直达。",
            new String[]{
                "Xmind 工具箱：端内 JCEF 交互脑图预览（含内嵌截图与旧版 XML）、26 项批处理（禅道 Excel/测试日报/Diff/AES-256）、跨目录用例库检索与一键导入「测试清单 / 随手笔记」",
                "JSON 与笔记：JSON 粘贴自动美化/键值对补全/重启恢复/对比工作台；随手笔记支持钉钉/飞书在线文档持久免登、表格代码块粘贴保留及 .docx 导入",
                "网络与调试：网络会话（代理/弱网/映射/断点）、接口请求（Postman 同步）、WebView 调试（内置原版 DevTools）、终端、翻译、测试清单与 Deep Link"
            },
            "right"
        ),
        new TourStep(
            "settings",
            "⑦ 设置中心 · 工作区路径与完整手册",
            "本次引导完成后，所有工具的详细「使用说明」、外部打开协议说明与「工作区路径」都统一收口在这里。",
            new String[]{
                "「设置 > 工作区与路径」：统一管理各模块目录，支持同步到云盘或 Git",
                "「设置 > 入门清单 > 里程碑」：随时重播本引导，或查阅端内每个功能（含外部打开与在线文档书签）的完整手册"
            },
            "right-bottom"
        )
    );

    final Desktop owner;
    private final Runnable onFinish;
    private final Component previousGlassPane;
    private final boolean previousGlassVisible;
    private final boolean hostedInRoot;
    private final KeyEventDispatcher keyDispatcher;
    private Desktop.Session tempDetailsSession;
    private boolean tempDetailsOpened;
    private boolean tempDetailsSampleInjected;

    int stepIndex = 0;
    Rectangle spotlightRect = new Rectangle(0, 0, 120, 120);

    // Popover card controls
    final JPanel popover;
    final JLabel chipLabel = new JLabel();
    final JButton skipBtn = new JButton("跳过引导");
    final JLabel titleLabel = new JLabel();
    final JLabel descLabel = new JLabel();
    final JPanel bulletsPanel = new JPanel();
    final JPanel dotsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
    final JButton prevBtn = new JButton("上一步");
    final JButton nextBtn = new JButton("下一步 →");

    private FeatureTourOverlay(Desktop owner, Runnable onFinish) {
        this.owner = owner;
        this.onFinish = onFinish;
        setName("feature-tour-overlay");
        setLayout(null);
        setOpaque(false);

        // Ensure sidebar & Logs workspace are visible so every target can be spotlighted
        if (owner.workspace != null) {
            if (!owner.workspace.expanded) owner.workspace.expanded = true;
            owner.workspace.closeActivity();
            owner.workspace.showLogs();
            owner.workspace.doLayout();
        }

        // Intercept background clicks so user interacts cleanly with the tour
        MouseAdapter blocker = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { e.consume(); }
            @Override public void mouseClicked(MouseEvent e) { e.consume(); }
        };
        addMouseListener(blocker);
        addMouseMotionListener(blocker);

        popover = buildPopover();
        add(popover);

        // Attach to JFrame glassPane if available; fallback to root overlay in headless tests
        if (owner.frame != null && owner.frame.getRootPane() != null) {
            JRootPane rp = owner.frame.getRootPane();
            this.previousGlassPane = owner.frame.getGlassPane();
            this.previousGlassVisible = previousGlassPane != null && previousGlassPane.isVisible();
            this.hostedInRoot = false;
            owner.frame.setGlassPane(this);
            setBounds(0, 0, Math.max(1, rp.getWidth()), Math.max(1, rp.getHeight()));
            setVisible(true);
            rp.revalidate();
            rp.repaint();
        } else {
            this.previousGlassPane = null;
            this.previousGlassVisible = false;
            this.hostedInRoot = true;
            owner.root.setLayout(new OverlayLayout(owner.root));
            owner.root.add(this, 0);
            owner.root.revalidate();
        }

        this.keyDispatcher = e -> {
            if (!isVisible() || e.getID() != KeyEvent.KEY_PRESSED) return false;
            if (e.getKeyCode() == KeyEvent.VK_ESCAPE) { finish(true); return true; }
            if (e.getKeyCode() == KeyEvent.VK_RIGHT || e.getKeyCode() == KeyEvent.VK_ENTER) { next(); return true; }
            if (e.getKeyCode() == KeyEvent.VK_LEFT) { prev(); return true; }
            return false;
        };
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyDispatcher);

        updateStep();
        SwingUtilities.invokeLater(() -> { if (isVisible()) updateStep(); });
    }

    static FeatureTourOverlay start(Desktop owner, Runnable onFinish) {
        if (owner == null) return null;
        if (owner.activeTour != null) owner.activeTour.dismissOnly();
        FeatureTourOverlay overlay = new FeatureTourOverlay(owner, onFinish);
        owner.activeTour = overlay;
        return overlay;
    }

    private JPanel buildPopover() {
        JPanel card = new JPanel(new BorderLayout(0, 10)) {
            @Override protected void paintComponent(Graphics raw) {
                Graphics2D g = (Graphics2D) raw.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                AppTheme.Spec theme = AppTheme.current();
                int w = getWidth(), h = getHeight();
                // Soft outer elevation shadow
                g.setColor(new Color(0, 0, 0, theme.dark ? 95 : 42));
                g.fillRoundRect(3, 5, w - 6, h - 6, 16, 16);
                g.setColor(theme.dark ? theme.panel : Color.WHITE);
                g.fillRoundRect(0, 0, w - 4, h - 6, 14, 14);
                g.setColor(Desktop.BORDER);
                g.setStroke(new BasicStroke(1f));
                g.drawRoundRect(0, 0, w - 5, h - 7, 14, 14);
                g.dispose();
            }
        };
        card.setName("tour-popover");
        card.setOpaque(false);
        card.setBorder(new EmptyBorder(16, 18, 18, 20));

        // Header: step chip + skip button
        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setOpaque(false);
        chipLabel.setOpaque(true);
        chipLabel.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 11));
        chipLabel.setBorder(new EmptyBorder(3, 9, 3, 9));
        skipBtn.setName("tour-skip");
        skipBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        skipBtn.setBorderPainted(false);
        skipBtn.setContentAreaFilled(false);
        skipBtn.setFocusPainted(false);
        skipBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        skipBtn.addActionListener(e -> finish(true));
        top.add(chipLabel, BorderLayout.WEST);
        top.add(skipBtn, BorderLayout.EAST);

        // Body: title, desc, bullets
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);
        titleLabel.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 15));
        titleLabel.setAlignmentX(LEFT_ALIGNMENT);
        descLabel.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        descLabel.setAlignmentX(LEFT_ALIGNMENT);
        descLabel.setBorder(new EmptyBorder(6, 0, 10, 0));
        bulletsPanel.setLayout(new BoxLayout(bulletsPanel, BoxLayout.Y_AXIS));
        bulletsPanel.setOpaque(false);
        bulletsPanel.setAlignmentX(LEFT_ALIGNMENT);
        body.add(titleLabel);
        body.add(descLabel);
        body.add(bulletsPanel);

        // Footer: progress dots + Prev/Next
        JPanel foot = new JPanel(new BorderLayout(8, 0));
        foot.setOpaque(false);
        foot.setBorder(new EmptyBorder(10, 0, 0, 0));
        dotsPanel.setOpaque(false);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btns.setOpaque(false);
        prevBtn.setName("tour-prev");
        nextBtn.setName("tour-next");
        prevBtn.setFocusable(false);
        nextBtn.setFocusable(false);
        prevBtn.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        nextBtn.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        prevBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        nextBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        prevBtn.addActionListener(e -> prev());
        nextBtn.addActionListener(e -> next());
        btns.add(prevBtn);
        btns.add(nextBtn);

        foot.add(dotsPanel, BorderLayout.WEST);
        foot.add(btns, BorderLayout.EAST);

        card.add(top, BorderLayout.NORTH);
        card.add(body, BorderLayout.CENTER);
        card.add(foot, BorderLayout.SOUTH);
        return card;
    }

    void next() {
        if (stepIndex + 1 >= STEPS.size()) {
            finish(false);
        } else {
            stepIndex++;
            updateStep();
        }
    }

    void prev() {
        if (stepIndex > 0) {
            stepIndex--;
            updateStep();
        }
    }

    void goTo(int index) {
        stepIndex = Math.max(0, Math.min(STEPS.size() - 1, index));
        updateStep();
        SwingUtilities.invokeLater(() -> { if (isVisible()) updateStep(); });
    }

    void finish(boolean skipped) {
        if (!owner.qa) owner.prefs.putBoolean("onboardingTourDone", true);
        dismissOnly();
        if (owner.workspace != null && owner.workspace.network != null && owner.workspace.network.settingsPage != null) {
            owner.workspace.network.settingsPage.onboardingPanel.markStepDone("milestone-tour");
            owner.workspace.network.settingsPage.refresh();
        }
        if (onFinish != null) onFinish.run();
    }

    void dismissOnly() {
        syncDetailsPreview(false);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyDispatcher);
        setVisible(false);
        if (hostedInRoot) {
            owner.root.remove(this);
            owner.root.setLayout(new BorderLayout());
            owner.root.revalidate();
            owner.root.repaint();
        } else if (owner.frame != null && owner.frame.getRootPane() != null) {
            if (previousGlassPane != null) {
                owner.frame.setGlassPane(previousGlassPane);
                previousGlassPane.setVisible(previousGlassVisible);
            }
            owner.frame.repaint();
        }
        if (owner.activeTour == this) owner.activeTour = null;
    }

    private void syncDetailsPreview(boolean showForDetailsStep) {
        if (showForDetailsStep) {
            Desktop.Session s = owner.active;
            if (s != null && s.chrome != null) {
                if (s.chrome.details.selected == null) {
                    com.loglens.core.Record pick = s.editor != null ? s.editor.selected() : null;
                    if (pick == null && s.editor != null) {
                        for (com.loglens.core.Record r : s.editor.records) {
                            if (!r.system) { pick = r; break; }
                        }
                    }
                    if (pick == null) {
                        pick = new com.loglens.core.Record(System.currentTimeMillis(), 12847, 12847, "I", "OkHttp",
                            "POST https://api.example.com/v1/feed {\"code\":200,\"status\":\"ok\",\"costMs\":142,\"items\":12}");
                        pick.app = "com.example.demo";
                        tempDetailsSampleInjected = true;
                    }
                    s.chrome.details.select(pick, s.editor != null ? s.editor.format : new com.loglens.core.LogFormat());
                }
                if (!s.chrome.showDetails) {
                    tempDetailsSession = s;
                    tempDetailsOpened = true;
                    s.chrome.showDetails = true;
                }
                s.chrome.revalidate();
                s.chrome.doLayout();
                s.chrome.stage.doLayout();
                s.chrome.repaint();
            }
        } else {
            if (tempDetailsOpened && tempDetailsSession != null && tempDetailsSession.chrome != null) {
                tempDetailsSession.chrome.showDetails = false;
                if (tempDetailsSampleInjected) {
                    tempDetailsSession.chrome.details.clear();
                    tempDetailsSampleInjected = false;
                }
                tempDetailsSession.chrome.revalidate();
                tempDetailsSession.chrome.doLayout();
                tempDetailsSession.chrome.stage.doLayout();
                tempDetailsSession.chrome.repaint();
                tempDetailsOpened = false;
                tempDetailsSession = null;
            }
        }
    }

    void updateStep() {
        TourStep step = STEPS.get(stepIndex);
        syncDetailsPreview("details".equals(step.id));
        AppTheme.Spec theme = AppTheme.current();

        chipLabel.setText("全屏引导 " + (stepIndex + 1) + " / " + STEPS.size());
        chipLabel.setBackground(theme.dark ? AppTheme.blend(theme.panel, theme.accent, 0.25f) : new Color(0xEE, 0xF4, 0xFF));
        chipLabel.setForeground(theme.accent);
        skipBtn.setForeground(Desktop.MUTED);

        titleLabel.setText(step.title);
        titleLabel.setForeground(Desktop.TEXT);
        descLabel.setText("<html><div style='width:316px'>" + escapeHtml(step.desc) + "</div></html>");
        descLabel.setForeground(Desktop.MUTED);

        bulletsPanel.removeAll();
        for (String b : step.bullets) {
            JLabel lbl = new JLabel("<html><div style='width:310px'><span style='color:" + AppTheme.hex(theme.accent)
                + ";font-weight:bold'>•&nbsp;</span>" + escapeHtml(b) + "</div></html>");
            lbl.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
            lbl.setForeground(Desktop.TEXT);
            lbl.setAlignmentX(LEFT_ALIGNMENT);
            lbl.setBorder(new EmptyBorder(0, 0, 5, 0));
            bulletsPanel.add(lbl);
        }

        dotsPanel.removeAll();
        for (int i = 0; i < STEPS.size(); i++) {
            final boolean active = (i == stepIndex);
            JComponent dot = new JComponent() {
                @Override public Dimension getPreferredSize() { return new Dimension(active ? 18 : 7, 7); }
                @Override protected void paintComponent(Graphics raw) {
                    Graphics2D g = (Graphics2D) raw.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(active ? AppTheme.current().accent : Desktop.BORDER);
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), 6, 6);
                    g.dispose();
                }
            };
            dotsPanel.add(dot);
        }

        prevBtn.setVisible(stepIndex > 0);
        nextBtn.setText(stepIndex == STEPS.size() - 1 ? "完成引导，开始使用" : "下一步 →");
        String primaryStyle = theme.dark
            ? "arc: 8; background: " + AppTheme.hex(theme.accent) + "; foreground: #FFFFFF; borderWidth: 0"
            : "arc: 8; background: #18181B; foreground: #FFFFFF; borderWidth: 0";
        nextBtn.putClientProperty("FlatLaf.style", primaryStyle);

        reposition();
        revalidate();
        repaint();
    }

    @Override public void doLayout() {
        super.doLayout();
        reposition();
    }

    private void reposition() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            w = owner.root.getWidth();
            h = owner.root.getHeight();
        }
        if (w <= 0 || h <= 0) return;
        TourStep step = STEPS.get(stepIndex);
        spotlightRect = resolveTargetBounds(step.id, w, h);

        int pw = 446;
        popover.setSize(pw, 280);
        Dimension pref = popover.getPreferredSize();
        int ph = Math.max(228, Math.min(410, pref.height + 24));

        int px, py;
        if ("logs-center".equals(step.preferredPlacement)) {
            px = Math.max(20, Math.min(w - pw - 24, spotlightRect.x + Math.max(24, (spotlightRect.width - pw) / 2)));
            py = Math.max(24, Math.min(h - ph - 28, spotlightRect.y + Math.min(200, Math.max(120, spotlightRect.height / 3))));
        } else if ("above-bottom".equals(step.preferredPlacement)) {
            px = Math.max(20, Math.min(w - pw - 24, spotlightRect.x + (spotlightRect.width - pw) / 2));
            py = Math.max(20, spotlightRect.y - ph - 18);
        } else if ("left".equals(step.preferredPlacement)) {
            px = Math.max(20, spotlightRect.x - pw - 20);
            py = Math.max(24, Math.min(h - ph - 24, spotlightRect.y + 80));
        } else if ("right-bottom".equals(step.preferredPlacement)) {
            px = Math.min(w - pw - 24, spotlightRect.x + spotlightRect.width + 20);
            py = Math.max(24, h - ph - 28);
        } else {
            px = Math.min(w - pw - 24, spotlightRect.x + spotlightRect.width + 20);
            py = Math.max(24, Math.min(h - ph - 24, spotlightRect.y));
        }
        popover.setBounds(px, py, pw, ph);
    }

    private Rectangle resolveTargetBounds(String id, int w, int h) {
        LightWorkspace ws = owner.workspace;
        if (ws == null) return new Rectangle(20, 20, 200, 120);
        switch (id) {
            case "rail":
                return rectOf(ws.rail, 2, w, h);
            case "settings":
                return rectOf(ws.settingsNav, 4, w, h);
            case "logs":
                return rectOf(owner.tabs, 2, w, h);
            case "details": {
                if (owner.active != null && owner.active.chrome != null && owner.active.chrome.details.isVisible()
                    && owner.active.chrome.details.getHeight() > 40) {
                    return rectOf(owner.active.chrome.details, 2, w, h);
                }
                Rectangle tabRect = rectOf(owner.tabs, 2, w, h);
                int dh = Math.max(180, Math.min(340, tabRect.height * 40 / 100));
                return new Rectangle(tabRect.x, Math.max(tabRect.y + 40, tabRect.y + tabRect.height - dh), tabRect.width, dh);
            }
            case "tools": {
                Rectangle vp = rectOf(ws.listScroll, 0, w, h);
                Component toolsHeading = findLabelByText(ws.lists, "调试工具");
                Rectangle tr = rectOf(ws.toolRows, 0, w, h);
                if (tr.height < 40) {
                    Rectangle sb = rectOf(ws.sidebar, 4, w, h);
                    return new Rectangle(sb.x + 6, sb.y + sb.height / 2, sb.width - 12, Math.max(120, sb.height / 2 - 20));
                }
                int topY = toolsHeading != null ? rectOf(toolsHeading, 0, w, h).y + 16 : tr.y - 4;
                int botY = tr.y + tr.height + 4;
                Rectangle raw = new Rectangle(vp.x + 2, topY, Math.max(160, vp.width - 4), Math.max(60, botY - topY));
                return clampTo(raw, vp);
            }
            case "projects": {
                if (ws.listScroll != null) ws.listScroll.getViewport().setViewPosition(new Point(0, 0));
                Rectangle vp = rectOf(ws.listScroll, 0, w, h);
                Component head = findByName(ws.lists, "sidebar-current-heading");
                int topY = vp.y + 6;
                int botY = head != null ? rectOf(head, 0, w, h).y + 8 : topY + 90;
                Rectangle raw = new Rectangle(vp.x + 2, topY, Math.max(160, vp.width - 4), Math.max(68, botY - topY));
                return clampTo(raw, vp);
            }
            case "sessions": {
                if (ws.listScroll != null) ws.listScroll.getViewport().setViewPosition(new Point(0, 0));
                Rectangle vp = rectOf(ws.listScroll, 0, w, h);
                Component head = findByName(ws.lists, "sidebar-current-heading");
                Component toolsHeading = findLabelByText(ws.lists, "调试工具");
                int topY = head != null ? rectOf(head, 0, w, h).y + 8 : vp.y + 100;
                int botY = toolsHeading != null ? rectOf(toolsHeading, 0, w, h).y + 14 : rectOf(ws.toolRows, 0, w, h).y - 6;
                Rectangle raw = new Rectangle(vp.x + 2, topY, Math.max(160, vp.width - 4), Math.max(88, botY - topY));
                return clampTo(raw, vp);
            }
            default:
                return new Rectangle(40, 40, 240, 140);
        }
    }

    private static Rectangle clampTo(Rectangle r, Rectangle bounds) {
        int x1 = Math.max(bounds.x, r.x);
        int y1 = Math.max(bounds.y, r.y);
        int x2 = Math.min(bounds.x + bounds.width, r.x + r.width);
        int y2 = Math.min(bounds.y + bounds.height, r.y + r.height);
        if (x2 - x1 < 40 || y2 - y1 < 40) return r;
        return new Rectangle(x1, y1, x2 - x1, y2 - y1);
    }

    private Rectangle rectOf(Component c, int pad, int maxW, int maxH) {
        if (c == null || (!c.isShowing() && c.getWidth() <= 0)) {
            return new Rectangle(24, 24, 220, 120);
        }
        Point pt;
        try {
            Component ref = (SwingUtilities.getWindowAncestor(this) != null
                && SwingUtilities.getWindowAncestor(this) == SwingUtilities.getWindowAncestor(c))
                ? this : (getParent() != null ? getParent() : owner.root);
            pt = SwingUtilities.convertPoint(c, 0, 0, ref);
        } catch (Exception ex) {
            pt = new Point(c.getX(), c.getY());
        }
        int x = Math.max(2, pt.x - pad);
        int y = Math.max(2, pt.y - pad);
        int rw = Math.min(maxW - x - 2, c.getWidth() + pad * 2);
        int rh = Math.min(maxH - y - 2, c.getHeight() + pad * 2);
        return new Rectangle(x, y, Math.max(36, rw), Math.max(36, rh));
    }

    private static Component findLabelByText(Container root, String text) {
        if (root == null) return null;
        for (Component c : root.getComponents()) {
            if (c instanceof JLabel && text.equals(((JLabel) c).getText())) return c;
            if (c instanceof Container) {
                Component found = findLabelByText((Container) c, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Component findByName(Container root, String name) {
        for (Component c : root.getComponents()) {
            if (name.equals(c.getName())) return c;
            if (c instanceof Container) {
                Component found = findByName((Container) c, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Override protected void paintComponent(Graphics raw) {
        Graphics2D g = (Graphics2D) raw.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        Rectangle r = spotlightRect;
        if (r == null || r.width <= 0) {
            g.dispose();
            return;
        }
        RoundRectangle2D hole = new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, 14, 14);
        Area scrim = new Area(new Rectangle(0, 0, w, h));
        scrim.subtract(new Area(hole));
        g.setColor(new Color(15, 23, 42, AppTheme.current().dark ? 168 : 142));
        g.fill(scrim);

        // Glowing accent ring around spotlight
        Color accent = AppTheme.current().accent;
        g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 75));
        g.setStroke(new BasicStroke(6f));
        g.draw(new RoundRectangle2D.Double(r.x - 1, r.y - 1, r.width + 2, r.height + 2, 16, 16));
        g.setColor(accent);
        g.setStroke(new BasicStroke(2.2f));
        g.draw(hole);
        g.dispose();
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
