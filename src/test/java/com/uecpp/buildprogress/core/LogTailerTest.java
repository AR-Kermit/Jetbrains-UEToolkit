package com.uecpp.buildprogress.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Replays the tailing pipeline without an IDE: a real log file is grown in chunks the way
 * UnrealBuildTool writes it, polled repeatedly and fed into the tracker.
 */
public final class LogTailerTest {
    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        Path sample = Path.of(args.length > 0 ? args[0] : "src/test/resources/ubt/ubt-build.log");
        Path dir = Files.createTempDirectory("ue-build-tailer");
        try {
            ignoresContentBeforeStart(dir);
            followsAppends(dir);
            keepsPartialLine(dir);
            noticesReplacement(dir);
            replaysWholeBuild(dir, sample);
        } finally {
            deleteTree(dir);
        }
        System.out.println(failures == 0
                ? "ALL CHECKS PASSED (" + checks + " checks)"
                : failures + " CHECK(S) FAILED of " + checks);
        if (failures != 0) {
            System.exit(1);
        }
    }

    private static void ignoresContentBeforeStart(Path dir) throws IOException {
        Path file = dir.resolve("ignore.log");
        write(file, "Log started at 1/2/2026 08:00:00\n[1/9] Compile [x64] Old.cpp\n");
        UbtLogTailer tailer = new UbtLogTailer(file);
        tailer.skipToEnd();
        check("skipToEnd hides the old build", tailer.poll().isEmpty());
        append(file, "Log started at 1/2/2026 09:00:00\n");
        List<String> lines = tailer.poll();
        check("new lines are reported", lines.size() == 1 && lines.get(0).contains("09:00:00"));
    }

    private static void followsAppends(Path dir) throws IOException {
        Path file = dir.resolve("appends.log");
        write(file, "");
        UbtLogTailer tailer = new UbtLogTailer(file);
        tailer.skipToEnd();
        List<String> expected = new ArrayList<>();
        List<String> actual = new ArrayList<>();
        for (int chunk = 0; chunk < 5; chunk++) {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                String line = "[" + (chunk * 4 + i + 1) + "/20] Compile [x64] Module.Part" + chunk + "." + i + ".cpp";
                expected.add(line);
                text.append(line).append("\r\n");
            }
            append(file, text.toString());
            actual.addAll(tailer.poll());
        }
        check("all appended lines are returned once", actual.equals(expected));
        check("nothing is repeated", tailer.poll().isEmpty());
    }

    private static void keepsPartialLine(Path dir) throws IOException {
        Path file = dir.resolve("partial.log");
        write(file, "");
        UbtLogTailer tailer = new UbtLogTailer(file);
        tailer.skipToEnd();
        append(file, "Total execution ti");
        check("incomplete line is buffered", tailer.poll().isEmpty());
        append(file, "me: 1.20 seconds\n[1/1] Compile [x64] A.cpp\n");
        List<String> lines = tailer.poll();
        check("buffered line is joined", lines.size() == 2
                && lines.get(0).equals("Total execution time: 1.20 seconds"));
        check("following line is complete", lines.size() == 2 && lines.get(1).startsWith("[1/1]"));
    }

    private static void noticesReplacement(Path dir) throws IOException {
        Path file = dir.resolve("replace.log");
        write(file, "Log started at 08:00\n[4/9] Link [x64] A.dll\n[5/9] Link [x64] B.dll\n");
        UbtLogTailer tailer = new UbtLogTailer(file);
        tailer.skipToEnd();
        append(file, "[6/9] Link [x64] C.dll\n");
        check("append after start is read", tailer.poll().size() == 1);
        // UnrealBuildTool recreates the file; here the same file is truncated, which looks the same.
        write(file, "Log started at 10:00\n[1/2] Compile [x64] New.cpp\n");
        List<String> lines = tailer.poll();
        check("truncated file is treated as a new build", tailer.wasReplaced());
        check("new build content is read from the start",
                lines.size() == 2 && lines.get(1).startsWith("[1/2]"));
    }

    private static void replaysWholeBuild(Path dir, Path sample) throws IOException {
        List<String> source = Files.readAllLines(sample, StandardCharsets.UTF_8);
        Path file = dir.resolve("build.log");
        write(file, "");
        UbtLogTailer tailer = new UbtLogTailer(file);
        tailer.skipToEnd();
        BuildTracker tracker = new BuildTracker();
        long now = 1_000L;
        int started = 0;
        int finished = 0;
        int seen = 0;
        while (seen < source.size()) {
            int next = Math.min(source.size(), seen + 37);
            StringBuilder text = new StringBuilder();
            for (int i = seen; i < next; i++) {
                text.append(source.get(i)).append('\n');
            }
            seen = next;
            append(file, text.toString());
            for (String line : tailer.poll()) {
                now += 10;
                BuildTracker.LogEvent event = tracker.logLine(line, now);
                if (event == BuildTracker.LogEvent.STARTED) {
                    started++;
                } else if (event == BuildTracker.LogEvent.FINISHED) {
                    finished++;
                }
            }
        }
        BuildSnapshot snapshot = tracker.snapshot(now);
        check("one build start is detected", started == 1);
        check("one build finish is detected", finished == 1);
        check("tracking stops after the build", !tracker.isTracking());
        check("all actions are counted", snapshot.done == 66 && snapshot.total == 66);
        check("every action is listed", snapshot.actions.size() == 66);
        check("warnings are collected", snapshot.warningCount == 67);
        check("build succeeded", snapshot.phase == UbtOutputParser.Phase.SUCCEEDED);
        check("elapsed time is positive", snapshot.elapsedMillis() > 0);
        check("progress is complete", snapshot.fraction() == 1.0d);
    }

    private static void append(Path file, String text) throws IOException {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static void write(Path file, String text) throws IOException {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    private static void deleteTree(Path dir) {
        try (var stream = Files.walk(dir)) {
            stream.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best effort
                }
            });
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static void check(String name, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
        }
        System.out.println((ok ? "ok   " : "FAIL ") + name);
    }
}
