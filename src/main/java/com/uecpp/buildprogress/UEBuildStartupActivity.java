package com.uecpp.buildprogress;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Instantiates the progress service as soon as a project opens.
 *
 * <p>Rider runs Unreal builds in its backend, so the frontend plugin learns about them by following
 * the log file UnrealBuildTool writes. That watcher lives in the project service, which would
 * otherwise only be created once the tool window or the status bar widget is used; building from the
 * gutter or a keyboard shortcut without ever opening the window has to work as well.</p>
 */
public final class UEBuildStartupActivity implements ProjectActivity {
    @Override
    public @Nullable Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> continuation) {
        UEBuildProgressService.getInstance(project);
        return Unit.INSTANCE;
    }
}
