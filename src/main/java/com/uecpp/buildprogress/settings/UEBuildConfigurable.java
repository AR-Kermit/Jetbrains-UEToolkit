package com.uecpp.buildprogress.settings;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.project.Project;
import com.uecpp.toolkit.ui.ToolkitPanel.Page;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.uecpp.buildprogress.UEBuildProgressService;
import com.uecpp.buildprogress.UEBuildProgressService.View;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.nio.file.Path;

/** Application preferences and project-specific ignore rules. Widgets are only created when the configurable is opened. */
public final class UEBuildConfigurable implements Configurable {
    private final Project project;
    private IgnoreListEditor ignoreList;

    public UEBuildConfigurable(Project project) { this.project = project; }

    private UEBuildProgressService service() { return UEBuildProgressService.getInstance(project); }

    private JBCheckBox autoOpen, failures, eta;
    private JComboBox<Page> startPage;
    private JComboBox<String> page, notifications;

    @Override
    public @NotNull String getDisplayName() { return msg("toolkit.name"); }

    @Override
    public JComponent createComponent() {
        ignoreList = new IgnoreListEditor(project);
        startPage = new JComboBox<>(Page.values());
        autoOpen = new JBCheckBox(msg("settings.auto.open"));
        failures = new JBCheckBox(msg("settings.failure"));
        eta = new JBCheckBox(msg("settings.eta"));
        page = new JComboBox<>(new String[]{msg("tab.actions"), msg("tab.problems"), msg("tab.log")});
        notifications = new JComboBox<>(new String[]{msg("settings.notify.all"), msg("settings.notify.failures"), msg("settings.notify.never")});
        Path source = UEBuildProgressService.unrealBuildToolLogPath();
        JBLabel location = new JBLabel(source == null ? msg("settings.missing.path")
                : "%LOCALAPPDATA%\\UnrealBuildTool\\Log.json");
        if (source != null) location.setToolTipText(source.toString());
        JPanel form = FormBuilder.createFormBuilder()
                .addComponent(new TitledSeparator(msg("toolkit.name")))
                .addLabeledComponent(msg("settings.start"), startPage)
                .addComponent(new JBLabel(msg("settings.project.hint")))
                .addComponent(new TitledSeparator(msg("page.build")), 16)
                .addComponent(autoOpen)
                .addLabeledComponent(msg("settings.tab"), page)
                .addComponent(failures)
                .addComponent(eta)
                .addComponent(new TitledSeparator(msg("settings.notifications")), 16)
                .addLabeledComponent(msg("settings.send"), notifications)
                .addComponent(new TitledSeparator(msg("settings.log")), 16)
                .addComponent(location)
                .addComponent(new JBLabel(msg("settings.history")))
                .addComponent(new TitledSeparator(msg("ignore.title")), 16)
                .addComponent(new JBLabel(msg("ignore.hint")))
                .addComponentFillVertically(ignoreList, 4)
                .getPanel();
        reset();
        return form;
    }

    private static int notificationIndex(UEBuildSettings.State state) {
        return !state.notifyOnFinish ? 2 : state.failuresOnly ? 1 : 0;
    }

    @Override
    public boolean isModified() {
        if (page == null) return false;
        UEBuildSettings.State state = UEBuildSettings.getInstance().getState();
        return !state.startPage.equals(((Page) startPage.getSelectedItem()).name()) || state.autoOpen != autoOpen.isSelected() || state.showEta != eta.isSelected()
                || state.showProblemsOnFailure != failures.isSelected()
                || state.defaultView.ordinal() != page.getSelectedIndex()
                || ignoreList.isModified(service().ignoreRules())
                || notificationIndex(state) != notifications.getSelectedIndex();
    }

    @Override
    public void apply() throws ConfigurationException {
        var rules = ignoreList.validated();
        UEBuildSettings settings = UEBuildSettings.getInstance();
        UEBuildSettings.State next = new UEBuildSettings.State();
        next.startPage = ((Page) startPage.getSelectedItem()).name();
        next.autoOpen = autoOpen.isSelected();
        next.showProblemsOnFailure = failures.isSelected();
        next.showEta = eta.isSelected();
        next.defaultView = View.values()[page.getSelectedIndex()];
        next.notifyOnFinish = notifications.getSelectedIndex() != 2;
        next.failuresOnly = notifications.getSelectedIndex() == 1;
        service().setIgnoreRules(rules);
        settings.loadState(next);
    }

    @Override
    public void reset() {
        if (page == null) return;
        UEBuildSettings.State state = UEBuildSettings.getInstance().getState();
        startPage.setSelectedItem(UEBuildSettings.getInstance().startPage());
        autoOpen.setSelected(state.autoOpen);
        failures.setSelected(state.showProblemsOnFailure);
        eta.setSelected(state.showEta);
        page.setSelectedIndex(state.defaultView.ordinal());
        notifications.setSelectedIndex(notificationIndex(state));
        ignoreList.reset(service().ignoreRules(), service().snapshot().diagnostics);
    }

    @Override
    public void disposeUIResources() {
        autoOpen = failures = eta = null;
        startPage = null;
        ignoreList = null;
        page = notifications = null;
    }
}
