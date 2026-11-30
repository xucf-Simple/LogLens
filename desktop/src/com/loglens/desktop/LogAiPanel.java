package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;

final class LogAiPanel extends JPanel {
    private final Desktop owner;
    private final JButton analyze = new JButton("AI 解析日志"), settings = Desktop.icon("settings","配置 LongCat API Key",this::settings);
    private final JLabel status = new JLabel();
    private final JTextArea result = new JTextArea(5, 24);
    private final JScrollPane resultView = new JScrollPane(result);
    private Record record;
    private TranslationService.Call call;

    LogAiPanel(Desktop owner) {
        super(new BorderLayout(0, 6));
        this.owner = owner;
        setName("log-ai-analysis");
        setOpaque(false);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        actions.setOpaque(false);
        actions.add(analyze);
        actions.add(settings);
        add(actions, BorderLayout.NORTH);
        JPanel feedback = new JPanel(new BorderLayout(0, 4));
        feedback.setOpaque(false);
        status.setForeground(Desktop.MUTED);
        status.setFont(status.getFont().deriveFont(11f));
        feedback.add(status, BorderLayout.NORTH);
        result.setLineWrap(true);
        result.setWrapStyleWord(true);
        result.setEditable(false);
        result.setFont(result.getFont().deriveFont(13f));
        feedback.add(resultView);
        resultView.setVisible(false);
        add(feedback);
        analyze.addActionListener(e -> preview());
        addHierarchyListener(e->{
            if((e.getChangeFlags()&java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED)!=0&&!isDisplayable()&&call!=null)
                reset(record);
        });
        reset(null);
    }

    void select(Record row) { if (record != row) reset(row); }

    private void reset(Record row) {
        if (call != null) { call.cancel(); call = null; }
        record = row;
        analyze.setText("AI 解析日志");
        analyze.setEnabled(row != null && !row.message.trim().isEmpty());
        status.setText("");
        result.setText("");
        resultView.setVisible(false);
    }

    private void preview() {
        if (call != null) {
            reset(record);
            status.setText("已取消解析");
            owner.workspace.toolActivity.add("logs","AI 解析日志","已取消");
            return;
        }
        if (record == null) return;
        if (!owner.logAi.hasKey()) { settings(); return; }
        Record selected = record;
        String data = LogAiService.preview(selected);
        JTextArea text = new JTextArea(data, 12, 52);
        text.setEditable(false);
        text.setWrapStyleWord(true);
        text.setLineWrap(true);
        text.setCaretPosition(0);
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(new JLabel("仅发送下面预览的内容给 LongCat，请先检查敏感信息。"), BorderLayout.NORTH);
        panel.add(new JScrollPane(text));
        Object[] options = {"取消", "发送并解析"};
        if (JOptionPane.showOptionDialog(this, panel, "发送日志给 LongCat", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]) == 1 && record == selected) analyze(data);
    }

    void analyze(String data) {
        if (record == null || call != null) return;
        TranslationService.Call request = new TranslationService.Call();
        call = request;
        analyze.setText("取消解析");
        status.setText("LongCat 正在解析…");
        resultView.setVisible(false);
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                return owner.logAi.analyze(data, owner.logAi.key(), request);
            }
            @Override protected void done() {
                if (call != request) return;
                call = null;
                analyze.setText("重新解析");
                try {
                    result.setText(get());
                    result.setCaretPosition(0);
                    resultView.setVisible(true);
                    status.setText("LongCat 解析结果");
                    owner.workspace.toolActivity.add("logs","AI 解析日志","完成");
                } catch (Exception error) {
                    Throwable cause = error instanceof ExecutionException ? error.getCause() : error;
                    String message = cause == null ? "" : cause.getMessage();
                    status.setText(shortText(message));
                    owner.workspace.toolActivity.add("logs","AI 解析日志","失败");
                }
                revalidate();
                repaint();
            }
        }.execute();
    }

    private static String shortText(String message) {
        if (message == null || message.trim().isEmpty()) return "解析失败，请重试";
        return message.length() > 120 ? message.substring(0, 120) + "…" : message;
    }

    private void settings() {
        JPasswordField field = new JPasswordField(28);
        JCheckBox remember = new JCheckBox("记住 Key（当前 Windows 账户加密存储）",Platform.windows());
        remember.setVisible(Platform.windows());
        JPanel form = new JPanel(new BorderLayout(0, 8));
        form.add(new JLabel("LongCat API Key"), BorderLayout.NORTH);
        form.add(field);
        form.add(remember, BorderLayout.SOUTH);
        Object[] options = {"取消", "保存", "清除 Key"};
        int choice = JOptionPane.showOptionDialog(this, form, "AI 解析设置", JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        char[] chars = field.getPassword();
        String value = choice == 1 ? new String(chars).trim() : "";
        Arrays.fill(chars,'\0');
        field.setText("");
        if (choice != 1 && choice != 2) return;
        if (choice == 1 && value.isEmpty()) { status.setText("请填写 Key，或选择「清除 Key」"); return; }
        settings.setEnabled(false);
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                owner.logAi.saveKey(value, remember.isSelected());
                return null;
            }
            @Override protected void done() {
                settings.setEnabled(true);
                try {
                    get();
                    status.setText(value.isEmpty() ? "已清除 LongCat Key" : "已保存 LongCat Key");
                } catch (Exception e) {
                    status.setText(shortText(e.getCause() == null ? e.getMessage() : e.getCause().getMessage()));
                }
            }
        }.execute();
    }
}
