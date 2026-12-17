package com.uecpp.buildprogress.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Replays a synthetic Unreal Build Tool log through the parser and asserts the numbers a user would
 * see in the tool window. Run with {@code python tools/test.py}.
 */
public final class ParserReplayTest {
    private static int failures;

    public static void main(String[] args) throws IOException {
        Path log = Paths.get(args.length > 0 ? args[0] : "build/fixtures/ubt-build.log");
        List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);

        replayBuild(lines);
        parseActionVariants();
        parseDiagnostics();
        ignoreDiagnostics();
        ignorePatterns();
        parseTotalsAndResults();
        testBuildBoundaries();

        if (failures > 0) {
            System.out.println(failures + " CHECK(S) FAILED");
            System.exit(1);
        }
        System.out.println("ALL CHECKS PASSED");
    }

    private static void replayBuild(List<String> lines) {
        BuildTracker tracker = new BuildTracker();
        long base = 1_700_000_000_000L;
        int index = 0;
        long actionTime = 60_000;
        int halfAt = -1;
        long etaAtHalf = -1;
        int doneAtHalf = -1;
        for (String line : lines) {
            long now = base + 200L * index++;
            if (UbtOutputParser.isActionLine(line)) {
                actionTime += 5_400;
                now = base + actionTime;
            }
            tracker.logLine(line, now);
            BuildSnapshot snapshot = tracker.snapshot(now);
            if (halfAt < 0 && snapshot.total > 0 && snapshot.done >= snapshot.total / 2) {
                halfAt = index;
                etaAtHalf = snapshot.etaMillis;
                doneAtHalf = snapshot.done;
            }
        }
        BuildSnapshot snapshot = tracker.snapshot(base + actionTime + 10);
        check("total actions is 66", snapshot.total == 66, "total=" + snapshot.total);
        check("all 66 actions counted", snapshot.done == 66, "done=" + snapshot.done);
        check("action kind breakdown sums to 66",
                snapshot.compileCount + snapshot.linkCount + snapshot.otherCount == 66,
                "compile=" + snapshot.compileCount + " link=" + snapshot.linkCount + " other=" + snapshot.otherCount);
        check("compile actions dominate", snapshot.compileCount >= 50, "compile=" + snapshot.compileCount);
        check("no errors in a clean build", snapshot.errorCount == 0, "errors=" + snapshot.errorCount);
        check("warnings were counted", snapshot.warningCount >= 20, "warnings=" + snapshot.warningCount);
        check("build result parsed as success", snapshot.phase == UbtOutputParser.Phase.SUCCEEDED,
                "phase=" + snapshot.phase);
        check("output binary captured", snapshot.outputBinary.endsWith("UnrealEditor.exe"),
                "outputBinary=" + snapshot.outputBinary);
        check("subtitle contains platform", snapshot.subtitle.contains("Win64"), "subtitle=" + snapshot.subtitle);
        check("finish time known", snapshot.endMillis > 0, "endMillis=" + snapshot.endMillis);
        check("fraction is 1.0", Math.abs(snapshot.fraction() - 1.0) < 1e-9, "fraction=" + snapshot.fraction());
        check("eta was known mid build", etaAtHalf > 0, "eta=" + etaAtHalf + " at done=" + doneAtHalf);
        check("recent actions newest first", !snapshot.actions.isEmpty()
                && snapshot.actions.get(0).index == 66, "first=" + snapshot.actions.get(0).index);
        check("last action is the target metadata write",
                snapshot.actions.get(0).kind.equals("WriteMetadata"), "kind=" + snapshot.actions.get(0).kind);
        check("last action tag parsed", snapshot.actions.get(0).tag.equals("NoUba"),
                "tag=" + snapshot.actions.get(0).tag);
        check("table is capped", snapshot.actions.size() <= UbtOutputParser.MAX_ACTIONS,
                "size=" + snapshot.actions.size());
        System.out.printf("replay: %d lines, %d actions, %d warnings, subtitle=%s%n",
                lines.size(), snapshot.done, snapshot.warningCount, snapshot.subtitle);
    }

    private static void parseActionVariants() {
        UbtOutputParser parser = new UbtOutputParser();
        parser.begin("t", "s", 0);
        parser.onLine("[3/66] Compile [x64] Module.SampleGame.2.cpp", 10);
        BuildSnapshot snapshot = parser.snapshot(20);
        check("action index parsed", snapshot.actions.get(0).index == 3, "index=" + snapshot.actions.get(0).index);
        check("action total parsed", snapshot.total == 66, "total=" + snapshot.total);
        check("action kind", snapshot.actions.get(0).kind.equals("Compile"), "kind=" + snapshot.actions.get(0).kind);
        check("action tag", snapshot.actions.get(0).tag.equals("x64"), "tag=" + snapshot.actions.get(0).tag);
        check("action target", snapshot.actions.get(0).target.equals("Module.SampleGame.2.cpp"),
                "target=" + snapshot.actions.get(0).target);

        parser.onLine("\u001B[32m[4/66] Link [x64] UnrealEditor-SampleGame.dll\u001B[0m", 30);
        check("ansi codes stripped", parser.snapshot(40).actions.get(0).target.equals("UnrealEditor-SampleGame.dll"),
                "target=" + parser.snapshot(40).actions.get(0).target);

        parser.onLine("[5/66] WriteMetadata SampleGameEditor.target [NoUba]", 50);
        ActionRecord record = parser.snapshot(60).actions.get(0);
        check("no-tag action parsed", record.kind.equals("WriteMetadata"), "kind=" + record.kind);
        check("trailing marker becomes the tag", record.target.equals("SampleGameEditor.target"),
                "target=" + record.target);
        check("trailing marker parsed", record.tag.equals("NoUba"), "tag=" + record.tag);

        BuildSnapshot done = parser.snapshot(70);
        check("link counted", done.linkCount == 1, "link=" + done.linkCount);
        check("other counted", done.otherCount == 1, "other=" + done.otherCount);
    }

    private static void parseDiagnostics() {
        UbtOutputParser parser = new UbtOutputParser();
        parser.begin("t", "s", 0);
        parser.onLine("C:\\proj\\Source\\Foo.cpp(12,5): error C2065: 'x': undeclared identifier", 10);
        parser.onLine("C:\\proj\\Source\\Bar.cpp(3): warning C4996: deprecated", 20);
        parser.onLine("C:\\proj\\Source\\Bar.cpp(3): warning C4996: deprecated", 30);
        parser.onLine("C:\\proj\\Source\\Baz.cpp:9:7: error: expected ';'", 40);
        parser.onLine("LINK : warning LNK4098: defaultlib 'mfc.lib' conflicts", 50);
        parser.onLine("C:\\proj\\X.uplugin: warning: Unknown platform PS5 for module X", 60);
        parser.onLine("LogCompile: Error: UnrealBuildTool failed", 70);
        BuildSnapshot snapshot = parser.snapshot(80);
        check("msvc error counted", snapshot.errorCount == 3, "errors=" + snapshot.errorCount
                + " diags=" + snapshot.diagnostics.size());
        check("duplicates collapsed", snapshot.diagnostics.stream()
                .anyMatch(d -> d.label().contains("Bar.cpp") && d.getOccurrences() == 2), "no dedupe");
        check("warnings counted", snapshot.warningCount == 3, "warnings=" + snapshot.warningCount
                + " labels=" + snapshot.diagnostics.stream().map(Diagnostic::label).toList());
        check("errors sorted newest first", snapshot.diagnostics.get(0).isError(), "newest=" + snapshot.diagnostics.get(0).label());
        String common = "entry ".repeat(1500);
        parser.onLine("Demo.cpp(5): error C1000: " + common + "first", 90);
        parser.onLine("Demo.cpp(5): error C1000: " + common + "second", 100);
        var longRows = parser.snapshot(110).diagnostics;
        check("long messages retained through final character", longRows.getFirst().message.equals(common + "second"),
                "missing diagnostic suffix");
        check("distinct long diagnostics do not merge", longRows.get(1).message.endsWith("first"), "merged messages");
    }

    private static void parseTotalsAndResults() {
        UbtOutputParser parser = new UbtOutputParser();
        parser.begin("t", "s", 0);
        parser.onLine("Using Unreal Build Accelerator local executor to run 66 action(s)", 10);
        check("uba total parsed", parser.snapshot(20).total == 66, "total=" + parser.snapshot(20).total);

        parser = new UbtOutputParser();
        parser.begin("t", "s", 0);
        parser.onLine("------ Building 12 action(s) started ------", 10);
        check("classic total parsed", parser.snapshot(20).total == 12, "total=" + parser.snapshot(20).total);

        parser = new UbtOutputParser();
        parser.begin("t", "s", 0);
        parser.onLine("Target is up to date", 10);
        BuildSnapshot upToDate = parser.snapshot(20);
        check("up-to-date detected", upToDate.phase == UbtOutputParser.Phase.RUNNING && upToDate.upToDate, "phase=" + upToDate.phase);
        parser.onLine("Result: Succeeded", 30);
        check("up-to-date state survives the result", parser.snapshot(30).upToDate, "lost build state");
        parser.begin("next", "", 40);
        check("up-to-date state resets", !parser.snapshot(40).upToDate, "stale build state");

        parser = new UbtOutputParser();
        parser.begin("t", "s", 0);
        parser.onLine("[1/10] Compile [x64] A.cpp", 10);
        parser.onLine("C:\\p\\A.cpp(1): error C1000: boom", 20);
        parser.onLine("[2/10] Compile [x64] B.cpp", 30);
        check("diagnostic retained between parallel actions", parser.snapshot(40).errorCount == 1, "missing error");

        parser = new UbtOutputParser();
        parser.begin("t", "s", 0);
        parser.onLine("Result: Failed", 10);
        check("failure result parsed", parser.snapshot(20).phase == UbtOutputParser.Phase.FAILED,
                "phase=" + parser.snapshot(20).phase);

        parser = new UbtOutputParser();
        parser.begin("t", "", 1);
        parser.onLine("Total execution time: 0.25 seconds", 10);
        check("timing is not a result", parser.isActive(), "false success");
        parser.onLine("Result: Failed (OtherCompilationError)", 20);
        check("failure with details", parser.getPhase() == UbtOutputParser.Phase.FAILED, "missing failure");
        check("rounding cannot imply completion", "99%".equals(Fmt.percent(.999)), "premature 100%");
    }

    private static void setIgnoredIds(BuildTracker tracker, Set<String> ids) {
        tracker.setIgnoreRules(new IgnoreRules(ids.stream().map(IgnoreRules.Rule::decode).toList()));
    }

    private static void ignorePatterns() {
        var code = new IgnoreRules.Rule(IgnoreRules.Scope.BUILD, IgnoreRules.Kind.REGEX, "", "^C49\\d{2}$");
        var category = new IgnoreRules.Rule(IgnoreRules.Scope.RUNTIME, IgnoreRules.Kind.TEXT, "", "Log.Test");
        var common = new IgnoreRules.Rule(IgnoreRules.Scope.BOTH, IgnoreRules.Kind.TEXT, "", "test: [abc]");
        var rules = new IgnoreRules(List.of(code, category, common));
        check("rule round trip", rules.entries().stream().allMatch(rule ->
                IgnoreRules.Rule.decode(rule.encode()).equals(rule)), "pattern or scope changed");
        var expensive = new IgnoreRules(List.of(new IgnoreRules.Rule(
                IgnoreRules.Scope.RUNTIME, IgnoreRules.Kind.REGEX, "", "(a+)+$")));
        check("excessive regex backtracking leaves log visible",
                !expensive.ignoresRuntime("id", "Other", "a".repeat(2000) + "!"), "regex did not stop");
        var tracker = new BuildTracker();
        tracker.setIgnoreRules(rules);
        tracker.logLine("[1/2] Compile File.cpp", 1);
        tracker.logLine("File.cpp(1): warning C4996: old API", 2);
        tracker.logLine("File.cpp(2): error C1000: TEST: [abc]", 3);
        tracker.logLine("Warning: Log.Test", 4);
        check("scoped text and pattern rules", tracker.snapshot(4).errorCount == 0
                && tracker.snapshot(4).warningCount == 1, "incorrect build matches");
        tracker.setShowIgnored(true);
        check("visible ignored rows retain original counts", tracker.snapshot(4).errorCount == 1
                && tracker.snapshot(4).warningCount == 2, "missing visible rows");
        tracker.newFile(5);
        tracker.logLine("[1/2] Compile File.cpp", 6);
        tracker.logLine("File.cpp(1): warning C4996: old API", 7);
        var item = tracker.snapshot(7).diagnostics.getFirst();
        check("show ignored survives rebuild", item.ignored && tracker.snapshot(7).warningCount == 1,
                "lost visibility or rule");
        tracker.setShowIgnored(false);
        check("hide ignored after rebuild", tracker.snapshot(8).warningCount == 0, "ignored warning counted");
        var exception = rules.withOverride(IgnoreRules.Scope.BUILD, item.ignoreId(), "old API", false, true);
        tracker.setIgnoreRules(exception);
        check("unignore exact match under a broader rule", tracker.snapshot(9).warningCount == 1
                && !tracker.snapshot(9).diagnostics.getFirst().ignored, "exception not applied");
        check("runtime scope, literal punctuation and case", rules.ignoresRuntime("id", "Log.Test", "other")
                && rules.ignoresRuntime("id", "Other", "Test: [ABC]")
                && !rules.ignoresRuntime("id", "LogXTest", "C4996"), "incorrect runtime matches");
    }

    private static void ignoreDiagnostics() {
        BuildTracker tracker = new BuildTracker();
        String warning = "Source/A.cpp(3): warning C4996: deprecated";
        tracker.logLine("[1/2] Compile A.cpp", 1);
        tracker.logLine(warning, 2);
        tracker.logLine(warning, 3);
        tracker.logLine("Source/A.cpp(4): warning C4996: deprecated", 4);
        tracker.logLine("Error: failed to compile", 5);
        BuildSnapshot original = tracker.snapshot(5);
        String warningId = original.diagnostics.getLast().ignoreId();
        String errorId = original.diagnostics.getFirst().ignoreId();
        setIgnoredIds(tracker, Set.of(warningId, errorId));
        tracker.logLine(warning, 6);
        tracker.logLine("Result: Failed", 7);
        BuildSnapshot filtered = tracker.snapshot(7);
        check("ignore exact problems, keeping duplicates grouped", filtered.warningCount == 1
                && filtered.errorCount == 0 && filtered.diagnostics.size() == 3
                && filtered.diagnostics.getLast().ignored && filtered.diagnostics.getLast().getOccurrences() == 3
                && !filtered.diagnostics.get(1).ignored, "incorrect ignore scope");
        check("ignore preserves earlier snapshots, log and failure", !original.diagnostics.getLast().ignored
                && original.warningCount == 2 && filtered.phase == UbtOutputParser.Phase.FAILED
                && tracker.logRing().size() == 7, "lost original data");
        tracker.newFile(8);
        tracker.logLine(warning, 9);
        setIgnoredIds(tracker, Set.of(warningId));
        check("restore after finish", tracker.snapshot(9).errorCount == 1, "error not counted");
        tracker.logLine("[1/2] Compile A.cpp", 10);
        check("ignore carries over to next build preamble", tracker.snapshot(10).warningCount == 0
                && tracker.snapshot(10).diagnostics.getFirst().ignored, "ignored warning counted");
        for (int i = 0; i <= UbtOutputParser.MAX_DIAGNOSTICS; i++) {
            tracker.logLine("Warning: unique " + i, 11 + i);
        }
        BuildSnapshot full = tracker.snapshot(3000);
        setIgnoredIds(tracker, Set.of(full.diagnostics.getFirst().ignoreId()));
        check("ignore keeps totals beyond the table limit", full.diagnostics.size() == UbtOutputParser.MAX_DIAGNOSTICS
                && tracker.snapshot(3001).warningCount == UbtOutputParser.MAX_DIAGNOSTICS, "evicted count lost");
        tracker.setShowIgnored(true);
        check("show ignored includes evicted diagnostics", tracker.snapshot(3001).warningCount
                == UbtOutputParser.MAX_DIAGNOSTICS + 2, "evicted ignored count lost");
        tracker.setShowIgnored(false);
        setIgnoredIds(tracker, Set.of());
        check("restore counts once", tracker.snapshot(3002).warningCount == UbtOutputParser.MAX_DIAGNOSTICS + 1,
                "unexpected restored count");
    }

    private static void testBuildBoundaries() {
        BuildTracker tracker = new BuildTracker();
        tracker.logLine("Querying targets", 1);
        tracker.logLine("Result: Succeeded", 2);
        check("non-build run ignored", !tracker.snapshot(3).hasData(), "false build");
        tracker.newFile(4);
        tracker.logLine("Warning: early warning", 5);
        tracker.logLine("[1/2] Compile A.cpp", 6);
        tracker.logLine("[1/2] Compile A.cpp", 7);
        check("early warnings and deduplication", tracker.snapshot(8).warningCount == 1
                && tracker.snapshot(8).actions.size() == 1, "bad counters");
        tracker.incomplete(9);
        check("no invented cancellation", tracker.snapshot(10).phase == UbtOutputParser.Phase.INCOMPLETE, "wrong status");
        tracker.newFile(11);
        tracker.logLine("Result: Succeeded", 12);
        check("query preserves result", tracker.snapshot(13).phase == UbtOutputParser.Phase.INCOMPLETE, "lost result");
        tracker.newFile(14);
        tracker.logLine("Building NewEditor...", 15);
        tracker.logLine("Result: Canceled", 16);
        check("explicit cancellation", tracker.snapshot(17).phase == UbtOutputParser.Phase.CANCELLED, "wrong status");
        check("fresh state and log", tracker.snapshot(17).warningCount == 0 && tracker.logRing().size() == 2,
                "leaked previous build");
        tracker.newFile(18);
        tracker.logLine("[2/2] Link B.dll", 18);
        tracker.logLine("[1/2] Compile B.cpp", 19);
        check("out-of-order actions retained", tracker.snapshot(20).actions.size() == 2, "action lost");
        tracker.incomplete(21);
        check("late result wins", tracker.logLine("Result: Succeeded", 22) == BuildTracker.LogEvent.FINISHED
                && tracker.snapshot(23).phase == UbtOutputParser.Phase.SUCCEEDED, "stale result");
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            System.out.println("  PASS  " + name);
        } else {
            failures++;
            System.out.println("  FAIL  " + name + "  (" + detail + ")");
        }
    }

    private ParserReplayTest() {
    }
}
