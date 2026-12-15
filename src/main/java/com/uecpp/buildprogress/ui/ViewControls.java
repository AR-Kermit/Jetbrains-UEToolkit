package com.uecpp.buildprogress.ui;

import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.event.DocumentEvent;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.WeakHashMap;
import java.util.function.IntFunction;

/** Shared controls and spacing for all three pages. */
public final class ViewControls {
    private ViewControls() {}

    public static JBTextField search(String hint, Runnable changed) {
        JBTextField field = new JBTextField(18);
        field.getEmptyText().setText(hint);
        field.setToolTipText(hint);
        field.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) { changed.run(); }
        });
        return field;
    }

    public static JComponent toolbar(JLabel count, JComponent... controls) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(6), JBUI.scale(4)));
        for (JComponent control : controls) row.add(control);
        count.setForeground(new JBColor(0x656B75, 0xA8ADBD));
        count.setFont(JBUI.Fonts.smallFont());
        row.add(count);
        JBScrollPane scroll = new JBScrollPane(row, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
                JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.setBorder(JBUI.Borders.empty());
        scroll.setViewportBorder(null);
        scroll.getHorizontalScrollBar().setUnitIncrement(JBUI.scale(24));
        return scroll;
    }

    public static JBTable table(javax.swing.table.TableModel model) {
        return new JBTable(model) {
            private boolean selectingByMouse;

            @Override
            protected void processMouseEvent(MouseEvent event) {
                selectingByMouse = getAutoResizeMode() == AUTO_RESIZE_OFF;
                try {
                    super.processMouseEvent(event);
                } finally {
                    selectingByMouse = false;
                }
            }

            @Override
            public void scrollRectToVisible(Rectangle rect) {
                // Swing tries to reveal the entire selected cell, even when it spans several screens.
                // A clicked cell is already in view. Keep keyboard, wheel and follow-tail scrolling intact.
                if (!selectingByMouse) super.scrollRectToVisible(rect);
            }

            @Override
            public boolean getScrollableTracksViewportWidth() {
                if (getAutoResizeMode() == AUTO_RESIZE_OFF) {
                    return getParent() == null || super.getPreferredSize().width <= getParent().getWidth();
                }
                return getParent() == null || getMinimumSize().width <= getParent().getWidth();
            }

            @Override
            public Dimension getPreferredSize() {
                Dimension preferred = super.getPreferredSize();
                if (getAutoResizeMode() != AUTO_RESIZE_OFF && !getScrollableTracksViewportWidth())
                    preferred.width = getMinimumSize().width;
                return preferred;
            }
        };
    }

    /** Fit the longest visible message. The enclosing scroll pane scrolls the header and rows together. */
    public static void fitMessages(JBTable table, int columnIndex, IntFunction<String> messageAt) {
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        var column = table.getColumnModel().getColumn(columnIndex);
        // Reuse measurements across refreshes without retaining evicted log strings.
        var widths = new WeakHashMap<String, Integer>();
        Runnable fit = () -> {
            var metrics = table.getFontMetrics(table.getFont());
            int longest = 0;
            for (int row = 0; row < table.getModel().getRowCount(); row++) {
                String text = messageAt.apply(row);
                int width = widths.computeIfAbsent(text, value -> metrics.stringWidth(singleLine(value)));
                longest = Math.max(longest, width);
            }
            int required = Math.max(JBUI.scale(160), longest + JBUI.scale(24) + table.getIntercellSpacing().width);
            if (required != column.getMinWidth() || required != column.getPreferredWidth()) {
                column.setMinWidth(required);
                column.setPreferredWidth(required);
                table.revalidate();
            }
        };
        table.getModel().addTableModelListener(event -> fit.run());
        table.addPropertyChangeListener("font", event -> {
            widths.clear();
            fit.run();
        });
        fit.run();
    }

    public static String singleLine(String message) {
        return message.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
    }

    public static void install(JPanel owner, JBTable table, int flexible, int... widths) {
        table.setRowHeight(Math.max(JBUI.scale(24), table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(6)));
        table.setStriped(true);
        table.setShowVerticalLines(false);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        for (int index = 0; index < widths.length; index++) {
            var column = table.getColumnModel().getColumn(index);
            column.setPreferredWidth(JBUI.scale(widths[index]));
            column.setMinWidth(JBUI.scale(index == flexible ? 160 : Math.min(widths[index], 68)));
            if (index != flexible) column.setMaxWidth(JBUI.scale(widths[index] * 2));
        }
        JBScrollPane scroll = new JBScrollPane(table);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.getHorizontalScrollBar().setUnitIncrement(JBUI.scale(24));
        scroll.setColumnHeaderView(table.getTableHeader());
        scroll.setBorder(JBUI.Borders.empty());
        owner.add(scroll, BorderLayout.CENTER);
    }
}
