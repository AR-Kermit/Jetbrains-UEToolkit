package com.uecpp.buildprogress.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.StatusBarWidget;
import com.intellij.openapi.wm.StatusBarWidgetFactory;
import kotlinx.coroutines.CoroutineScope;
import org.jetbrains.annotations.NotNull;

/** Registers the status bar counter; the factory is the extension point entry point. */
public final class UEBuildStatusBarWidgetFactory implements StatusBarWidgetFactory {

    @Override
    public @NotNull String getId() {
        return UEBuildStatusBarWidget.ID;
    }

    @Override
    public @NotNull String getDisplayName() {
        return msg("status.widget");
    }

    @Override
    public boolean isAvailable(@NotNull Project project) {
        return !project.isDefault();
    }

    @Override
    public @NotNull StatusBarWidget createWidget(@NotNull Project project) {
        return new UEBuildStatusBarWidget(project);
    }

    @Override
    public @NotNull StatusBarWidget createWidget(@NotNull Project project, @NotNull CoroutineScope scope) {
        return new UEBuildStatusBarWidget(project);
    }

    @Override
    public boolean isEnabledByDefault() {
        return true;
    }

    @Override
    public boolean isConfigurable() {
        return true;
    }

    @Override
    public void disposeWidget(@NotNull StatusBarWidget widget) {
        Disposer.dispose(widget);
    }
}
