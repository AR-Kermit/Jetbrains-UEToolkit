package com.uecpp.buildprogress.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.uecpp.toolkit.ui.MessagePreview;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.uecpp.toolkit.ui.FilterState;
import com.uecpp.buildprogress.UEBuildProgressService;
import com.uecpp.buildprogress.core.BuildSnapshot;
import com.uecpp.buildprogress.core.Diagnostic;
import com.uecpp.buildprogress.core.LogEntry.Level;
import com.uecpp.toolkit.ui.LogStyle;
import com.uecpp.toolkit.ui.MultiSelectFilter;

import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/** Diagnostics filtered by level, file, plugin, diagnostic code and free text. */
public final class ProblemsView extends JPanel {
    /** Code of a diagnostic that carries no code at all; shown as its own filter entry. */
    private static final String NO_CODE = msg("problems.no.code");
    /** File of a diagnostic that was not reported against any file. */
    private static final String NO_FILE = msg("problems.no.file");
    /** Plugin of a diagnostic that does not live below a Plugins folder. */
    private static final String NO_PLUGIN = msg("problems.project");

    private final transient Project project;
    private final Model model = new Model();
    private final JBTable table = ViewControls.table(model);
    private final MultiSelectFilter<Level> severity = LogStyle.filter(this::rebuild, Level.ERROR, Level.WARNING);
    private final JBTextField contentFilter = ViewControls.search(msg("problems.search"), this::rebuild);
    private final JCheckBox showIgnored = new JCheckBox(LogStyle.showIgnoredLabel(0));
    private final UEBuildProgressService service;
    private final MessagePreview detail = new MessagePreview(table, msg("problems.copy"));
    private boolean updatingRows;
    private final JLabel countLabel = new JLabel();
    private final MultiSelectFilter<String> fileFilter = MultiSelectFilter.searchable(msg("problems.file"), this::rebuild);
    private final MultiSelectFilter<String> pluginFilter = MultiSelectFilter.searchable(msg("problems.plugin"), this::rebuild);
    private final MultiSelectFilter<String> codeFilter = MultiSelectFilter.searchable(msg("problems.code"), this::rebuild);
    private List<Diagnostic> all = new ArrayList<>();
    private int activeCount;
    private boolean includingIgnored;

