package com.uecpp.toolkit.ui;

import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;

/** Independent of the table viewport so the full context stays visible while scrolling sideways. */
public final class MessagePreview extends JPanel {
    private final JTextArea text = new JTextArea(3, 0);
    private String copyValue;
    private String displayedContext;

    public MessagePreview(JTable table, String copyLabel) {
        super(new BorderLayout(JBUI.scale(8), 0));
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setFont(table.getFont());
        table.addPropertyChangeListener("font", event -> text.setFont(table.getFont()));
        text.setBorder(JBUI.Borders.empty(5, 10));
        add(new JBScrollPane(text, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER), BorderLayout.CENTER);
        var copy = Controls.button(copyLabel, () -> Controls.copy(copyValue));
        var buttons = new JPanel(new BorderLayout());
        buttons.setOpaque(false);
        buttons.add(copy, BorderLayout.NORTH);
        add(buttons, BorderLayout.EAST);
        setBorder(JBUI.Borders.empty(3, 6, 4, 8));
        setVisible(false);
    }

    public void showMessage(String context, String message, Color color, String original) {
        // A log append should not reset the reader's scroll position or text selection.
        text.setForeground(color);
        // Ignoring or restoring a row changes its level marker without changing the original log line.
        if (original.equals(copyValue) && context.equals(displayedContext)) return;
        copyValue = original;
        displayedContext = context;
        text.setText(context.isEmpty() ? message : context + "\n" + message);
        text.setCaretPosition(0);
        setVisible(true);
    }

    public void clear() {
        if (copyValue == null) return;
        copyValue = null;
        displayedContext = null;
        text.setText("");
        setVisible(false);
    }
}
