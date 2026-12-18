package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import com.uecpp.toolkit.UnrealLinkBridge;
import com.uecpp.toolkit.UnrealLinkBridge.Control;
import com.uecpp.toolkit.UnrealLinkBridge.Play;
import com.uecpp.toolkit.UnrealLinkBridge.Reply;
import com.uecpp.toolkit.UnrealLinkBridge.State;
import com.uecpp.toolkit.model.EditorCommands;
import com.uecpp.toolkit.model.UnrealProject;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;

final class EditorControlPage extends JPanel {
    private static final String SCRIPTS = "com.uecpp.toolkit.editor.scripts";
    private final Project project;
    private final UnrealLinkBridge bridge;
    private final PropertiesComponent storage;
    private final Timer clock = new Timer(750, e -> refresh());
    private final JLabel connection = new JLabel();
    private final JLabel status = Controls.muted("");
    private final JLabel capability = Controls.muted("");
    private final EnumMap<Control, JButton> buttons = new EnumMap<>(Control.class);
    private final PlayPresets presets;
    private final JButton apply = Controls.button(msg("editor.apply"), this::applyPreset);
    private final JComboBox<String> maps = new JComboBox<>();
    private final JButton scan = Controls.button(msg("editor.refresh"), this::scanMaps);
    private final JButton open = Controls.button(msg("editor.open"), this::switchMap);
    private final JBTextField command = new JBTextField();
    private final JComboBox<String> target = new JComboBox<>(new String[]{msg("editor.world"), "PIE"});
    private final JButton send = Controls.button(msg("editor.send"), this::sendCommand);
    private final JBTextArea code = new JBTextArea();
    private final JButton run = Controls.button(msg("editor.run"), this::runPython);
    private final JBTextArea output = new JBTextArea();
    private final Map<String, String> scripts = new LinkedHashMap<>();
    private UnrealProject index;
    private State state;
    private Future<?> scanJob;
    private int generation;
    private boolean disposed, executing, scanned;

