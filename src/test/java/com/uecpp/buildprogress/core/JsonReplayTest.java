package com.uecpp.buildprogress.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Stream;

/** Replays a real UnrealBuildTool JSON log through the tracker and checks the derived state. */
public final class JsonReplayTest {
    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        Path sample = Paths.get(args.length > 0 ? args[0] : "src/test/resources/ubt/ubt-build.jsonl");
        if (!Files.isRegularFile(sample)) throw new IOException("Missing replay fixture: " + sample);
        testJsonLine();
        testLevels();
        testEffectiveLevels();
        testReplay(sample);
        System.out.println(checks + " checks, " + failures + " failures");
        if (failures > 0) {
            System.out.println("FAILED");
            System.exit(1);
        }
        System.out.println("ALL CHECKS PASSED");
    }

    private static void testJsonLine() {
        String line = "{\"time\":\"2026-05-09T03:03:08\",\"level\":\"Warning\","
                + "\"message\":\"quote \\\" and tab \\t and unicode \\u4e2d\","
                + "\"properties\":{\"AppName\":\"UnrealEditor\"}}";
        check("message", "quote \" and tab \t and unicode 中", JsonLine.message(line));
        check("level", "Warning", JsonLine.level(line));
        long millis = JsonLine.timeMillis(line);
        checkTrue("timestamp parsed", millis > 0);
        check("format field", "quote \" and tab \t and unicode 中", JsonLine.field(line, "message"));
        check("spaced variant",
                "spaced",
                JsonLine.message("{ \"time\": \"2026-05-09T03:03:08\", \"level\": \"Information\", \"message\": \"spaced\" }"));
        check("missing key", null, JsonLine.message("{\"time\":\"x\"}"));
        check("not json", null, JsonLine.message("plain text"));
    }

    private static void testLevels() {
        check("error level", LogEntry.Level.ERROR, LogEntry.levelOf("Error"));
        check("warning level", LogEntry.Level.WARNING, LogEntry.levelOf("warning"));
        check("info level", LogEntry.Level.INFO, LogEntry.levelOf("Information"));
        check("debug level", LogEntry.Level.DEBUG, LogEntry.levelOf("Debug"));
        check("unknown level", LogEntry.Level.OTHER, LogEntry.levelOf("Something"));
    }

    private static void testEffectiveLevels() {
        BuildTracker tracker = new BuildTracker();
        tracker.logJsonLine("{\"level\":\"Warning\",\"message\":\"[1/2] Compile Demo.cpp\"}", 1);
        tracker.logLine("Demo.cpp(1): warning C4996: obsolete", 2);
        tracker.logLine("Demo.cpp(1): warning C4996: obsolete", 3);
        tracker.logLine("Demo.cpp(2): error C1001: failed", 4);
        tracker.logLine("Result: Failed", 5);
        check("action retains UBT severity", LogEntry.Level.WARNING, tracker.snapshot(6).actions.getFirst().level);
        check("compiler severity takes precedence for duplicate and ordinary lines",
                List.of(LogEntry.Level.WARNING, LogEntry.Level.WARNING, LogEntry.Level.WARNING,
                        LogEntry.Level.ERROR, LogEntry.Level.ERROR),
                tracker.logRing().entries().stream().map(entry -> entry.level).toList());
        check("duplicate warnings stay grouped", 1, tracker.snapshot(6).warningCount);
    }

    private static void testReplay(Path sample) throws IOException {
        BuildTracker tracker = new BuildTracker();
        int started = 0;
        int finished = 0;
        long now = System.currentTimeMillis();
        try (Stream<String> lines = Files.lines(sample, StandardCharsets.UTF_8)) {
            for (String line : (Iterable<String>) lines::iterator) {
                if (line.isBlank()) {
                    continue;
                }
                BuildTracker.LogEvent event = tracker.logJsonLine(line, now);
                if (event == BuildTracker.LogEvent.STARTED) {
                    started++;
                } else if (event == BuildTracker.LogEvent.FINISHED) {
                    finished++;
                }
            }
        }
        BuildSnapshot snapshot = tracker.snapshot(System.currentTimeMillis());
        check("started once", 1, started);
        check("finished once", 1, finished);
        check("phase", UbtOutputParser.Phase.SUCCEEDED, snapshot.phase);
        check("duration from log", 435_000L, snapshot.elapsedMillis());
        check("done", 477, snapshot.done);
        check("total", 477, snapshot.total);
        check("fraction", 1.0, snapshot.fraction());
        check("compile count", 236, snapshot.compileCount);
        check("link count", 160, snapshot.linkCount);
        check("other count", 81, snapshot.otherCount);
        check("errors", 0, snapshot.errorCount);
        // 110 compiler diagnostics plus eight standalone UBT warnings (path and dependencies).
        check("warnings", 118, snapshot.warningCount);
        check("subtitle", "SampleGameEditor  ·  Win64  ·  Development", snapshot.subtitle);
        checkTrue("not tracking", !tracker.isTracking());
        List<LogEntry> log = tracker.logRing().entries();
        checkTrue("log ring filled (" + log.size() + ")", log.size() > 5000);
        checkTrue("has warning entries", log.stream().anyMatch(e -> e.level == LogEntry.Level.WARNING));
        checkTrue("has timed entries", log.stream().anyMatch(e -> e.timeMillis > 0));
        checkTrue("names the action", log.stream().anyMatch(e -> e.text.startsWith("[477/477]")));
    }

    private static void check(String what, Object expected, Object actual) {
        checks++;
        if (expected == null ? actual == null : expected.equals(actual)) {
            return;
        }
        failures++;
        System.out.println("FAIL " + what + ": expected <" + expected + "> but was <" + actual + ">");
    }

    private static void checkTrue(String what, boolean value) {
        checks++;
        if (value) {
            return;
        }
        failures++;
        System.out.println("FAIL " + what);
    }
}
