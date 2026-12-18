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
        var presets = new BuildPresets(project);
        for (String id : List.of("BuildWholeSolutionAction", "RebuildSolutionAction", "CancelBuildAction")) {
            AnAction delegate = manager.getAction(id);
            if (delegate != null) actions.add(new UEBuildDelegateAction(project, id, delegate, presets));
            if (id.equals("BuildWholeSolutionAction")) actions.add(presets);
        }
        for (String id : List.of("UEBuildProgress.Support", "UEBuildProgress.Settings")) {
            AnAction action = manager.getAction(id);
            if (action != null) actions.add(action);
        }
        return actions;
    }
}
