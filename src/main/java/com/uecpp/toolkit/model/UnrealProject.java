package com.uecpp.toolkit.model;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.CancellationException;

/** Project paths and INI declarations for the runtime log and configuration tools. */
public record UnrealProject(Path descriptor, String name, List<Setting> settings, List<Notice> notices) {
    public enum Issue { LIMIT, READ, SCAN, LARGE }
    public record Notice(Issue kind, Path path) {}

    public static final class DescriptorException extends IOException {
        public final boolean invalid;
        DescriptorException(Path file, boolean invalid) {
            super(file.toString());
            this.invalid = invalid;
        }
    }
    public record Setting(Path file, int line, String section, String key, String value) {
        public String assignment() { return key + "=" + value; }
    }

    public Path root() { return descriptor.getParent(); }
    public String relative(Path file) { return root().relativize(file).toString().replace('\\', '/'); }
    public Path runtimeLog() { return root().resolve("Saved/Logs").resolve(name + ".log"); }

    private static final int MAX_SETTINGS = 50_000;
    private static final Set<String> GENERATED = Set.of("binaries", "intermediate", "saved", "deriveddatacache",
            "content", "node_modules", "build", "engine", "thirdparty");
    private static final Comparator<Path> ORDER = Comparator.comparing(Path::toString, String.CASE_INSENSITIVE_ORDER);

    /** Look for nearby descriptors without crawling the engine or generated directories. */
    public static List<Path> discover(Path base) {
        if (base == null || !Files.isDirectory(base) || base.getParent() == null) return List.of();
        var found = new ArrayList<Path>();
        var pending = new ArrayDeque<Path>();
        pending.add(base);
        int visited = 0;
        while (!pending.isEmpty() && visited++ < 512) {
            Path dir = pending.removeFirst();
            var children = new ArrayList<Path>();
            try (var stream = Files.newDirectoryStream(dir)) {
                for (Path file : stream) {
                    checkCancelled();
                    String name = lower(file);
                    if (name.endsWith(".uproject") && Files.isRegularFile(file)) found.add(file);
                    else if (dir.getNameCount() - base.getNameCount() < 2 && !ignored(name)
                            && !Set.of("source", "plugins", "config").contains(name)
                            && Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) children.add(file);
                }
            } catch (IOException | DirectoryIteratorException ignored) {
                continue;
            }
            if (base.equals(dir) && !found.isEmpty()) break;
            children.sort(ORDER);
            pending.addAll(children);
        }
        found.sort(ORDER);
        return List.copyOf(found);
    }

    public static UnrealProject load(Path descriptor) throws IOException {
        Path path = descriptor.toAbsolutePath().normalize();
        if (!lower(path).endsWith(".uproject")) throw new DescriptorException(path, true);
        if (!Files.isRegularFile(path)) throw new DescriptorException(path, false);
        Path root = path.getParent();
        Index index = new Index();
        index.config(root.resolve("Config"));
        for (Path plugin : index.find(root.resolve("Plugins"), ".uplugin")) {
            index.config(plugin.getParent().resolve("Config"));
        }
        return new UnrealProject(path, stem(path, ".uproject"), List.copyOf(index.settings), List.copyOf(index.notices));
    }

    private static final class Index {
        final List<Setting> settings = new ArrayList<>();
        final List<Notice> notices = new ArrayList<>();

        void config(Path dir) {
            for (Path file : find(dir, ".ini")) {
                try {
                    if (settings.size() >= MAX_SETTINGS) return;
                    if (Files.size(file) > 4 * 1024 * 1024) {
                        notices.add(new Notice(Issue.LARGE, file));
                        continue;
                    }
                    readIni(file, readText(file), settings);
                    if (settings.size() == MAX_SETTINGS) notices.add(new Notice(Issue.LIMIT, file));
                } catch (IOException e) {
                    notices.add(new Notice(Issue.READ, file));
                }
            }
        }

        List<Path> find(Path start, String suffix) {
            if (!Files.isDirectory(start, LinkOption.NOFOLLOW_LINKS)) return List.of();
            var result = new ArrayList<Path>();
            try {
                Files.walkFileTree(start, new SimpleFileVisitor<>() {
                    @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        checkCancelled();
                        if (!dir.equals(start) && (ignored(lower(dir)) || Files.isSymbolicLink(dir)
                                || (suffix.equals(".uplugin") && Set.of("source", "config").contains(lower(dir)))))
                            return FileVisitResult.SKIP_SUBTREE;
                        return FileVisitResult.CONTINUE;
                    }
                    @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (attrs.isRegularFile() && lower(file).endsWith(suffix)) result.add(file);
                        return FileVisitResult.CONTINUE;
                    }
                    @Override public FileVisitResult visitFileFailed(Path file, IOException e) {
                        notices.add(new Notice(Issue.READ, file));
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                notices.add(new Notice(Issue.SCAN, start));
            }
            result.sort(ORDER);
            return result;
        }
    }

    static void readIni(Path file, String text, List<Setting> items) {
        String section = "";
        int line = 0;
        for (String raw : text.split("\\R")) {
            if (items.size() >= MAX_SETTINGS) break;
            line++;
            String s = raw.strip();
            if (s.isEmpty() || s.startsWith(";") || s.startsWith("#") || s.startsWith("//")) continue;
            if (s.startsWith("[") && s.contains("]")) {
                section = s.substring(1, s.indexOf(']')).trim();
                continue;
            }
            int equals = s.indexOf('=');
            if (equals > 0) items.add(new Setting(file, line, section, s.substring(0, equals).strip(),
                    s.substring(equals + 1).strip()));
        }
    }

    private static String readText(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        boolean utf16 = bytes.length >= 2 && ((bytes[0] == -1 && bytes[1] == -2) || (bytes[0] == -2 && bytes[1] == -1));
        String value = new String(bytes, utf16 ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8);
        return value.startsWith("\ufeff") ? value.substring(1) : value;
    }

    private static boolean ignored(String name) { return name.startsWith(".") || GENERATED.contains(name); }
    private static String lower(Path path) { return path.getFileName().toString().toLowerCase(Locale.ROOT); }
    private static String stem(Path file, String suffix) {
        String name = file.getFileName().toString();
        return name.substring(0, name.length() - suffix.length());
    }
    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }
}
