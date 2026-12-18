package com.uecpp.toolkit.assist;

import com.uecpp.toolkit.assist.GameBackend.Actor;
import com.uecpp.toolkit.assist.GameBackend.Field;
import com.uecpp.toolkit.assist.GameBackend.Snapshot;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

/** Shared desktop/Rider client. All UE traffic runs on one worker, never on the Swing event thread. */
public final class AssistPanel extends JPanel {
    public interface Preferences {
        String read(String key);
        void write(String key, String value);
    }
    public interface Launcher {
        void launch(String script, Consumer<String> fail);
        default void finished() {}
    }
    private final Function<String, String> text;
    private final Preferences prefs;
    private final Launcher launcher;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "UE Toolkit Game Assist");
        t.setDaemon(true);
        return t;
    });
    private final javax.swing.Timer timer = new javax.swing.Timer(50, e -> poll());
    private final JLabel status = label(), selection = label(), feedback = label(), page = label();
    private final JButton connect, refresh, prev, next, favorite, pin, focus, edit, send, save, delete, watch;
    private final JToggleButton pause;
    private final JComboBox<String> rate, scope;
    private final JComboBox<GameBackend.Component> components = new JComboBox<>();
    private final JTextField search, filter, command;
    private final JComboBox<String> library = new JComboBox<>();
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    private final DefaultTreeModel treeModel = new DefaultTreeModel(root);
    private final JTree tree = new JTree(treeModel);
    private final FieldModel rows = new FieldModel();
    private final JTable table;
    private final Set<String> favorites = new LinkedHashSet<>();
    private final Map<String, Actor> pinned = new LinkedHashMap<>();
    private final Map<String, String> commands = new LinkedHashMap<>();
    private List<Actor> actors = List.of();
    private List<Field> fields = List.of();
    private final Set<String> changed = new HashSet<>();
    private GameBackend session;
    private boolean ready, busy, updating, more, disposed;
    private String world = "", projectName = "", watches = "";
    private Actor selected;
    private int offset;
    private long nextScan, nextDetail;
    private boolean listPending, detailPending;
    private Map<String, String> queued;

    private String t(String key) { return text.apply("assist." + key); }

    public AssistPanel(Function<String, String> text, Preferences prefs, Launcher launcher) {
        super(new BorderLayout(8, 8));
        this.text = text;
        this.table = new JTable(rows);
        this.prefs = prefs;
        this.launcher = launcher;
        search = input("search");
        filter = input("filter");
        command = input("command");
        setBorder(BorderFactory.createEmptyBorder(10, 12, 8, 12));
        status.setFont(status.getFont().deriveFont(Font.BOLD));
        selection.setFont(status.getFont());
        connect = button("connect", () -> { if (session == null) connect(); else disconnect(t("offline")); });
        refresh = button("refresh", () -> { nextScan = nextDetail = 0; requestList(); });
        pause = new JToggleButton(t("freeze"));
        pause.addActionListener(e -> {
            pause.setText(t(pause.isSelected() ? "resume" : "freeze"));
            nextScan = nextDetail = 0;
        });
        rate = new JComboBox<>(new String[]{"250 ms", "500 ms", "1 s", "3 s", t("manual")});
        scope = new JComboBox<>(new String[]{t("pawns"), t("all")});
        restore(rate, "rate", 2);
        restore(scope, "scope", 0);
        scope.addActionListener(e -> { offset = 0; clearList(); requestList(); });
        add(line(status, rate, pause, refresh, connect), BorderLayout.NORTH);

        prev = button("prev", () -> changePage(-500));
        next = button("next", () -> changePage(500));
        favorite = button("favorite", this::toggleFavorite);
        pin = button("pin", this::togglePin);
        focus = button("focus", () -> act("focus", Map.of()));
        edit = button("edit", this::editField);
        watch = button("watch", this::watchFields);
        send = button("send", this::sendCommand);
        save = button("save", this::saveCommand);
        delete = button("delete", this::deleteCommand);

        var left = new JPanel(new BorderLayout(4, 6));
        var filters = new JPanel(new GridLayout(2, 1, 0, 5));
        filters.add(line(scope, prev, next));
        filters.add(line(search, page));
        left.add(filters, BorderLayout.NORTH);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(Math.max(24, tree.getFontMetrics(tree.getFont()).getHeight() + 6));
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            { putClientProperty("html.disable", true); }
            @Override public java.awt.Component getTreeCellRendererComponent(JTree tree, Object node, boolean selected,
                    boolean expanded, boolean leaf, int row, boolean focus) {
                super.getTreeCellRendererComponent(tree, node, selected, expanded, leaf, row, focus);
                if (((DefaultMutableTreeNode)node).getUserObject() instanceof Actor a) {
                    setText((pinned.containsKey(a.id()) ? "↑ " : "") + (isFavorite(a) ? "★ " : "") + a.name());
                }
                return this;
            }
        });
        tree.addTreeSelectionListener(e -> {
            if (updating) return;
            var node = (DefaultMutableTreeNode)tree.getLastSelectedPathComponent();
            choose(node != null && node.getUserObject() instanceof Actor a ? a : null);
        });
        left.add(new JScrollPane(tree), BorderLayout.CENTER);
        left.add(buttons(favorite, pin), BorderLayout.SOUTH);
        onText(search, () -> { prefs.write("search", search.getText()); rebuildTree(); });
        onText(filter, () -> { prefs.write("filter", filter.getText()); filterRows(); });

        var right = new JPanel(new BorderLayout(4, 6));
        var controls = new JPanel(new GridLayout(2, 1, 0, 5));
        components.setPrototypeDisplayValue(new GameBackend.Component("", "Actor / Component", ""));
        components.addActionListener(e -> {
            if (updating) return;
            clearFields();
            requestDetail();
        });
        controls.add(line(selection, focus));
        controls.add(line(filter, components, watch, edit));
        right.add(controls, BorderLayout.NORTH);
        right.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
        left.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(tree.getRowHeight());
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(105);
        table.getColumnModel().getColumn(1).setPreferredWidth(200);
        table.getColumnModel().getColumn(2).setPreferredWidth(330);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            { putClientProperty("html.disable", true); }
            @Override public java.awt.Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                    boolean focus, int row, int column) {
                super.getTableCellRendererComponent(table, value, selected, focus, row, column);
                setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
                Field field = rows.shown.get(row);
                if (!selected) setForeground(column == 2 && changed.contains(field.key())
                        ? new Color(0xD58A24) : table.getForeground());
                setToolTipText(column == 2 && field.editable() ? t("editable") : null);
                return this;
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> enableControls());
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2 && table.rowAtPoint(e.getPoint()) >= 0)
                    editField();
            }
        });
        right.add(new JScrollPane(table), BorderLayout.CENTER);
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setBorder(null);
        split.setDividerSize(4);
        split.setResizeWeight(0.3);
        split.setDividerLocation(320);
        add(split, BorderLayout.CENTER);
        var footer = new JPanel(new BorderLayout(4, 4));
        library.setPrototypeDisplayValue(t("commands") + "      ");
        library.addActionListener(e -> {
            if (!updating && library.getSelectedIndex() > 0) command.setText(commands.get(library.getSelectedItem()));
        });
        command.addActionListener(e -> sendCommand());
        footer.add(line(command, library, save, delete, send), BorderLayout.NORTH);
        footer.add(feedback, BorderLayout.SOUTH);
        add(footer, BorderLayout.SOUTH);
        for (String item : prefs.read("commands").split("\n")) {
            int splitAt = item.indexOf('\t');
            if (splitAt > 0) commands.put(item.substring(0, splitAt), item.substring(splitAt + 1));
        }
        updateLibrary(null);
        for (String key : prefs.read("favorites").split("\n")) if (!key.isEmpty()) favorites.add(key);
        watches = prefs.read("watch");
        search.setText(prefs.read("search"));
        filter.setText(prefs.read("filter"));
        disconnect(t("offline"));
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (isShowing() && !disposed) { nextScan = nextDetail = 0; timer.start(); }
            else timer.stop();
        });
    }

    private static JLabel label() {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", true);
        return label;
    }

    private JTextField input(String key) {
        String hint = t(key);
        var field = new JTextField() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (!getText().isEmpty() || isFocusOwner()) return;
                g.setColor(getDisabledTextColor());
                var fm = g.getFontMetrics(getFont());
                g.drawString(hint, getInsets().left + 2, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            }
        };
        field.setToolTipText(hint);
        field.getAccessibleContext().setAccessibleName(hint);
        field.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { field.repaint(); }
            @Override public void focusLost(FocusEvent e) { field.repaint(); }
        });
        return field;
    }

    private static JPanel buttons(JComponent... items) {
        var panel = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        for (var item : items) panel.add(item);
        return panel;
    }

    private static JPanel line(JComponent fill, JComponent... items) {
        var panel = new JPanel(new BorderLayout(5, 0));
        panel.add(fill, BorderLayout.CENTER);
        panel.add(buttons(items), BorderLayout.EAST);
        return panel;
    }

    private JButton button(String key, Runnable execute) {
        var button = new JButton(t(key));
        button.addActionListener(e -> execute.run());
        return button;
    }

    private void restore(JComboBox<?> combo, String key, int fallback) {
        int index;
        try { index = Integer.parseInt(prefs.read(key)); }
        catch (NumberFormatException absent) { index = fallback; }
        combo.setSelectedIndex(index >= 0 && index < combo.getItemCount() ? index : fallback);
        combo.addActionListener(e -> prefs.write(key, Integer.toString(combo.getSelectedIndex())));
    }

    private static void onText(JTextField field, Runnable callback) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { callback.run(); }
            public void removeUpdate(DocumentEvent e) { callback.run(); }
            public void changedUpdate(DocumentEvent e) { callback.run(); }
        });
    }

    private void connect() {
        try {
            var local = new LocalGameSession();
            session = local;
            connect.setText(t("disconnect"));
            status.setText(t("pairing"));
            launcher.launch(local.bootstrap(), error -> {
                if (session == local) disconnect(error);
            });
            if (session != local) return;
            worker.execute(() -> {
                try {
                    local.accept();
                    SwingUtilities.invokeLater(() -> { if (session == local) attach(local); });
                } catch (Exception error) { failed(local, error); }
            });
        } catch (Exception error) { disconnect(error.toString()); }
    }

    /** Attach a different backend (e.g. a native game-side provider) on the event thread. */
    public void attach(GameBackend backend) {
        if (session != backend) disconnect(t("offline"));
        session = backend;
        launcher.finished();
        ready = true;
        connect.setText(t("disconnect"));
        status.setText(t("waiting"));
        feedback.setText(t("hint"));
        nextScan = nextDetail = 0;
        requestList();
    }

    private void failed(GameBackend source, Exception error) {
        SwingUtilities.invokeLater(() -> { if (session == source) disconnect(error.toString()); });
    }

    public void disconnect(String reason) {
        if (session != null) session.close();
        launcher.finished();
        session = null;
        ready = busy = more = listPending = detailPending = false;
        queued = null;
        world = "";
        offset = 0;
        pinned.clear();
        clearList();
        status.setText(t("offline"));
        connect.setText(t("connect"));
        feedback.setText(reason.equals(t("offline")) ? t("hint") : reason);
        enableControls();
    }

    public void dispose() {
        disposed = true;
        timer.stop();
        disconnect(t("offline"));
        worker.shutdownNow();
    }

    private void poll() {
        if (!ready || busy || pause.isSelected() || rate.getSelectedIndex() == 4) return;
        long now = System.currentTimeMillis();
        if (now >= nextScan) requestList();
        else if (selected != null && now >= nextDetail) requestDetail();
    }

    private void changePage(int delta) {
        offset = Math.max(0, offset + delta);
        clearList();
        requestList();
    }

    private String componentId() {
        var c = (GameBackend.Component)components.getSelectedItem();
        return c == null ? "" : c.id();
    }

    private void requestList() {
        if (!ready) return;
        if (busy) { listPending = true; return; }
        listPending = false;
        nextScan = System.currentTimeMillis() + 5000;
        query(Map.of("op", "list", "scope", scope.getSelectedIndex() == 0 ? "pawn" : "actor",
                "offset", Integer.toString(offset)));
    }

    private void requestDetail() {
        if (!ready || selected == null) return;
        if (busy) { detailPending = true; return; }
        detailPending = false;
        nextDetail = System.currentTimeMillis() + new int[]{250, 500, 1000, 3000, 1000}[rate.getSelectedIndex()];
        query(Map.of("op", "inspect", "world", world, "actor", selected.id(), "component", componentId(), "watch", watches));
    }

    private void act(String op, Map<String, String> data) {
        if (!ready || world.isEmpty() || queued != null || (!op.equals("command") && selected == null)) return;
        Map<String, String> req = new HashMap<>(data);
        req.put("op", op);
        req.put("world", world);
        if (selected != null) req.put("actor", selected.id());
        req.put("component", componentId());
        req.put("watch", watches);
        if (busy) queued = req;
        else query(req);
    }

    private void query(Map<String, String> req) {
        var source = session;
        busy = true;
        worker.execute(() -> {
            try {
                var response = source.request(req);
                SwingUtilities.invokeLater(() -> {
                    if (session != source) return;
                    busy = false;
                    accept(req, response);
                    if (queued != null && !busy) {
                        var next = queued;
                        queued = null;
                        if (world.equals(next.get("world"))) query(next);
                    }
                    if (!busy && listPending) requestList();
                    if (!busy && detailPending) requestDetail();
                });
            } catch (Exception error) { failed(source, error); }
        });
    }

    private void accept(Map<String, String> req, Snapshot snapshot) {
        String op = req.get("op");
        if (!snapshot.error().isEmpty()) {
            feedback.setText(snapshot.error());
            if (op.equals("inspect") && matches(req)) {
                if (componentId().isEmpty()) { pinned.remove(selected.id()); tree.clearSelection(); choose(null); }
                else components.setSelectedIndex(0);
                nextScan = 0;
            }
            return;
        }
        boolean entering = !world.equals(snapshot.world());
        if (entering) {
            world = snapshot.world();
            projectName = snapshot.project();
            queued = null;
            pinned.clear();
            clearList();
            offset = 0;
            nextScan = System.currentTimeMillis() + 5000;
        }
        if (world.isEmpty()) {
            status.setText(t("waiting"));
            nextScan = System.currentTimeMillis() + 1500;
            enableControls();
            return;
        }
        status.setText(snapshot.project() + "   ·   " + snapshot.name() + "   ·   PIE");
        if (op.equals("list")) {
            if (!req.get("offset").equals(Integer.toString(offset))
                    || !req.get("scope").equals(scope.getSelectedIndex() == 0 ? "pawn" : "actor")) {
                requestList();
                return;
            }
            more = snapshot.more();
            page.setText(snapshot.actors().isEmpty() ? "0" : (offset + 1) + "–" + (offset + snapshot.actors().size()));
            if (!actors.equals(snapshot.actors())) {
                actors = snapshot.actors();
                if (entering) choose(actors.stream().filter(Actor::player).findFirst().orElse(null));
                rebuildTree();
            }
            if (nextDetail == 0 && queued == null) requestDetail();
        } else if (op.equals("inspect") || op.equals("set")) {
            if (matches(req)) updateFields(snapshot);
            if (op.equals("set")) feedback.setText(t("updated"));
        } else feedback.setText(t("sent"));
        enableControls();
    }

    private boolean matches(Map<String, String> req) {
        return selected != null && selected.id().equals(req.get("actor")) && componentId().equals(req.get("component"));
    }

    private void clearList() {
        actors = List.of();
        page.setText("0");
        more = false;
        root.removeAllChildren();
        treeModel.reload();
        choose(null);
    }

    private String bookmark(Actor a) { return projectName + "|" + a.bookmark(); }
    private boolean isFavorite(Actor a) { return favorites.contains(bookmark(a)); }

    private void rebuildTree() {
        String query = search.getText().toLowerCase(Locale.ROOT).strip();
        var groups = new LinkedHashMap<String, List<Actor>>();
        groups.put(t("pinned"), new ArrayList<>());
        groups.put(t("favorites"), new ArrayList<>());
        groups.put(t("player"), new ArrayList<>());
        var all = new LinkedHashMap<>(pinned);
        for (var a : actors) all.put(a.id(), a);
        for (var a : all.values()) {
            if (!(a.name() + " " + a.type()).toLowerCase(Locale.ROOT).contains(query)) continue;
            String group = pinned.containsKey(a.id()) ? t("pinned") : isFavorite(a) ? t("favorites")
                    : a.player() ? t("player") : a.type();
            groups.computeIfAbsent(group, k -> new ArrayList<>()).add(a);
        }
        updating = true;
        var collapsed = new HashSet<String>();
        for (int i = 0; i < root.getChildCount(); i++) {
            var node = (DefaultMutableTreeNode)root.getChildAt(i);
            if (tree.isCollapsed(new TreePath(node.getPath()))) collapsed.add(node.toString().split("  ·  ")[0]);
        }
        root.removeAllChildren();
        TreePath keep = null;
        for (var entry : groups.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            var node = new DefaultMutableTreeNode(entry.getKey() + "  ·  " + entry.getValue().size());
            root.add(node);
            for (var actor : entry.getValue()) {
                var child = new DefaultMutableTreeNode(actor);
                node.add(child);
                if (actor.equals(selected)) keep = new TreePath(child.getPath());
            }
        }
        treeModel.reload();
        for (int i = 0; i < root.getChildCount(); i++) {
            var n = (DefaultMutableTreeNode)root.getChildAt(i);
            if (!collapsed.contains(n.toString().split("  ·  ")[0])) tree.expandPath(new TreePath(n.getPath()));
        }
        if (keep != null) tree.setSelectionPath(keep);
        updating = false;
        if (keep == null) choose(null);
        enableControls();
    }

    private void choose(Actor actor) {
        detailPending = false;
        selected = actor;
        selection.setText(actor == null ? t("choose") : actor.name() + "   ·   " + actor.type());
        updating = true;
        components.removeAllItems();
        components.addItem(new GameBackend.Component("", "Actor", ""));
        updating = false;
        clearFields();
        enableControls();
        if (actor != null) requestDetail();
    }

    private void clearFields() {
        fields = List.of();
        changed.clear();
        filterRows();
    }

    private void updateFields(Snapshot snapshot) {
        var options = new ArrayList<GameBackend.Component>();
        options.add(new GameBackend.Component("", "Actor", ""));
        options.addAll(snapshot.components());
        if (!options.equals(java.util.stream.IntStream.range(0, components.getItemCount()).mapToObj(components::getItemAt).toList())) {
            updating = true;
            var current = components.getSelectedItem();
            components.setModel(new DefaultComboBoxModel<>(options.toArray(GameBackend.Component[]::new)));
            components.setSelectedItem(current);
            updating = false;
        }
        if (fields.equals(snapshot.fields())) {
            if (!changed.isEmpty()) {
                changed.clear();
                table.repaint();
            }
            return;
        }
        Map<String, String> previous = new HashMap<>();
        for (Field field : fields) previous.put(field.key(), field.value());
        changed.clear();
        fields = snapshot.fields();
        for (Field field : fields)
            if (previous.containsKey(field.key()) && !field.value().equals(previous.get(field.key()))) changed.add(field.key());
        filterRows();
    }

    private final class FieldModel extends AbstractTableModel {
        private List<Field> shown = List.of();
        @Override public int getRowCount() { return shown.size(); }
        @Override public int getColumnCount() { return 3; }
        @Override public String getColumnName(int column) {
            return t(switch (column) { case 0 -> "group"; case 1 -> "field"; default -> "value"; });
        }
        @Override public Object getValueAt(int row, int column) {
            var field = shown.get(row);
            return switch (column) {
                case 0 -> switch (field.group()) {
                    case "property", "object", "transform" -> t(field.group());
                    default -> field.group();
                };
                case 1 -> field.key();
                default -> field.value();
            };
        }
    }

    private void filterRows() {
        var current = selectedField();
        String query = filter.getText().strip().toLowerCase(Locale.ROOT);
        rows.shown = fields.stream().filter(f -> (f.key() + " " + f.value()).toLowerCase(Locale.ROOT).contains(query)).toList();
        rows.fireTableDataChanged();
        if (current != null) for (int row = 0; row < rows.shown.size(); row++) {
            if (rows.shown.get(row).key().equals(current.key())) {
                table.setRowSelectionInterval(row, row);
                break;
            }
        }
    }

    private Field selectedField() {
        int row = table.getSelectedRow();
        return row >= 0 && row < rows.shown.size() ? rows.shown.get(row) : null;
    }

    private void enableControls() {
        boolean valid = selected != null && ready;
        favorite.setEnabled(valid);
        pin.setEnabled(valid);
        focus.setEnabled(valid);
        components.setEnabled(valid);
        favorite.setText(t(valid && isFavorite(selected) ? "unfavorite" : "favorite"));
        pin.setText(t(valid && pinned.containsKey(selected.id()) ? "unpin" : "pin"));
        edit.setEnabled(valid && selectedField() != null && selectedField().editable());
        prev.setEnabled(ready && offset > 0);
        next.setEnabled(ready && more);
        send.setEnabled(ready && !world.isEmpty());
        refresh.setEnabled(ready);
        pause.setEnabled(ready);
        delete.setEnabled(library.getSelectedIndex() > 0);
    }

    private void toggleFavorite() {
        if (!favorites.remove(bookmark(selected))) favorites.add(bookmark(selected));
        prefs.write("favorites", String.join("\n", favorites));
        rebuildTree();
    }

    private void togglePin() {
        if (pinned.remove(selected.id()) == null) pinned.put(selected.id(), selected);
        rebuildTree();
    }

    private void editField() {
        var field = selectedField();
        if (field == null || !field.editable() || !ready) return;
        String actor = selected.id(), component = componentId(), sessionId = world;
        var input = JOptionPane.showInputDialog(this, field.key() + "  ·  " + field.kind()
                + (field.kind().equals("vector") ? "\n" + (field.key().equals("Rotation") ? "Roll, Pitch, Yaw" : "X, Y, Z") : ""),
                t("edit"), JOptionPane.PLAIN_MESSAGE, null, null, field.value());
        if (input == null || !ready || selected == null || !sessionId.equals(world)
                || !actor.equals(selected.id()) || !component.equals(componentId())) return;
        act("set", Map.of("key", field.key(), "kind", field.kind(), "value", input.toString()));
    }

    private void watchFields() {
        String next = JOptionPane.showInputDialog(this, t("watch.hint"), watches);
        if (next == null) return;
        watches = next.strip().replace(',', ' ').replace('，', ' ');
        prefs.write("watch", watches);
        requestDetail();
    }

    private void sendCommand() {
        if (!send.isEnabled() || command.getText().isBlank()) return;
        act("command", Map.of("value", command.getText().strip()));
    }

    private void saveCommand() {
        if (command.getText().isBlank()) return;
        String name = JOptionPane.showInputDialog(this, t("command.name"));
        if (name == null || name.isBlank() || name.contains("\t") || name.equals(t("commands"))) return;
        if (commands.containsKey(name) && JOptionPane.showConfirmDialog(this, t("overwrite"), name,
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        commands.put(name, command.getText());
        updateLibrary(name);
    }

    private void deleteCommand() {
        commands.remove(library.getSelectedItem());
        updateLibrary(null);
    }

    private void updateLibrary(String selectedName) {
        updating = true;
        library.removeAllItems();
        library.addItem(t("commands"));
        commands.keySet().forEach(library::addItem);
        if (selectedName != null) library.setSelectedItem(selectedName);
        updating = false;
        delete.setEnabled(library.getSelectedIndex() > 0);
        prefs.write("commands", String.join("\n", commands.entrySet().stream()
                .map(e -> e.getKey() + "\t" + e.getValue()).toList()));
    }
}
