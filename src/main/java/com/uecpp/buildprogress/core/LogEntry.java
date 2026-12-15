package com.uecpp.buildprogress.core;

import java.util.Locale;

/** One line of compiler output, kept for the live log page. */
public final class LogEntry {

    public enum Level {
        DEBUG, INFO, WARNING, ERROR, OTHER
    }

    public final String text;
    public final Level level;
    public final long timeMillis;

    public LogEntry(String text, Level level, long timeMillis) {
        this.text = text == null ? "" : text;
        this.level = level == null ? Level.OTHER : level;
        this.timeMillis = timeMillis;
    }

    /** Maps the UBT level to the corresponding display and filter value. */
    public static Level levelOf(String toolLevel) {
        if (toolLevel == null) {
            return Level.OTHER;
        }
        return switch (toolLevel.trim().toLowerCase(Locale.ROOT)) {
            case "error", "fatal" -> Level.ERROR;
            case "warning" -> Level.WARNING;
            case "information", "info" -> Level.INFO;
            case "debug", "trace", "verbose" -> Level.DEBUG;
            default -> Level.OTHER;
        };
    }

    public boolean isProblem() {
        return level == Level.ERROR || level == Level.WARNING;
    }
}
