package com.uecpp.buildprogress.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.project.Project;
import com.uecpp.toolkit.ui.ToolkitPanel;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.uecpp.buildprogress.UEBuildProgressService;
import com.uecpp.buildprogress.ui.actions.UEBuildHeaderActions;
import org.jetbrains.annotations.NotNull;

/**
 * Creates the UE Toolkit tool window.
 *
 * <p>The build, rebuild, cancel and settings buttons are installed as the tool window's tab actions, so the IDE
 * paints them in the title bar of this page. Nothing is contributed to {@code MainToolBar}.</p>
 */
public final class UEBuildToolWindowFactory implements ToolWindowFactory, com.intellij.openapi.project.DumbAware {

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        UEBuildProgressService service = UEBuildProgressService.getInstance(project);
        toolWindow.setStripeTitle(msg("toolkit.name"));
        java.util.List<com.intellij.openapi.actionSystem.AnAction> actions = UEBuildHeaderActions.list(project);
        if (toolWindow instanceof com.intellij.openapi.wm.ex.ToolWindowEx extended) {
            extended.setTabActions(actions.toArray(com.intellij.openapi.actionSystem.AnAction.EMPTY_ARRAY));
        }

        ToolkitPanel panel = new ToolkitPanel(service);
        Content content = ContentFactory.getInstance().createContent(panel, "", false);
        content.setDisposer(panel);
        toolWindow.getContentManager().addContent(content);
    }
}
