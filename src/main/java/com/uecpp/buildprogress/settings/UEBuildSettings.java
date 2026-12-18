package com.uecpp.buildprogress.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import org.jetbrains.annotations.NotNull;
import com.uecpp.toolkit.ui.ToolkitPanel.Page;
import com.uecpp.buildprogress.UEBuildProgressService.View;

import java.util.concurrent.CopyOnWriteArrayList;

@State(name = "UEBuildProgressSettings", storages = @Storage("ue-build-progress.xml"))
public final class UEBuildSettings implements PersistentStateComponent<UEBuildSettings.State> {
    public static final class State {
        // Keep the serialized key readable even when a previous release used a retired page.
        public String startPage = Page.BUILD.name();
        public boolean autoOpen = true;
        public boolean notifyOnFinish = true;
        public boolean failuresOnly;
        public boolean showEta = true;
        public boolean showProblemsOnFailure = true;
        public View defaultView = View.ACTIONS;

        // Read the last selected 1.x page once. Old all-off configurations open Actions.
        public boolean showProblems;
        public boolean showLog;
    }

    private volatile State state = new State();
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

    public static UEBuildSettings getInstance() {
        return ApplicationManager.getApplication().getService(UEBuildSettings.class);
    }

    @Override
    public @NotNull State getState() { return state; }

    @Override
    public void loadState(@NotNull State value) {
        if (value.showProblems) value.defaultView = View.PROBLEMS;
        else if (value.showLog) value.defaultView = View.LOG;
        value.showProblems = value.showLog = false;
        value.startPage = pageOrDefault(value.startPage).name();
        if (value.defaultView == null) value.defaultView = View.ACTIONS;
        state = value;
        if (!listeners.isEmpty()) {
            ApplicationManager.getApplication().invokeLater(() -> listeners.forEach(Runnable::run));
        }
    }

    private static Page pageOrDefault(String name) {
        if ("UNREAL_LOG".equals(name)) return Page.RUNTIME;
        for (Page page : Page.values()) if (page.name().equals(name)) return page;
        return Page.BUILD;
    }

    public Page startPage() { return pageOrDefault(state.startPage); }

    public void addListener(Runnable listener) { listeners.add(listener); }
    public void removeListener(Runnable listener) { listeners.remove(listener); }

}
