package com.uecpp.buildprogress.ui.actions;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

/** Bind the forwarded action to the tool window's project even when several solutions are open. */
public final class UEBuildDelegateAction extends AnAction {
    private final Project project;
    private final String delegateId;
    private final AnAction delegate;
    private final BuildPresets presets;

    UEBuildDelegateAction(Project project, String id, AnAction delegate, BuildPresets presets) {
        this.presets = presets;
        this.project = project;
        this.delegateId = id;
        this.delegate = delegate;
        copyFrom(delegate);
    }

    public String getDelegateId() { return delegateId; }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return delegate.getActionUpdateThread();
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        if (project.isDisposed()) {
            event.getPresentation().setEnabledAndVisible(false);
            return;
        }
        AnActionEvent forwarded = forward(event);
        delegate.update(forwarded);
        event.getPresentation().copyFrom(forwarded.getPresentation());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        if (project.isDisposed()) return;
        if (delegateId.equals("CancelBuildAction") || presets.prepareBuild()) delegate.actionPerformed(forward(event));
    }

    private AnActionEvent forward(AnActionEvent event) {
        DataContext context = SimpleDataContext.getSimpleContext(CommonDataKeys.PROJECT, project, event.getDataContext());
        if (event.getData(PlatformDataKeys.CONTEXT_COMPONENT) == null && event.getInputEvent() != null) {
            context = SimpleDataContext.getSimpleContext(PlatformDataKeys.CONTEXT_COMPONENT,
                    event.getInputEvent().getComponent(), context);
        }
        return event.withDataContext(context);
    }
}
