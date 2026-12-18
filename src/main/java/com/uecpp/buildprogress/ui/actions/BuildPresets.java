package com.uecpp.buildprogress.ui.actions;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.actionSystem.ex.ComboBoxAction;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;

/** A preset names a real solution configuration, so Rider remains responsible for the build. */
public final class BuildPresets extends ComboBoxAction implements DumbAware {
    private static final String KEY = "com.uecpp.toolkit.build.preset";
    private final Project project;
    private final PropertiesComponent storage;

    private record Preset(String id, String name, String config, String platform) {
        String description() {
            if (config.isEmpty()) return name;
            String target = config.matches("Development|DebugGame|Shipping|Debug|Test") ? config + " Game" : config;
            return name + "   ·   " + target + " | " + platform;
        }
        String encode() { return String.join("|", id, name, config, platform); }
    }

    BuildPresets(Project project) {
        this.project = project;
        storage = PropertiesComponent.getInstance(project);
        setSmallVariant(true);
    }

    private List<Preset> custom() {
        var result = new ArrayList<Preset>();
        var saved = storage.getList(KEY + ".list");
        if (saved != null) for (String line : saved) {
            String[] parts = line.split("\\|", -1);
            if (parts.length == 4) result.add(new Preset(parts[0], parts[1], parts[2], parts[3]));
        }
        return result;
    }

    private List<Preset> presets() {
        var items = new ArrayList<>(List.of(
                new Preset("dev", msg("preset.dev"), "Development Editor", "Win64"),
                new Preset("debug", msg("preset.debug"), "DebugGame Editor", "Win64"),
                new Preset("game", msg("preset.game"), "Development", "Win64"),
                new Preset("shipping", "Shipping", "Shipping", "Win64"),
                new Preset("native", msg("preset.native"), "", "")));
        items.addAll(custom());
        return items;
    }

    private Preset selected() {
        String id = storage.getValue(KEY, "dev");
        var items = presets();
        return items.stream().filter(p -> p.id.equals(id)).findFirst().orElse(items.getFirst());
    }

    @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
    @Override public void update(@NotNull AnActionEvent e) {
        var item = selected();
        e.getPresentation().setText(item.name, false);
        e.getPresentation().setDescription(item.description());
    }

    private void choose(Preset item) {
        storage.setValue(KEY, item.id);
        if (!item.config.isEmpty()) activate(item);
    }

    /** Use Rider's live configuration objects, never synthesize IDs or edit the solution on disk. */
    private record Option(Object manager, Object value, String config, String platform) {}

    private List<Option> options() {
        try {
            Class<?> type = Class.forName("com.jetbrains.rider.projectView.SolutionConfigurationManager");
            Object companion = type.getField("Companion").get(null);
            Object manager = companion.getClass().getMethod("getInstance", Project.class).invoke(companion, project);
            var values = (List<?>) type.getMethod("getSolutionConfigurationsAndPlatforms").invoke(manager);
            var items = new ArrayList<Option>();
            for (Object value : values) {
                var c = value.getClass();
                items.add(new Option(manager, value, (String)c.getMethod("getConfiguration").invoke(value),
                        (String)c.getMethod("getPlatform").invoke(value)));
            }
            return items;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return List.of();
        }
    }

    private boolean activate(Preset item) {
        if (item.config.isEmpty()) return true;
        for (Option option : options()) {
            if (!option.platform.equalsIgnoreCase(item.platform)
                    || !(option.config.equalsIgnoreCase(item.config) || option.config.equalsIgnoreCase(item.config + " Game"))) continue;
            try {
                var type = option.manager.getClass();
                var active = type.getMethod("getActiveConfigurationAndPlatform");
                if (!option.value.equals(active.invoke(option.manager))) {
                    type.getMethod("setActiveConfigurationAndPlatform", option.value.getClass()).invoke(option.manager, option.value);
                }
                return option.value.equals(active.invoke(option.manager));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
                return false;
            }
        }
        return false;
    }

    boolean prepareBuild() {
        Preset item = selected();
        if (activate(item)) return true;
        return Messages.showOkCancelDialog(project, msg("preset.unavailable", item.description()),
                msg("preset.title"), msg("preset.once"), msg("preset.cancel"), Messages.getWarningIcon()) == Messages.OK;
    }

    private static AnAction command(String label, Runnable run) {
        return new DumbAwareAction(label) {
            @Override public void actionPerformed(@NotNull AnActionEvent e) { run.run(); }
        };
    }

    @Override public @NotNull DefaultActionGroup createPopupActionGroup(@NotNull JComponent button, @NotNull DataContext context) {
        var group = new DefaultActionGroup();
        var current = selected();
        for (var item : presets()) group.add(command((current.id.equals(item.id) ? "✓  " : "    ") + item.description(), () -> choose(item)));
        group.addSeparator();
        group.add(command(msg("preset.add"), () -> edit(current, true)));
        if (custom().contains(current)) {
            group.add(command(msg("preset.edit"), () -> edit(current, false)));
            group.add(command(msg("preset.remove"), () -> {
                var items = custom();
                items.remove(current);
                storage.setList(KEY + ".list", items.stream().map(Preset::encode).toList());
                storage.unsetValue(KEY);
            }));
        }
        return group;
    }

    private void edit(Preset source, boolean create) {
        var name = new JTextField(create ? "" : source.name, 25);
        var options = options();
        var config = new JComboBox<>(options.stream().map(Option::config).distinct().toArray(String[]::new));
        var platform = new JComboBox<>(options.stream().map(Option::platform).distinct().toArray(String[]::new));
        config.setEditable(true);
        platform.setEditable(true);
        config.setSelectedItem(source.config.isEmpty() ? "Development Editor" : source.config);
        platform.setSelectedItem(source.platform.isEmpty() ? "Win64" : source.platform);
        String id = create ? java.util.UUID.randomUUID().toString() : source.id;
        var dialog = new DialogWrapper(project) {
            { setTitle(msg("preset.title")); init(); }
            @Override protected JComponent createCenterPanel() {
                return FormBuilder.createFormBuilder().addLabeledComponent(msg("preset.name"), name)
                        .addLabeledComponent(msg("preset.config"), config)
                        .addLabeledComponent(msg("preset.platform"), platform)
                        .addComponent(new JLabel(msg("preset.hint"))).getPanel();
            }
            Preset value() {
                return new Preset(id, name.getText().strip(),
                        config.getEditor().getItem().toString().strip(), platform.getEditor().getItem().toString().strip());
            }
            @Override protected ValidationInfo doValidate() {
                var p = value();
                for (String s : List.of(p.name, p.config, p.platform))
                    if (s.isBlank() || s.contains("|")) return new ValidationInfo(msg("preset.invalid"));
                if (presets().stream().anyMatch(i -> !i.id.equals(p.id) && i.name.equalsIgnoreCase(p.name)))
                    return new ValidationInfo(msg("preset.duplicate"), name);
                return null;
            }
        };
        if (!dialog.showAndGet()) return;
        var item = dialog.value();
        var items = custom();
        if (!create) items.remove(source);
        items.add(item);
        storage.setList(KEY + ".list", items.stream().map(Preset::encode).toList());
        choose(item);
    }
}
