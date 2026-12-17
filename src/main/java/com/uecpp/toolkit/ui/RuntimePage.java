package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.application.ApplicationManager;
import com.uecpp.buildprogress.UEBuildProgressService;
import com.uecpp.buildprogress.core.IgnoreRules;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.uecpp.toolkit.model.RuntimeLog;
import com.uecpp.buildprogress.core.LogEntry.Level;
import com.uecpp.toolkit.model.UnrealProject;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Poll only while this page is visible. All file access stays on one worker per log. */
final class RuntimePage extends JPanel {
    private final UEBuildProgressService service;
    private final Runnable rulesListener = this::rulesChanged;
    private final JCheckBox showIgnored = new JCheckBox(LogStyle.showIgnoredLabel(0));
    private IgnoreRules rules;
    private RuntimeLog.Batch latest;
    private Map<RuntimeLog.Line, Boolean> ignored = new IdentityHashMap<>();
    private final JLabel title = new JLabel();
    private final JLabel status = Controls.muted("");
    private final JCheckBox follow = new JCheckBox(msg("log.follow"), true);
    private final JToggleButton pause = new JToggleButton(msg("runtime.pause"));
    private final MultiSelectFilter<Level> severity = LogStyle.filter(this::filter, Level.INFO, Level.WARNING, Level.ERROR);
    private final MultiSelectFilter<String> category = MultiSelectFilter.searchable(msg("column.category"), this::filter);
    private final ExplorerTable<RuntimeLog.Line> rows;
    private UnrealProject index;
    private ScheduledFuture<?> future;
    private int generation;
    private boolean disposed;

