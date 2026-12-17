package com.uecpp.buildprogress.settings;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.project.Project;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import com.uecpp.buildprogress.ui.ViewControls;
import com.uecpp.toolkit.ui.FilterState;
import com.uecpp.buildprogress.core.Diagnostic;
import com.uecpp.buildprogress.core.IgnoreRules;
import com.uecpp.buildprogress.core.IgnoreRules.Kind;
import com.uecpp.buildprogress.core.IgnoreRules.Rule;
import com.uecpp.buildprogress.core.IgnoreRules.Scope;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Edit a copy until Apply. Context-menu entries keep their exact identity and can be removed here. */
final class IgnoreListEditor extends JPanel {
    private final List<Rule> rows = new ArrayList<>();
    private final java.util.Map<String, String> legacyLabels = new java.util.HashMap<>();
    private final String[] scopes = {msg("tab.problems"), msg("page.runtime"), msg("ignore.both")};
    private final Model model = new Model();
    private final JBTable table = new JBTable(model);

    private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);
    private final JBTextField search = ViewControls.search(msg("ignore.search"), this::filter);

    IgnoreListEditor(Project project) {
        super(new BorderLayout());
        for (int i = 0; i < model.getColumnCount(); i++) sorter.setSortable(i, false);
        sorter.setSortsOnUpdates(true);
        table.setRowSorter(sorter);
        new FilterState(project, "ignoreList").bind("search", search);
        table.getTableHeader().setReorderingAllowed(false);
        table.putClientProperty("terminateEditOnFocusLost", true);
        table.setDefaultRenderer(String.class, new DefaultTableCellRenderer() {
            { putClientProperty("html.disable", true); }
            @Override protected void setValue(Object value) {
                super.setValue(value);
                setToolTipText(getText());
            }
        });
        var columns = table.getColumnModel();
        columns.getColumn(0).setCellEditor(new DefaultCellEditor(new JComboBox<>(scopes)));
        columns.getColumn(0).setPreferredWidth(JBUI.scale(145));
        columns.getColumn(1).setPreferredWidth(JBUI.scale(340));
        columns.getColumn(2).setMaxWidth(JBUI.scale(90));
        table.setPreferredScrollableViewportSize(JBUI.size(550, 130));
        var scroll = new JBScrollPane(table);
        scroll.setColumnHeaderView(table.getTableHeader());
        add(scroll, BorderLayout.CENTER);
        var buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(4), JBUI.scale(4)));
        var add = new JButton(msg("ignore.add"));
        var remove = new JButton(msg("ignore.remove"));
        remove.setEnabled(false);
        table.getSelectionModel().addListSelectionListener(e -> remove.setEnabled(table.getSelectedRow() >= 0));
        add.addActionListener(e -> {
            finishEdit();
            search.setText("");
            int row = rows.size();
            rows.add(new Rule(Scope.BUILD, Kind.TEXT, "", ""));
            model.fireTableRowsInserted(row, row);
            table.setRowSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 1, true));
            if (table.editCellAt(row, 1)) table.getEditorComponent().requestFocusInWindow();
        });
        remove.addActionListener(e -> {
            finishEdit();
            int[] selected = java.util.Arrays.stream(table.getSelectedRows())
                    .map(table::convertRowIndexToModel).sorted().toArray();
            for (int i = selected.length - 1; i >= 0; i--) rows.remove(selected[i]);
            model.fireTableDataChanged();
        });
        buttons.add(add);
        buttons.add(remove);
        var toolbar = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        toolbar.add(search, BorderLayout.CENTER);
        toolbar.add(buttons, BorderLayout.EAST);
        add(toolbar, BorderLayout.NORTH);
    }

    private void filter() {
        finishEdit();
        String query = search.getText().strip();
        // Treat regex syntax as literal search text so fragments of a pattern remain searchable.
        sorter.setRowFilter(query.isEmpty() ? null : RowFilter.regexFilter("(?iu)" + Pattern.quote(query), 0, 1));
        table.getEmptyText().setText(msg(query.isEmpty() ? "table.empty" : "table.no.match"));
    }

    private void finishEdit() {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
    }

    void reset(IgnoreRules rules, List<Diagnostic> diagnostics) {
        legacyLabels.clear();
        for (var item : diagnostics) {
            if (item.ignored) legacyLabels.put(item.ignoreId(), item.ignoreLabel());
        }
        if (table.isEditing()) table.getCellEditor().cancelCellEditing();
        rows.clear();
        rows.addAll(rules.entries());
        model.fireTableDataChanged();
    }

    boolean isModified(IgnoreRules rules) {
        return table.isEditing() || !rows.equals(rules.entries());
    }

    IgnoreRules validated() throws ConfigurationException {
        finishEdit();
        for (int i = 0; i < rows.size(); i++) {
            Rule rule = rows.get(i);
            if (rule.text().isBlank()) throw invalidRow(i, msg("ignore.empty", i + 1));
            if (rule.kind() != Kind.REGEX) continue;
            try {
                rule.compile();
            } catch (PatternSyntaxException ex) {
                throw invalidRow(i, msg("ignore.invalid", i + 1, ex.getDescription()));
            }
        }
        return new IgnoreRules(rows);
    }

    private ConfigurationException invalidRow(int row, String message) {
        search.setText("");
        table.setRowSelectionInterval(row, row);
        table.scrollRectToVisible(table.getCellRect(row, 1, true));
        return new ConfigurationException(message);
    }

    private final class Model extends AbstractTableModel {
        private final String[] titles = {msg("ignore.scope"), msg("ignore.pattern"), msg("ignore.regex")};
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return titles.length; }
        @Override public String getColumnName(int col) { return titles[col]; }
        @Override public Class<?> getColumnClass(int col) { return col == 2 ? Boolean.class : String.class; }
        @Override public boolean isCellEditable(int row, int col) { return !rows.get(row).exact(); }
        @Override public Object getValueAt(int row, int col) {
            Rule rule = rows.get(row);
            String scope = scopes[rule.scope().ordinal()];
            return switch (col) {
                case 0 -> !rule.exact() ? scope : msg(rule.kind() == Kind.ALLOW ? "ignore.allow" : "ignore.exact", scope);
                case 1 -> rule.text().equals(rule.id()) ? legacyLabels.getOrDefault(rule.id(), rule.text()) : rule.text();
                default -> rule.kind() == Kind.REGEX;
            };
        }

        @Override public void setValueAt(Object value, int row, int col) {
            Rule rule = rows.get(row);
            if (rule.exact()) return;
            Scope scope = col == 0 ? Scope.values()[List.of(scopes).indexOf(value)] : rule.scope();
            Kind kind = col == 2 ? Boolean.TRUE.equals(value) ? Kind.REGEX : Kind.TEXT : rule.kind();
            rows.set(row, new Rule(scope, kind, "", col == 1 ? value.toString() : rule.text()));
            fireTableCellUpdated(row, col);
        }
    }
}
