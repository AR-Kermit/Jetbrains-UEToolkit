package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;

/** Each embedded console subscribes to RiderLink with its own lifetime. Never move the IDE's tool window. */
final class UnrealLogPage extends JPanel {
    private final Project project;
    private final Runnable showFile;
    private Object definition;
    private boolean initialized;

    UnrealLogPage(Project project, Runnable showFile) {
        super(new BorderLayout());
        this.project = project;
        this.showFile = showFile;
    }

    void open() {
        if (initialized) return;
        initialized = true;
        removeAll();
        try {
            var panel = Class.forName("com.jetbrains.rider.plugins.unreal.toolWindow.log.UnrealLogPanel");
            var loader = panel.getClassLoader();
            var lifetime = loader.loadClass("com.jetbrains.rd.util.lifetime.Lifetime");
            definition = loader.loadClass("com.jetbrains.rd.util.lifetime.LifetimeDefinition").getConstructor().newInstance();
            var token = definition.getClass().getMethod("getLifetime").invoke(definition);
            var console = (JComponent) panel.getConstructor(String.class, lifetime, Project.class)
                    .newInstance("UE Toolkit", token, project);
            add(console, BorderLayout.CENTER);
            var hint = Controls.muted(msg("ue.live"));
            hint.setBorder(JBUI.Borders.empty(4, 10));
            add(hint, BorderLayout.SOUTH);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            dispose();
            Logger.getInstance(getClass()).info("UnrealLink console unavailable", unavailable);
            var buttons = Controls.row(Controls.button(msg("ue.retry"), () -> { initialized = false; open(); }),
                    Controls.button(msg("page.runtime"), showFile));
            var nativeLog = ToolWindowManager.getInstance(project).getToolWindow("UnrealLink");
            if (nativeLog != null) buttons.add(Controls.button(msg("ue.native"), () -> nativeLog.activate(null)));
            var content = new JPanel(new BorderLayout(0, JBUI.scale(12)));
            content.add(new JLabel(msg("ue.unavailable")), BorderLayout.NORTH);
            content.add(buttons, BorderLayout.CENTER);
            var center = new JPanel(new GridBagLayout());
            center.add(content);
            add(center, BorderLayout.CENTER);
        }
        revalidate();
        repaint();
    }

    void dispose() {
        if (definition == null) return;
        try {
            definition.getClass().getMethod("terminate", boolean.class).invoke(definition, false);
        } catch (ReflectiveOperationException e) {
            Logger.getInstance(getClass()).warn(e);
        } finally {
            definition = null;
        }
    }
}
