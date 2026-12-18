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
        var links = SourceLink.find("File E:\\UE Projects\\测试\\Demo.cpp(87,4): error and C:/UE/Source/Header.h:31:8: note");
        check(links.size() == 2 && links.getFirst().file().endsWith("Demo.cpp")
                && links.getFirst().line() == 87 && links.getFirst().column() == 4
                && links.getLast().line() == 31 && links.getLast().column() == 8, "MSVC and clang source links");
        check(SourceLink.find("Source/Module/Foo.cpp(17): warning").getFirst().line() == 17
                && SourceLink.find("see https://example.com/demo.cpp").isEmpty(), "relative link and URL");
        var preset = new EditorCommands.Preset("专用服务器", EditorCommands.Network.Client, 2, true, true, true, false);
        check(EditorCommands.Preset.decode(preset.encode()).equals(preset), "multiplayer preset round-trip");
        var mapFolder = Files.createDirectories(root.resolve("Content/Maps"));
        Files.writeString(mapFolder.resolve("测试.umap"), "");
        Files.writeString(mapFolder.resolve("Material.uasset"), "");
        check(EditorCommands.maps(root).equals(List.of("/Game/Maps/测试")), "project maps use UE asset paths");
        String open = EditorCommands.openMap("/Game/Maps/测试.umap");
        check(open.contains("target = '/Game/Maps/测试'") && open.indexOf("get_dirty_map_packages") < open.indexOf("load_level")
                && open.contains("get_dirty_content_packages") && open.contains("get_game_world"), "guarded map switch");
        try {
            EditorCommands.openMap("/Game/../../File");
            throw new AssertionError("invalid map accepted");
        } catch (IllegalArgumentException expected) { checks++; }
        var console = EditorCommands.console("stat fps 'a'\\test\nnext", true);
        check(console.contains("get_game_world()") && console.contains("'stat fps \\'a\\'\\\\test\\nnext'")
                && EditorCommands.console("stat fps", false).contains("get_editor_world()"), "console target and Python escaping");
        var cook = new CookProgress();
        cook.accept("********** COOK COMMAND STARTED **********");
        check(cook.snapshot().stage() == CookProgress.Stage.COOK && cook.snapshot().total() == 0, "cook waits for total");
        cook.accept("UATHelper: Cooking: LogCook: Display: Cooked packages 128 Packages Remain 384 Total 512");
        check(cook.snapshot().cooked() == 128 && cook.snapshot().total() == 512, "cook progress");
        cook.accept("LogCook: Display: Cooked packages 256 Packages Remain 300");
        cook.accept("LogCook: Warning: missing reference");
        cook.accept("********** STAGE COMMAND STARTED **********");
        check(cook.snapshot().stage() == CookProgress.Stage.STAGE && cook.snapshot().total() == 556
                && cook.snapshot().warnings() == 1, "updated cook total and staging");
        Path engine = folder.resolve("Unreal Engine");
        var full = new PackagePlan(descriptor, engine, folder, "Win64", "Shipping", PackagePlan.Mode.FULL,
                "/Game/A, /Game/B", true, true, false, true, true, true, true);
        check(full.arguments().containsAll(List.of("-project=" + descriptor, "-cook", "-stage", "-package", "-archive",
                "-clientconfig=Shipping", "-map=/Game/A+/Game/B", "-iterate", "-pak", "-iostore")), "full packaging");
        var only = new PackagePlan(descriptor, engine, folder, "Win64", "Development", PackagePlan.Mode.COOK,
                "", false, false, true, true, true, true, true);
        check(only.arguments().contains("-cookall") && !only.arguments().contains("-package")
                && !only.arguments().contains("-pak"), "cook-only arguments");
        var reuse = new PackagePlan(descriptor, engine, folder, "Win64", "Development", PackagePlan.Mode.PACKAGE,
                "", false, true, true, false, true, true, false);
        check(reuse.arguments().contains("-skipcook") && !reuse.arguments().contains("-iterate")
                && !reuse.arguments().contains("-iostore"), "reuse cooked content");
        var missingTool = new PackageRun(full);
        missingTool.run();
        check(missingTool.result() != 0 && missingTool.output.count(Level.ERROR) == 1, "invalid engine shown in output");
        System.out.println("TOOLKIT OK (" + checks + " checks)");
    }
}
