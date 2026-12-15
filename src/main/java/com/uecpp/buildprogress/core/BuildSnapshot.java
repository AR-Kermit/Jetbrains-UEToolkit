package com.uecpp.buildprogress.core;

import java.util.Collections;
import java.util.List;

/** Immutable point-in-time view of a build, safe to hand to the UI thread. */
public final class BuildSnapshot {
    public final UbtOutputParser.Phase phase;
    public final String title;
    public final String subtitle;
    public final String currentAction;
    public final String statusText;
    public final boolean upToDate;
    public final String outputBinary;
    public final String projectFile;
    public final int done;
    public final int total;
    public final int compileCount;
    public final int linkCount;
    public final int otherCount;
    public final int errorCount;
    public final int warningCount;
    public final long startMillis;
    public final long endMillis;
    public final long etaMillis;
    public final String lastLine;
    /** Newest first. */
    public final List<ActionRecord> actions;
    /** Newest first. */
    public final List<Diagnostic> diagnostics;

    BuildSnapshot(UbtOutputParser.Phase phase, String title, String subtitle, String currentAction, String statusText,
                  boolean upToDate, String outputBinary, String projectFile, int done, int total, int compileCount, int linkCount,
                  int otherCount, int errorCount, int warningCount, long startMillis, long endMillis, long etaMillis,
                  String lastLine, List<ActionRecord> actions, List<Diagnostic> diagnostics) {
        this.phase = phase;
        this.title = title;
        this.subtitle = subtitle;
        this.currentAction = currentAction;
        this.statusText = statusText;
        this.upToDate = upToDate;
        this.outputBinary = outputBinary;
        this.projectFile = projectFile;
        this.done = done;
        this.total = total;
        this.compileCount = compileCount;
        this.linkCount = linkCount;
        this.otherCount = otherCount;
        this.errorCount = errorCount;
        this.warningCount = warningCount;
        this.startMillis = startMillis;
        this.endMillis = endMillis;
        this.etaMillis = etaMillis;
        this.lastLine = lastLine;
        this.actions = Collections.unmodifiableList(actions);
        this.diagnostics = Collections.unmodifiableList(diagnostics);
    }

    public boolean isActive() {
        return phase == UbtOutputParser.Phase.RUNNING;
    }

    public boolean hasData() {
        return phase != UbtOutputParser.Phase.IDLE;
    }

    public boolean hasKnownTotal() {
        return total > 0;
    }

    /** 0..1, or -1 when the action count is not known yet. */
    public double fraction() {
        if (total <= 0) {
            return -1;
        }
        double f = (double) done / (double) total;
        return f < 0 ? 0 : Math.min(1.0, f);
    }

    public long elapsedMillis() {
        if (startMillis <= 0) {
            return -1;
        }
        long end = endMillis > 0 ? endMillis : System.currentTimeMillis();
        return Math.max(0, end - startMillis);
    }
}
