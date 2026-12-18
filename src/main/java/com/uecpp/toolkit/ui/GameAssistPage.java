package com.uecpp.toolkit.ui;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import com.uecpp.toolkit.ToolkitBundle;
import com.uecpp.toolkit.UnrealLinkBridge;
import com.uecpp.toolkit.assist.AssistPanel;
import com.uecpp.toolkit.model.UnrealProject;

import java.awt.BorderLayout;
import java.util.function.Consumer;
import javax.swing.JPanel;

import static com.uecpp.toolkit.ToolkitBundle.msg;

/** Rider is used only to bootstrap the local UE endpoint, not to poll game state. */
final class GameAssistPage extends JPanel {
    private final UnrealLinkBridge bridge;
    private final AssistPanel panel;
    private UnrealProject index;
    private int generation;

    GameAssistPage(Project project) {
        super(new BorderLayout());
        bridge = new UnrealLinkBridge(project);
        var storage = PropertiesComponent.getInstance(project);
        panel = new AssistPanel(ToolkitBundle::msg, new AssistPanel.Preferences() {
            private static final String PREFIX = "com.uecpp.toolkit.assist.";
            @Override public String read(String key) { return storage.getValue(PREFIX + key, ""); }
            @Override public void write(String key, String value) { storage.setValue(PREFIX + key, value, ""); }
        }, new AssistPanel.Launcher() {
            @Override public void launch(String script, Consumer<String> fail) {
                var state = bridge.state();
                if (!state.connected()) { fail.accept(msg("editor.connect")); return; }
                if (!state.python()) { fail.accept(msg("editor.no.python")); return; }
                if (index != null && !index.name().equalsIgnoreCase(state.projectName())) {
                    fail.accept(msg("editor.mismatch", index.name()));
                    return;
                }
                int id = ++generation;
                bridge.execute(script, state, reply -> {
                    if (generation == id && !reply.ok()) fail.accept(reply.text());
                });
            }
            @Override public void finished() { generation++; }
        });
        add(panel);
    }

    void showProject(UnrealProject next) {
        if (index != null && (next == null || !index.descriptor().equals(next.descriptor()))) {
            panel.disconnect(msg("assist.offline"));
        }
        index = next;
    }

    void dispose() {
        panel.dispose();
        bridge.dispose();
    }
}
