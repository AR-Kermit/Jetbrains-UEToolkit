package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import com.uecpp.buildprogress.ui.ViewControls;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** Shared keyboard and search behavior for the configuration and log tools. */
final class ExplorerTable<T> extends JPanel {
    private final Function<T, String> text;
    private final JLabel count = new JLabel();
    private final AbstractTableModel model;
    private List<T> items = List.of(), shown = List.of();
    private Predicate<T> filter = t -> true;
    private Consumer<T> activate;
    private final Runnable updateDetail;
    private boolean updatingRows;
    final JBTextField search;
    final JBTable table;

    ExplorerTable(String hint, String[] columns, int[] widths, int flexible, Function<T, String[]> cells,
                  Function<T, String> text, Function<T, Color> color, String copyText, Function<T, String> clipboard,
                  Function<T, String> message) {
        super(new BorderLayout());
        this.text = text;
        this.activate = row -> Controls.copy(clipboard.apply(row));
        search = ViewControls.search(hint, this::apply);
        model = new AbstractTableModel() {
            @Override public int getRowCount() { return shown.size(); }
            @Override public int getColumnCount() { return columns.length; }
            @Override public String getColumnName(int col) { return columns[col]; }
            @Override public Object getValueAt(int row, int col) { return cells.apply(shown.get(row))[col]; }
        };
        table = ViewControls.table(model);
        ViewControls.install(this, table, flexible, widths);
        if (message != null) ViewControls.fitMessages(table, flexible, row -> message.apply(shown.get(row)));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            { putClientProperty("html.disable", true); }
            @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                    boolean focus, int row, int col) {
                if (message != null && col == flexible) value = ViewControls.singleLine((String) value);
                super.getTableCellRendererComponent(t, value, selected, focus, row, col);
                setBorder(JBUI.Borders.empty(0, 7));
                if (message != null && (col == 0 || col == flexible)) setForeground(color.apply(shown.get(row)));
                else if (!selected) setForeground(col == 0 ? color.apply(shown.get(row)) : t.getForeground());
                return this;
            }
        });
        table.registerKeyboardAction(e -> openSelected(), KeyStroke.getKeyStroke("ENTER"), WHEN_FOCUSED);
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2 && table.rowAtPoint(e.getPoint()) >= 0)
                    openSelected();
            }
        });
        Runnable copySelected = () -> {
            T row = selected();
            if (row != null) Controls.copy(clipboard.apply(row));
        };
        table.registerKeyboardAction(e -> copySelected.run(), KeyStroke.getKeyStroke("control C"), WHEN_FOCUSED);
        if (message != null) {
            var preview = new MessagePreview(table, copyText);
            add(preview, BorderLayout.SOUTH);
            updateDetail = () -> {
                T row = selected();
                if (row == null) {
                    preview.clear();
                    return;
                }
                String context = java.util.Arrays.stream(cells.apply(row), 0, flexible)
                        .filter(value -> !value.isBlank()).collect(java.util.stream.Collectors.joining("    ·    "));
                preview.showMessage(context, message.apply(row), color.apply(row), clipboard.apply(row));
            };
        } else {
            JLabel info = Controls.muted("");
            info.putClientProperty("html.disable", true);
            var copy = Controls.button(copyText, copySelected);
            copy.setEnabled(false);
            JPanel footer = new JPanel(new BorderLayout(8, 0));
            footer.setBorder(JBUI.Borders.empty(4, 12, 4, 8));
            footer.add(info, BorderLayout.CENTER);
            footer.add(copy, BorderLayout.EAST);
            add(footer, BorderLayout.SOUTH);
            updateDetail = () -> {
                T row = selected();
                copy.setEnabled(row != null);
                info.setText(row == null ? "" : text.apply(row));
                info.setToolTipText(info.getText());
            };
        }
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!updatingRows && !e.getValueIsAdjusting()) updateDetail.run();
        });
    }

    void toolbar(JComponent... controls) {
        add(ViewControls.toolbar(count, controls), BorderLayout.NORTH);
    }

    void setFilter(Predicate<T> filter) { this.filter = filter; apply(); }
    void onOpen(Consumer<T> action) { activate = action; }
    private void openSelected() {
        T row = selected();
        if (row != null) activate.accept(row);
    }

    T selected() {
        int row = table.getSelectedRow();
        return row < 0 || row >= shown.size() ? null : shown.get(row);
    }

    void setItems(List<T> list) {
        items = list;
        apply();
    }

    void apply() {
        T old = selected();
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        shown = items.stream().filter(filter)
                .filter(item -> query.isEmpty() || text.apply(item).toLowerCase(Locale.ROOT).contains(query)).toList();
        updatingRows = true;
        try {
            model.fireTableDataChanged();
            if (old != null) {
                int row = shown.indexOf(old);
                if (row >= 0) table.setRowSelectionInterval(row, row);
            }
        } finally {
            updatingRows = false;
        }
        updateDetail.run();
        count.setText(shown.size() == items.size() ? msg("count.rows", items.size()) : shown.size() + " / " + items.size());
        table.getEmptyText().setText(items.isEmpty() ? msg("table.empty") : msg("table.no.match"));
    }

    void end() {
        if (shown.isEmpty()) return;
        // Follow vertically without moving the reader back to column zero.
        Rectangle last = table.getCellRect(shown.size() - 1, 0, true);
        Rectangle visible = table.getVisibleRect();
        last.x = visible.x;
        last.width = visible.width;
        table.scrollRectToVisible(last);
    }
}
