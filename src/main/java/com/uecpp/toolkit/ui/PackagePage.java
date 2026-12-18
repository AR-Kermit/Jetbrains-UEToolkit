package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import com.uecpp.buildprogress.RiderBuildState;
import com.uecpp.buildprogress.ui.LogView;
import com.uecpp.toolkit.model.CookProgress;
import com.uecpp.toolkit.model.PackagePlan;
import com.uecpp.toolkit.model.PackagePlan.Mode;
import com.uecpp.toolkit.model.PackageRun;
import com.uecpp.toolkit.model.UnrealProject;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class PackagePage extends JPanel {
    private final Project project;
    private final Consumer<Boolean> busy;
    private final PropertiesComponent storage;
    private final JComboBox<String> mode = new JComboBox<>(new String[]{msg("pack.full"), msg("pack.cook"), msg("pack.only")});
    private final JComboBox<String> platform = new JComboBox<>(new String[]{"Win64", "Linux", "Android", "IOS", "Mac"});
    private final JComboBox<String> config = new JComboBox<>(new String[]{"Development", "DebugGame", "Shipping", "Test", "Debug"});
    private final JBTextField engine = new JBTextField(), output = new JBTextField(), maps = new JBTextField();
    private final JCheckBox build = new JCheckBox(msg("pack.build"), true);
    private final JCheckBox iterate = new JCheckBox(msg("pack.iterate"));
    private final JCheckBox all = new JCheckBox(msg("pack.all"));
    private final JCheckBox pak = new JCheckBox("Pak", true), io = new JCheckBox("IoStore", true);
    private final JCheckBox compressed = new JCheckBox(msg("pack.compress"), true);
    private final JCheckBox prereqs = new JCheckBox(msg("pack.prereqs"));
    private final JLabel title = new JLabel(), status = Controls.muted(msg("pack.ready"));
    private final JButton start = Controls.button(msg("pack.run"), () -> launch(false));
    private final JButton preview = Controls.button(msg("pack.preview"), () -> launch(true));
    private final JButton stop = Controls.button(msg("pack.stop"), this::cancel);
    private final JButton findEngine = Controls.button("…", () -> choose(engine));
    private final JButton findOutput = Controls.button("…", () -> choose(output));
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JLabel stage = new JLabel(msg("pack.ready"));
    private final LogView log;
    private final Timer timer = new Timer(250, e -> refresh());
    private UnrealProject index;
    private PackageRun run;
    private long revision;
    private boolean running;
    private int generation;

    PackagePage(Project project, Consumer<Boolean> busy) {
        super(new BorderLayout());
        this.project = project;
        this.busy = busy;
        storage = PropertiesComponent.getInstance(project);
        log = new LogView(project, "package.log", () -> index == null ? null : index.root(),
                () -> run == null ? null : run.plan.root());
        var state = new FilterState(project, "package");
        state.bind("mode", mode);
        state.bind("platform", platform);
        state.bind("config", config);
        state.bind("build", build);
        state.bind("iterate", iterate);
        state.bind("all", all);
        state.bind("pak", pak);
        state.bind("io", io);
        state.bind("compressed", compressed);
        state.bind("prereqs", prereqs);
        engine.setColumns(20);
        output.setColumns(20);
        maps.setColumns(20);
        engine.getEmptyText().setText(msg("pack.engine.hint"));
        maps.getEmptyText().setText(msg("pack.maps.hint"));
        mode.addActionListener(e -> enableOptions());
        all.addActionListener(e -> enableOptions());
        pak.addActionListener(e -> enableOptions());
        findEngine.setToolTipText(msg("pack.engine"));
        findOutput.setToolTipText(msg("pack.output"));
        engine.getDocument().addDocumentListener(remember(engine, "engine"));
        output.getDocument().addDocumentListener(remember(output, "output"));
        maps.getDocument().addDocumentListener(remember(maps, "maps"));

        var top = new JPanel(new BorderLayout());
        top.add(Controls.heading(title, status, preview, start, stop, Controls.button(msg("pack.folder"), this::folder)), BorderLayout.NORTH);
        var options = new JPanel(new GridBagLayout());
        options.setBorder(JBUI.Borders.empty(0, 10, 5, 10));
        var c = new GridBagConstraints();
        c.insets = JBUI.insets(2, 4);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;
        field(options, c, 0, 0, msg("pack.engine"), engine, findEngine);
        field(options, c, 3, 0, msg("pack.output"), output, findOutput);
        field(options, c, 0, 1, msg("pack.maps"), maps, null);
        c.gridx = 3;
        c.gridwidth = 3;
        c.weightx = 0;
        options.add(Controls.row(mode, platform, config), c);
        c.gridx = 0;
        c.gridy = 2;
        c.gridwidth = 6;
        options.add(Controls.row(build, iterate, all, pak, io, compressed, prereqs), c);
        var scroll = new com.intellij.ui.components.JBScrollPane(options, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
                JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.setBorder(JBUI.Borders.empty());
        scroll.setPreferredSize(new Dimension(JBUI.scale(400), options.getPreferredSize().height + JBUI.scale(12)));
        top.add(scroll, BorderLayout.CENTER);
        var progressRow = new JPanel(new BorderLayout(JBUI.scale(12), 0));
        progressRow.setBorder(JBUI.Borders.empty(0, 14, 4, 14));
        progressRow.add(stage, BorderLayout.WEST);
        progress.setPreferredSize(JBUI.size(120, 7));
        progressRow.add(progress, BorderLayout.CENTER);
        top.add(progressRow, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
        add(log, BorderLayout.CENTER);
        enableOptions();
    }

    private static void field(JPanel panel, GridBagConstraints c, int x, int y, String label, JComponent input, JButton browse) {
        c.gridy = y;
        c.gridx = x;
        c.gridwidth = 1;
        c.weightx = 0;
        panel.add(new JLabel(label), c);
        c.gridx++;
        c.weightx = 1;
        c.gridwidth = browse == null ? 2 : 1;
        input.setMinimumSize(JBUI.size(195, 28));
        if (browse != null) browse.setPreferredSize(JBUI.size(34, 28));
        panel.add(input, c);
        if (browse != null) {
            c.gridx++;
            c.weightx = 0;
            panel.add(browse, c);
        }
    }

    private String key(String name) { return "com.uecpp.toolkit.package." + index.descriptor() + "." + name; }

    private com.intellij.ui.DocumentAdapter remember(JTextField field, String name) {
        return new com.intellij.ui.DocumentAdapter() {
            @Override protected void textChanged(javax.swing.event.DocumentEvent e) {
                if (index != null) storage.setValue(key(name), field.getText(), "");
                if (field != maps) field.setToolTipText(field.getText());
            }
        };
    }

    void showProject(UnrealProject next) {
        if (index != null && next.descriptor().equals(index.descriptor())) return;
        index = next;
        title.setText(msg("page.package") + "    ·    " + index.name());
        output.setText(storage.getValue(key("output"), index.root().resolve("Saved/Packages").toString()));
        maps.setText(storage.getValue(key("maps"), ""));
        engine.setText(storage.getValue(key("engine"), ""));
        int id = ++generation;
        if (engine.getText().isBlank()) AppExecutorUtil.getAppExecutorService().execute(() -> {
            var detected = PackagePlan.detectEngine(next.descriptor());
            if (detected != null) SwingUtilities.invokeLater(() -> {
                if (id == generation && engine.getText().isBlank()) engine.setText(detected.toString());
            });
        });
        run = null;
        log.update(List.of());
        status.setText(msg("pack.target", next.descriptor()));
        status.setToolTipText(next.descriptor().toString());
        progress.setValue(0);
        stage.setText(msg("pack.ready"));
    }

    private void enableOptions() {
        boolean cook = mode.getSelectedIndex() != Mode.PACKAGE.ordinal();
        boolean archive = mode.getSelectedIndex() != Mode.COOK.ordinal();
        for (var field : List.of(engine, findEngine, build, mode, config, platform, start, preview)) field.setEnabled(!running);
        for (var field : List.of(pak, output, findOutput, prereqs)) field.setEnabled(!running && archive);
        io.setEnabled(!running && archive && pak.isSelected());
        compressed.setEnabled(!running && archive && pak.isSelected());
        iterate.setEnabled(!running && cook);
        all.setEnabled(!running && cook);
        maps.setEnabled(!running && cook && !all.isSelected());
        stop.setEnabled(running);
    }

    private void choose(JTextField field) {
        var descriptor = FileChooserDescriptorFactory.createSingleFolderDescriptor();
        FileChooser.chooseFile(descriptor, project, null, file -> field.setText(file.toNioPath().toString()));
    }

    private void folder() {
        try {
            var path = mode.getSelectedIndex() == Mode.COOK.ordinal() ? index.root().resolve("Saved/Cooked")
                    : Path.of(output.getText().strip());
            if (path.isAbsolute()) Controls.folder(project, path);
            else error(msg("pack.paths"));
        } catch (IllegalArgumentException e) { error(msg("pack.paths")); }
    }

    private void error(String text) { Messages.showErrorDialog(project, text, msg("page.package")); }

    private void launch(boolean previewOnly) {
        if (running || index == null) return;
        PackagePlan plan;
        try {
            Path root = Path.of(engine.getText().strip()).normalize();
            if (root.endsWith("Engine")) root = root.getParent();
            Mode task = Mode.values()[mode.getSelectedIndex()];
            Path archive = task == Mode.COOK ? index.root().resolve("Saved/Cooked") : Path.of(output.getText().strip()).normalize();
            if (root == null || !root.isAbsolute() || !archive.isAbsolute() || archive.getParent() == null) {
                error(msg("pack.paths"));
                return;
            }
            plan = new PackagePlan(index.descriptor(), root, archive, platform.getSelectedItem().toString(),
                    config.getSelectedItem().toString(), task, maps.getText(), build.isSelected(), iterate.isSelected(),
                    all.isSelected(), pak.isSelected(), io.isSelected(), compressed.isSelected(), prereqs.isSelected());
        } catch (IllegalArgumentException e) { error(msg("pack.paths")); return; }
        if (previewOnly) {
            var text = new JTextArea(plan.tool() + "\n\n" + String.join("\n", plan.arguments()), 17, 58);
            text.setEditable(false);
            text.setCaretPosition(0);
            JOptionPane.showMessageDialog(this, new JScrollPane(text), msg("pack.preview"), JOptionPane.PLAIN_MESSAGE);
            return;
        }
        if (Boolean.TRUE.equals(RiderBuildState.isBuilding(project))) { error(msg("pack.busy")); return; }
        run = new PackageRun(plan);
        revision = -1;
        running = true;
        busy.accept(true);
        enableOptions();
        refresh();
        timer.start();
        AppExecutorUtil.getAppExecutorService().execute(run);
    }

    private void refresh() {
        var result = run.result();
        long latest = run.revision();
        if (revision != latest) {
            revision = latest;
            log.update(run.output.entries());
        }
        var state = run.progress.snapshot();
        boolean cooking = state.stage() == CookProgress.Stage.COOK && state.total() > 0;
        boolean success = result != null && result == 0 && !run.cancelled();
        progress.setIndeterminate(result == null && !cooking);
        progress.setValue(success ? 100 : cooking ? (int)Math.min(100, state.cooked() * 100L / state.total()) : 0);
        String label = msg("pack.stage." + state.stage().name().toLowerCase(Locale.ROOT));
        if (cooking) label += "   " + state.cooked() + " / " + state.total() + "   ·   " + progress.getValue() + "%";
        if (result != null) {
            timer.stop();
            running = false;
            busy.accept(false);
            enableOptions();
            label = run.cancelled() ? msg("build.cancelled") : success ? msg("pack.success") : msg("pack.failed", result);
        }
        stage.setText(label);
        status.setText(String.join("    ·    ", msg("pack.cooked", state.cooked()), msg("count.errors", state.errors()),
                msg("count.warnings", state.warnings())));
    }

    private void cancel() {
        stop.setEnabled(false);
        if (running) run.cancel();
    }

    void dispose() {
        generation++;
        timer.stop();
        cancel();
    }
}
