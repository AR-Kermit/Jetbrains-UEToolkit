package com.uecpp.toolkit.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Editor operations that need the RiderAgentTools Python endpoint. */
public final class EditorCommands {
    private EditorCommands() {}

    public enum Network { Standalone, ListenServer, Client }
    public record Preset(String name, Network network, int players, boolean dedicated, boolean oneProcess,
                         boolean newWindow, boolean playerStart) {
        public Preset {
            name = name.strip();
            if (name.isEmpty() || name.contains("|") || players < 1 || players > 4) throw new IllegalArgumentException();
        }
        public String encode() {
            return String.join("|", name, network.name(), String.valueOf(players), String.valueOf(dedicated),
                    String.valueOf(oneProcess), String.valueOf(newWindow), String.valueOf(playerStart));
        }
        public static Preset decode(String line) {
            var f = line.split("\\|", -1);
            if (f.length != 7) throw new IllegalArgumentException();
            return new Preset(f[0], Network.valueOf(f[1]), Integer.parseInt(f[2]), Boolean.parseBoolean(f[3]),
                    Boolean.parseBoolean(f[4]), Boolean.parseBoolean(f[5]), Boolean.parseBoolean(f[6]));
        }
        @Override public String toString() { return name; }
    }

    public static List<String> maps(Path root) throws IOException {
        Path content = root.resolve("Content");
        if (!Files.isDirectory(content)) return List.of();
        var result = new ArrayList<String>();
        try (var paths = Files.walk(content)) {
            var it = paths.iterator();
            while (it.hasNext() && !Thread.currentThread().isInterrupted()) {
                Path file = it.next();
                String name = file.getFileName().toString();
                if (!name.toLowerCase(Locale.ROOT).endsWith(".umap") || !Files.isRegularFile(file)) continue;
                String relative = content.relativize(file).toString().replace('\\', '/');
                result.add("/Game/" + relative.substring(0, relative.length() - 5));
            }
        }
        result.sort(String.CASE_INSENSITIVE_ORDER);
        return result;
    }

    // Never interpret a map path or a console command as Python source.
    private static String literal(String text) {
        return "'" + text.replace("\\", "\\\\").replace("'", "\\'").replace("\r", "\\r")
                .replace("\n", "\\n").replace("\0", "\\x00") + "'";
    }

    public static String openMap(String path) {
        String asset = path.strip().replace('\\', '/');
        if (asset.toLowerCase(Locale.ROOT).endsWith(".umap")) asset = asset.substring(0, asset.length() - 5);
        if (!asset.matches("/[\\p{L}\\p{N}_-]+(?:/[\\p{L}\\p{N}_-]+)+")) throw new IllegalArgumentException();
        return """
                import unreal
                target = %s
                if unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem).get_game_world():
                    raise RuntimeError("Stop PIE before switching maps.")
                saving = unreal.EditorLoadingAndSavingUtils
                if saving.get_dirty_map_packages() or saving.get_dirty_content_packages():
                    raise RuntimeError("Save pending changes in Unreal Editor before switching maps.")
                if not unreal.get_editor_subsystem(unreal.LevelEditorSubsystem).load_level(target):
                    raise RuntimeError("Unable to open " + target)
                print(target)
                """.formatted(literal(asset));
    }

    public static String console(String command, boolean pie) {
        if (command.isBlank()) throw new IllegalArgumentException();
        return """
                import unreal
                world = unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem).%s()
                if not world:
                    raise RuntimeError("The selected world is unavailable in this editor process.")
                unreal.SystemLibrary.execute_console_command(world, %s)
                """.formatted(pie ? "get_game_world" : "get_editor_world", literal(command.strip()));
    }
}
