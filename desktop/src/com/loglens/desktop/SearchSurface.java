package com.loglens.desktop;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.ActionEvent;

class SearchSurface extends JPanel {
    static final int FIND_WIDTH = 354;
    static Color DIVIDER = new Color(225, 231, 238);
    static Color BACKGROUND = new Color(250, 252, 255);
    private final boolean rounded;

    SearchSurface() {
        this(new BorderLayout(), true);
    }

    SearchSurface(LayoutManager layout, boolean rounded) {
        super(layout);
        this.rounded = rounded;
        setOpaque(!rounded);
        if (rounded) setBorder(BorderFactory.createEmptyBorder(1, 1, 3, 1));
    }

    @Override protected void paintComponent(Graphics raw) {
        if (!rounded) {
            super.paintComponent(raw);
            return;
        }
        Graphics2D g = (Graphics2D) raw.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        boolean dark = AppTheme.current().dark;
        g.setColor(dark ? AppTheme.blend(Desktop.BORDER, Color.BLACK, 0.35f) : new Color(224, 230, 238));
        g.fillRoundRect(0, 2, getWidth(), getHeight() - 2, 20, 20);
        g.setColor(BACKGROUND);
        g.fillRoundRect(0, 0, getWidth(), getHeight() - 2, 20, 20);
        g.setColor(dark ? Desktop.BORDER : new Color(216, 226, 236));
        g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 3, 20, 20);
        g.dispose();
    }

    static JPanel queryRow(JComponent input, JComponent trailing) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(5, 12, 4, 8));
        placeQuery(row, input, trailing);
        return row;
    }

    private static void placeQuery(JPanel row, JComponent input, JComponent trailing) {
        row.add(new JLabel(new StudioIcon("search")), BorderLayout.WEST);
        row.add(input);
        row.add(trailing, BorderLayout.EAST);
    }

    static SearchSurface inline(JTextField input, JButton trailing) {
        SearchSurface surface = new SearchSurface(new BorderLayout(6, 0), true);
        surface.setBorder(BorderFactory.createEmptyBorder(2, 9, 3, 5));
        placeQuery(surface, input, trailing);
        return surface;
    }

    static JPanel commands(JLabel count, JComponent... controls) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, DIVIDER),
            BorderFactory.createEmptyBorder(3, 8, 3, 11)));
        JPanel leading = new JPanel(new FlowLayout(FlowLayout.LEFT, 1, 0));
        leading.setOpaque(false);
        for (JComponent control : controls) leading.add(control);
        row.add(leading, BorderLayout.WEST);
        count.setFont(count.getFont().deriveFont(12f));
        count.setHorizontalAlignment(SwingConstants.RIGHT);
        row.add(count);
        return row;
    }

    static void styleInput(JTextComponent input, String label) {
        input.setOpaque(false);
        input.setBorder(BorderFactory.createEmptyBorder(3, 0, 2, 0));
        input.getAccessibleContext().setAccessibleName(label);
        input.putClientProperty("JTextField.placeholderText", label);
    }

    static JButton button(String icon, String label, Runnable action) {
        JButton button = Desktop.icon(icon, label, action);
        button.getAccessibleContext().setAccessibleName(label);
        return button;
    }

    static SearchSurface filter(JTextField input, String label) {
        styleInput(input, label);
        JButton clear = button("close", "清空搜索", () -> {
            input.setText("");
            input.requestFocusInWindow();
        });
        clear.setEnabled(!input.getText().isEmpty());
        Desktop.changed(input, () -> clear.setEnabled(!input.getText().isEmpty()));
        return inline(input, clear);
    }

    static void bind(JComponent input, int condition, String key, String id, Runnable action) {
        input.getInputMap(condition).put(KeyStroke.getKeyStroke(key), id);
        input.getActionMap().put(id, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { action.run(); }
        });
    }
}

