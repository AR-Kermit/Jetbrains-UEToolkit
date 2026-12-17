package com.uecpp.buildprogress.ui.actions;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.uecpp.toolkit.ui.SupportDialog;
import org.jetbrains.annotations.NotNull;

public final class OpenSupportAction extends DumbAwareAction {
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        new SupportDialog(event.getProject()).show();
    }
}
