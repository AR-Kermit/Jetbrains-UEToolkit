package com.uecpp.toolkit;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.jetbrains.rd.framework.IRdCall;
import com.jetbrains.rd.framework.IRdDynamic;
import com.jetbrains.rd.util.lifetime.LifetimeDefinition;
import com.jetbrains.rd.util.reactive.IPropertyView;
import com.jetbrains.rd.util.reactive.ISignal;
import com.uecpp.toolkit.model.EditorCommands.Preset;
import kotlin.Unit;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.lang.reflect.InvocationTargetException;
import java.util.function.Consumer;

/** Project-bound adapter. Only this class knows UnrealLink's optional, version-specific model. */
public final class UnrealLinkBridge implements Disposable {
    private static final String UE = "com.jetbrains.rider.plugins.unreal.";
    private static final Logger LOG = Logger.getInstance(UnrealLinkBridge.class);
    private static final int SCRIPT_TIMEOUT_MS = 60_000;

    public enum Play { Idle, Play, Pause, Unknown }
    public enum Control {
        PLAY("RiderLink.StartUnreal"), PAUSE("RiderLink.PauseUnreal"), RESUME("RiderLink.ResumeUnreal"),
        STEP("RiderLink.SingleStepUnreal"), STOP("RiderLink.StopUnreal"),
        LIVE("UnrealLink.HotReloadBuild"), ATTACH("RiderLink.AttachToConnectedEditor");

        final String action;
        Control(String action) { this.action = action; }
    }

    public record State(boolean installed, boolean connected, String projectName, int pid, Play play,
                        boolean controls, boolean hotReload, boolean compiling, boolean presets, boolean python) {
        public boolean allows(Control action) {
            if (!connected) return false;
            return switch (action) {
                case ATTACH -> true;
                case LIVE -> hotReload && !compiling;
                case PLAY -> controls && play == Play.Idle;
                case PAUSE -> controls && play == Play.Play;
                case RESUME, STEP -> controls && play == Play.Pause;
                case STOP -> controls && (play == Play.Pause || play == Play.Play);
            };
        }

        public boolean sameEditor(State other) {
            return connected && other.connected && pid == other.pid && projectName.equals(other.projectName);
        }
    }

    public record Reply(boolean ok, String text) {}

    private final Project project;
    private Object host;
    private boolean disposed;
    private LifetimeDefinition pending;
    private Timer timeout;
    private boolean reported;

    public UnrealLinkBridge(Project project) { this.project = project; }

    private static Object get(Object receiver, String name) throws ReflectiveOperationException {
        return receiver.getClass().getMethod(name).invoke(receiver);
    }

    private static Object service(String type, Project project) throws ReflectiveOperationException {
        Object companion = Class.forName(UE + type).getField("Companion").get(null);
        return companion.getClass().getMethod("getInstance", Project.class).invoke(companion, project);
    }

    private static boolean supports(Object model, String accessor) {
        try {
            model.getClass().getMethod(accessor);
            return true;
        } catch (NoSuchMethodException absent) {
            return false;
        }
    }

    public State state() {
        if (disposed || project.isDisposed()) return offline(false);
        try {
            if (host == null) host = service("UnrealHost", project);
            Object model = get(host, "getModel");
            Object info = get(host, "getConnectionInfo");
            if (info == null || !Boolean.TRUE.equals(get(host, "isConnectedToUnrealEditor"))) return offline(true);
            Play play;
            try { play = Play.valueOf(((Enum<?>) get(host, "getPlayState")).name()); }
            catch (IllegalArgumentException unknown) { play = Play.Unknown; }
            boolean ready = Boolean.TRUE.equals(((IPropertyView<?>) get(model, "isGameControlModuleInitialized")).getValue());
            return new State(true, true, (String)get(info, "getProjectName"), (int)get(info, "getProcessId"),
                    play, ready, (boolean)get(host, "isHotReloadAvailable"), (boolean)get(host, "isHotReloadCompiling"),
                    supports(model, "getPlaySettingsFromRider"), supports(model, "getExecuteScript"));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (!reported) LOG.info("UnrealLink editor connection unavailable", e);
            reported = true;
            host = null;
            return offline(false);
        }
    }

    private static State offline(boolean installed) {
        return new State(installed, false, "", 0, Play.Unknown, false, false, false, false, false);
    }

