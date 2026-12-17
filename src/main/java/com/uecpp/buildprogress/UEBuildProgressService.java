package com.uecpp.buildprogress;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.uecpp.buildprogress.core.BuildSnapshot;
import com.uecpp.buildprogress.core.BuildTracker;
import com.uecpp.buildprogress.core.Diagnostic;
import com.uecpp.buildprogress.core.LogEntry;
import com.uecpp.buildprogress.core.UbtLogTailer;
import com.uecpp.buildprogress.core.UbtOutputParser;
import com.uecpp.buildprogress.settings.UEBuildSettings;

import com.uecpp.toolkit.ProjectSelection;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One poller per project. Only confirmed UBT builds may change the published view. */
public final class UEBuildProgressService implements Disposable {
    public static final String TOOL_WINDOW_ID = "UE Toolkit";
    public static final String NOTIFICATION_GROUP_ID = "UE Build Progress";
    public enum View { ACTIONS, PROBLEMS, LOG }

    private static final Logger LOG = Logger.getInstance(UEBuildProgressService.class);
    private static final String IGNORED_PROBLEMS = "com.uecpp.toolkit.ignoredProblems";
    private static final Pattern PROJECT_ARGUMENT =
            Pattern.compile("(?i)^Resolved project argument (.+?) to (.+)$");
    private static final Pattern PROJECT_OPTION =
            Pattern.compile("(?i)-Project=(?:\"([^\"]+)\"|(\\S+))");

    private final Project project;
    private final BuildTracker tracker = new BuildTracker();
    private final Set<String> ignoredIds = new LinkedHashSet<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean renderQueued = new AtomicBoolean();

    private final UbtLogTailer tailer;
    private final ScheduledFuture<?> polling;
    public record Update(long buildId, BuildSnapshot snapshot) {}
    private volatile Update published = new Update(0, tracker.snapshot(System.currentTimeMillis()));
    private long buildId;
    private volatile boolean readError;
    private volatile boolean disposed;
    private boolean identifyProject = true;
    private boolean skipFile;
    private boolean hostSawBuild;
    private long lastHostCheck;
    private long lastLine;
    private int idleChecks;

    public UEBuildProgressService(Project project) {
        this.project = project;
        List<String> saved = PropertiesComponent.getInstance(project).getList(IGNORED_PROBLEMS);
        if (saved != null) {
            ignoredIds.addAll(saved);
            tracker.setIgnoredIds(ignoredIds);
        }
        Path path = unrealBuildToolLogPath();
        if (project.isDefault() || path == null || Boolean.getBoolean("uebuildprogress.selftest")) {
            tailer = null;
            polling = null;
            return;
        }
        tailer = new UbtLogTailer(path);
        tailer.skipToEnd();
        polling = AppExecutorUtil.getAppScheduledExecutorService()
                .scheduleWithFixedDelay(this::poll, 400, 400, TimeUnit.MILLISECONDS);
    }

    public static UEBuildProgressService getInstance(Project project) {
        return project.getService(UEBuildProgressService.class);
    }

    public static Path unrealBuildToolLogPath() {
        String local = System.getenv("LOCALAPPDATA");
        return local == null || local.isBlank() ? null : Path.of(local, "UnrealBuildTool", "Log.json");
    }

    /** Resolve at click time because UBT recreates these files on each run. */
    public static Path readableLog(Path json) {
        Path text = json.resolveSibling("Log.txt");
        return Files.isRegularFile(text) && Files.isReadable(text) ? text : json;
    }

    public Project getProject() { return project; }
    public BuildSnapshot snapshot() { return published.snapshot(); }
    public Update current() { return published; }
    public boolean hasReadError() { return readError; }
    public List<LogEntry> logEntries() { return tracker.logRing().entries(); }

    private void poll() {
        if (disposed || project.isDisposed()) return;
        try {
            List<String> lines = tailer.poll();
            long now = System.currentTimeMillis();
            if (tailer.wasReplaced()) newFile(now);
            IOException error = tailer.getLastError();
            if (readError != (error != null)) {
                readError = error != null;
                if (readError) LOG.warn("Cannot read UBT log", error);
                requestRender();
            }
            if (!lines.isEmpty() && identifyProject) {
                skipFile = !matchesProject();
                identifyProject = false;
            }
            if (!skipFile && !lines.isEmpty()) consume(lines, now);
            checkHost(now);
        } catch (RuntimeException e) {
            if (!disposed) LOG.warn("Cannot update UBT progress", e);
        }
    }

