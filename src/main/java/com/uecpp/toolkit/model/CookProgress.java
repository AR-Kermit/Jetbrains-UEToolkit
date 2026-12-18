package com.uecpp.toolkit.model;

import com.uecpp.buildprogress.core.LogEntry.Level;
import java.util.Locale;
import java.util.regex.Pattern;

/** UAT phases have no fixed weights. Only the cooker's own package totals give a percentage. */
public final class CookProgress {
    public enum Stage { START, BUILD, COOK, STAGE, PACKAGE, ARCHIVE, FINISH }
    private static final Pattern COMMAND = Pattern.compile("\\b(BUILD|COOK|STAGE|PACKAGE|ARCHIVE) COMMAND (STARTED|COMPLETED)\\b");
    private static final Pattern COOK = Pattern.compile("(?i)Cooked packages\\s+(\\d{1,9})\\s+Packages Remain\\s+(\\d{1,9})(?:\\s+Total\\s+(\\d{1,9}))?");
    private static final Pattern LEVEL = Pattern.compile("(?i)\\b(fatal error|error|warning)(?: [A-Z]+\\d+)?:");
    private Stage stage = Stage.START;
    private int cooked, total, errors, warnings;

    public record Snapshot(Stage stage, int cooked, int total, int errors, int warnings) {}
    public synchronized Snapshot snapshot() { return new Snapshot(stage, cooked, total, errors, warnings); }

    public synchronized Level accept(String line) {
        var command = COMMAND.matcher(line);
        if (command.find()) {
            stage = command.group(2).equals("STARTED") ? Stage.valueOf(command.group(1)) : Stage.FINISH;
        }
        var cook = COOK.matcher(line);
        if (cook.find()) {
            stage = Stage.COOK;
            cooked = Integer.parseInt(cook.group(1));
            total = cook.group(3) == null ? cooked + Integer.parseInt(cook.group(2)) : Integer.parseInt(cook.group(3));
        }
        var level = LEVEL.matcher(line);
        if (level.find()) {
            if (level.group(1).toLowerCase(Locale.ROOT).equals("warning")) {
                warnings++;
                return Level.WARNING;
            }
            errors++;
            return Level.ERROR;
        }
        return Level.INFO;
    }
}
