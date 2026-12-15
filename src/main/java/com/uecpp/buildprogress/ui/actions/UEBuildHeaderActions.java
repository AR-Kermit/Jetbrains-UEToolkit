package com.uecpp.buildprogress.ui.actions;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.Project;

import java.util.ArrayList;
import java.util.List;

/** Keep view selection in the panel. The title bar holds only commands. */
public final class UEBuildHeaderActions {
    private UEBuildHeaderActions() {}

    public static List<AnAction> list(Project project) {
        ActionManager manager = ActionManager.getInstance();
        List<AnAction> actions = new ArrayList<>();
        for (String id : List.of("BuildWholeSolutionAction", "RebuildSolutionAction", "CancelBuildAction")) {
            AnAction delegate = manager.getAction(id);
            if (delegate != null) actions.add(new UEBuildDelegateAction(project, id, delegate));
        }
        AnAction settings = manager.getAction("UEBuildProgress.Settings");
        if (settings != null) actions.add(settings);
        return actions;
    }
}