    public ProblemsView(UEBuildProgressService service) {
        super(new BorderLayout());
        this.service = service;
        this.project = service.getProject();
        var state = new FilterState(project, "problems");
        state.bind("level", severity);
        state.bind("file", fileFilter);
        state.bind("plugin", pluginFilter);
        state.bind("code", codeFilter);
        state.bind("search", contentFilter);
        showIgnored.setSelected(service.showIgnored());
        fileFilter.setToolTipText(msg("problems.file.tip"));
        pluginFilter.setToolTipText(msg("problems.plugin.tip"));
        codeFilter.setToolTipText(msg("problems.code.tip"));
        showIgnored.setToolTipText(msg("problems.show.ignored.tip"));
        showIgnored.addActionListener(e -> service.setShowIgnored(showIgnored.isSelected()));
        add(ViewControls.toolbar(countLabel, severity, contentFilter, fileFilter, pluginFilter,
                codeFilter, showIgnored), BorderLayout.NORTH);
        ViewControls.install(this, table, 3, 74, 220, 92, 570);
        ViewControls.fitMessages(table, 3, row -> model.get(row).message);
        add(detail, BorderLayout.SOUTH);
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!updatingRows && !event.getValueIsAdjusting()) showDetail();
        });
        table.registerKeyboardAction(e -> navigateTo(table.getSelectedRow()), KeyStroke.getKeyStroke("ENTER"),
                javax.swing.JComponent.WHEN_FOCUSED);
        table.setDefaultRenderer(Object.class, new Renderer());
        table.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { showMenu(e); }
            @Override public void mouseReleased(MouseEvent e) { showMenu(e); }

            private void showMenu(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int row = table.rowAtPoint(e.getPoint());
                if (row < 0) return;
                table.setRowSelectionInterval(row, row);
                // Capture the clicked problem before the next batch can reorder the table.
                Diagnostic item = model.get(table.convertRowIndexToModel(row));
                JPopupMenu popup = new JPopupMenu();
                JMenuItem action = popup.add(msg(item.ignored ? "problems.unignore" : "problems.ignore"));
                action.addActionListener(event -> service.setIgnored(item, !item.ignored));
                popup.show(table, e.getX(), e.getY());
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    navigateTo(table.rowAtPoint(e.getPoint()));
                }
            }
        });
        rebuild();
    }

    public void update(BuildSnapshot snapshot) {
        if (snapshot.diagnostics.equals(all) && includingIgnored == service.showIgnored()) return;
        includingIgnored = service.showIgnored();
        showIgnored.setSelected(includingIgnored);
        all = snapshot.diagnostics;
        int ignored = 0;
        var levels = new java.util.EnumMap<Level, Integer>(Level.class);
        for (var item : all) {
            if (item.ignored) ignored++;
            if (includingIgnored || !item.ignored) levels.merge(level(item), 1, Integer::sum);
        }
        activeCount = all.size() - (includingIgnored ? 0 : ignored);
        showIgnored.setText(LogStyle.showIgnoredLabel(ignored));
        severity.setCounts(levels);
        updateCounts(fileFilter, ProblemsView::fileOf);
        updateCounts(pluginFilter, ProblemsView::pluginOf);
        updateCounts(codeFilter, ProblemsView::codeOf);
        rebuild();
    }

    private void updateCounts(MultiSelectFilter<String> filter, Function<Diagnostic, String> extractor) {
        var counts = new java.util.TreeMap<String, Integer>(String.CASE_INSENSITIVE_ORDER.thenComparing(String::compareTo));
        for (var item : all) {
            if (includingIgnored || !item.ignored) counts.merge(extractor.apply(item), 1, Integer::sum);
        }
        filter.setCounts(counts);
    }

    private static Level level(Diagnostic item) { return item.isError() ? Level.ERROR : Level.WARNING; }

    private static String codeOf(Diagnostic diagnostic) {
        return diagnostic.code == null || diagnostic.code.isEmpty() ? NO_CODE : diagnostic.code;
    }

    /** File name of a diagnostic; problems without a file share one entry. */
    private static String fileOf(Diagnostic diagnostic) {
        String path = pathOf(diagnostic);
        if (path.isEmpty()) {
            return NO_FILE;
        }
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    /** Folder right below a Plugins directory, i.e. the plugin that owns the diagnostic. */
    private static String pluginOf(Diagnostic diagnostic) {
        String path = pathOf(diagnostic);
        int index = path.toLowerCase(Locale.ROOT).indexOf("/plugins/");
        if (index < 0) {
            return NO_PLUGIN;
        }
        String rest = path.substring(index + "/plugins/".length());
        int slash = rest.indexOf('/');
        return slash < 0 ? rest : rest.substring(0, slash);
    }

    private static String pathOf(Diagnostic diagnostic) {
        return diagnostic.file == null ? "" : diagnostic.file.replace('\\', '/');
    }

    private Diagnostic selected() {
        int row = table.getSelectedRow();
        return row < 0 || row >= table.getRowCount() ? null : model.get(table.convertRowIndexToModel(row));
    }

    private void showDetail() {
        Diagnostic item = selected();
        if (item == null) {
            detail.clear();
            return;
        }
        String location = item.file + (item.line > 0 ? ":" + item.line : "");
        String message = (item.code.isEmpty() ? "" : item.code + "  ") + item.message;
        detail.showMessage(location, message, LogStyle.color(level(item)),
                location.isEmpty() ? message : location + "\n" + message);
    }

    private void rebuild() {
        String text = contentFilter.getText().trim().toLowerCase(Locale.ROOT);
        List<Diagnostic> rows = new ArrayList<>();
        Diagnostic selection = selected();
        int selectedIndex = -1;
        for (Diagnostic diagnostic : all) {
            if (diagnostic.ignored && !showIgnored.isSelected()) continue;
            if (!severity.includes(level(diagnostic)) || !fileFilter.includes(fileOf(diagnostic))
                    || !pluginFilter.includes(pluginOf(diagnostic)) || !codeFilter.includes(codeOf(diagnostic))) continue;
            if (!text.isEmpty() && !(diagnostic.file + " " + diagnostic.code + " " + diagnostic.message).toLowerCase(Locale.ROOT).contains(text)) {
                continue;
            }
            if (selection != null && selection.ignoreId().equals(diagnostic.ignoreId())) selectedIndex = rows.size();
            rows.add(diagnostic);
        }
        updatingRows = true;
        try {
            model.set(rows);
            if (selectedIndex >= 0) table.setRowSelectionInterval(selectedIndex, selectedIndex);
        } finally {
            updatingRows = false;
        }
        showDetail();

        boolean filtered = severity.isFiltered() || fileFilter.isFiltered() || pluginFilter.isFiltered()
                || codeFilter.isFiltered() || !text.isEmpty();
        table.getEmptyText().setText(filtered ? msg("problems.no.match")
                : activeCount == 0 && !all.isEmpty() ? msg("problems.all.ignored") : msg("problems.none"));
        if (filtered) {
            countLabel.setText(msg("count.shown", rows.size(), activeCount));
        } else if (all.size() == com.uecpp.buildprogress.core.UbtOutputParser.MAX_DIAGNOSTICS) {
            countLabel.setText(msg("count.recent", activeCount));
        } else {
            countLabel.setText(msg("problems.navigate"));
        }
    }

    private void navigateTo(int viewRow) {
        if (viewRow < 0 || viewRow >= table.getRowCount()) {
            return;
        }
        Diagnostic diagnostic = model.get(table.convertRowIndexToModel(viewRow));
        if (diagnostic == null || diagnostic.file == null || diagnostic.file.isEmpty() || project == null) {
            return;
        }
        VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByPath(diagnostic.file.replace('\\', '/'));
        if (file == null) {
            return;
        }
        int line = Math.max(0, diagnostic.line - 1);
        new OpenFileDescriptor(project, file, line, 0).navigate(true);
    }

    private static final class Model extends AbstractTableModel {
        private static final String[] COLUMNS = {msg("column.level"), msg("column.location"), msg("problems.code"), msg("column.content")};
        private List<Diagnostic> rows = new ArrayList<>();

        void set(List<Diagnostic> diagnostics) {
            rows = diagnostics;
            fireTableDataChanged();
        }

        Diagnostic get(int row) {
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
        public Object getValueAt(int rowIndex, int columnIndex) {
            Diagnostic diagnostic = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> diagnostic.ignored ? LogStyle.IGNORED_MARK : "";
                case 1 -> diagnostic.location();
                case 2 -> diagnostic.code == null || diagnostic.code.isEmpty() ? "" : diagnostic.code;
                case 3 -> ViewControls.singleLine(diagnostic.message);
                default -> "";
            };
        }
    }

    private static final class Renderer extends DefaultTableCellRenderer {
        Renderer() { putClientProperty("html.disable", true); }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus,
                                                       int row, int column) {
            Component component = super.getTableCellRendererComponent(table, value, selected, focus, row, column);
            Diagnostic diagnostic = null;
            if (table.getModel() instanceof Model model) {
                diagnostic = model.get(table.convertRowIndexToModel(row));
            }
            column = table.convertColumnIndexToModel(column);
            if (component instanceof JLabel label) {
                label.setToolTipText(diagnostic == null ? null : column == 1 ? diagnostic.file : diagnostic.message);
                label.setIcon(null);
                label.setHorizontalAlignment(column == 0 ? SwingConstants.CENTER : SwingConstants.LEFT);
                if (column == 0) {
                    if (diagnostic != null) label.setToolTipText(LogStyle.levelText(level(diagnostic), diagnostic.ignored));
                    label.setIcon(diagnostic != null && diagnostic.isError() ? Icons.ERROR : Icons.WARNING);
                }
                if (diagnostic != null && (column == 2 || column == 3)) {
                    label.setForeground(LogStyle.color(level(diagnostic)));
                } else if (!selected) {
                    label.setForeground(table.getForeground());
                }
            }
            return component;
        }
    }
}
