package com.uecpp.toolkit;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.project.Project;
import com.uecpp.toolkit.UnrealLinkBridge.Control;
import com.uecpp.toolkit.UnrealLinkBridge.Play;
import com.uecpp.toolkit.UnrealLinkBridge.State;
import com.uecpp.toolkit.model.EditorCommands;

/** Probe the installed Rider API without sending a command to any user's editor. */
public final class EditorBridgeSelfTest {
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }

    public static void verify(Project project) throws Exception {
        var idle = new State(true, true, "Test", 1, Play.Idle, true, true, false, true, true);
        var playing = new State(true, true, "Test", 1, Play.Play, true, true, false, true, true);
        var paused = new State(true, true, "Test", 1, Play.Pause, true, true, true, true, true);
        check(idle.allows(Control.PLAY) && !idle.allows(Control.STOP) && idle.allows(Control.LIVE), "PIE idle");
        check(playing.allows(Control.PAUSE) && !playing.allows(Control.PLAY) && playing.allows(Control.STOP), "PIE playing");
        check(paused.allows(Control.RESUME) && paused.allows(Control.STEP) && !paused.allows(Control.LIVE), "PIE paused");
        check(!idle.sameEditor(new State(true, true, "Test", 2, Play.Idle, true, true, false, true, true)),
                "An editor restart invalidates outstanding commands");
        if (com.intellij.openapi.application.ApplicationInfo.getInstance().getBuild().getBaselineVersion() < 263) return;
        var bridge = new UnrealLinkBridge(project);
        try {
            var state = bridge.state();
            check(state.installed() && !state.connected(), "UnrealLink host on an offline test solution");
            for (var command : Control.values()) {
                check(ActionManager.getInstance().getAction(command.action) != null, command.action);
                check(!state.allows(command), "offline " + command);
            }
            var preset = new EditorCommands.Preset("Test", EditorCommands.Network.Client, 2, true, true, true, false);
            var wire = UnrealLinkBridge.settings(preset);
            var type = wire.getClass();
            check(type.getMethod("getNetMode").invoke(wire).toString().equals("Client")
                    && (int)type.getMethod("getNumberOfClients").invoke(wire) == 2
                    && (int)type.getMethod("getPlayMode").invoke(wire) == 2
                    && (boolean)type.getMethod("getDedicatedServer").invoke(wire)
                    && (boolean)type.getMethod("getRunUnderOneProcess").invoke(wire)
                    && !(boolean)type.getMethod("getSpawnAtPlayerStart").invoke(wire), "UnrealLink PlaySettings");
            check(!bridge.apply(preset, idle).ok(), "stale editor rejected");
            var request = UnrealLinkBridge.request("print(123)");
            check((boolean)request.getClass().getMethod("getIsolated").invoke(request)
                    && (int)request.getClass().getMethod("getTimeoutMs").invoke(request) == 60000, "ScriptRequest");
            var script = request.getClass().getMethod("getScript").invoke(request);
            Class<?> string = script.getClass();
            var empty = string.getConstructor(String.class).newInstance("");
            var result = Class.forName("com.jetbrains.rider.plugins.unreal.model.ScriptResult")
                    .getConstructor(boolean.class, string, string, string, boolean.class, int.class);
            var success = UnrealLinkBridge.decode(result.newInstance(true, script, empty, empty, false, 7));
            var error = UnrealLinkBridge.decode(result.newInstance(false, empty, empty, script, true, 9));
            check(success.ok() && success.text().contains("print(123)") && !error.ok()
                    && error.text().contains("print(123)"), "ScriptResult stdout and errors");
            Class<?> model = Class.forName("com.jetbrains.rider.plugins.unreal.model.frontendBackend.RdRiderModel");
            check(model.getMethod("getExecuteScript").getReturnType().getSimpleName().equals("IRdCall")
                    && model.getMethod("getPlaySettingsFromRider").getReturnType().getSimpleName().equals("ISignal"),
                    "UnrealLink model endpoints");
        } finally {
            bridge.dispose();
        }
    }
}
