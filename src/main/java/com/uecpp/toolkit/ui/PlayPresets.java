package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.uecpp.toolkit.model.EditorCommands.Network;
import com.uecpp.toolkit.model.EditorCommands.Preset;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/** Editing a preset only changes the project library. Applying it to UE is a separate explicit action. */
final class PlayPresets extends JPanel {
    private static final String KEY = "com.uecpp.toolkit.pie";
    private final List<Preset> defaults = List.of(
            new Preset(msg("editor.single"), Network.Standalone, 1, false, true, false, true),
            new Preset(msg("editor.listen"), Network.ListenServer, 2, false, true, true, true),
            new Preset(msg("editor.dedicated"), Network.Client, 2, true, true, true, true));
    private final List<Preset> custom = new ArrayList<>();
    private final JComboBox<Preset> choices = new JComboBox<>();
    private final JLabel summary = Controls.muted("");
    private final JLabel details = Controls.muted("");
    private final Project project;
    private final PropertiesComponent storage;
    private final JButton edit = Controls.button(msg("editor.edit"), () -> edit(false));
    private final JButton remove = Controls.button(msg("editor.remove"), this::removePreset);

    PlayPresets(Project project) {
        super(new BorderLayout(0, JBUI.scale(5)));
        this.project = project;
        storage = PropertiesComponent.getInstance(project);
        var saved = storage.getList(KEY);
        if (saved != null) for (String value : saved) {
            try { custom.add(Preset.decode(value)); }
            catch (IllegalArgumentException invalid) { /* Skip damaged entries without losing the other presets. */ }
        }
        defaults.forEach(choices::addItem);
        custom.forEach(choices::addItem);
        choices.setPrototypeDisplayValue(defaults.getLast());
        int index = storage.getInt(KEY + ".selected", 0);
        if (index >= 0 && index < choices.getItemCount()) choices.setSelectedIndex(index);
        choices.addActionListener(e -> refresh());
        add(choices, BorderLayout.NORTH);
        var info = new JPanel(new GridLayout(2, 1, 0, JBUI.scale(4)));
        info.add(summary);
        info.add(details);
        add(info, BorderLayout.CENTER);
        add(Controls.row(Controls.button(msg("editor.new"), () -> edit(true)), edit, remove), BorderLayout.SOUTH);
        refresh();
    }

    Preset selected() { return (Preset)choices.getSelectedItem(); }

    private void refresh() {
        var p = selected();
        if (p == null) return;
        storage.setValue(KEY + ".selected", choices.getSelectedIndex(), 0);
        summary.setText(p.network() + "   ·   " + msg("editor.players", p.players())
                + (p.dedicated() ? "   ·   " + msg("editor.server") : ""));
        details.setText(String.join("   ·   ", msg(p.newWindow() ? "editor.window" : "editor.viewport"),
                msg(p.oneProcess() ? "editor.same" : "editor.multi"),
                p.playerStart() ? "Player Start" : msg("editor.camera")));
        edit.setEnabled(custom.contains(p));
        remove.setEnabled(custom.contains(p));
    }

    private void save() { storage.setList(KEY, custom.stream().map(Preset::encode).toList()); }

    private void removePreset() {
        var old = selected();
        if (!custom.remove(old)) return;
        choices.removeItem(old);
        save();
        refresh();
    }

    private void edit(boolean create) {
        Preset old = selected();
        var name = new JTextField(create ? "" : old.name(), 24);
        var mode = new JComboBox<>(Network.values());
        mode.setSelectedItem(old.network());
        var count = new JSpinner(new SpinnerNumberModel(old.players(), 1, 4, 1));
        var dedicated = new JCheckBox(msg("editor.server"), old.dedicated());
        var oneProcess = new JCheckBox(msg("editor.same"), old.oneProcess());
        var newWindow = new JCheckBox(msg("editor.window"), old.newWindow());
        var start = new JCheckBox(msg("editor.startpoint"), old.playerStart());
        var dialog = new DialogWrapper(project) {
            { setTitle(msg("editor.presets")); init(); }
            @Override protected JComponent createCenterPanel() {
                return FormBuilder.createFormBuilder().addLabeledComponent(msg("preset.name"), name)
                        .addLabeledComponent(msg("editor.network"), mode)
                        .addLabeledComponent(msg("editor.count"), count).addComponent(dedicated)
                        .addComponent(oneProcess).addComponent(newWindow).addComponent(start).getPanel();
            }
            @Override protected ValidationInfo doValidate() {
                String input = name.getText().strip();
                if (input.isEmpty() || input.contains("|")) return new ValidationInfo(msg("preset.invalid"), name);
                for (int i = 0; i < choices.getItemCount(); i++) {
                    var item = choices.getItemAt(i);
                    if ((create || !item.equals(old)) && input.equalsIgnoreCase(item.name()))
                        return new ValidationInfo(msg("preset.duplicate"), name);
                }
                return null;
            }
        };
        if (!dialog.showAndGet()) return;
        var next = new Preset(name.getText(), (Network)mode.getSelectedItem(), (int)count.getValue(),
                dedicated.isSelected(), oneProcess.isSelected(), newWindow.isSelected(), start.isSelected());
        if (!create) {
            custom.remove(old);
            choices.removeItem(old);
        }
        custom.add(next);
        choices.addItem(next);
        choices.setSelectedItem(next);
        save();
        refresh();
    }
}
