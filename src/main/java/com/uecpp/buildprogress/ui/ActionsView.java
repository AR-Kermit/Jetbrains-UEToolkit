package com.uecpp.buildprogress.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.ui.table.JBTable;
import com.uecpp.buildprogress.core.ActionRecord;
import com.uecpp.buildprogress.core.BuildSnapshot;
import com.uecpp.buildprogress.core.Fmt;
import com.intellij.openapi.project.Project;
import com.uecpp.toolkit.ui.FilterState;
import com.uecpp.toolkit.ui.LogStyle;
import com.uecpp.toolkit.ui.MultiSelectFilter;
import com.uecpp.buildprogress.core.LogEntry.Level;

import javax.swing.JLabel;
import javax.swing.JComboBox;
import com.intellij.ui.components.JBTextField;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.RowFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.util.List;
import java.util.Locale;

/** Table of finished actions, with a search field. */
public final class ActionsView extends JPanel {
    private final Model model = new Model();
    private final JBTable table = ViewControls.table(model);
    private final JBTextField search = ViewControls.search(msg("actions.search"), this::applyFilter);
    private final JComboBox<String> type = new JComboBox<>(new String[]{msg("actions.all"), msg("actions.compile"), msg("actions.link"), msg("actions.other")});
    private final MultiSelectFilter<Level> severity = LogStyle.buildFilter(this::applyFilter);
    private final JLabel countLabel = new JLabel();
    private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);

    public ActionsView(Project project) {
        super(new BorderLayout());
        var state = new FilterState(project, "actions");
        state.bind("type", type);
        state.bind("level", severity);
        state.bind("search", search);
        type.addActionListener(e -> applyFilter());
        add(ViewControls.toolbar(countLabel, type, severity, search), BorderLayout.NORTH);
        table.setRowSorter(sorter);
        Renderer renderer = new Renderer();
        table.setDefaultRenderer(Object.class, renderer);
        table.setDefaultRenderer(Long.class, renderer);
        table.setDefaultRenderer(Integer.class, renderer);
        ViewControls.install(this, table, 2, 66, 176, 500, 100, 90);
    }

    public void update(BuildSnapshot snapshot) {
        if (model.rows.equals(snapshot.actions)) {
            if (snapshot.actions.isEmpty()) applyFilter();
            return;
        }
        var levels = new java.util.EnumMap<Level, Integer>(Level.class);
        for (var action : snapshot.actions) levels.merge(action.level, 1, Integer::sum);
        severity.setCounts(levels);
        model.set(snapshot.actions);
        applyFilter();
    }

    private void applyFilter() {
        String text = search.getText().trim().toLowerCase(Locale.ROOT);
        int kind = type.getSelectedIndex();
        boolean filtered = !text.isEmpty() || kind != 0 || severity.isFiltered();
        if (!filtered) {
            sorter.setRowFilter(null);
        } else {
            sorter.setRowFilter(new RowFilter<>() {
                @Override
                public boolean include(Entry<? extends Model, ? extends Integer> entry) {
                    ActionRecord record = model.get(entry.getIdentifier());
                    if (record == null || !severity.includes(record.level)) return false;
                    return (kind == 0 || kind == record.category.ordinal() + 1)
                            && (text.isEmpty() || record.raw.toLowerCase(Locale.ROOT).contains(text));
                }
            });
        }
        int shown = sorter.getViewRowCount();
        int total = model.getRowCount();
        table.getEmptyText().setText(total == 0 ? msg("actions.wait") : msg("actions.no.match"));
        countLabel.setText(!filtered
                ? (total == com.uecpp.buildprogress.core.UbtOutputParser.MAX_ACTIONS ? msg("count.recent", total) : "")
                : msg("count.shown", shown, total));
    }

    private static final class Model extends AbstractTableModel {
        private static final String[] COLUMNS = {msg("actions.index"), msg("actions.type"), msg("actions.target"), msg("actions.time"), msg("actions.gap")};
        private List<ActionRecord> rows = List.of();

        void set(List<ActionRecord> actions) {
            rows = actions;
            fireTableDataChanged();
        }

        ActionRecord get(int row) {
            return row >= 0 && row < rows.size() ? rows.get(row) : null;
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return switch (column) {
                case 0 -> Integer.class;
                case 3, 4 -> Long.class;
                default -> String.class;
            };
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            ActionRecord record = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> record.index;
                case 1 -> record.tag.isEmpty() ? record.kind : record.kind + " [" + record.tag + "]";
                case 2 -> record.target;
                case 3 -> record.atMillis;
                case 4 -> record.deltaMillis;
                default -> "";
            };
        }
    }

    private static final class Renderer extends DefaultTableCellRenderer {
        @Override
        public java.awt.Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                               boolean focus, int row, int column) {
            int index = table.convertColumnIndexToModel(column);
            if (value instanceof Long time) {
                value = index == 3 ? Fmt.clock(time) : time > 0 ? Fmt.shortDuration(time) : "—";
            }
            super.getTableCellRendererComponent(table, value, selected, focus, row, column);
            ActionRecord item = ((Model) table.getModel()).get(table.convertRowIndexToModel(row));
            if (item != null && (index == 1 || index == 2)) setForeground(LogStyle.color(item.level));
            else if (!selected) setForeground(table.getForeground());
            setToolTipText(index == 4 ? msg("actions.gap.tip") : getText());
            return this;
        }
    }
}
