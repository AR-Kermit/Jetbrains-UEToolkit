package com.uecpp.buildprogress.ui.actions;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.wm.ToolWindowManager;
import com.uecpp.buildprogress.UEBuildProgressService;
import com.uecpp.buildprogress.UEBuildProgressService.View;
import com.uecpp.toolkit.ui.ToolkitPanel;
import com.uecpp.toolkit.ui.ToolkitPanel.Page;
import org.jetbrains.annotations.NotNull;

/** Keep existing keyboard shortcuts working after the switch to tabs. */
public abstract class SelectViewAction extends DumbAwareAction {
    private final View view;
    private final Page page;

    private SelectViewAction(View view) { this.view = view; this.page = Page.BUILD; }
    private SelectViewAction(Page page) { this.page = page; this.view = null; }

    public static final class Build extends SelectViewAction {
        public Build() { super(Page.BUILD); }
    }
    public static final class RuntimeLog extends SelectViewAction {
        public RuntimeLog() { super(Page.RUNTIME); }
    }
    public static final class Editor extends SelectViewAction {
        public Editor() { super(Page.EDITOR); }
    }
    public static final class Assist extends SelectViewAction {
        public Assist() { super(Page.ASSIST); }
    }
    public static final class Package extends SelectViewAction {
        public Package() { super(Page.PACKAGE); }
    }
    public static final class Config extends SelectViewAction {
        public Config() { super(Page.CONFIG); }
    }

    public static final class Actions extends SelectViewAction {
        public Actions() { super(View.ACTIONS); }
    }

    public static final class Problems extends SelectViewAction {
        public Problems() { super(View.PROBLEMS); }
    }

    public static final class Log extends SelectViewAction {
        public Log() { super(View.LOG); }
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setEnabledAndVisible(event.getProject() != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        var project = event.getProject();
        if (project == null || project.isDisposed()) return;
        var window = ToolWindowManager.getInstance(project).getToolWindow(UEBuildProgressService.TOOL_WINDOW_ID);
        if (window == null) return;
        window.activate(() -> {
            var content = window.getContentManager().getSelectedContent();
            if (content != null && content.getComponent() instanceof ToolkitPanel panel) {
                if (view != null) panel.selectBuild(view);
                else panel.select(page);
            }
        });
    }
}
