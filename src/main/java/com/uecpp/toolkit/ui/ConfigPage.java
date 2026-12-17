package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import com.uecpp.toolkit.model.UnrealProject;
import com.uecpp.toolkit.model.UnrealProject.Setting;

import javax.swing.*;
import java.awt.*;
import java.util.List;

final class ConfigPage extends JPanel {
    private static final String FILE_KEY = "com.uecpp.toolkit.filters.config.file";
    private final PropertiesComponent storage;
    private final JLabel title = new JLabel(msg("page.config"));
    private final JLabel summary = Controls.muted("");
    private final JComboBox<String> files = new JComboBox<>();
    private final JComboBox<String> mode = new JComboBox<>(new String[]{msg("config.all"), msg("config.array"), msg("config.duplicates")});
    private final ExplorerTable<Setting> rows;
    private UnrealProject index;
    private java.util.Set<String> repeated = java.util.Set.of();

    ConfigPage(Project project, Runnable refresh) {
        super(new BorderLayout());
        add(Controls.heading(title, summary, Controls.button(msg("config.refresh"), refresh)), BorderLayout.NORTH);
        rows = new ExplorerTable<>(msg("config.search"), new String[]{msg("config.key"), msg("config.value"), msg("config.section"), msg("config.location")},
                new int[]{215, 285, 260, 215}, 1,
                s -> new String[]{s.key(), s.value(), s.section(), s.file().getFileName() + ":" + s.line()},
                s -> index.relative(s.file()) + ":" + s.line() + "    [" + s.section() + "]   " + s.assignment(),
                s -> operation(s) ? Controls.GOOD : Controls.ACCENT,
                msg("config.copy"), s -> (s.section().isEmpty() ? "" : "[" + s.section() + "]\n") + s.assignment(), null);
        rows.onOpen(s -> Controls.open(project, s.file(), s.line()));
        files.setPrototypeDisplayValue("Config/DefaultEngine.ini     ");
        storage = PropertiesComponent.getInstance(project);
        var state = new FilterState(project, "config");
        state.bind("search", rows.search);
        state.bind("mode", mode);
        files.addActionListener(e -> {
            storage.setValue(FILE_KEY, files.getSelectedIndex() > 0 ? (String) files.getSelectedItem() : null);
            filter();
        });
        mode.addActionListener(e -> filter());
        rows.toolbar(rows.search, files, mode);
        add(rows, BorderLayout.CENTER);
    }

    private static boolean operation(Setting s) { return "+-.!".indexOf(s.key().charAt(0)) >= 0; }
    private static String identity(Setting s) {
        return (s.section() + "\n" + (operation(s) ? s.key().substring(1) : s.key())).toLowerCase(java.util.Locale.ROOT);
    }

    private void filter() {
        rows.setFilter(s -> (files.getSelectedIndex() <= 0 || index.relative(s.file()).equals(files.getSelectedItem()))
                && switch (mode.getSelectedIndex()) {
                    case 1 -> operation(s);
                    case 2 -> repeated.contains(identity(s));
                    default -> true;
                });
    }

    void showProject(UnrealProject next) {
        rows.setItems(List.of());
        index = next;
        var seen = new java.util.HashSet<String>();
        repeated = new java.util.HashSet<>();
        for (Setting row : next.settings()) if (!seen.add(identity(row))) repeated.add(identity(row));
        var options = new DefaultComboBoxModel<String>();
        options.addElement(msg("config.files"));
        next.settings().stream().map(Setting::file).distinct().map(index::relative).forEach(options::addElement);
        String saved = storage.getValue(FILE_KEY);
        if (saved != null && options.getIndexOf(saved) > 0) options.setSelectedItem(saved);
        files.setModel(options);
        title.setText(msg("page.config") + "    ·    " + next.name());
        summary.setText(msg("config.summary", options.getSize() - 1));
        if (!next.notices().isEmpty()) summary.setText(summary.getText() + "    ·    " + msg("config.skipped", next.notices().size()));
        summary.setToolTipText(next.notices().isEmpty() ? null : String.join(" · ", next.notices().stream().map(notice -> switch (notice.kind()) {
            case LIMIT -> msg("config.limit");
            case READ -> msg("config.read.error", notice.path().getFileName());
            case SCAN -> msg("config.scan.error", notice.path().getFileName());
            case LARGE -> msg("config.large", notice.path().getFileName());
        }).toList()));
        rows.setItems(next.settings());
        filter();
    }
}
