package com.uecpp.buildprogress.core;

import com.uecpp.buildprogress.core.UbtOutputParser.Phase;

/**
 * Follows a single UBT log. A new file can be a query or project generation.
 * Stage its preamble separately, then publish it only after seeing a build marker.
 */
public final class BuildTracker {
    public enum LogEvent { NONE, STARTED, UPDATED, FINISHED }

    private static final class Run {
        final UbtOutputParser parser = new UbtOutputParser();
        final LogRing log = new LogRing();
    }

    // UBT copies the severity to every line in a diagnostic, including source excerpts.
    private static final java.util.regex.Pattern CONTINUATION =
            java.util.regex.Pattern.compile("\"line\"\\s*:\\s*[1-9]\\d*\\s*[,}]");

    private Run current = new Run();
    private Run incoming = new Run();
    private IgnoreRules rules = IgnoreRules.EMPTY;
    private boolean showIgnored;

    public synchronized void setIgnoreRules(IgnoreRules rules) {
        this.rules = rules;
        current.parser.setIgnoreRules(rules);
        if (incoming != current) incoming.parser.setIgnoreRules(rules);
    }

    public synchronized void setShowIgnored(boolean show) { showIgnored = show; }

    public synchronized void newFile(long now) {
        if (isTracking()) incomplete(now);
        incoming = new Run();
        incoming.parser.setIgnoreRules(rules);
    }

    public synchronized LogEvent logJsonLine(String raw, long now) {
        String message = JsonLine.message(raw);
        if (message == null) return LogEvent.NONE;
        long time = JsonLine.timeMillis(raw);
        return accept(message, JsonLine.level(raw), CONTINUATION.matcher(raw).find(), time > 0 ? time : now);
    }

    public synchronized LogEvent logLine(String line, long now) {
        return accept(line, "Information", false, now);
    }

    private LogEvent accept(String line, String level, boolean continuation, long time) {
        String text = UbtOutputParser.sanitize(line);
        if (text.isEmpty()) return LogEvent.NONE;

        UbtOutputParser parser = incoming.parser;
        if (parser.getPhase() == Phase.IDLE) parser.begin("UnrealBuildTool", "", time);
        boolean active = parser.isActive();
        boolean started = active && incoming != current && UbtOutputParser.isUbtMarker(text);
        if (started) current = incoming;
        Phase before = parser.getPhase();
        LogEntry.Level effective = parser.onLogMessage(LogEntry.levelOf(level), text, time, continuation);
        incoming.log.add(new LogEntry(text, effective, time));
        if (incoming != current) return LogEvent.NONE;
        // Timing lines after a result are part of the log, not additional finish events.
        if (!active && parser.getPhase() == before) return LogEvent.UPDATED;
        if (!parser.isActive()) return LogEvent.FINISHED;
        return started ? LogEvent.STARTED : LogEvent.UPDATED;
    }

    public synchronized void incomplete(long now) {
        if (isTracking()) current.parser.incomplete(now);
    }

    public synchronized boolean isTracking() {
        return current.parser.isActive();
    }

    public synchronized LogRing logRing() {
        return current.log;
    }

    public synchronized BuildSnapshot snapshot(long now) {
        return current.parser.snapshot(now, showIgnored);
    }
}