    EditorControlPage(Project project) {
        super(new BorderLayout());
        this.project = project;
        bridge = new UnrealLinkBridge(project);
        storage = PropertiesComponent.getInstance(project);
        presets = new PlayPresets(project);
        connection.putClientProperty("html.disable", true);
        status.putClientProperty("html.disable", true);
        var header = Controls.heading(connection, status, action(Control.ATTACH, "editor.attach", AllIcons.Debugger.AttachToProcess),
                action(Control.LIVE, "editor.live", AllIcons.Actions.Compile));
        add(header, BorderLayout.NORTH);

        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        section(left, new TitledSeparator(msg("editor.playback")));
        section(left, Controls.row(action(Control.PLAY, "editor.play", AllIcons.Actions.Execute),
                action(Control.PAUSE, "editor.pause", AllIcons.Actions.Pause),
                action(Control.RESUME, "editor.resume", AllIcons.Actions.Resume)));
        section(left, Controls.row(action(Control.STEP, "editor.step", AllIcons.Debugger.ForceStepOver),
                action(Control.STOP, "editor.stop", AllIcons.Actions.Suspend)));
        section(left, new TitledSeparator(msg("editor.presets")));
        section(left, presets);
        section(left, Controls.row(apply, Controls.muted(msg("editor.apply.hint"))));
        section(left, new TitledSeparator(msg("editor.map")));
        maps.setEditable(true);
        var mapInput = new JBTextField();
        mapInput.getEmptyText().setText("/Game/Maps/Example");
        maps.setEditor(new javax.swing.plaf.basic.BasicComboBoxEditor() {
            @Override protected JTextField createEditorComponent() { return mapInput; }
        });
        maps.setPrototypeDisplayValue("/Game/Maps/ExampleMap");
        maps.setToolTipText(msg("editor.map.hint"));
        section(left, maps);
        section(left, Controls.row(open, scan));
        left.add(Box.createVerticalGlue());
        left.setBorder(JBUI.Borders.empty(6, 12, 10, 12));

        var right = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        var top = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        top.add(new TitledSeparator(msg("editor.console")), BorderLayout.NORTH);
        command.getEmptyText().setText("stat fps");
        command.addActionListener(e -> { if (send.isEnabled()) sendCommand(); });
        new FilterState(project, "editor").bind("target", target);
        top.add(line(command, target, send), BorderLayout.CENTER);
        top.add(capability, BorderLayout.SOUTH);
        right.add(top, BorderLayout.NORTH);

        var saved = storage.getList(SCRIPTS);
        if (saved != null) for (String item : saved) {
            int split = item.indexOf('\n');
            if (split > 0) scripts.put(item.substring(0, split), item.substring(split + 1));
        }
        var python = new JPanel(new BorderLayout(0, JBUI.scale(5)));
        var library = new JButton(msg("editor.library"));
        library.addActionListener(e -> showLibrary(library));
        python.add(line(new TitledSeparator("Python"), library, Controls.button(msg("editor.import"), this::load),
                Controls.button(msg("editor.save"), this::save), run), BorderLayout.NORTH);
        code.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.scale(13)));
        code.setTabSize(4);
        code.setBorder(JBUI.Borders.empty(6));
        code.setText("import unreal\nprint(unreal.SystemLibrary.get_game_name())");
        code.setCaretPosition(0);
        python.add(new JBScrollPane(code), BorderLayout.CENTER);
        var results = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        results.add(line(new TitledSeparator(msg("editor.output")),
                Controls.button(msg("editor.clear"), () -> output.setText(""))), BorderLayout.NORTH);
        output.setEditable(false);
        output.setLineWrap(true);
        output.setWrapStyleWord(true);
        output.setFont(code.getFont());
        output.setBorder(JBUI.Borders.empty(6));
        results.add(new JBScrollPane(output), BorderLayout.CENTER);
        var panes = new com.intellij.ui.JBSplitter(true, "ue.editor.script.split", 0.58f);
        panes.setFirstComponent(python);
        panes.setSecondComponent(results);
        right.add(panes, BorderLayout.CENTER);
        right.setBorder(JBUI.Borders.empty(6, 12, 10, 12));
        var columns = new com.intellij.ui.JBSplitter(false, "ue.editor.controls.split", 0.36f);
        columns.setFirstComponent(new JBScrollPane(left));
        columns.setSecondComponent(right);
        add(columns, BorderLayout.CENTER);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (isShowing() && !disposed) {
                refresh();
                clock.start();
                if (!scanned) scanMaps();
            } else clock.stop();
        });
        render(new State(false, false, "", 0, Play.Unknown, false, false, false, false, false));
    }

    private static void section(JPanel column, JComponent component) {
        component.setAlignmentX(LEFT_ALIGNMENT);
        component.setMaximumSize(new Dimension(Integer.MAX_VALUE, component.getPreferredSize().height));
        column.add(component);
        column.add(Box.createVerticalStrut(JBUI.scale(9)));
    }

    private static JPanel line(JComponent field, JComponent... actions) {
        var row = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        row.add(field, BorderLayout.CENTER);
        row.add(Controls.row(actions), BorderLayout.EAST);
        return row;
    }

    private JButton action(Control control, String key, Icon icon) {
        var button = Controls.button(msg(key), () -> bridge.control(control, state, this, this::report));
        button.setIcon(icon);
        buttons.put(control, button);
        return button;
    }

    void showProject(UnrealProject next) {
        if (index != null && next != null && index.descriptor().equals(next.descriptor())) return;
        index = next;
        generation++;
        if (scanJob != null) scanJob.cancel(true);
        maps.removeAllItems();
        scanned = false;
        render(state);
        if (isShowing()) {
            scanMaps();
            refresh();
        }
    }

    private void scanMaps() {
        if (index == null || disposed) return;
        var path = index.root();
        int id = ++generation;
        if (scanJob != null) scanJob.cancel(true);
        scanned = true;
        scan.setEnabled(false);
        scanJob = AppExecutorUtil.getAppExecutorService().submit(() -> {
            try {
                List<String> found = EditorCommands.maps(path);
                SwingUtilities.invokeLater(() -> {
                    if (disposed || id != generation) return;
                    String current = mapValue();
                    maps.setModel(new DefaultComboBoxModel<>(found.toArray(String[]::new)));
                    if (!current.isEmpty()) maps.setSelectedItem(current);
                    scan.setEnabled(true);
                });
            } catch (Exception failure) {
                SwingUtilities.invokeLater(() -> {
                    if (disposed || id != generation) return;
                    scan.setEnabled(true);
                    report(new Reply(false, msg("editor.failure", failure.getMessage())));
                });
            }
        });
    }

    private String mapValue() {
        Object value = maps.getEditor().getItem();
        return value == null ? "" : value.toString().strip();
    }

    void refresh() {
        if (disposed) return;
        var current = bridge.state();
        if (executing && !current.sameEditor(state)) {
            bridge.stopWaiting();
            executing = false;
            report(new Reply(false, msg("editor.disconnected")));
        }
        if (!current.equals(state)) render(current);
    }

    private void render(State current) {
        state = current;
        boolean mismatch = state.connected() && index != null && !index.name().equalsIgnoreCase(state.projectName());
        boolean online = state.connected() && !mismatch;
        String play = switch (state.play()) {
            case Idle -> msg("editor.idle");
            case Play -> msg("editor.playing");
            case Pause -> msg("editor.paused");
            case Unknown -> msg("editor.unknown");
        };
        connection.setText(state.connected() ? msg("editor.connected", state.projectName(), Integer.toString(state.pid()))
                : msg(state.installed() ? "editor.offline" : "editor.missing"));
        connection.setForeground(online ? Controls.GOOD : Controls.WARN);
        status.setText(mismatch ? msg("editor.mismatch", index.name())
                : !online ? msg("editor.connect")
                : (state.controls() ? play : msg("editor.not.ready")) + "    ·    " + msg(state.compiling() ? "editor.compiling"
                : state.hotReload() ? "editor.live.ready" : "editor.live.off"));
        status.setToolTipText(status.getText());
        capability.setText(msg(online && !state.python() ? "editor.no.python" : "editor.python.hint"));
        buttons.forEach((key, button) -> button.setEnabled(online && state.allows(key) && (!executing || key == Control.STOP)));
        apply.setEnabled(online && !executing && state.presets() && state.allows(Control.PLAY));
        apply.setToolTipText(msg(online && !state.presets() ? "editor.no.presets" : "editor.apply.hint"));
        boolean canExecute = online && state.python() && !executing;
        open.setEnabled(canExecute && state.play() == Play.Idle);
        send.setEnabled(canExecute);
        run.setEnabled(canExecute);
        scan.setEnabled(index != null && (scanJob == null || scanJob.isDone()));
    }

    private void applyPreset() {
        report(bridge.apply(presets.selected(), state));
    }

    private void switchMap() {
        String path = mapValue();
        String code;
        try { code = EditorCommands.openMap(path); }
        catch (IllegalArgumentException invalid) { report(new Reply(false, msg("editor.map.hint"))); return; }
        State expected = state;
        if (Messages.showYesNoDialog(project, msg("editor.map.confirm", path, expected.projectName()), msg("editor.map"),
                Messages.getQuestionIcon()) == Messages.YES && bridge.state().play() == Play.Idle) {
            execute(code, expected);
        }
    }

    private void sendCommand() {
        if (command.getText().isBlank()) { command.requestFocusInWindow(); return; }
        execute(EditorCommands.console(command.getText(), target.getSelectedIndex() == 1), state);
    }

    private void runPython() {
        if (code.getText().isBlank()) { code.requestFocusInWindow(); return; }
        execute(code.getText(), state);
    }

    private void execute(String script, State expected) {
        if (executing || disposed) return;
        executing = true;
        render(state);
        output.setForeground(Controls.MUTED);
        output.setText(msg("editor.executing", expected.projectName()));
        bridge.execute(script, expected, reply -> {
            executing = false;
            render(bridge.state());
            report(state.sameEditor(expected) ? reply : new Reply(false, msg("editor.disconnected")));
        });
    }

    private void report(Reply reply) {
        if (disposed) return;
        output.setForeground(reply.ok() ? UIManager.getColor("TextArea.foreground") : Controls.ERROR);
        output.setText(reply.text());
        output.setCaretPosition(0);
    }

    private void save() {
        if (code.getText().isBlank()) return;
        var name = Messages.showInputDialog(project, msg("editor.script.name"), msg("editor.save"), null);
        if (name == null || name.isBlank()) return;
        name = name.strip();
        if (scripts.containsKey(name) && Messages.showYesNoDialog(project, msg("editor.overwrite", name),
                msg("editor.save"), Messages.getQuestionIcon()) != Messages.YES) return;
        scripts.put(name, code.getText());
        persist();
        report(new Reply(true, msg("editor.saved", name)));
    }

    private void persist() {
        storage.setList(SCRIPTS, scripts.entrySet().stream().map(e -> e.getKey() + "\n" + e.getValue()).toList());
    }

    private void showLibrary(JButton button) {
        var menu = new JPopupMenu();
        if (scripts.isEmpty()) menu.add(msg("editor.empty")).setEnabled(false);
        scripts.forEach((name, script) -> {
            var group = new JMenu(name);
            group.add(msg("editor.use")).addActionListener(e -> code.setText(script));
            group.add(msg("editor.remove")).addActionListener(e -> {
                if (Messages.showYesNoDialog(project, msg("editor.delete", name), msg("editor.library"),
                        Messages.getQuestionIcon()) == Messages.YES) {
                    scripts.remove(name);
                    persist();
                }
            });
            menu.add(group);
        });
        menu.show(button, 0, button.getHeight());
    }

    private void load() {
        var descriptor = new FileChooserDescriptor(true, false, false, false, false, false)
                .withTitle(msg("editor.import")).withFileFilter(file -> "py".equalsIgnoreCase(file.getExtension()));
        FileChooser.chooseFile(descriptor, project, null, file -> {
            String previous = code.getText();
            AppExecutorUtil.getAppExecutorService().execute(() -> {
                try {
                    String source = Files.readString(file.toNioPath());
                    SwingUtilities.invokeLater(() -> {
                        if (!disposed && previous.equals(code.getText())) code.setText(source.replaceFirst("^\\uFEFF", ""));
                    });
                } catch (Exception error) {
                    SwingUtilities.invokeLater(() -> report(new Reply(false, msg("editor.failure", error.getMessage()))));
                }
            });
        });
    }

    void dispose() {
        disposed = true;
        clock.stop();
        if (scanJob != null) scanJob.cancel(true);
        bridge.dispose();
    }
}