    /** Use Rider's own enablement, request IDs, play-state tracking and Live Coding save behavior. */
    public void control(Control command, State expected, JComponent source, Consumer<Reply> done) {
        State current = state();
        var manager = ActionManager.getInstance();
        var action = manager.getAction(command.action);
        if (!current.sameEditor(expected) || !current.allows(command) || action == null) {
            done.accept(new Reply(false, msg("editor.unavailable")));
            return;
        }
        manager.tryToExecute(action, null, source, "UE Toolkit", true)
                .doWhenDone(() -> deliver(done, new Reply(true, msg("editor.sent"))))
                .doWhenRejected(() -> deliver(done, new Reply(false, msg("editor.unavailable"))));
    }

    private void deliver(Consumer<Reply> done, Reply value) {
        SwingUtilities.invokeLater(() -> {
            if (!disposed && !project.isDisposed()) done.accept(value);
        });
    }

    static Object settings(Preset p) throws ReflectiveOperationException {
        Class<?> network = Class.forName(UE + "model.PlayNetMode");
        Object mode = network.getField(p.network().name()).get(null);
        return Class.forName(UE + "model.PlaySettings")
                .getConstructor(int.class, int.class, network, boolean.class, boolean.class, boolean.class, boolean.class)
                .newInstance(p.newWindow() ? 2 : 0, p.players(), mode, p.dedicated(), p.playerStart(), false, p.oneProcess());
    }

    @SuppressWarnings("unchecked")
    public Reply apply(Preset preset, State expected) {
        State current = state();
        if (!current.sameEditor(expected) || !current.presets || !current.allows(Control.PLAY))
            return new Reply(false, msg("editor.unavailable"));
        try {
            var model = get(host, "getModel");
            var signal = (ISignal<Object>) get(model, "getPlaySettingsFromRider");
            signal.fire(settings(preset));
            return new Reply(true, msg("editor.preset.sent", preset.name()));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return failure(e);
        }
    }

    static Object request(String code) throws ReflectiveOperationException {
        Class<?> string = Class.forName(UE + "model.FString");
        Object script = string.getConstructor(String.class).newInstance(code);
        return Class.forName(UE + "model.ScriptRequest").getConstructor(string, boolean.class, int.class)
                .newInstance(script, true, SCRIPT_TIMEOUT_MS);
    }

    static Reply decode(Object result) throws ReflectiveOperationException {
        boolean ok = (boolean)get(result, "getSuccess") && !(boolean)get(result, "getAborted");
        StringBuilder output = new StringBuilder();
        for (String key : new String[]{"getOutput", "getResult", "getError"}) {
            String part = (String)get(get(result, key), "getData");
            if (!part.isBlank()) output.append(part.stripTrailing()).append('\n');
        }
        return new Reply(ok, output.append(msg(ok ? "editor.complete" : "editor.failed",
                get(result, "getElapsedMs"))).toString());
    }

    /** Submit on Rider's frontend protocol scheduler and dispose the call on timeout or panel closure. */
    @SuppressWarnings("unchecked")
    public void execute(String code, State expected, Consumer<Reply> done) {
        State current = state();
        if (!current.sameEditor(expected) || !current.python || pending != null || code.isBlank()) {
            done.accept(new Reply(false, msg("editor.unavailable")));
            return;
        }
        var scope = new LifetimeDefinition();
        pending = scope;
        timeout = new Timer(SCRIPT_TIMEOUT_MS + 5000, e -> finish(scope, done, new Reply(false, msg("editor.timeout"))));
        timeout.setRepeats(false);
        timeout.start();
        try {
            var model = get(host, "getModel");
            var call = (IRdCall<Object, Object>)get(model, "getExecuteScript");
            var scheduler = ((IRdDynamic) model).getProtocol().getScheduler();
            var task = call.start(scope.getLifetime(), request(code), scheduler);
            task.getResult().advise(scope.getLifetime(), result -> {
                Reply reply;
                try { reply = decode(result.unwrap()); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError e) { reply = failure(e); }
                Reply value = reply;
                SwingUtilities.invokeLater(() -> finish(scope, done, value));
                return Unit.INSTANCE;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            finish(scope, done, failure(e));
        }
    }

    private static Reply failure(Throwable e) {
        if (e instanceof InvocationTargetException && e.getCause() != null) e = e.getCause();
        return new Reply(false, msg("editor.failure", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
    }

    private void finish(LifetimeDefinition scope, Consumer<Reply> done, Reply result) {
        if (pending != scope) return;
        stopWaiting();
        if (!disposed && !project.isDisposed()) done.accept(result);
    }

    public void stopWaiting() {
        if (timeout != null) timeout.stop();
        var scope = pending;
        pending = null;
        if (scope != null) scope.terminate(false);
    }

    @Override public void dispose() {
        disposed = true;
        stopWaiting();
        host = null;
    }
}