    RuntimePage(UEBuildProgressService service) {
        super(new BorderLayout());
        this.service = service;
        var project = service.getProject();
        rules = service.ignoreRules();
        service.addListener(rulesListener);
        add(Controls.heading(title, status, Controls.button(msg("runtime.open"), () -> Controls.open(project, index.runtimeLog(), 1)),
                Controls.button(msg("runtime.folder"), () -> Controls.folder(project, index.runtimeLog().getParent()))), BorderLayout.NORTH);
        rows = new ExplorerTable<>(msg("runtime.search"), new String[]{msg("column.level"), msg("column.time"), msg("column.category"), msg("column.message")},
                new int[]{110, 124, 168, 510}, 3,
                line -> new String[]{LogStyle.levelText(line.level(), ignored.getOrDefault(line, false)), line.time(), categoryName(line), line.message()},
                RuntimeLog.Line::raw, line -> LogStyle.color(line.level()), msg("runtime.copy"), RuntimeLog.Line::raw,
                RuntimeLog.Line::message);
        rows.setFilter(line -> category.includes(categoryName(line)) && severity.includes(line.level()));
        var state = new FilterState(project, "runtime");
        state.bind("level", severity);
        state.bind("category", category);
        state.bind("search", rows.search);
        state.bind("follow", follow);
        state.bind("showIgnored", showIgnored);
        showIgnored.setToolTipText(msg("problems.show.ignored.tip"));
        showIgnored.addActionListener(e -> refreshRows());
        rows.table.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { showMenu(e); }
            @Override public void mouseReleased(MouseEvent e) { showMenu(e); }
            private void showMenu(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int row = rows.table.rowAtPoint(e.getPoint());
                if (row < 0) return;
                rows.table.setRowSelectionInterval(row, row);
                var line = rows.selected();
                boolean hide = !ignored.getOrDefault(line, false);
                var popup = new JPopupMenu();
                popup.add(msg(hide ? "runtime.ignore" : "runtime.unignore"))
                        .addActionListener(event -> service.setIgnored(line, hide));
                popup.show(rows.table, e.getX(), e.getY());
            }
        });
        follow.addActionListener(e -> { if (follow.isSelected()) rows.end(); });
        pause.addActionListener(e -> {
            pause.setText(pause.isSelected() ? msg("runtime.resume") : msg("runtime.pause"));
            if (pause.isSelected()) status.setText(msg("runtime.paused"));
            restart();
        });
        rows.toolbar(severity, category, rows.search, showIgnored, follow, pause);
        add(rows, BorderLayout.CENTER);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) restart();
        });
    }

    private static String categoryName(RuntimeLog.Line line) {
        return line.category().isEmpty() ? msg("runtime.no.category") : line.category();
    }

    private void filter() {
        rows.apply();
        if (follow.isSelected()) rows.end();
    }

    void showProject(UnrealProject next) {
        index = next;
        title.setText(next.name() + ".log");
        title.setToolTipText(next.runtimeLog().toString());
        status.setText(msg("runtime.wait"));
        rows.setItems(List.of());
        latest = null;
        ignored.clear();
        category.setCounts(Map.of());
        severity.setCounts(Map.of());
        showIgnored.setText(LogStyle.showIgnoredLabel(0));
        pause.setSelected(false);
        pause.setText(msg("runtime.pause"));
        restart();
    }

    void dispose() {
        service.removeListener(rulesListener);
        disposed = true;
        restart();
    }

    private void restart() {
        int current = ++generation;
        if (future != null) future.cancel(false);
        if (disposed || index == null || !isShowing() || pause.isSelected()) return;
        var path = index.runtimeLog();
        future = AppExecutorUtil.getAppScheduledExecutorService().scheduleWithFixedDelay(new Runnable() {
            private RuntimeLog reader;
            private boolean failed;
            @Override public void run() {
                try {
                    if (reader == null) reader = new RuntimeLog(path, 5000);
                    RuntimeLog.Batch batch = reader.poll();
                    failed = false;
                    if (batch != null) ApplicationManager.getApplication().invokeLater(() -> {
                        if (current == generation) showLines(batch);
                    });
                } catch (Exception error) {
                    reader = null;
                    if (!failed) ApplicationManager.getApplication().invokeLater(() -> {
                        if (current == generation) status.setText(msg("runtime.retry"));
                    });
                    failed = true;
                }
            }
        }, 0, 800, TimeUnit.MILLISECONDS);
    }

    private void rulesChanged() {
        if (rules == service.ignoreRules()) return;
        rules = service.ignoreRules();
        ignored.clear();
        if (latest != null) showLines(latest);
    }

    private void showLines(RuntimeLog.Batch batch) {
        latest = batch;
        // Consecutive batches share most Line objects. Only match new lines and release evicted ones.
        Map<RuntimeLog.Line, Boolean> matches = new IdentityHashMap<>();
        int ignoredCount = 0;
        for (var line : batch.lines()) {
            Boolean prior = ignored.get(line);
            boolean match = prior != null ? prior : rules.ignoresRuntime(line.ignoreId(), line.category(), line.message());
            matches.put(line, match);
            if (match) ignoredCount++;
        }
        ignored = matches;
        showIgnored.setText(LogStyle.showIgnoredLabel(ignoredCount));
        refreshRows();
    }

    private void refreshRows() {
        if (latest == null) return;
        var lines = showIgnored.isSelected() ? latest.lines()
                : latest.lines().stream().filter(line -> !ignored.get(line)).toList();
        var counts = new java.util.TreeMap<String, Integer>();
        var levels = new java.util.EnumMap<Level, Integer>(Level.class);
        for (var line : lines) {
            counts.merge(categoryName(line), 1, Integer::sum);
            levels.merge(line.level(), 1, Integer::sum);
        }
        severity.setCounts(levels);
        category.setCounts(counts);
        rows.setItems(lines);
        if (follow.isSelected()) rows.end();
        int errors = levels.getOrDefault(Level.ERROR, 0);
        int warnings = levels.getOrDefault(Level.WARNING, 0);
        if (!pause.isSelected()) status.setText(latest.exists() ? String.join("    ·    ", msg("runtime.lines", lines.size()),
                msg("count.errors", errors), msg("count.warnings", warnings))
                : msg("runtime.wait.path", index.name()));
    }
}
