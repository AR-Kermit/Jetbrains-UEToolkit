package com.uecpp.toolkit.assist;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.*;

/** Exercise the real loopback transport and resource, replacing only unreal's engine objects. */
public final class AssistTest {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        Process ue = new ProcessBuilder(args[0], "-X", "utf8", "-B", args[1])
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var session = new LocalGameSession()) {
            var input = ue.getOutputStream();
            input.write(session.bootstrap().getBytes(StandardCharsets.UTF_8));
            input.close();
            session.accept();
            var list = Map.of("op", "list", "scope", "pawn", "offset", "0");
            var state = session.request(list);
            check(state.actors().size() == 2 && state.actors().getFirst().player(), "player list");
            String player = state.actors().getFirst().id();
            var req = new HashMap<>(Map.of("op", "inspect", "world", state.world(), "actor", player, "component", ""));
            var detail = session.request(req);
            check(detail.fields().stream().anyMatch(f -> f.key().equals("title") && f.value().equals("测试 Hero")), "Unicode field");
            check(detail.fields().stream().anyMatch(f -> f.key().equals("Location") && f.value().equals("10, 20, 30")), "location");
            req.put("component", detail.components().getFirst().id());
            check(session.request(req).fields().stream().anyMatch(f -> f.key().equals("speed")), "component");
            req.putAll(Map.of("op", "set", "component", "", "key", "health", "kind", "int", "value", "78"));
            check(session.request(req).fields().stream().anyMatch(f -> f.key().equals("health") && f.value().equals("78")), "write/readback");
            req.put("key", "alive");
            req.put("kind", "bool");
            req.put("value", "false");
            check(!session.request(req).error().isEmpty(), "read-only write rejected");
            check(session.request(Map.of("op", "focus", "world", state.world(), "actor", player)).error().isEmpty(), "focus");
            check(session.request(Map.of("op", "command", "world", state.world(), "value", "travel \"测试\"")).error().isEmpty(), "command");
            check(!session.request(list).world().equals(state.world()), "new world");
            check(!session.request(req).error().isEmpty(), "stale session rejected");
            checkPanel(session);
        } finally {
            if (!ue.waitFor(3, TimeUnit.SECONDS)) ue.destroyForcibly();
        }
        check(ue.exitValue() == 0, "tick callback released");
        System.out.println("GAME ASSIST OK");
    }

    private static <T> T find(java.awt.Container root, Class<T> type) {
        for (var child : root.getComponents()) {
            if (type.isInstance(child)) return type.cast(child);
            if (child instanceof java.awt.Container container) {
                T nested = find(container, type);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private static void await(BooleanSupplier test) throws Exception {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        boolean[] ok = {false};
        while (!ok[0] && System.nanoTime() < limit) {
            Thread.sleep(30);
            SwingUtilities.invokeAndWait(() -> ok[0] = test.getAsBoolean());
        }
        check(ok[0], "waiting for panel data");
    }

    private static void checkPanel(GameBackend backend) throws Exception {
        var ref = new AtomicReference<AssistPanel>();
        var labels = java.util.ResourceBundle.getBundle("messages.UEToolkitBundle", java.util.Locale.CHINESE);
        SwingUtilities.invokeAndWait(() -> {
            var panel = new AssistPanel(labels::getString, new AssistPanel.Preferences() {
                public String read(String key) { return ""; }
                public void write(String key, String value) {}
            }, (script, fail) -> { throw new AssertionError("transport already attached"); });
            ref.set(panel);
            panel.attach(backend);
        });
        try {
            var panel = ref.get();
            await(() -> find(panel, JTable.class).getRowCount() >= 7);
            SwingUtilities.invokeAndWait(() -> {
                var tree = find(panel, JTree.class);
                check(tree.getLastSelectedPathComponent().toString().equals("Player_0"), "auto-selected local player");
                var table = find(panel, JTable.class);
                check(table.getColumnName(2).equals(labels.getString("assist.value")), "table headers");
                check(java.util.stream.IntStream.range(0, table.getRowCount()).anyMatch(i ->
                        table.getValueAt(i, 1).equals("health") && table.getValueAt(i, 2).equals("78")), "live detail");
                tree.setSelectionRow(tree.getRowCount() - 1);
            });
            await(() -> find(panel, JTable.class).getRowCount() == 0);
        } finally {
            SwingUtilities.invokeAndWait(() -> ref.get().dispose());
        }
    }
}
