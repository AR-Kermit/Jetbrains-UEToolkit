package com.uecpp.buildprogress.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Small formatting helpers shared by the UI and the tests. */
public final class Fmt {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);

    private Fmt() {
    }

    /** "1.2s", "12s", "2m 05s", "1h 04m", or "--" for unknown values. */
    public static String duration(long millis) {
        if (millis < 0) {
            return "--";
        }
        if (millis < 10_000) {
            return String.format(Locale.ROOT, "%.1fs", millis / 1000.0);
        }
        long seconds = Math.round(millis / 1000.0);
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%dh %02dm", hours, minutes);
        }
        if (minutes > 0) {
            return String.format(Locale.ROOT, "%dm %02ds", minutes, secs);
        }
        return seconds + "s";
    }

    /** Short form for table cells: "820ms", "1.2s", "14s". */
    public static String shortDuration(long millis) {
        if (millis < 0) {
            return "";
        }
        if (millis < 1_000) {
            return millis + "ms";
        }
        if (millis < 60_000) {
            return String.format(Locale.ROOT, "%.1fs", millis / 1000.0);
        }
        return duration(millis);
    }

    public static String clock(long epochMillis) {
        return CLOCK.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()));
    }

    public static String percent(double fraction) {
        if (fraction < 0) {
            return "--";
        }
        return (fraction >= 1 ? 100 : Math.min(99, Math.round(fraction * 100))) + "%";
    }
}
