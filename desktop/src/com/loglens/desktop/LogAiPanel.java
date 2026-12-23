package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.text.html.HTMLEditorKit;
import java.awt.*;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class LogAiPanel extends JPanel {
    private static final Color DRAWER_HEADER_BG = new Color(244, 248, 255);
    private static final Color DRAWER_BODY_BG = new Color(250, 252, 255);
    private static final Color DRAWER_ACCENT = new Color(43, 102, 212);
    static final String FILTER_LINK_PREFIX = "loglens-filter:";

    private final Desktop owner;
    final JButton analyze = new JButton("AI 解析日志");
    final JButton settings = Desktop.icon("settings", "配置 AI 接口、模型、Key、代理与解析规则", this::settings);
    final JLabel status = new JLabel();

    // Side-by-side result drawer mounted in DetailPane's right split
    final JPanel drawer = new JPanel(new BorderLayout());
    final JLabel drawerStatus = new JLabel("AI 解析");
    /** Backing plain-text Markdown store; synced automatically into richView for rendering. */
    final JTextArea result = new JTextArea();
    final JEditorPane richView = createMarkdownPane();
    final JButton copyResultBtn = new JButton("复制");
    final JButton retryBtn = new JButton("重新解析");
    final JButton popoutBtn = new JButton("独立窗口");
    final JButton closeDrawerBtn = Desktop.icon("close", "收起 AI 解析栏", () -> setDrawerOpen(false));

    private Record record;
    private TranslationService.Call call;
    private String lastAnswer = "", lastModel = "";
    private boolean drawerOpen;
    Consumer<Boolean> onDrawerVisibilityChanged = ignored -> {};

    LogAiPanel(Desktop owner) {
        super(new BorderLayout(0, 4));
        this.owner = owner;
        setName("log-ai-analysis");
        setOpaque(false);

        JPanel actions = new JPanel(new BorderLayout(5, 0));
        actions.setOpaque(false);
        analyze.setFont(analyze.getFont().deriveFont(12f));
        analyze.setMargin(new Insets(4, 8, 4, 8));
        analyze.setToolTipText("自动脱敏并直接发送当前日志给 AI 解析（无需二次确认）");
        actions.add(analyze, BorderLayout.CENTER);
        actions.add(settings, BorderLayout.EAST);
        add(actions, BorderLayout.NORTH);

        status.setForeground(Desktop.MUTED);
        status.setFont(status.getFont().deriveFont(11f));
        add(status, BorderLayout.SOUTH);

        buildDrawer();

        analyze.addActionListener(e -> triggerAnalyze());
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED) != 0 && !isDisplayable() && call != null)
                reset(record);
        });
        reset(null);
    }

    private JPanel drawerHeader;
    private JScrollPane drawerScroll;
    private JLabel drawerTitle;

    private static Color drawerHeaderBg() {
        return AppTheme.current().dark ? AppTheme.blend(Desktop.PANEL, Desktop.BLUE, 0.14f) : DRAWER_HEADER_BG;
    }

    private static Color drawerBodyBg() {
        return AppTheme.current().dark ? Desktop.PANEL : DRAWER_BODY_BG;
    }

    private static Color drawerAccent() {
        return AppTheme.current().dark ? Desktop.BLUE : DRAWER_ACCENT;
    }

    private static JEditorPane createMarkdownPane() {
        JEditorPane pane = new JEditorPane();
        pane.setEditorKit(new HTMLEditorKit());
        pane.setContentType("text/html; charset=UTF-8");
        pane.setEditable(false);
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        pane.setBorder(BorderFactory.createEmptyBorder(8, 12, 12, 12));
        return pane;
    }

    private void attachFilterLinkHandler(JEditorPane pane, Consumer<String> statusFeedback) {
        pane.addHyperlinkListener(event -> {
            if (event.getEventType() != HyperlinkEvent.EventType.ACTIVATED) return;
            String desc = event.getDescription();
            if (desc == null || !desc.startsWith(FILTER_LINK_PREFIX)) return;
            try {
                String query = URLDecoder.decode(desc.substring(FILTER_LINK_PREFIX.length()), "UTF-8").trim();
                if (query.isEmpty()) return;
                applyFilterQuery(query);
                if (statusFeedback != null) statusFeedback.accept("已应用筛选：" + shortText(query));
            } catch (Exception ignored) {
            }
        });
    }

    void applyFilterQuery(String query) {
        if (owner == null || owner.active == null || query == null || query.trim().isEmpty()) return;
        owner.workspace.showLogs();
        owner.active.queryText.setText(query.trim());
        owner.active.filterImmediate();
        owner.globalMessage("已应用 AI 推荐筛选：" + query.trim());
    }

    void applyTheme() {
        status.setForeground(Desktop.MUTED);
        Color bodyBg = drawerBodyBg();
        Color hdrBg = drawerHeaderBg();
        drawer.setBackground(bodyBg);
        drawer.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, Desktop.BORDER));
        if (drawerHeader != null) {
            drawerHeader.setBackground(hdrBg);
            drawerHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Desktop.BORDER),
                BorderFactory.createEmptyBorder(4, 12, 4, 8)));
        }
        if (drawerTitle != null) drawerTitle.setForeground(drawerAccent());
        result.setForeground(Desktop.TEXT);
        result.setBackground(bodyBg);
        richView.setBackground(bodyBg);
        if (drawerScroll != null) drawerScroll.getViewport().setBackground(bodyBg);
        refreshRichView();
        repaint();
    }

    private void buildDrawer() {
        drawer.setName("log-ai-drawer");
        drawer.setBackground(drawerBodyBg());
        drawer.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, Desktop.BORDER));
        drawer.setMinimumSize(new Dimension(240, 120));

        drawerHeader = new JPanel(new BorderLayout(8, 0));
        drawerHeader.setBackground(drawerHeaderBg());
        drawerHeader.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, AppTheme.current().dark ? Desktop.BORDER : new Color(216, 228, 248)),
            BorderFactory.createEmptyBorder(4, 12, 4, 8)));

        JPanel left = new JPanel(new BorderLayout(6, 0));
        left.setOpaque(false);
        left.setMinimumSize(new Dimension(0, 0));
        drawerTitle = new JLabel("AI 解析");
        drawerTitle.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 12));
        drawerTitle.setForeground(drawerAccent());
        drawerStatus.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        drawerStatus.setForeground(Desktop.MUTED);
        drawerStatus.setMinimumSize(new Dimension(0, 0));
        left.add(drawerTitle, BorderLayout.WEST);
        left.add(drawerStatus, BorderLayout.CENTER);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        right.setOpaque(false);
        styleDrawerButton(copyResultBtn);
        styleDrawerButton(retryBtn);
        styleDrawerButton(popoutBtn);
        copyResultBtn.setToolTipText("复制 AI 解析正文（Markdown）");
        retryBtn.setToolTipText("重新发送当前日志给 AI 解析");
        popoutBtn.setToolTipText("在独立可拖动窗口中查看当前 AI 解析");
        copyResultBtn.addActionListener(e -> copyAnswer());
        retryBtn.addActionListener(e -> forceReanalyze());
        popoutBtn.addActionListener(e -> openPopoutWindow());
        right.add(copyResultBtn);
        right.add(retryBtn);
        right.add(popoutBtn);
        right.add(closeDrawerBtn);

        drawerHeader.add(left, BorderLayout.CENTER);
        drawerHeader.add(right, BorderLayout.EAST);

        result.setLineWrap(true);
        result.setWrapStyleWord(true);
        result.setEditable(false);
        result.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 13));
        result.setForeground(Desktop.TEXT);
        result.setBackground(drawerBodyBg());
        result.setMargin(new Insets(10, 14, 12, 14));
        Desktop.changed(result, this::refreshRichView);

        richView.setBackground(drawerBodyBg());
        attachFilterLinkHandler(richView, msg -> setDrawerStatus(msg, new Color(0, 130, 105)));
        LogDetails.bindCopySelection(richView, value -> LogDetails.copyLog(owner, ToolActivity.COPY_SELECTION, value));

        drawerScroll = new JScrollPane(richView);
        drawerScroll.setBorder(null);
        drawerScroll.getViewport().setBackground(drawerBodyBg());
        drawerScroll.getVerticalScrollBar().setUnitIncrement(20);

        drawer.add(drawerHeader, BorderLayout.NORTH);
        drawer.add(drawerScroll, BorderLayout.CENTER);
    }

    private void refreshRichView() {
        String md = result.getText();
        richView.setText(renderMarkdownHtml(md, AppTheme.current(), drawerBodyBg()));
        richView.setCaretPosition(0);
    }

    private static void styleDrawerButton(JButton b) {
        b.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        b.setMargin(new Insets(2, 6, 2, 6));
        b.setFocusPainted(false);
        b.putClientProperty("JButton.buttonType", "roundRect");
    }

    private void setDrawerStatus(String text, Color color) {
        drawerStatus.setText(text == null ? "" : text);
        drawerStatus.setToolTipText(text == null || text.isEmpty() ? null : text);
        if (color != null) drawerStatus.setForeground(color);
    }

    boolean isDrawerOpen() { return drawerOpen; }

    void setDrawerOpen(boolean open) {
        if (drawerOpen == open) return;
        drawerOpen = open;
        if (!open && call == null && !lastAnswer.isEmpty()) {
            analyze.setText("查看 AI 解析");
        }
        onDrawerVisibilityChanged.accept(open);
    }

    void select(Record row) { if (record != row) reset(row); }

    private void reset(Record row) {
        if (call != null) { call.cancel(); call = null; }
        record = row;
        lastAnswer = "";
        lastModel = "";
        analyze.setText("AI 解析日志");
        analyze.setEnabled(row != null && !row.message.trim().isEmpty());
        status.setText("");
        setDrawerStatus("", Desktop.MUTED);
        result.setText("");
        copyResultBtn.setEnabled(false);
        retryBtn.setEnabled(row != null && !row.message.trim().isEmpty());
        popoutBtn.setEnabled(false);
        setDrawerOpen(false);
    }

    /** Direct one-click analysis with automatic redaction (no confirmation popup). */
    private void triggerAnalyze() {
        if (call != null) {
            call.cancel();
            call = null;
            analyze.setText("AI 解析日志");
            status.setText("已取消解析");
            setDrawerStatus("已取消", Desktop.MUTED);
            if (result.getText().contains("正在解析")) {
                result.setText("已取消本次 AI 解析，可随时点击「重新解析」。");
            }
            retryBtn.setEnabled(record != null && !record.message.trim().isEmpty());
            owner.workspace.toolActivity.add("logs", "AI 解析日志", "已取消");
            return;
        }
        if (record == null || record.message.trim().isEmpty()) return;
        if (!lastAnswer.isEmpty() && !drawerOpen) {
            analyze.setText("重新解析");
            setDrawerOpen(true);
            return;
        }
        if (!owner.logAi.hasKey()) {
            settings();
            if (!owner.logAi.hasKey()) return;
        }
        analyze(LogAiService.preview(record));
    }

    private void forceReanalyze() {
        if (record == null || record.message.trim().isEmpty()) return;
        if (call != null) { call.cancel(); call = null; }
        if (!owner.logAi.hasKey()) {
            settings();
            if (!owner.logAi.hasKey()) return;
        }
        analyze(LogAiService.preview(record));
    }

    void analyze(String data) {
        if (record == null || call != null) return;
        TranslationService.Call request = new TranslationService.Call();
        call = request;
        LogAiService.Config cfg = owner.logAi.config();
        lastAnswer = "";
        lastModel = cfg.model;
        analyze.setText("取消解析");
        status.setText(cfg.model + " 正在解析…");
        setDrawerStatus(cfg.model + " · 正在解析（已脱敏）…", DRAWER_ACCENT);
        result.setText("正在使用 **" + cfg.model + "** 解析当前日志（敏感凭据已自动脱敏）…\n\n可在左侧与原始正文 / JSON 对照查看，或点击「取消解析」随时中止。");
        result.setCaretPosition(0);
        copyResultBtn.setEnabled(false);
        retryBtn.setEnabled(false);
        popoutBtn.setEnabled(false);
        setDrawerOpen(true);

        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                return owner.logAi.analyze(data, owner.logAi.key(), request);
            }
            @Override protected void done() {
                if (call != request) return;
                call = null;
                analyze.setText("重新解析");
                retryBtn.setEnabled(record != null && !record.message.trim().isEmpty());
                try {
                    String answer = get();
                    lastAnswer = answer;
                    result.setText(answer);
                    result.setCaretPosition(0);
                    copyResultBtn.setEnabled(true);
                    popoutBtn.setEnabled(true);
                    status.setText(cfg.model + " 解析完成");
                    setDrawerStatus(cfg.model + " · 解析完成", new Color(0, 130, 105));
                    owner.workspace.toolActivity.details("logs", "AI 解析日志", "完成", formatAiSnapshot(cfg.model, data, answer));
                } catch (Exception error) {
                    Throwable cause = error instanceof ExecutionException ? error.getCause() : error;
                    String message = cause == null ? "" : cause.getMessage();
                    String clean = Objects.toString(message, "解析失败，请检查 AI 设置与网络连接");
                    status.setText(shortText(clean));
                    setDrawerStatus("解析失败", Desktop.RED);
                    result.setText("> **解析失败**：" + clean + "\n\n可点击左侧设置图标检查 AI 接口地址、模型、API Key 或 HTTP 代理。");
                    result.setCaretPosition(0);
                    owner.workspace.toolActivity.add("logs", "AI 解析日志", "失败");
                }
                revalidate();
                repaint();
            }
        }.execute();
    }

    private void copyAnswer() {
        String text = lastAnswer.isEmpty() ? result.getText() : lastAnswer;
        if (text == null || text.isEmpty()) return;
        LogDetails.copyLog(owner, ToolActivity.COPY_BODY, text);
        setDrawerStatus("已复制 AI 解析", new Color(0, 130, 105));
    }

    static void openSettings(Desktop owner) {
        new LogAiPanel(owner).settings();
    }

    private void openPopoutWindow() {
        if (lastAnswer.isEmpty() || GraphicsEnvironment.isHeadless()) return;
        String tag = record == null || record.tag.isEmpty() ? "日志" : record.tag;
        JDialog dialog = new JDialog(owner.frame, "AI 解析 · " + tag + " (" + lastModel + ")", false);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        Color bodyBg = drawerBodyBg();
        JEditorPane view = createMarkdownPane();
        view.setBackground(bodyBg);
        view.setText(renderMarkdownHtml(lastAnswer, AppTheme.current(), bodyBg));
        view.setCaretPosition(0);
        JLabel note = new JLabel("模型：" + lastModel + (record == null ? "" : " · Tag: " + record.tag + (record.app.isEmpty() ? "" : " · " + record.app)));
        note.setForeground(Desktop.MUTED);
        note.setBorder(BorderFactory.createEmptyBorder(8, 14, 6, 14));
        attachFilterLinkHandler(view, note::setText);
        LogDetails.bindCopySelection(view, value -> LogDetails.copyLog(owner, ToolActivity.COPY_SELECTION, value));

        JButton copy = new JButton("复制解析结果");
        copy.addActionListener(e -> { LogDetails.copyLog(owner, ToolActivity.COPY_BODY, lastAnswer); note.setText("已复制解析结果"); });
        JButton close = new JButton("关闭");
        close.addActionListener(e -> dialog.dispose());
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        footer.setBackground(drawerHeaderBg());
        footer.add(copy); footer.add(close);
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(bodyBg);
        root.add(note, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(view);
        sp.setBorder(null);
        sp.getViewport().setBackground(bodyBg);
        root.add(sp, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        dialog.setContentPane(root);
        dialog.setSize(780, 580);
        dialog.setMinimumSize(new Dimension(480, 340));
        dialog.setLocationRelativeTo(this);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setVisible(true);
    }

    private static String shortText(String message) {
        if (message == null || message.trim().isEmpty()) return "解析失败，请重试";
        return message.length() > 120 ? message.substring(0, 120) + "…" : message;
    }

    static void showTextDiagnosis(Component parent, Desktop owner, String title, String toolId, String actionLabel, String rawText) {
        if (owner == null || rawText == null || rawText.trim().isEmpty()) return;
        if (!owner.logAi.hasKey()) {
            new LogAiPanel(owner).settings();
            if (!owner.logAi.hasKey()) return;
        }
        String data = LogAiService.previewText(title, rawText);
        LogAiService.Config cfg = owner.logAi.config();

        JDialog dialog = new JDialog(owner.frame, title + " · " + cfg.model, false);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        Color bodyBg = drawerBodyBg();
        JLabel state = new JLabel(cfg.model + " 正在分析（敏感信息已自动脱敏）…");
        state.setForeground(Desktop.MUTED);
        state.setBorder(BorderFactory.createEmptyBorder(10, 14, 6, 14));
        JEditorPane output = createMarkdownPane();
        output.setBackground(bodyBg);
        output.setText(renderMarkdownHtml("正在使用 **" + cfg.model + "** 分析内容…", AppTheme.current(), bodyBg));
        final String[] rawAnswer = {""};
        JButton copyBtn = new JButton("复制诊断结果");
        copyBtn.setEnabled(false);
        copyBtn.addActionListener(e -> {
            LogDetails.copyLog(owner, ToolActivity.COPY_BODY, rawAnswer[0]);
            state.setText("已复制诊断结果");
        });
        JButton closeBtn = new JButton("关闭");
        TranslationService.Call request = new TranslationService.Call();
        closeBtn.addActionListener(e -> { request.cancel(); dialog.dispose(); });
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        footer.setBackground(drawerHeaderBg());
        footer.add(copyBtn);
        footer.add(closeBtn);
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(bodyBg);
        root.add(state, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(output);
        sp.setBorder(null);
        sp.getViewport().setBackground(bodyBg);
        root.add(sp, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        dialog.setContentPane(root);
        dialog.setSize(740, 540);
        dialog.setLocationRelativeTo(parent);
        dialog.getRootPane().registerKeyboardAction(e -> { request.cancel(); dialog.dispose(); },
            KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { request.cancel(); }
        });
        dialog.setVisible(true);

        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                return owner.logAi.analyze(data, owner.logAi.key(), request);
            }
            @Override protected void done() {
                if (!dialog.isDisplayable()) return;
                try {
                    String answer = get();
                    rawAnswer[0] = answer;
                    output.setText(renderMarkdownHtml(answer, AppTheme.current(), bodyBg));
                    output.setCaretPosition(0);
                    copyBtn.setEnabled(true);
                    state.setText(cfg.model + " 诊断完成");
                    owner.workspace.toolActivity.details(toolId, actionLabel, "完成", formatAiSnapshot(cfg.model, data, answer));
                } catch (Exception error) {
                    Throwable cause = error instanceof ExecutionException ? error.getCause() : error;
                    String msg = cause == null ? "" : cause.getMessage();
                    state.setText(shortText(msg));
                    output.setText(renderMarkdownHtml("> **诊断失败**：" + Objects.toString(msg, "请检查 AI 设置与网络连接"), AppTheme.current(), bodyBg));
                    owner.workspace.toolActivity.add(toolId, actionLabel, "失败");
                }
            }
        }.execute();
    }

    private static String formatAiSnapshot(String model, String redactedInput, String answer) {
        String safeInput = redactedInput == null ? "" : redactedInput.trim();
        if (safeInput.length() > 4000) safeInput = safeInput.substring(0, 4000) + "\n…（已截断）";
        return "模型：" + model + "\n\n=== AI 解析结果 ===\n" + Objects.toString(answer, "").trim()
            + (safeInput.isEmpty() ? "" : "\n\n=== 发送给 AI 的脱敏内容 ===\n" + safeInput);
    }

    private void settings() {
        openSettings(this, owner, settings, msg -> status.setText(msg), null);
    }

    static void openSettings(Component parent, Desktop owner, JComponent trigger, java.util.function.Consumer<String> feedback, Runnable onSaved) {
        if (GraphicsEnvironment.isHeadless()) return;
        LogAiService.Config current = owner.logAi.config();
        JTextField endpoint = new JTextField(current.endpoint, 36);
        JTextField model = new JTextField(current.model, 24);
        JPasswordField field = new JPasswordField(28);
        field.putClientProperty("JTextField.placeholderText", owner.logAi.hasKey() ? "留空保持当前已保存 Key" : "填写 API Key");
        JTextField proxyHost = new JTextField(current.proxyHost, 18);
        proxyHost.putClientProperty("JTextField.placeholderText", "留空表示直连");
        JSpinner proxyPort = new JSpinner(new SpinnerNumberModel(current.proxyPort, 1, 65535, 1));
        JCheckBox remember = new JCheckBox("记住 Key（当前 Windows 账户 DPAPI 加密存储）", Platform.windows() && current.remember);
        remember.setVisible(Platform.windows());

        JTextArea customPromptArea = new JTextArea(current.customPrompt, 4, 36);
        customPromptArea.setLineWrap(true);
        customPromptArea.setWrapStyleWord(true);
        customPromptArea.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        customPromptArea.setToolTipText("补充您的业务背景、术语或输出偏好；留空使用内置专业结构化解析模板");
        JScrollPane promptScroll = new JScrollPane(customPromptArea);
        promptScroll.setPreferredSize(new Dimension(380, 76));
        JLabel promptHint = new JLabel("留空即使用默认专业模板（结论卡 + 字段表 + 风险判断 + 一键筛选）；可补充业务背景/术语。");
        promptHint.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 11));
        promptHint.setForeground(Desktop.MUTED);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;
        g.gridx = 0; g.gridy = row; g.weightx = 0; form.add(new JLabel("接口地址（OpenAI 兼容）"), g);
        g.gridx = 1; g.weightx = 1; form.add(endpoint, g);
        row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; form.add(new JLabel("模型名称"), g);
        g.gridx = 1; g.weightx = 1; form.add(model, g);
        row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; form.add(new JLabel("API Key"), g);
        g.gridx = 1; g.weightx = 1; form.add(field, g);
        row++;
        JPanel proxyRow = new JPanel(new BorderLayout(6, 0));
        proxyRow.setOpaque(false);
        proxyRow.add(proxyHost, BorderLayout.CENTER);
        proxyRow.add(proxyPort, BorderLayout.EAST);
        g.gridx = 0; g.gridy = row; g.weightx = 0; form.add(new JLabel("HTTP 代理（可选）"), g);
        g.gridx = 1; g.weightx = 1; form.add(proxyRow, g);
        row++;
        g.gridx = 0; g.gridy = row; g.gridwidth = 2; form.add(remember, g);
        row++;
        g.gridwidth = 1;
        g.gridx = 0; g.gridy = row; g.weightx = 0; g.anchor = GridBagConstraints.NORTHWEST; form.add(new JLabel("自定义解析规则（可选）"), g);
        g.gridx = 1; g.weightx = 1; g.anchor = GridBagConstraints.WEST; form.add(promptScroll, g);
        row++;
        g.gridx = 1; g.gridy = row; g.weightx = 1; form.add(promptHint, g);

        Object[] options = {"取消", "保存", "清除 Key"};
        int choice = JOptionPane.showOptionDialog(parent, form, "AI 服务设置（日志解析与 AI 翻译共用）", JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        char[] chars = field.getPassword();
        String typedKey = new String(chars).trim();
        Arrays.fill(chars, '\0');
        field.setText("");
        if (choice != 1 && choice != 2) return;
        String keyArg = choice == 2 ? "" : (typedKey.isEmpty() && owner.logAi.hasKey() ? null : typedKey);
        if (choice == 1 && keyArg != null && keyArg.isEmpty()) {
            if (feedback != null) feedback.accept("请填写 API Key，或选择「清除 Key」");
            return;
        }
        String epValue = endpoint.getText().trim();
        String modelValue = model.getText().trim();
        String hostValue = proxyHost.getText().trim();
        int portValue = ((Number) proxyPort.getValue()).intValue();
        boolean saveRemember = remember.isSelected();
        String customPromptVal = customPromptArea.getText().trim();
        if (trigger != null) trigger.setEnabled(false);
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                owner.logAi.saveConfig(keyArg, epValue, modelValue, hostValue, portValue, saveRemember, customPromptVal);
                return null;
            }
            @Override protected void done() {
                if (trigger != null) trigger.setEnabled(true);
                try {
                    get();
                    if (feedback != null) feedback.accept(choice == 2 ? "已清除 AI Key" : "已保存 AI 设置（" + owner.logAi.config().model + "）");
                    if (onSaved != null) onSaved.run();
                } catch (Exception e) {
                    if (feedback != null) feedback.accept(shortText(e.getCause() == null ? e.getMessage() : e.getCause().getMessage()));
                }
            }
        }.execute();
    }

    // ---------- Offline, HTML-escaped Markdown -> Rich HTML renderer ----------

    private static final Pattern INLINE_CODE = Pattern.compile("`([^`]+)`");
    private static final Pattern BOLD = Pattern.compile("\\*\\*([^*]+)\\*\\*");
    private static final Pattern ITALIC = Pattern.compile("(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)");

    static String renderMarkdownHtml(String rawMd, AppTheme.Spec theme, Color bg) {
        boolean dark = theme != null && theme.dark;
        String bgHex = AppTheme.hex(bg == null ? (dark ? Desktop.PANEL : DRAWER_BODY_BG) : bg);
        String textHex = AppTheme.hex(theme == null ? Desktop.TEXT : theme.text);
        String mutedHex = AppTheme.hex(theme == null ? Desktop.MUTED : theme.muted);
        String accentHex = AppTheme.hex(theme == null ? DRAWER_ACCENT : theme.accent);
        String borderHex = AppTheme.hex(theme == null ? Desktop.BORDER : theme.border);
        String codeBg = dark ? "#272C38" : "#EEF2F8";
        String codeFg = dark ? "#93C5FD" : "#1D4ED8";
        String filterBg = dark ? "#1E3A5F" : "#E0EDFF";
        String filterFg = dark ? "#93C5FD" : "#1D4ED8";
        String thBg = dark ? "#242A36" : "#F1F5F9";
        String tdAlt = dark ? "#1E222B" : "#FFFFFF";
        String calloutInfoBg = dark ? "#1D2A3F" : "#EFF6FF";
        String calloutInfoBar = accentHex;
        String calloutWarnBg = dark ? "#382B16" : "#FFFBEB";
        String calloutWarnBar = dark ? "#FBBF24" : "#D97706";
        String calloutErrBg = dark ? "#3F1D24" : "#FEF2F2";
        String calloutErrBar = dark ? "#F87171" : "#DC2626";
        String calloutOkBg = dark ? "#163529" : "#ECFDF5";
        String calloutOkBar = dark ? "#34D399" : "#059669";

        StringBuilder html = new StringBuilder();
        html.append("<html><head><style>")
            .append("body{font-family:'Microsoft YaHei UI',sans-serif;font-size:10pt;color:").append(textHex).append(";background-color:").append(bgHex).append(";margin:0;padding:0;}")
            .append("h2{font-size:11.5pt;font-weight:bold;color:").append(textHex).append(";margin:8px 0 4px 0;padding-bottom:2px;border-bottom:1px solid ").append(borderHex).append(";}")
            .append("h3{font-size:10.5pt;font-weight:bold;color:").append(accentHex).append(";margin:10px 0 4px 0;}")
            .append("h4{font-size:10pt;font-weight:bold;color:").append(textHex).append(";margin:6px 0 3px 0;}")
            .append("p{margin:3px 0 5px 0;}")
            .append("ul,ol{margin:3px 0 6px 16px;padding:0;}")
            .append("li{margin:2px 0;}")
            .append("code{font-family:'JetBrains Mono',Consolas,monospace;font-size:9.5pt;background-color:").append(codeBg).append(";color:").append(codeFg).append(";padding:1px 3px;}")
            .append("a.flt{font-family:'JetBrains Mono',Consolas,monospace;font-size:9.5pt;font-weight:bold;text-decoration:none;background-color:").append(filterBg).append(";color:").append(filterFg).append(";padding:1px 5px;border:1px solid ").append(accentHex).append(";}")
            .append("pre{font-family:'JetBrains Mono',Consolas,monospace;font-size:9.5pt;background-color:").append(codeBg).append(";color:").append(textHex).append(";padding:6px 8px;margin:5px 0;border:1px solid ").append(borderHex).append(";}")
            .append("table.kv{width:100%;border-collapse:collapse;margin:4px 0 6px 0;border:1px solid ").append(borderHex).append(";font-size:9.5pt;}")
            .append("table.kv th{background-color:").append(thBg).append(";color:").append(mutedHex).append(";font-weight:bold;font-size:9pt;text-align:left;padding:4px 6px;border-bottom:1px solid ").append(borderHex).append(";}")
            .append("table.kv td{background-color:").append(tdAlt).append(";padding:4px 6px;border-bottom:1px solid ").append(borderHex).append(";vertical-align:top;}")
            .append("div.callout{padding:6px 9px;margin:2px 0 6px 0;}")
            .append("</style></head><body>");

        if (rawMd == null || rawMd.trim().isEmpty()) {
            html.append("</body></html>");
            return html.toString();
        }

        String[] lines = rawMd.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            String t = line.trim();
            if (t.isEmpty()) { i++; continue; }

            // Fenced code block
            if (t.startsWith("```")) {
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length && !lines[i].trim().startsWith("```")) {
                    if (code.length() > 0) code.append('\n');
                    code.append(lines[i]);
                    i++;
                }
                if (i < lines.length) i++;
                html.append("<pre>").append(escapeHtml(code.toString())).append("</pre>");
                continue;
            }

            // Blockquote / Verdict Callout
            if (t.startsWith(">")) {
                StringBuilder bq = new StringBuilder();
                while (i < lines.length && lines[i].trim().startsWith(">")) {
                    String part = lines[i].trim().substring(1).trim();
                    if (bq.length() > 0) bq.append("<br/>");
                    bq.append(formatInline(part));
                    i++;
                }
                String rawPlain = bq.toString();
                String cBg = calloutInfoBg, cBar = calloutInfoBar;
                if (rawPlain.contains("失败") || rawPlain.contains("故障") || rawPlain.contains("异常")) {
                    cBg = calloutErrBg; cBar = calloutErrBar;
                } else if (rawPlain.contains("关注点") || rawPlain.contains("警告") || rawPlain.contains("风险") || rawPlain.contains("⚠")) {
                    cBg = calloutWarnBg; cBar = calloutWarnBar;
                } else if (rawPlain.contains("正常")) {
                    cBg = calloutOkBg; cBar = calloutOkBar;
                }
                html.append("<div class='callout' style='background-color:").append(cBg)
                    .append(";border-left:3px solid ").append(cBar).append(";'>")
                    .append(rawPlain).append("</div>");
                continue;
            }

            // Markdown Table
            if (t.startsWith("|") && i + 1 < lines.length && isTableSeparator(lines[i + 1].trim())) {
                List<String> headers = splitTableRow(t);
                i += 2;
                html.append("<table class='kv'><tr>");
                for (String h : headers) html.append("<th>").append(formatInline(h)).append("</th>");
                html.append("</tr>");
                while (i < lines.length && lines[i].trim().startsWith("|")) {
                    List<String> cells = splitTableRow(lines[i].trim());
                    html.append("<tr>");
                    int cols = Math.max(headers.size(), cells.size());
                    for (int c = 0; c < cols; c++) {
                        String val = c < cells.size() ? cells.get(c) : "";
                        html.append("<td>").append(formatInline(val)).append("</td>");
                    }
                    html.append("</tr>");
                    i++;
                }
                html.append("</table>");
                continue;
            }

            // Headings
            if (t.startsWith("#### ")) { html.append("<h4>").append(formatInline(t.substring(5).trim())).append("</h4>"); i++; continue; }
            if (t.startsWith("### ")) { html.append("<h3>").append(formatInline(t.substring(4).trim())).append("</h3>"); i++; continue; }
            if (t.startsWith("## ")) { html.append("<h2>").append(formatInline(t.substring(3).trim())).append("</h2>"); i++; continue; }
            if (t.startsWith("# ")) { html.append("<h2>").append(formatInline(t.substring(2).trim())).append("</h2>"); i++; continue; }

            // Unordered list
            if (isBullet(t)) {
                html.append("<ul>");
                while (i < lines.length && isBullet(lines[i].trim())) {
                    String item = stripBullet(lines[i].trim());
                    html.append("<li>").append(formatInline(item)).append("</li>");
                    i++;
                }
                html.append("</ul>");
                continue;
            }

            // Ordered list
            if (isOrdered(t)) {
                html.append("<ol>");
                while (i < lines.length && isOrdered(lines[i].trim())) {
                    String item = lines[i].trim().replaceFirst("^\\d+\\.\\s*", "");
                    html.append("<li>").append(formatInline(item)).append("</li>");
                    i++;
                }
                html.append("</ol>");
                continue;
            }

            // Regular paragraph
            StringBuilder para = new StringBuilder();
            while (i < lines.length) {
                String lt = lines[i].trim();
                if (lt.isEmpty() || lt.startsWith("#") || lt.startsWith(">") || lt.startsWith("```")
                    || (lt.startsWith("|") && i + 1 < lines.length && isTableSeparator(lines[i + 1].trim()))
                    || isBullet(lt) || isOrdered(lt)) {
                    break;
                }
                if (para.length() > 0) para.append("<br/>");
                para.append(formatInline(lt));
                i++;
            }
            html.append("<p>").append(para).append("</p>");
        }
        html.append("</body></html>");
        return html.toString();
    }

    private static boolean isTableSeparator(String s) {
        return s.startsWith("|") && s.replace("|", "").replace("-", "").replace(":", "").replace(" ", "").isEmpty() && s.contains("-");
    }

    private static List<String> splitTableRow(String row) {
        String s = row.trim();
        if (s.startsWith("|")) s = s.substring(1);
        if (s.endsWith("|")) s = s.substring(0, s.length() - 1);
        String[] parts = s.split("\\|", -1);
        List<String> out = new ArrayList<>(parts.length);
        for (String p : parts) out.add(p.trim());
        return out;
    }

    private static boolean isBullet(String s) {
        return s.startsWith("- ") || s.startsWith("* ") || s.startsWith("· ") || s.startsWith("• ");
    }

    private static String stripBullet(String s) {
        return s.length() >= 2 ? s.substring(2).trim() : s;
    }

    private static boolean isOrdered(String s) {
        return s.matches("^\\d+\\.\\s+.*");
    }

    static String formatInline(String raw) {
        // Protect inline code spans first so ** inside code isn't touched, and turn `filter: ...` into clickable chips!
        Matcher m = INLINE_CODE.matcher(raw);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (m.find()) {
            out.append(formatTextStyles(escapeHtml(raw.substring(last, m.start()))));
            String code = m.group(1).trim();
            if (code.toLowerCase(Locale.ROOT).startsWith("filter:")) {
                String expr = code.substring(7).trim();
                if (!expr.isEmpty()) {
                    try {
                        String encoded = URLEncoder.encode(expr, "UTF-8");
                        out.append("<a class='flt' href='").append(FILTER_LINK_PREFIX).append(encoded)
                            .append("'>筛选: ").append(escapeHtml(expr)).append("</a>");
                    } catch (Exception ex) {
                        out.append("<code>").append(escapeHtml(code)).append("</code>");
                    }
                } else {
                    out.append("<code>").append(escapeHtml(code)).append("</code>");
                }
            } else {
                out.append("<code>").append(escapeHtml(code)).append("</code>");
            }
            last = m.end();
        }
        out.append(formatTextStyles(escapeHtml(raw.substring(last))));
        return out.toString();
    }

    private static String formatTextStyles(String escaped) {
        String s = BOLD.matcher(escaped).replaceAll("<b>$1</b>");
        s = ITALIC.matcher(s).replaceAll("<i>$1</i>");
        return s;
    }

    private static String escapeHtml(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '"': b.append("&quot;"); break;
                default: b.append(c);
            }
        }
        return b.toString();
    }
}
