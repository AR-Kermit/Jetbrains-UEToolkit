package com.uecpp.toolkit.model;

import com.uecpp.buildprogress.core.JsonLine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** BuildCookRun arguments are passed directly to dotnet, never through a command shell. */
public record PackagePlan(Path descriptor, Path root, Path archive, String platform, String config,
                          Mode mode, String maps, boolean build, boolean iterate, boolean all,
                          boolean pak, boolean ioStore, boolean compress, boolean prerequisites) {
    public enum Mode { FULL, COOK, PACKAGE }

    public static Path detectEngine(Path descriptor) {
        for (Path p = descriptor.getParent(); p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("Engine/Binaries/DotNET/AutomationTool/AutomationTool.dll"))) return p;
        }
        try {
            String version = JsonLine.field(Files.readString(descriptor), "EngineAssociation");
            if (version == null || !version.matches("\\d+\\.\\d+")) return null;
            Path standard = Path.of(System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files"), "Epic Games", "UE_" + version);
            if (Files.isDirectory(standard.resolve("Engine"))) return standard;
            Path manifest = Path.of(System.getenv().getOrDefault("ProgramData", "C:\\ProgramData"),
                    "Epic/UnrealEngineLauncher/LauncherInstalled.dat");
            if (Files.isRegularFile(manifest)) {
                for (String object : Files.readString(manifest).split("\\{")) {
                    if (("UE_" + version).equals(JsonLine.field(object, "AppName"))) {
                        String path = JsonLine.field(object, "InstallLocation");
                        if (path != null && Files.isDirectory(Path.of(path, "Engine"))) return Path.of(path);
                    }
                }
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // Custom engine associations can be selected manually.
        }
        return null;
    }

    public Path tool() { return root.resolve("Engine/Binaries/DotNET/AutomationTool/AutomationTool.dll"); }

    public List<String> arguments() {
        var args = new ArrayList<>(List.of("BuildCookRun", "-project=" + descriptor, "-platform=" + platform,
                "-clientconfig=" + config, "-nop4", "-utf8output", "-unattended"));
        if (build) args.add("-build");
        if (mode == Mode.PACKAGE) args.add("-skipcook");
        else {
            args.add("-cook");
            if (iterate) args.add("-iterate");
            if (all) args.add("-cookall");
            else if (!maps.isBlank()) args.add("-map=" + maps.strip().replaceAll("\\s*[,;+]\\s*", "+"));
        }
        if (mode != Mode.COOK) {
            args.add("-stage");
            if (pak) args.add("-pak");
            if (pak && ioStore) args.add("-iostore");
            if (pak && compress) args.add("-compressed");
            if (prerequisites) args.add("-prereqs");
            args.add("-package");
            args.add("-archive");
            args.add("-archivedirectory=" + archive);
        }
        return List.copyOf(args);
    }

    public ProcessBuilder process() throws IOException {
        if (!Files.isRegularFile(descriptor)) throw new java.io.FileNotFoundException(descriptor.toString());
        if (!Files.isRegularFile(tool())) throw new java.io.FileNotFoundException(tool().toString());
        Path bundled = root.resolve("Engine/Binaries/ThirdParty/DotNet");
        Path dotnet = null;
        if (Files.isDirectory(bundled)) {
            try (var files = Files.find(bundled, 3, (file, a) -> a.isRegularFile()
                    && file.getFileName().toString().equalsIgnoreCase("dotnet.exe"))) {
                dotnet = files.filter(file -> file.getParent().endsWith("win-x64")).findFirst().orElse(null);
            }
        }
        var command = new ArrayList<String>();
        if (dotnet == null) {
            var appHost = tool().resolveSibling("AutomationTool.exe");
            if (!Files.isRegularFile(appHost)) throw new java.io.FileNotFoundException(appHost.toString());
            command.add(appHost.toString());
        } else {
            command.add(dotnet.toString());
            command.add(tool().toString());
        }
        command.addAll(arguments());
        var pb = new ProcessBuilder(command).directory(tool().getParent().toFile()).redirectErrorStream(true);
        if (dotnet != null) {
            pb.environment().put("DOTNET_ROOT", dotnet.getParent().toString());
            String pathKey = pb.environment().keySet().stream().filter("PATH"::equalsIgnoreCase).findFirst().orElse("PATH");
            pb.environment().put(pathKey, dotnet.getParent() + ";" + pb.environment().getOrDefault(pathKey, ""));
        }
        return pb;
    }
}
