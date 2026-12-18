package com.uecpp.toolkit.model;

import com.uecpp.buildprogress.core.LogEntry;
import com.uecpp.buildprogress.core.LogRing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

/** One invocation. Closing the project or cancelling only stops this invocation and its children. */
public final class PackageRun implements Runnable {
    public final PackagePlan plan;
    public final LogRing output = new LogRing();
    public final CookProgress progress = new CookProgress();
    private final AtomicLong revision = new AtomicLong();
    private volatile boolean cancelled;
    private volatile Process process;
    private volatile Integer result;

    public PackageRun(PackagePlan plan) { this.plan = plan; }
    public boolean cancelled() { return cancelled; }
    public Integer result() { return result; }
    public long revision() { return revision.get(); }

    private void add(String text, LogEntry.Level level) {
        output.add(new LogEntry(text, level, 0));
        revision.incrementAndGet();
    }

    @Override public void run() {
        int exit = -1;
        try {
            var pb = plan.process();
            add(String.join(" ", pb.command()), LogEntry.Level.INFO);
            if (cancelled) return;
            process = pb.start();
            if (cancelled) stop();
            try (var reader = process.inputReader(StandardCharsets.UTF_8)) {
                for (String line; (line = reader.readLine()) != null;) add(line, progress.accept(line));
            }
            exit = process.waitFor();
        } catch (IOException | RuntimeException e) {
            if (!cancelled) {
                String message = "Error: " + e;
                add(message, progress.accept(message));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cancelled = true;
        } finally {
            if (process != null && process.isAlive()) stop();
            result = exit;
        }
    }

    public void cancel() {
        if (result != null) return;
        cancelled = true;
        stop();
    }

    private void stop() {
        var p = process;
        if (p == null || !p.isAlive()) return;
        var children = p.descendants().toList();
        p.destroyForcibly();
        for (var child : children.reversed()) if (child.isAlive()) child.destroyForcibly();
    }
}
