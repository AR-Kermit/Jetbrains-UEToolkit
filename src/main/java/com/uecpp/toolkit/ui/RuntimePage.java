package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.uecpp.toolkit.model.RuntimeLog;
import com.uecpp.buildprogress.core.LogEntry.Level;
import com.uecpp.toolkit.model.UnrealProject;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Poll only while this page is visible. All file access stays on one worker per log. */
final class RuntimePage extends JPanel {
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

    RuntimePage(Project project) {
        super(new BorderLayout());
        add(Controls.heading(title, status, Controls.button(msg("runtime.open"), () -> Controls.open(project, index.runtimeLog(), 1)),
                Controls.button(msg("runtime.folder"), () -> Controls.folder(project, index.runtimeLog().getParent()))), BorderLayout.NORTH);
        rows = new ExplorerTable<>(msg("runtime.search"), new String[]{msg("column.level"), msg("column.time"), msg("column.category"), msg("column.message")},
                new int[]{90, 124, 168, 510}, 3,
                line -> new String[]{LogStyle.label(line.level()), line.time(), categoryName(line), line.message()},
                RuntimeLog.Line::raw, line -> LogStyle.color(line.level()), msg("runtime.copy"), RuntimeLog.Line::raw,
                RuntimeLog.Line::message);
        rows.setFilter(line -> category.includes(categoryName(line)) && severity.includes(line.level()));
        follow.addActionListener(e -> { if (follow.isSelected()) rows.end(); });
        pause.addActionListener(e -> {
            pause.setText(pause.isSelected() ? msg("runtime.resume") : msg("runtime.pause"));
            if (pause.isSelected()) status.setText(msg("runtime.paused"));
            restart();
        });
        rows.toolbar(severity, category, rows.search, follow, pause);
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
        severity.reset();
        category.reset();
        category.setCounts(java.util.Map.of());
        rows.search.setText("");
        pause.setSelected(false);
        pause.setText(msg("runtime.pause"));
        restart();
    }

    void dispose() { disposed = true; restart(); }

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

    private void showLines(RuntimeLog.Batch batch) {
        var lines = batch.lines();
        var counts = new java.util.TreeMap<String, Integer>();
        for (var line : lines) counts.merge(categoryName(line), 1, Integer::sum);
        category.setCounts(counts);
        rows.setItems(lines);
        if (follow.isSelected()) rows.end();
        long errors = lines.stream().filter(l -> l.level() == Level.ERROR).count();
        long warnings = lines.stream().filter(l -> l.level() == Level.WARNING).count();
        status.setText(batch.exists() ? String.join("    ·    ", msg("runtime.lines", lines.size()),
                msg("count.errors", errors), msg("count.warnings", warnings))
                : msg("runtime.wait.path", index.name()));
    }
}
