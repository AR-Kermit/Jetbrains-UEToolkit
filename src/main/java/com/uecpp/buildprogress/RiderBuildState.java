package com.uecpp.buildprogress;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;

/**
 * Asks Rider's own build host whether a build is still running.
 *
 * <p>The previous approach inspected the process table for UnrealBuildTool, which does not survive a real machine:
 * Windows returns an empty command line for processes started by another integrity level, so a running build looked
 * dead after a few quiet seconds and the page reported 已取消 while UnrealBuildTool was still linking.</p>
 *
 * <p>Rider already knows the answer: {@code BuildHost.Companion.isIdle(Project)} turns false for the whole build
 * session. The class is looked up reflectively so a future Rider version without it degrades to "unknown" instead of
 * breaking the plugin at load time.</p>
 */
public final class RiderBuildState {

    private static final String HOST_CLASS = "com.jetbrains.rider.build.BuildHost";

    private RiderBuildState() {
    }

    /**
     * @return {@code true} while Rider runs a build, {@code false} when its build host is idle, {@code null} when the
     * Rider API is not available (Rider did not ship it or refused the reflective call)
     */
    public static @Nullable Boolean isBuilding(@NotNull Project project) {
        try {
            Class<?> host = Class.forName(HOST_CLASS, false, RiderBuildState.class.getClassLoader());
            Object companion = host.getField("Companion").get(null);
            if (companion == null) {
                return null;
            }
            try {
                Method idle = companion.getClass().getMethod("isIdle", Project.class);
                Object value = idle.invoke(companion, project);
                return value instanceof Boolean ? Boolean.valueOf(!((Boolean) value).booleanValue()) : null;
            } catch (NoSuchMethodException ignored) {
                // Older builds expose the state only as a property.
            }
            Object instance = companion.getClass().getMethod("getInstance", Project.class).invoke(companion, project);
            if (instance == null) {
                return null;
            }
            Object building = instance.getClass().getMethod("getBuilding").invoke(instance);
            if (building == null) {
                return null;
            }
            Object value = building.getClass().getMethod("getValue").invoke(building);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (ClassNotFoundException absent) {
            return null;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }
}
