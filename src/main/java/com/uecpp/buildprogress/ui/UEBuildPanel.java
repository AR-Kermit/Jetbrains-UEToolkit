package com.uecpp.buildprogress.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataProvider;
import com.intellij.ui.components.JBTabbedPane;
import com.uecpp.buildprogress.UEBuildProgressService;
import com.uecpp.buildprogress.UEBuildProgressService.View;
import com.uecpp.buildprogress.core.BuildSnapshot;
import com.uecpp.buildprogress.core.UbtOutputParser.Phase;
import com.uecpp.buildprogress.settings.UEBuildSettings;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BorderLayout;

/** One persistent set of tabs per project. Only the selected tab refreshes during a build. */
public final class UEBuildPanel extends JPanel implements Disposable, DataProvider {
    private final UEBuildProgressService service;
    private final UEBuildSettings settings = UEBuildSettings.getInstance();
    private final BuildStrip strip;
    private final JBTabbedPane tabs = new JBTabbedPane();
    private final ActionsView actions = new ActionsView();
    private final ProblemsView problems;
    private final LogView log = new LogView();
    private final Runnable listener = this::refresh;
    private final Timer clock;
    private BuildSnapshot last;
    private long lastBuildId = -1;
    private View defaultView;

    public UEBuildPanel(UEBuildProgressService service) {
        super(new BorderLayout());
        this.service = service;
        strip = new BuildStrip(service.getProject());
        clock = new Timer(500, e -> strip.tick());
        problems = new ProblemsView(service);
        tabs.addTab(msg("tab.actions"), actions);
        tabs.addTab(msg("tab.problems"), problems);
        tabs.addTab(msg("tab.log"), log);
        add(strip, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
        tabs.addChangeListener(e -> refreshPage());
        service.addListener(listener);
        settings.addListener(listener);
        refresh();
    }

    public void select(View view) {
        tabs.setSelectedIndex(view.ordinal());
    }

    private void refresh() {
        if (service.getProject().isDisposed()) return;
        var update = service.current();
        BuildSnapshot snapshot = update.snapshot();
        var prefs = settings.getState();
        boolean newBuild = lastBuildId != update.buildId();
        lastBuildId = update.buildId();
        boolean failed = snapshot.phase == Phase.FAILED && (newBuild || last.phase != Phase.FAILED);
        last = snapshot;
        strip.update(snapshot, prefs.showEta, service.hasReadError());
        if (snapshot.isActive()) clock.start();
        else clock.stop();

        if (newBuild) {
            actions.resetFilters();
            problems.resetFilters();
            log.resetFilters();
        }
        if (newBuild || defaultView != prefs.defaultView) {
            defaultView = prefs.defaultView;
            tabs.setSelectedIndex(defaultView.ordinal());
        }
        if (failed && prefs.showProblemsOnFailure) {
            boolean hasProblems = snapshot.diagnostics.stream().anyMatch(item -> !item.ignored);
            tabs.setSelectedIndex((hasProblems ? View.PROBLEMS : View.LOG).ordinal());
        }
        setTabTitle(View.ACTIONS, msg("tab.actions"), snapshot.compileCount + snapshot.linkCount + snapshot.otherCount);
        setTabTitle(View.PROBLEMS, msg("tab.problems"), snapshot.errorCount + snapshot.warningCount);
        refreshPage();
    }

    private void setTabTitle(View view, String name, int count) {
        String title = count == 0 ? name : name + "  " + count;
        if (!title.equals(tabs.getTitleAt(view.ordinal()))) tabs.setTitleAt(view.ordinal(), title);
    }

    private void refreshPage() {
        if (last == null) return;
        switch (View.values()[tabs.getSelectedIndex()]) {
            case ACTIONS -> actions.update(last);
            case PROBLEMS -> problems.update(last);
            case LOG -> log.update(service.logEntries());
        }
    }

    @Override
    public @Nullable Object getData(@NotNull String dataId) {
        return CommonDataKeys.PROJECT.is(dataId) ? service.getProject() : null;
    }

    @Override
    public void dispose() {
        clock.stop();
        strip.dispose();
        service.removeListener(listener);
        settings.removeListener(listener);
    }
}
