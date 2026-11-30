package com.loglens.desktop;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Complete, offline help generated from docs/ANALYTICS_GUIDE.md at packaging time. */
final class AnalyticsHelp {
    private JDialog dialog;

    static String resource(String suffix) {
        try (InputStream in = AnalyticsHelp.class.getResourceAsStream("help/analytics." + suffix)) {
            if (in == null) throw new IOException("安装包中缺少埋点操作说明");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) >= 0) out.write(buffer, 0, count);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) { throw new IllegalStateException(e.getMessage(), e); }
    }

    static final class Content extends JPanel {
        final JEditorPane viewer = new JEditorPane();
        final JComboBox<String> chapters = new JComboBox<>();
        final JButton copy = NetworkWorkspace.button("复制完整说明", () -> {});

        Content() {
            super(new BorderLayout(0, 12));
            setBackground(Color.WHITE);
            setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
            String markdown = resource("md");
            viewer.setContentType("text/html");
            viewer.putClientProperty(JEditorPane.W3C_LENGTH_UNITS, Boolean.TRUE);
            viewer.setBackground(Color.WHITE);
            viewer.setEditable(false);
            viewer.setText(resource("html"));
            viewer.setCaretPosition(0);
            viewer.addHyperlinkListener(e -> {
                if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getDescription().startsWith("#"))
                    viewer.scrollToReference(e.getDescription().substring(1));
            });
            for (String line : markdown.split("\\r?\\n"))
                if (line.matches("#{1,3} .*")) chapters.addItem(line.replaceFirst("^#{1,3} ", ""));
            chapters.setFont(chapters.getFont().deriveFont(13f));
            chapters.addActionListener(e -> viewer.scrollToReference("section-" + chapters.getSelectedIndex()));
            JPanel top = new JPanel(new BorderLayout(16, 0));
            top.setOpaque(false);
            top.add(new JLabel("章节导航"), BorderLayout.WEST);
            top.add(chapters);
            add(top, BorderLayout.NORTH);
            JScrollPane scroll = new JScrollPane(viewer);
            scroll.setBorder(BorderFactory.createLineBorder(new Color(223, 230, 241)));
            scroll.getVerticalScrollBar().setUnitIncrement(24);
            add(scroll);
            JPanel bottom = new JPanel(new BorderLayout(16, 0));
            bottom.setOpaque(false);
            JLabel hint = new JLabel("完整离线说明 · 可保持窗口打开，对照填写校验规则");
            hint.setForeground(Desktop.MUTED);
            hint.setFont(hint.getFont().deriveFont(12f));
            bottom.add(hint);
            copy.addActionListener(e -> {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(markdown), null);
                copy.setText("已复制完整说明");
            });
            bottom.add(copy, BorderLayout.EAST);
            add(bottom, BorderLayout.SOUTH);
        }
    }

    void show(Component parent) {
        if (dialog != null && dialog.isDisplayable()) { dialog.setVisible(true); dialog.toFront(); return; }
        dialog = new JDialog(SwingUtilities.getWindowAncestor(parent), "埋点查看与校验 · 完整操作说明", Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setContentPane(new Content());
        dialog.setMinimumSize(new Dimension(600, 440));
        GraphicsConfiguration configuration = parent.getGraphicsConfiguration();
        Rectangle screen = configuration == null ? GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds() : configuration.getBounds();
        dialog.setSize(Math.min(1020, screen.width - 80), Math.min(820, screen.height - 100));
        dialog.setLocationRelativeTo(parent);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setVisible(true);
    }
}
