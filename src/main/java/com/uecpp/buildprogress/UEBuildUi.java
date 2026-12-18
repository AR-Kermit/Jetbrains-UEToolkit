package com.uecpp.buildprogress;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.NotNull;
import com.uecpp.toolkit.ui.ToolkitPanel;

/** Small helpers that talk to other tool windows, always through the public ToolWindowManager API. */
public final class UEBuildUi {
    /** The platform Run tool window is called "Run" and the build view "Build" in every Rider build we target. */
    private static final String[] BUILD_WINDOW_IDS = {"Build", "build"};

    private UEBuildUi() {
    }

    /** Auto-open without stealing keyboard focus from the editor. */
    public static void showToolWindow(@NotNull Project project) {
        if (project.isDisposed() || !ToolkitPanel.Page.BUILD.inSidebar(project)) return;
        ToolWindow window = ToolWindowManager.getInstance(project).getToolWindow(UEBuildProgressService.TOOL_WINDOW_ID);
        if (window != null && !window.isVisible()) window.show(() -> selectBuild(window));
    }

    public static void openToolWindow(@NotNull Project project) {
        if (project.isDisposed()) {
            return;
        }
        ToolWindow window = ToolWindowManager.getInstance(project).getToolWindow(UEBuildProgressService.TOOL_WINDOW_ID);
        if (window != null) {
            window.activate(() -> selectBuild(window));
        }
    }

    /** Status bar click: show the window when it is hidden, hide it when it is already visible. */
    public static void toggleToolWindow(@NotNull Project project) {
        if (project.isDisposed()) {
            return;
        }
        ToolWindow window = ToolWindowManager.getInstance(project).getToolWindow(UEBuildProgressService.TOOL_WINDOW_ID);
        if (window == null) {
            return;
        }
        if (window.isVisible() && panel(window) != null && !panel(window).isBuildSelected()) {
            selectBuild(window);
        } else if (window.isVisible()) {
            window.hide();
        } else {
            window.activate(() -> selectBuild(window));
        }
    }

    private static ToolkitPanel panel(ToolWindow window) {
        var content = window.getContentManager().getSelectedContent();
        return content != null && content.getComponent() instanceof ToolkitPanel panel ? panel : null;
    }

    private static void selectBuild(ToolWindow window) {
        var panel = panel(window);
        if (panel != null) panel.selectBuild(null);
    }

    public static void openBuildOutput(@NotNull Project project) {
        if (project.isDisposed()) {
            return;
        }
        ToolWindowManager manager = ToolWindowManager.getInstance(project);
        for (String id : BUILD_WINDOW_IDS) {
            ToolWindow window = manager.getToolWindow(id);
            if (window != null) {
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (!project.isDisposed()) {
                        window.activate(null);
                    }
                });
                return;
            }
        }
        // No build view available (e.g. classic console): fall back to our own window so the user still
        // gets the progress panel instead of nothing.
        openToolWindow(project);
    }
}
