package com.uecpp.toolkit.model;

import com.uecpp.buildprogress.core.LogEntry.Level;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class ToolkitTest {
    private static int checks;
    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        checks++;
    }

    public static void main(String[] args) throws Exception {
        Path folder = Path.of(args[0]);
        Path root = Files.createDirectories(folder.resolve("项目 A"));
        Path descriptor = Files.writeString(root.resolve("Demo.uproject"), "{}");
        Path sky = Files.createDirectories(root.resolve("Plugins/Tools/Sky"));
        Files.writeString(sky.resolve("Sky.uplugin"), "{}");
        Path ini = Files.createDirectories(sky.resolve("Config")).resolve("DefaultSky.ini");
        Files.writeString(ini, "[Sky]\nClouds=True");
        Path ignored = Files.createDirectories(sky.resolve("Intermediate/Generated"));
        Files.writeString(ignored.resolve("Fake.uplugin"), "{}");
        Files.writeString(Files.createDirectories(ignored.resolve("Config")).resolve("Fake.ini"), "Fake=1");
        Files.writeString(Files.createDirectories(root.resolve("Config")).resolve("DefaultEngine.ini"),
                "; ignore\n[Game]\n+List=A\n+List=B\n# X=1\nValue=中文=2", StandardCharsets.UTF_16);
        Files.writeString(Files.createDirectories(root.resolve("Saved")).resolve("Wrong.uproject"), "{}");
        check(UnrealProject.discover(folder).equals(List.of(descriptor)), "discover");
        UnrealProject index = UnrealProject.load(descriptor);
        check(index.name().equals("Demo") && index.descriptor().equals(descriptor), "project identity");
        check(index.settings().size() == 4 && index.settings().getFirst().key().equals("+List"), "INI arrays");
        check(index.settings().get(2).line() == 6 && index.settings().get(2).value().equals("中文=2"), "INI line");
        check(index.settings().getLast().file().equals(ini), "nested plug-in INI");
        check(index.relative(ini).equals("Plugins/Tools/Sky/Config/DefaultSky.ini"), "relative config path");
        check(index.runtimeLog().equals(root.resolve("Saved/Logs/Demo.log")), "project log path");
        check(index.notices().isEmpty(), "complete scan");
        Path second = Files.writeString(root.resolve("Second.uproject"), "{}");
        check(UnrealProject.discover(folder).equals(List.of(descriptor, second)), "multiple projects");

        var log = new RuntimeLog(index.runtimeLog(), 2);
        check(!log.poll().exists(), "missing log");
        Files.createDirectories(index.runtimeLog().getParent());
        Files.writeString(index.runtimeLog(), "[2026.02.18-01.02.03:045][ 42]LogWorld: Warning: Test\npartial");
        var line = log.poll().lines().getFirst();
        check(line.time().equals("01:02:03.045") && line.category().equals("LogWorld")
                && line.level() == Level.WARNING, "parse");
        check(line.ignoreId().equals(RuntimeLog.parse("[later][ 1]LogWorld: Warning: Test").ignoreId())
                && !line.ignoreId().equals(RuntimeLog.parse("LogWorld: Error: Test").ignoreId())
                && !line.ignoreId().equals(RuntimeLog.parse("LogOther: Warning: Test").ignoreId()),
                "runtime ignore identity excludes time and frame but retains severity and category");
        Files.writeString(index.runtimeLog(), " line\nLogTemp: Error: failed\n", StandardOpenOption.APPEND);
        var tail = log.poll().lines();
        check(tail.size() == 2 && tail.getFirst().raw().equals("partial line")
                && tail.getLast().level() == Level.ERROR, "append and cap");
        check(log.poll() == null, "no extra updates");
        Files.writeString(index.runtimeLog(), "New\n");
        check(log.poll().lines().size() == 1, "rotation");
        System.out.println("TOOLKIT OK (" + checks + " checks)");
    }
}
