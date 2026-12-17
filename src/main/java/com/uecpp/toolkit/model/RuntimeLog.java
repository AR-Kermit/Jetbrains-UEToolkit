package com.uecpp.toolkit.model;

import com.uecpp.buildprogress.core.UbtLogTailer;
import com.uecpp.buildprogress.core.LogEntry.Level;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.regex.Pattern;

/** A bounded, single-reader view of the active project log, separate from UBT output. */
public final class RuntimeLog {
    public record Line(String time, String category, Level level, String message, String raw, String ignoreId) {
        public Line(String time, String category, Level level, String message, String raw) {
            this(time, category, level, message, raw, "runtime-" + java.util.UUID.nameUUIDFromBytes(
                    (level + "\0" + category + "\0" + message).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }
    }
    public record Batch(List<Line> lines, boolean exists) {}

    private static final Pattern PREFIX = Pattern.compile(
            "^(?:\\[([^\\]]+)]\\s*(?:\\[\\s*\\d+])?\\s*)?([\\w.]+):\\s*(?:(Fatal|Error|Warning|Display|Log|Verbose|VeryVerbose):\\s*)?(.*)$",
            Pattern.CASE_INSENSITIVE);
    private final UbtLogTailer tailer;
    private final ArrayDeque<Line> buffer = new ArrayDeque<>();
    private final int capacity;
    private boolean exists;
    private boolean initial = true;

    public RuntimeLog(Path path, int capacity) {
        this.capacity = Math.max(1, capacity);
        tailer = new UbtLogTailer(path);
        tailer.startNearEnd(2 * 1024 * 1024);
    }

    public Batch poll() throws IOException {
        List<String> added = tailer.poll();
        if (tailer.getLastError() != null) throw tailer.getLastError();
        boolean present = tailer.isPresent();
        if (!initial && present == exists && !tailer.wasReplaced() && added.isEmpty()) return null;
        if (tailer.wasReplaced() || !present) buffer.clear();
        exists = present;
        initial = false;
        for (String raw : added) {
            buffer.addLast(parse(raw));
            if (buffer.size() > capacity) buffer.removeFirst();
        }
        return new Batch(List.copyOf(buffer), present);
    }

    static Line parse(String raw) {
        String text = raw.replace("\ufeff", "");
        var m = PREFIX.matcher(text);
        if (!m.matches()) return new Line("", "", text.startsWith("Fatal error:") ? Level.ERROR : Level.INFO, text, text);
        String stamp = m.group(1) == null ? "" : m.group(1);
        String category = m.group(2);
        String message = m.group(4);
        String label = m.group(3) == null ? category : m.group(3);
        Level level = label.equalsIgnoreCase("Warning") ? Level.WARNING
                : label.equalsIgnoreCase("Error") || label.equalsIgnoreCase("Fatal") || message.startsWith("Fatal error:")
                ? Level.ERROR : Level.INFO;
        if (stamp.length() >= 19 && stamp.charAt(10) == '-') stamp = stamp.substring(11).replaceFirst(
                "^(\\d\\d)\\.(\\d\\d)\\.(\\d\\d):", "$1:$2:$3.");
        return new Line(stamp, category, level, message, text);
    }
}