    void newFile(long now) {
        identifyProject = true;
        tracker.newFile(now);
        if (snapshot().isActive()) publish(now);
    }

    // The isolated Rider smoke test feeds the same batch path without touching the user's log.
    void consume(List<String> lines, long now) {
        boolean changed = false;
        boolean started = false;
        boolean finished = false;
        for (String line : lines) {
            BuildTracker.LogEvent event = tracker.logJsonLine(line, now);
            changed |= event != BuildTracker.LogEvent.NONE;
            started |= event == BuildTracker.LogEvent.STARTED;
            finished |= event == BuildTracker.LogEvent.FINISHED;
        }
        if (!changed || disposed) return;
        if (started) {
            buildId++;
            hostSawBuild = false;
            lastHostCheck = 0;
        }
        idleChecks = 0;
        lastLine = now;
        publish(now);
        if (started && UEBuildSettings.getInstance().getState().autoOpen) {
            ApplicationManager.getApplication().invokeLater(() -> UEBuildUi.showToolWindow(project));
        }
        if (finished && !Boolean.getBoolean("uebuildprogress.selftest")) {
            UEBuildNotifier.notifyFinished(project, snapshot());
        }
    }

    /** Apply a context-menu action immediately on the EDT, even after polling has stopped. */
    public void setIgnored(Diagnostic item, boolean ignored) {
        String id = item.ignoreId();
        boolean changed = ignored ? ignoredIds.add(id) : ignoredIds.remove(id);
        if (!changed) return;
        PropertiesComponent.getInstance(project).setList(IGNORED_PROBLEMS, List.copyOf(ignoredIds));
        tracker.setIgnoredIds(ignoredIds);
        updateSnapshot(System.currentTimeMillis());
        fireChanged();
    }

    private synchronized void updateSnapshot(long now) {
        published = new Update(buildId, tracker.snapshot(now));
    }

    private void publish(long now) {
        updateSnapshot(now);
        requestRender();
    }

    // Linking may stay quiet for minutes. Only a previously busy Rider host can end a silent run.
    private void checkHost(long now) {
        if (!tracker.isTracking() || now - lastHostCheck < 2000) return;
        lastHostCheck = now;
        Boolean busy = RiderBuildState.isBuilding(project);
        if (Boolean.TRUE.equals(busy)) hostSawBuild = true;
        if (!Boolean.FALSE.equals(busy) || !hostSawBuild || now - lastLine < 5000 || readError) {
            idleChecks = 0;
        } else if (++idleChecks >= 2) {
            tracker.incomplete(now);
            publish(now);
        }
    }

    private boolean matchesProject() {
        String own = ownUProjectPath();
        if (own == null) return Boolean.TRUE.equals(RiderBuildState.isBuilding(project));
        Path textLog = tailer.getPath().resolveSibling("Log.txt");
        try (var reader = Files.newBufferedReader(textLog)) {
            for (int i = 0; i < 400; i++) {
                String line = reader.readLine();
                if (line == null) break;
                String path = projectPathOf(line);
                if (path != null) return samePath(own, path);
            }
        } catch (IOException ignored) {
            // Some invocations only write JSON.
        }
        return true;
    }

    private static String projectPathOf(String line) {
        String text = UbtOutputParser.sanitize(line);
        if (text.isEmpty()) {
            return null;
        }
        Matcher argument = PROJECT_ARGUMENT.matcher(text);
        if (argument.matches()) {
            return argument.group(2).trim();
        }
        Matcher option = PROJECT_OPTION.matcher(text);
        if (option.find()) {
            String value = option.group(1) != null ? option.group(1) : option.group(2);
            return value == null ? null : value.trim();
        }
        return null;
    }

    private static boolean samePath(String left, String right) {
        try {
            return Paths.get(left).toAbsolutePath().normalize().toString()
                    .equalsIgnoreCase(Paths.get(right).toAbsolutePath().normalize().toString());
        } catch (RuntimeException e) {
            return left.equalsIgnoreCase(right);
        }
    }

    private String ownUProjectPath() {
        List<Path> paths = ProjectSelection.candidates(project);
        return paths.size() == 1 ? paths.getFirst().toString() : null;
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private void requestRender() {
        if (!renderQueued.compareAndSet(false, true)) {
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> {
            renderQueued.set(false);
            fireChanged();
        });
    }

    private void fireChanged() {
        if (project.isDisposed()) {
            return;
        }
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (Throwable t) {
                LOG.error(t);
            }
        }
    }


    @Override
    public void dispose() {
        disposed = true;
        listeners.clear();
        if (polling != null) polling.cancel(false);
    }
}
