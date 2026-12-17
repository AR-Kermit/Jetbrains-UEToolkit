package com.uecpp.buildprogress.core;

import com.uecpp.buildprogress.core.LogEntry.Level;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stateful parser for Unreal Build Tool console output.
 *
 * Tracks UBT markers, action numbers, diagnostics and explicit outcomes independently of the IDE.
 */
public final class UbtOutputParser {
    public enum Phase { IDLE, RUNNING, SUCCEEDED, FAILED, CANCELLED, INCOMPLETE }

    /** How many finished actions are kept for the table. */
    public static final int MAX_ACTIONS = 5000;
    /** How many distinct diagnostics are kept. */
    public static final int MAX_DIAGNOSTICS = 2000;
    private static final long MAX_ETA_MILLIS = 12 * 60 * 60 * 1000L;

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    private static final Pattern ACTION = Pattern.compile("^\\[\\s*(\\d{1,6})\\s*/\\s*(\\d{1,7})\\s*]\\s*(.+)$");
    private static final Pattern TOTAL_UBA = Pattern.compile("to run\\s+(\\d+)\\s+action", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOTAL_BUILDING = Pattern.compile("^[-\\s>]*Building\\s+(\\d+)\\s+action", Pattern.CASE_INSENSITIVE);
    private static final Pattern RESULT = Pattern.compile("^Result:\\s*([A-Za-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BUILD_TARGET = Pattern.compile("^Building\\s+([A-Za-z0-9_]+)\\.\\.\\.$");
    /** {@code Building UnrealEditor - SampleGameEditor - Win64 - Development}, the only place the JSON log names the target. */
    private static final Pattern BUILDING_TARGET = Pattern.compile(
            "^Building\\s+(.+?)\\s+-\\s+(.+?)\\s+-\\s+([A-Za-z0-9_]+)\\s+-\\s+([A-Za-z0-9_]+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OUTPUT_BINARY = Pattern.compile("^Output binary:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern UBT_START = Pattern.compile("Running UnrealBuildTool:\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PROJECT_ARG = Pattern.compile("-Project=\"?([^\"]+?)\"?\\s", Pattern.CASE_INSENSITIVE);
    private static final Pattern UP_TO_DATE = Pattern.compile("^(Target is up to date|Building\\s+0\\s+action)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MSVC_DIAG = Pattern.compile(
            "^(.*?)\\((\\d+)(?:,(\\d+))?\\)\\s*:\\s*(fatal error|error|warning)\\s*([A-Za-z][A-Za-z0-9]{1,15})?\\s*:\\s*(.*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CLANG_DIAG = Pattern.compile(
            "^(.*?):(\\d+)(?::(\\d+))?:\\s*(fatal error|error|warning):\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PATH_DIAG = Pattern.compile(
            "^(.*?):\\s*(fatal error|error|warning)(?:\\s+([A-Za-z]{2,8}\\d{2,5}))?\\s*:\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOG_DIAG = Pattern.compile(
            "^(?:Log[A-Za-z0-9_]*:\\s*)?(Error|Warning):\\s*(.*)$", Pattern.CASE_INSENSITIVE);

    private Phase phase = Phase.IDLE;
    private String title = "";
    private String subtitle = "";
    private String ubtTarget = "";
    private String ubtPlatform = "";
    private String ubtConfig = "";
    private String targetName = "";
    private String outputBinary = "";
    private String projectFile = "";
    private String statusText = "";
    private boolean upToDate;
    private String currentAction = "";
    private String lastLine = "";
    private int done;
    private int total;
    private int compileCount;
    private int linkCount;
    private int otherCount;
    private int errors;
    private int warnings;
    private long startMillis = -1;
    private long endMillis = -1;
    private long lastActivityMillis = -1;
    private long lastActionMillis = -1;
    private final java.util.BitSet seen = new java.util.BitSet();
    private final ArrayDeque<ActionRecord> actions = new ArrayDeque<>();
    // Keep full messages for display and deduplication without copying them into concatenated keys.
    private record DiagnosticKey(boolean error, String file, int line, String code, String message) {}
    private final LinkedHashMap<DiagnosticKey, Diagnostic> diagnosticsByKey = new LinkedHashMap<>();
    private IgnoreRules rules = IgnoreRules.EMPTY;
    private int ignoredErrors, ignoredWarnings;

    // ---------------------------------------------------------------- lifecycle

    /** Resets the parser and marks the beginning of a build. */
    public synchronized void begin(String buildTitle, String buildSubtitle, long now) {
        reset();
        title = nn(buildTitle);
        subtitle = nn(buildSubtitle);
        phase = Phase.RUNNING;
        startMillis = now;
        lastActivityMillis = now;
    }

    /** Drops all state without starting a build. */
    public synchronized void clear() {
        reset();
        phase = Phase.IDLE;
    }

    private void reset() {
        phase = Phase.IDLE;
        title = "";
        subtitle = "";
        ubtTarget = "";
        ubtPlatform = "";
        ubtConfig = "";
        targetName = "";
        outputBinary = "";
        projectFile = "";
        statusText = "";
        upToDate = false;
        currentAction = "";
        lastLine = "";
        done = 0;
        total = 0;
        compileCount = 0;
        linkCount = 0;
        otherCount = 0;
        errors = 0;
        warnings = 0;
        ignoredErrors = ignoredWarnings = 0;
        startMillis = -1;
        endMillis = -1;
        lastActivityMillis = -1;
        lastActionMillis = -1;
        seen.clear();
        actions.clear();
        diagnosticsByKey.clear();
    }

    public synchronized void stopped(String message, long now) {
        end(Phase.CANCELLED, message, now);
    }

    public synchronized void incomplete(long now) {
        end(Phase.INCOMPLETE, "", now);
    }

    private void end(Phase result, String message, long now) {
        if (!isActive()) return;
        phase = result;
        endMillis = Math.max(now, startMillis);
        statusText = message;
    }

    // ---------------------------------------------------------------- ingestion

    /**
     * Feeds one line of raw build output.
     *
     * @return true when the line was recognized as build progress information
     */
    public synchronized boolean onLine(String rawLine, long now) {
        return parseLine(sanitize(rawLine), now, Level.INFO) != null;
    }

    /** Prefer a compiler diagnostic's own severity when UBT wraps it as ordinary output. */
    synchronized Level onLogMessage(Level level, String text, long stamp, boolean continuation) {
        Level parsed = parseLine(text, stamp, level);
        if (parsed != null) return parsed;
        if (!continuation && isActive() && (level == Level.ERROR || level == Level.WARNING)) {
            addDiagnostic(level.name(), "", 0, "", text, stamp);
        }
        return level;
    }

    /** Returns the effective display level, or null for a line with no parser event. */
    private Level parseLine(String line, long now, Level level) {
        if (line.isEmpty()) return null;
        if (phase == Phase.IDLE) {
            if (!isUbtMarker(line)) return null;
            begin("Unreal Build Tool", "", now);
        }
        // A delayed Result line is stronger evidence than an idle Rider host.
        if (phase == Phase.INCOMPLETE && RESULT.matcher(line).find()) phase = Phase.RUNNING;
        if (phase != Phase.RUNNING) return null;
        lastLine = line.length() > 4000 ? line.substring(0, 4000) : line;
        lastActivityMillis = now;

        Matcher m = ACTION.matcher(line);
        if (m.matches()) {
            recordAction(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), m.group(3).trim(), now, level);
            return level;
        }
        if (matchTotal(line) || matchMeta(line)) return phase == Phase.FAILED ? Level.ERROR : level;
        return matchDiagnostic(line, now);
    }

    private void recordAction(int index, int actionTotal, String text, long now, Level level) {
        // Parallel actions may be reported out of order. Only discard true duplicates.
        if (seen.get(index)) return;
        seen.set(index);
        long delta = lastActionMillis > 0 ? now - lastActionMillis : -1;
        lastActionMillis = now;
        if (actionTotal > 0) {
            total = Math.max(total, actionTotal);
        }
        done = Math.max(done, index);
        if (total > 0 && done > total) {
            total = done;
        }

        String kind;
        String tag = "";
        String rest;
        int space = text.indexOf(' ');
        if (space < 0) {
            kind = text;
            rest = "";
        } else {
            kind = text.substring(0, space);
            rest = text.substring(space + 1).trim();
        }
        if (rest.startsWith("[")) {
            int close = rest.indexOf(']');
            if (close > 0) {
                tag = rest.substring(1, close).trim();
                rest = rest.substring(close + 1).trim();
            }
        }
        // Some actions carry a trailing marker instead, e.g. "WriteMetadata X.target [NoUba]".
        int trailingOpen = rest.lastIndexOf(" [");
        if (rest.endsWith("]") && trailingOpen > 0) {
            String inner = rest.substring(trailingOpen + 2, rest.length() - 1).trim();
            if (!inner.isEmpty() && inner.length() <= 24 && inner.indexOf(' ') < 0
                    && Character.isLetter(inner.charAt(0)) && !inner.contains(".") ) {
                if (tag.isEmpty()) {
                    tag = inner;
                }
                rest = rest.substring(0, trailingOpen).trim();
            }
        }
        ActionRecord record = new ActionRecord(index, total, kind, tag, rest, text, now, delta, level);
        switch (record.category) {
            case COMPILE -> compileCount++;
            case LINK -> linkCount++;
            case OTHER -> otherCount++;
        }
        actions.addFirst(record);
        while (actions.size() > MAX_ACTIONS) {
            actions.removeLast();
        }
        currentAction = text;
        upToDate = false;
        statusText = "";
    }

    private boolean matchTotal(String line) {
        if (UP_TO_DATE.matcher(line).find()) {
            upToDate = true;
            statusText = line;
            return true;
        }
        Matcher m = TOTAL_UBA.matcher(line);
        if (m.find()) {
            setTotal(parse(m.group(1)));
            return true;
        }
        m = TOTAL_BUILDING.matcher(line);
        if (m.find()) {
            setTotal(parse(m.group(1)));
            return true;
        }
        return false;
    }

    private void setTotal(int value) {
        if (value >= 0 && value < 10_000_000) {
            total = Math.max(total, value);
        }
    }

    private boolean matchMeta(String line) {
        Matcher m = UBT_START.matcher(line);
        if (m.find()) {
            parseUbtCommandLine(m.group(1));
            return true;
        }
        m = BUILD_TARGET.matcher(line);
        if (m.matches()) {
            targetName = m.group(1);
            return true;
        }
        m = BUILDING_TARGET.matcher(line);
        if (m.matches()) {
            ubtTarget = m.group(2).trim();
            ubtPlatform = m.group(3).trim();
            ubtConfig = m.group(4).trim();
            return true;
        }
        m = OUTPUT_BINARY.matcher(line);
        if (m.matches()) {
            outputBinary = m.group(1).trim();
            return true;
        }
        m = RESULT.matcher(line);
        if (m.find()) {
            String result = m.group(1).toLowerCase(Locale.ROOT);
            switch (result) {
                case "succeeded", "success", "ok", "uptodate" -> {
                    upToDate |= result.equals("uptodate");
                    end(Phase.SUCCEEDED, line, lastActivityMillis);
                }
                case "cancelled", "canceled", "cancelledbyuser", "canceledbyuser" -> stopped(line, lastActivityMillis);
                default -> end(Phase.FAILED, line, lastActivityMillis);
            }
            return true;
        }
        return false;
    }

    private void parseUbtCommandLine(String commandLine) {
        // dotnet "...\UnrealBuildTool.dll" SampleGameEditor Win64 Development -Project="..." -WaitMutex -FromMSBuild
        String rest = commandLine;
        int dllEnd = commandLine.toLowerCase(Locale.ROOT).indexOf(".dll");
        if (dllEnd >= 0) {
            rest = commandLine.substring(dllEnd + 4).replaceFirst("^\"", "").trim();
        }
        if (rest.endsWith("\"")) {
            rest = rest.substring(0, rest.length() - 1);
        }
        String[] tokens = rest.split("\\s+");
        List<String> parts = new ArrayList<>();
        for (String token : tokens) {
            if (token.startsWith("-")) {
                break;
            }
            if (!token.isEmpty()) {
                parts.add(token);
            }
        }
        if (!parts.isEmpty()) {
            ubtTarget = parts.get(0);
        }
        if (parts.size() >= 2) {
            ubtPlatform = parts.get(1);
        }
        if (parts.size() >= 3) {
            ubtConfig = parts.get(2);
        }
        Matcher m = PROJECT_ARG.matcher(commandLine);
        if (m.find()) {
            projectFile = m.group(1);
        }
    }

    private Level matchDiagnostic(String line, long now) {
        Matcher m = MSVC_DIAG.matcher(line);
        if (m.matches()) {
            return addDiagnostic(m.group(4), m.group(1), parse(m.group(2)), m.group(5), m.group(6), now);
        }
        m = CLANG_DIAG.matcher(line);
        if (m.matches()) {
            return addDiagnostic(m.group(4), m.group(1), parse(m.group(2)), "", m.group(5), now);
        }
        m = PATH_DIAG.matcher(line);
        if (m.matches()) {
            return addDiagnostic(m.group(2), m.group(1), 0, m.group(3), m.group(4), now);
        }
        m = LOG_DIAG.matcher(line);
        if (m.matches()) {
            return addDiagnostic(m.group(1), "", 0, "", m.group(2), now);
        }
        return null;
    }

    private Level addDiagnostic(String severity, String file, int line, String code, String message, long now) {
        boolean isError = severity != null && severity.toLowerCase(Locale.ROOT).endsWith("error");
        Level level = isError ? Level.ERROR : Level.WARNING;
        String cleanFile = file == null ? "" : file.trim();
        String cleanCode = code == null ? "" : code.trim();
        String cleanMessage = message == null ? "" : message.trim();
        DiagnosticKey key = new DiagnosticKey(isError, cleanFile, line, cleanCode, cleanMessage);
        Diagnostic existing = diagnosticsByKey.get(key);
        if (existing != null) {
            existing.occurrences++;
            return level;
        }
        Diagnostic diagnostic = new Diagnostic(isError ? Diagnostic.Severity.ERROR : Diagnostic.Severity.WARNING,
                cleanFile, line, cleanCode, cleanMessage, now, false);
        diagnostic = diagnostic.withIgnored(rules.ignores(diagnostic));
        if (isError) errors++;
        else warnings++;
        if (diagnostic.ignored) countIgnored(diagnostic, 1);
        diagnosticsByKey.put(key, diagnostic);
        if (diagnosticsByKey.size() > MAX_DIAGNOSTICS) diagnosticsByKey.pollFirstEntry();
        return level;
    }

    private void countIgnored(Diagnostic item, int delta) {
        if (item.isError()) ignoredErrors += delta;
        else ignoredWarnings += delta;
    }

    synchronized void setIgnoreRules(IgnoreRules rules) {
        this.rules = rules;
        // Adjust only changed entries. The build totals also include diagnostics evicted from the table.
        diagnosticsByKey.replaceAll((key, item) -> {
            Diagnostic updated = item.withIgnored(rules.ignores(item));
            if (updated.ignored != item.ignored) countIgnored(item, updated.ignored ? 1 : -1);
            return updated;
        });
    }

    // ---------------------------------------------------------------- snapshot

    public BuildSnapshot snapshot(long now) { return snapshot(now, false); }

    synchronized BuildSnapshot snapshot(long now, boolean showIgnored) {
        List<ActionRecord> actionList = new ArrayList<>(actions);
        List<Diagnostic> diagnosticList = new ArrayList<>(diagnosticsByKey.reversed().values());
        return new BuildSnapshot(phase, title, composedSubtitle(), currentAction, statusText, upToDate, outputBinary, projectFile,
                done, total, compileCount, linkCount, otherCount,
                showIgnored ? errors : errors - ignoredErrors, showIgnored ? warnings : warnings - ignoredWarnings,
                startMillis, endMillis, computeEta(), lastLine, actionList, diagnosticList);
    }

    private String composedSubtitle() {
        if (!subtitle.isEmpty()) {
            return subtitle;
        }
        String name = targetName.isEmpty() ? ubtTarget : targetName;
        StringBuilder sb = new StringBuilder();
        if (!name.isEmpty()) {
            sb.append(name);
        }
        appendPart(sb, ubtPlatform);
        appendPart(sb, ubtConfig);
        return sb.toString();
    }

    private static void appendPart(StringBuilder sb, String part) {
        if (part == null || part.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append("  \u00b7  ");
        }
        sb.append(part);
    }

    private long computeEta() {
        if (phase != Phase.RUNNING || total <= 0 || done <= 0 || done >= total) {
            return -1;
        }
        // Overall rate instead of the interval between neighbouring lines: the caller may hand over a
        // whole batch of lines with one timestamp (the log file is polled), so neighbours often look
        // instantaneous while the build as a whole does not.
        long reference = Math.max(lastActivityMillis, startMillis);
        long elapsed = reference - startMillis;
        if (elapsed <= 0) {
            return -1;
        }
        long eta = (long) ((double) elapsed / done * (total - done));
        return Math.min(Math.max(eta, 0L), MAX_ETA_MILLIS);
    }

    public synchronized Phase getPhase() {
        return phase;
    }

    public synchronized boolean isActive() {
        return phase == Phase.RUNNING;
    }

    public synchronized long getLastActivityMillis() {
        return lastActivityMillis;
    }

    public synchronized long getStartMillis() {
        return startMillis;
    }

    // ---------------------------------------------------------------- static helpers

    /** Removes ANSI colour codes and trailing control characters. */
    public static String sanitize(String rawLine) {
        if (rawLine == null) {
            return "";
        }
        String line = rawLine;
        if (line.indexOf('\u001B') >= 0) {
            line = ANSI.matcher(line).replaceAll("");
        }
        int end = line.length();
        while (end > 0) {
            char c = line.charAt(end - 1);
            if (c == '\r' || c == '\n' || c == ' ' || c == '\t') {
                end--;
            } else {
                break;
            }
        }
        int start = 0;
        while (start < end) {
            char c = line.charAt(start);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                start++;
            } else {
                break;
            }
        }
        return line.substring(start, end);
    }

    /** True for lines that only an Unreal build produces. */
    public static boolean isUbtMarker(String line) {
        String text = sanitize(line);
        if (text.isEmpty()) {
            return false;
        }
        return ACTION.matcher(text).matches() || TOTAL_BUILDING.matcher(text).find()
                || TOTAL_UBA.matcher(text).find() || UP_TO_DATE.matcher(text).find()
                || BUILD_TARGET.matcher(text).matches() || BUILDING_TARGET.matcher(text).matches()
                || text.startsWith("Creating makefile for ") || text.startsWith("Invalidating makefile for ");
    }

    /** True for a {@code [i/N] ...} progress line. */
    public static boolean isActionLine(String line) {
        return ACTION.matcher(sanitize(line)).matches();
    }

    private static int parse(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String nn(String value) {
        return value == null ? "" : value.trim();
    }
}
