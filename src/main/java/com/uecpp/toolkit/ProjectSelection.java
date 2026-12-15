package com.uecpp.toolkit;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import com.uecpp.toolkit.model.UnrealProject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Keep the toolkit and the UBT project filter on the same descriptor. */
public final class ProjectSelection {
    private static final String KEY = "com.uecpp.toolkit.descriptor";
    private ProjectSelection() {}

    public static void remember(Project project, Path path) {
        PropertiesComponent.getInstance(project).setValue(KEY, path == null ? null : path.toString());
    }

    public static List<Path> candidates(Project project) {
        String saved = PropertiesComponent.getInstance(project).getValue(KEY);
        if (saved != null && Files.isRegularFile(Path.of(saved))) return List.of(Path.of(saved));
        String base = project.getBasePath();
        return base == null ? List.of() : UnrealProject.discover(Path.of(base));
    }
}
