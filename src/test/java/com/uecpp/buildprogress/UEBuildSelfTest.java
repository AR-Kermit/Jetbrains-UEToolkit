package com.uecpp.buildprogress;

import com.intellij.ide.AppLifecycleListener;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.IdeFrame;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.ui.components.BrowserLink;
import com.intellij.util.ui.UIUtil;
import com.uecpp.buildprogress.settings.UEBuildSettings;
import com.uecpp.buildprogress.ui.ProblemsView;
import com.uecpp.buildprogress.core.BuildSnapshot;
import com.uecpp.buildprogress.core.LogEntry;
import com.uecpp.buildprogress.core.LogEntry.Level;
import com.uecpp.toolkit.ui.MultiSelectFilter;
import com.uecpp.toolkit.ui.LogStyle;
import com.uecpp.buildprogress.ui.UEBuildPanel;
import com.uecpp.toolkit.ProjectSelection;
import com.uecpp.toolkit.ToolkitBundle;
import com.uecpp.toolkit.ui.SupportDialog;
import com.uecpp.toolkit.ui.ToolkitPanel;
import com.uecpp.toolkit.ui.ToolkitPanel.Page;
import com.uecpp.buildprogress.ui.actions.UEBuildDelegateAction;
import com.uecpp.buildprogress.ui.actions.UEBuildHeaderActions;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.Timer;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

/**
 * Diagnostic self test, inert unless the JVM property {@code uebuildprogress.selftest} is {@code true}.
 * It replays a synthetic Unreal Build Tool log through the real service and paints the real panel, so a
 * broken UI, service or parser wiring shows up in the IDE log of an automated smoke run instead of in
 * the user's build window.
 */
public final class UEBuildSelfTest implements AppLifecycleListener {
    private static final Logger LOG = Logger.getInstance("com.uecpp.buildprogress.selftest");
    private static final String GROUP_ID = "UEBuildProgress.ToolBar";
    private static final String ENABLED = "uebuildprogress.selftest";
    private static final String LOG_FILE = "uebuildprogress.selftest.log";
    private static final String IMAGE_FILE = "uebuildprogress.selftest.image";
    private static final String WINDOW_FILE = "uebuildprogress.selftest.window";
    private static final String FILTER_FILE = "uebuildprogress.selftest.filters";
    /** Attempts (one second apart) to wait for a project whose frame has the tool window registered. */
    private static final int PROJECT_ATTEMPTS = 40;

    /** The buttons the tool window header must show, in order. */
    private static final String[] HEADER_ACTIONS = {
            "BuildWholeSolutionAction",
            "RebuildSolutionAction",
            "CancelBuildAction",
            "UEBuildProgress.Support",
            "UEBuildProgress.Settings",
    };

    @Override
    public void appStarted() {
        if (!Boolean.parseBoolean(System.getProperty(ENABLED, "false"))) {
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> run(0));
    }

    private void run(int attempt) {
        Project project = toolWindowProject();
        if (project == null && attempt < PROJECT_ATTEMPTS) {
            // A window-less run (welcome screen) has no registered tool windows; a real project frame does.
            Timer timer = new Timer(1000, event -> run(attempt + 1));
            timer.setRepeats(false);
            timer.start();
            return;
        }
        if (project == null) {
            LOG.info("selftest: no project with a registered tool window after " + PROJECT_ATTEMPTS
                     + "s, verifying the header wiring through the content only");
            project = ProjectManager.getInstance().getDefaultProject();
        }
        verify(project);
    }

    private void verify(Project project) {
        try {
            UEBuildProgressService service = UEBuildProgressService.getInstance(project);
            var descriptor = java.nio.file.Path.of(System.getProperty("uebuildprogress.selftest.descriptor"));
            expect("temporary solution directory trusted in test profile",
                    com.intellij.ide.impl.TrustedPathsSettings.getInstance().isProjectPathTrusted(descriptor.getParent()));
            expect("sandbox parent is not trusted", !com.intellij.ide.impl.TrustedPathsSettings.getInstance()
                    .isProjectPathTrusted(descriptor.getParent().getParent()));
            ProjectSelection.remember(project, descriptor);
            var json = Files.writeString(descriptor.resolveSibling("Log.json"), "{}");
            expect("JSON log fallback", UEBuildProgressService.readableLog(json).equals(json));
            var plain = Files.writeString(descriptor.resolveSibling("Log.txt"), "Example build");
            expect("text log preferred", UEBuildProgressService.readableLog(json).equals(plain));
            List<String> lines = readSample();

            service.consume(lines, System.currentTimeMillis());
            BuildSnapshot mid = service.snapshot();
            LOG.info("selftest replay: " + lines.size() + " lines -> " + mid.done + "/" + mid.total
                     + " actions, " + mid.compileCount + " compile, " + mid.linkCount + " link, "
                     + mid.errorCount + " errors, " + mid.warningCount + " warnings");

            expect("JSON replay", mid.done == 477 && mid.warningCount == 118);
            UEBuildUi.openToolWindow(project);
            ToolWindow window = toolWindow(project);
            if (window != null) {
                window.setAutoHide(false);
                window.show();
                window.activate(null, true);
            }
            if (window == null) {
                LOG.info("selftest: no tool window registered in project " + project.getName()
                         + " (windows: " + String.join(", ", ToolWindowManager.getInstance(project).getToolWindowIds())
                         + ")");
            }
            verifyHeader(project, window);

            // Indexing and solution loading can temporarily replace the content or take focus.
            com.intellij.openapi.project.DumbService.getInstance(project).runWhenSmart(() -> {
                window.activate(() -> await("visible tool window and Rider build host", () ->
                        window.isVisible() && window.getContentManager().getSelectedContent() != null
                                && window.getContentManager().getSelectedContent().getComponent() instanceof ToolkitPanel
                                && RiderBuildState.isBuilding(project) != null && presetsLoaded(project),
                        () -> settle(project, window)), true);
            });
        }
        catch (Throwable error) {
            LOG.error("SELFTEST FAILED", error);
        }
    }

    /** Poll on the EDT without blocking startup or guessing the duration of asynchronous work. */
    private static void await(String description, java.util.function.BooleanSupplier ready, Runnable next) {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(45);
        Timer timer = new Timer(250, event -> {
            Timer source = (Timer) event.getSource();
            try {
                if (!ready.getAsBoolean()) {
                    if (System.nanoTime() < deadline) return;
                    throw new IllegalStateException("Timed out waiting for " + description);
                }
                source.stop();
                next.run();
            } catch (Throwable error) {
                source.stop();
                LOG.error("SELFTEST FAILED", error);
            }
        });
        timer.start();
    }

    private void settle(Project project, ToolWindow window) {
        try {
            capture(window != null ? window.getComponent() : null, System.getProperty(WINDOW_FILE), "tool window");

            UEBuildProgressService service = UEBuildProgressService.getInstance(project);
            UEBuildPanel panel = new UEBuildPanel(service);
            capture(panel, System.getProperty(IMAGE_FILE), "panel");
            panel.dispose();
            verifyTitleActions(window);
            verifyPresets(project);
            com.uecpp.toolkit.EditorBridgeSelfTest.verify(project);
            LOG.info("selftest ok: editor bridge and control states");
            verifySupport(project);
            verifyFilters(project);
            var toolkit = (ToolkitPanel) window.getContentManager().getSelectedContent().getComponent();
            verifyIgnore(toolkit, service);
            verifySettingsAndLog(service);
            verifyColoredLog(project);
            verifyBuildState(project);

            BuildSnapshot done = service.snapshot();
            LOG.info("selftest finish: phase=" + done.phase + ", actions=" + done.done + "/" + done.total
                     + ", status=" + done.statusText);
            verifyTools(toolkit, service);
        }
        catch (Throwable error) {
            LOG.error("SELFTEST FAILED", error);
        }
    }

    private static void verifySupport(Project project) {
        SupportDialog dialog = new SupportDialog(project);
        try {
            var panel = dialog.getRootPane();
            var links = UIUtil.findComponentsOfType(panel, BrowserLink.class);
            expect("support links have icons, short labels and URL tooltips", links.stream().allMatch(link ->
                    link.getIcon() != null && !link.getText().isBlank() && !link.getText().contains("://")
                            && link.getUrl().equals(link.getToolTipText())));
            expect("project and sponsorship links", links.stream().map(BrowserLink::getUrl).toList().equals(List.of(
                    "https://github.com/AR-Kermit/Jetbrains-UEToolkit",
                    "https://plugins.jetbrains.com/plugin/37376-ue-toolkit",
                    "https://github.com/AR-Kermit/Jetbrains-UEToolkit/issues",
                    "https://github.com/AR-Kermit/Jetbrains-UEToolkit/discussions",
                    "https://liberapay.com/AR_Kermit/donate",
                    "https://ifdian.net/a/ar_kermit")));
            expect("both payment codes have captions", UIUtil.findComponentsOfType(panel, javax.swing.JLabel.class)
                    .stream().filter(label -> label.getIcon() != null && label.getIcon().getIconWidth() > 100)
                    .map(javax.swing.JLabel::getText).toList().equals(List.of(
                            ToolkitBundle.msg("support.alipay"), ToolkitBundle.msg("support.wechat"))));
            capture(panel, new File(System.getProperty(IMAGE_FILE)).getParent() + "/support.png",
                    "support", panel.getPreferredSize());
        } finally {
            dialog.doCancelAction();
        }
    }

    private static void click(Component component, int x, int y) {
        long now = System.currentTimeMillis();
        for (int id : new int[]{java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED,
                java.awt.event.MouseEvent.MOUSE_CLICKED}) {
            int modifiers = id == java.awt.event.MouseEvent.MOUSE_PRESSED ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK : 0;
            component.dispatchEvent(new java.awt.event.MouseEvent(component, id, now, modifiers, x, y, 1,
                    false, java.awt.event.MouseEvent.BUTTON1));
        }
    }

    private static boolean presetsLoaded(Project project) {
        try {
            var type = Class.forName("com.jetbrains.rider.projectView.SolutionConfigurationManager");
            Object companion = type.getField("Companion").get(null);
            Object manager = companion.getClass().getMethod("getInstance", Project.class).invoke(companion, project);
            return ((List<?>) type.getMethod("getSolutionConfigurationsAndPlatforms").invoke(manager)).size() >= 4;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void verifyPresets(Project project) throws Exception {
        var action = (com.uecpp.buildprogress.ui.actions.BuildPresets) UEBuildHeaderActions.list(project).get(1);
        var context = com.intellij.openapi.actionSystem.DataContext.EMPTY_CONTEXT;
        var choices = action.createPopupActionGroup(new JButton(), context).getChildActionsOrStubs();
        expect("default preset is development editor", choices[0].getTemplatePresentation().getText().startsWith("✓")
                && choices[0].getTemplatePresentation().getText().contains("Development Editor"));
        var type = Class.forName("com.jetbrains.rider.projectView.SolutionConfigurationManager");
        Object companion = type.getField("Companion").get(null);
        Object manager = companion.getClass().getMethod("getInstance", Project.class).invoke(companion, project);
        LOG.info("selftest solution configurations " + type.getMethod("getSolutionConfigurationsAndPlatforms").invoke(manager));
        for (int i : new int[]{1, 2, 3, 0}) {
            var event = com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(choices[i], null, "UE Toolkit", context);
            choices[i].actionPerformed(event);
            Object active = type.getMethod("getActiveConfigurationAndPlatform").invoke(manager);
            LOG.info("selftest active configuration " + active);
            String expected = List.of("Development Editor", "DebugGame Editor", "Development", "Shipping").get(i);
            expect("Rider configuration " + expected, active != null
                    && expected.equals(active.getClass().getMethod("getConfiguration").invoke(active)));
        }
    }

    private static javax.swing.JPopupMenu sidebarMenu(javax.swing.JList<?> rail, int row) {
        int y = row < 0 ? rail.getHeight() - 2 : rail.getCellBounds(row, row).y + 5;
        for (int id : new int[]{java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED}) {
            rail.dispatchEvent(new java.awt.event.MouseEvent(rail, id, System.currentTimeMillis(), 0, 8, y,
                    1, id == java.awt.event.MouseEvent.MOUSE_RELEASED, java.awt.event.MouseEvent.BUTTON3));
        }
        var menus = javax.swing.MenuSelectionManager.defaultManager();
        var popup = (javax.swing.JPopupMenu) menus.getSelectedPath()[0];
        menus.clearSelectedPath();
        return popup;
    }

    private static javax.swing.JCheckBoxMenuItem sidebarSwitch(javax.swing.JList<?> rail, Page page) {
        var menu = sidebarMenu(rail, -1);
        expect("blank area lists all tools", menu.getComponentCount() == Page.values().length);
        var entry = (javax.swing.JCheckBoxMenuItem) menu.getComponent(page.ordinal());
        expect("sidebar switch for " + page, entry.getText().equals(page.label));
        return entry;
    }

    private static void verifyTools(ToolkitPanel toolkit, UEBuildProgressService service) {
        String requested = System.getProperty("uebuildprogress.selftest.locale");
        LOG.info("selftest UI language: " + Page.BUILD.label + " / " + Page.RUNTIME.label + " / " + Page.CONFIG.label);
        if (requested != null) {
            boolean zh = requested.startsWith("zh");
            expect("requested sidebar language " + requested, Page.BUILD.label.equals(zh ? "构建进度" : "Build Progress")
                    && Page.RUNTIME.label.equals(zh ? "运行日志" : "Runtime Log")
                    && Page.CONFIG.label.equals(zh ? "配置检索" : "INI Search"));
            expect("localized Tools menu", (zh ? "UE 工具箱" : "UE Toolkit").equals(
                    ActionManager.getInstance().getAction("UEToolkit.Tools").getTemplatePresentation().getText()));
            expect("localized settings", (zh ? "UE 工具箱设置" : "UE Toolkit Settings").equals(
                    ActionManager.getInstance().getAction("UEBuildProgress.Settings").getTemplatePresentation().getText()));
            expect("localized counts", ToolkitBundle.msg("count.errors", 1).equals(zh ? "1 个错误" : "1 error")
                    && ToolkitBundle.msg("count.warnings", 2).equals(zh ? "2 个警告" : "2 warnings"));
        }
        for (String id : List.of("RuntimeLog", "Config", "Build", "Editor", "Assist", "Package"))
            expect("registered " + id, ActionManager.getInstance().getAction("UEToolkit." + id) != null);
        expect("tool pages", List.of(Page.values()).equals(List.of(Page.BUILD, Page.RUNTIME, Page.EDITOR, Page.ASSIST, Page.PACKAGE, Page.CONFIG)));
        for (String id : List.of("ProjectBrowser", "NewClass", "UnrealLog"))
            expect("removed menu action " + id, ActionManager.getInstance().getAction("UEToolkit." + id) == null);
        var settings = new UEBuildSettings();
        for (String name : List.of("PROJECT", "CLASS", "BUILD", "RUNTIME", "CONFIG", "EDITOR", "ASSIST", "UNREAL_LOG", "PACKAGE")) {
            var state = new UEBuildSettings.State();
            state.startPage = name;
            settings.loadState(state);
            Page expected = name.equals("PROJECT") || name.equals("CLASS") ? Page.BUILD : name.equals("UNREAL_LOG") ? Page.RUNTIME : Page.valueOf(name);
            expect("startup page migration " + name, settings.startPage() == expected);
        }
        toolkit.select(Page.BUILD);
        var rail = visible(toolkit, com.intellij.ui.components.JBList.class);
        expect("game assist is beta and hidden by default", Page.ASSIST.label.contains("Beta")
                && !sidebarSwitch(rail, Page.ASSIST).isSelected());
        expect("packaging is beta and hidden by default", Page.PACKAGE.label.contains("Beta")
                && !sidebarSwitch(rail, Page.PACKAGE).isSelected() && rail.getModel().getSize() == 4);
        var hide = (javax.swing.JMenuItem) sidebarMenu(rail, 1).getComponent(0);
        expect("right click targets the clicked tool without switching", toolkit.isBuildSelected()
                && hide.getText().equals(ToolkitBundle.msg("sidebar.hide", Page.RUNTIME.label)));
        hide.doClick(0);
        expect("only clicked tool hidden", toolkit.isBuildSelected() && rail.getModel().getSize() == 3
                && rail.getModel().getElementAt(1) == Page.EDITOR);
        sidebarSwitch(rail, Page.PACKAGE).doClick(0);
        expect("beta enabled in original order", rail.getModel().getElementAt(2) == Page.PACKAGE);
        var toggle = UIUtil.findComponentsOfType(toolkit, JButton.class).stream()
                .filter(b -> ToolkitBundle.msg("sidebar.collapse").equals(b.getToolTipText()))
                .findFirst().orElseThrow();
        int expandedWidth = rail.getWidth();
        toggle.doClick(0);
        screenshot(toolkit, "collapsed");
        expect("sidebar collapses without changing the page", toolkit.isBuildSelected()
                && rail.getWidth() < expandedWidth / 2 && rail.getWidth() > 0);
        expect("sidebar toggle now expands", ToolkitBundle.msg("sidebar.expand").equals(toggle.getToolTipText()));
        var restored = new ToolkitPanel(service);
        try {
            var reopened = visible(restored, com.intellij.ui.components.JBList.class);
            expect("project remembers both hidden and enabled tools", reopened.getModel().getSize() == 4
                    && reopened.getModel().getElementAt(1) == Page.EDITOR
                    && reopened.getModel().getElementAt(2) == Page.PACKAGE);
            expect("collapsed sidebar remembered for this project", UIUtil.findComponentsOfType(restored, JButton.class)
                    .stream().anyMatch(b -> ToolkitBundle.msg("sidebar.expand").equals(b.getToolTipText())));
        } finally {
            restored.dispose();
        }
        sidebarSwitch(rail, Page.RUNTIME).doClick(0);
        sidebarSwitch(rail, Page.PACKAGE).doClick(0);
        ((javax.swing.JMenuItem) sidebarMenu(rail, 0).getComponent(0)).doClick(0);
        expect("hiding active page selects neighbor", rail.getSelectedValue() == Page.RUNTIME);
        for (var page : List.of(Page.RUNTIME, Page.EDITOR, Page.CONFIG)) sidebarSwitch(rail, page).doClick(0);
        expect("all sidebar entries can be hidden", rail.getModel().getSize() == 0);
        for (var page : List.of(Page.BUILD, Page.RUNTIME, Page.EDITOR, Page.CONFIG)) sidebarSwitch(rail, page).doClick(0);
        expect("restoring first entry selects it", toolkit.isBuildSelected());
        layoutTree(toolkit);
        int last = rail.getModel().getSize() - 1;
        var lastRow = rail.getCellBounds(last, last);
        int below = lastRow.y + lastRow.height;
        expect("sidebar has blank space", below < rail.getHeight());
        click(rail, rail.getWidth() / 2, below);
        expect("blank space keeps build selected", toolkit.isBuildSelected());
        var logRow = rail.getCellBounds(1, 1);
        click(rail, 10, logRow.y + logRow.height / 2);
        expect("clicking the runtime row selects it", rail.getSelectedValue() == Page.RUNTIME);
        toggle.doClick(0);
        layoutTree(toolkit);
        expect("expanding keeps runtime selected", rail.getWidth() == expandedWidth
                && rail.getSelectedValue() == Page.RUNTIME);
        click(rail, 10, rail.getHeight() - 1);
        expect("bottom padding keeps runtime selected", rail.getSelectedValue() == Page.RUNTIME);
        click(rail, 10, below - 1);
        expect("last pixel of the config row selects it", rail.getSelectedValue() == Page.CONFIG);
        await("loaded configuration", () -> visible(toolkit, com.intellij.ui.components.JBTextField.class) != null,
                () -> verifyConfigAndRuntime(toolkit, service));
    }

    private static void verifyConfigAndRuntime(ToolkitPanel toolkit, UEBuildProgressService service) {
        screenshot(toolkit, "config");
        var ini = visible(toolkit, javax.swing.JTable.class);
        var query = visible(toolkit, com.intellij.ui.components.JBTextField.class);
        query.setText("MapsToCook");
        expect("configuration arrays searchable", ini.getRowCount() == 2);
        toolkit.select(Page.ASSIST);
        screenshot(toolkit, "game-assist");
        expect("game assist is opt-in", button(toolkit, "assist.connect").isEnabled()
                && !button(toolkit, "assist.edit").isEnabled() && !button(toolkit, "assist.send").isEnabled());
        toolkit.select(Page.PACKAGE);
        expect("opening a hidden page directly keeps it hidden in the sidebar",
                !Page.PACKAGE.inSidebar(service.getProject()) && !toolkit.isBuildSelected());
        sidebarSwitch(visible(toolkit, com.intellij.ui.components.JBList.class), Page.PACKAGE).doClick(0);
        screenshot(toolkit, "packaging");
        expect("packaging controls ready", button(toolkit, "pack.run").isEnabled()
                && !button(toolkit, "pack.stop").isEnabled());
        toolkit.select(Page.EDITOR);
        screenshot(toolkit, "editor-control");
        expect("offline editor actions disabled", !button(toolkit, "editor.play").isEnabled()
                && !button(toolkit, "editor.live").isEnabled() && !button(toolkit, "editor.send").isEnabled()
                && !button(toolkit, "editor.run").isEnabled() && !button(toolkit, "editor.open").isEnabled());
        expect("offline presets and Python library available", button(toolkit, "editor.new").isEnabled()
                && button(toolkit, "editor.library").isEnabled());
        toolkit.select(Page.RUNTIME);
        await("18 runtime log entries", () -> {
            var table = visible(toolkit, javax.swing.JTable.class);
            return table != null && table.getRowCount() == 18;
        }, () -> {
            var table = visible(toolkit, javax.swing.JTable.class);
            expect("runtime log", table.getRowCount() == 18);
            var form = new com.uecpp.buildprogress.settings.UEBuildConfigurable(service.getProject());
            try {
                var page = form.createComponent();
                button(page, "ignore.add").doClick(0);
                var rules = UIUtil.findComponentOfType(page, javax.swing.JTable.class);
                if (rules.isEditing()) rules.getCellEditor().cancelCellEditing();
                rules.setValueAt(ToolkitBundle.msg("page.runtime"), 0, 0);
                rules.setValueAt("^LogStream.*$", 0, 1);
                rules.setValueAt(true, 0, 2);
                form.apply();
                expect("runtime regex applied to current log", table.getRowCount() == 15);
                expect("runtime counts entries, not matching rules",
                        hasCount(visiblePage(table), ToolkitBundle.msg("problems.show.ignored"), 3)
                        && hasCount(options(visiblePage(table), "column.level"), LogStyle.label(Level.ERROR), 0));
                rules.setRowSelectionInterval(0, 0);
                button(page, "ignore.remove").doClick(0);
                form.apply();
                expect("runtime regex removal restores all rows", table.getRowCount() == 18);
            } catch (com.intellij.openapi.options.ConfigurationException ex) {
                throw new AssertionError(ex);
            } finally {
                form.disposeUIResources();
            }
            problemMenu(table, 14, "runtime.ignore");
            expect("runtime ignore hides row", table.getRowCount() == 17);
            toggle((javax.swing.JPanel) visiblePage(table), ToolkitBundle.msg("problems.show.ignored"));
            expect("runtime show ignored preserves level and color", table.getRowCount() == 18
                    && table.getValueAt(14, 0).equals(LogStyle.levelText(Level.ERROR, true))
                    && cell(table, 14, 3).equals(LogStyle.color(Level.ERROR)));
            expect("runtime level counts include shown ignored lines",
                    hasCount(visiblePage(table), ToolkitBundle.msg("problems.show.ignored"), 1)
                    && hasCount(options(visiblePage(table), "column.level"), LogStyle.label(Level.ERROR), 1));
            expect("shown ignored logs count toward category totals",
                    UIUtil.findComponentsOfType(options(visiblePage(table), "column.category"), javax.swing.JCheckBox.class)
                            .stream().anyMatch(box -> box.getText().equals("LogStreaming  (3)")));
            table.setRowSelectionInterval(14, 14);
            var preview = visible(visiblePage(table), javax.swing.JTextArea.class);
            expect("ignored runtime row has a preview marker", preview != null
                    && preview.getText().startsWith(LogStyle.levelText(Level.ERROR, true)));
            problemMenu(table, 14, "runtime.unignore");
            expect("unignore clears the selected preview marker immediately",
                    preview.getText().startsWith(LogStyle.label(Level.ERROR))
                            && !preview.getText().contains(LogStyle.IGNORED_MARK));
            toggle((javax.swing.JPanel) visiblePage(table), ToolkitBundle.msg("problems.show.ignored"));
            expect("runtime unignore restores row", table.getRowCount() == 18);
            table.setRowSelectionInterval(14, 14);
            screenshot(toolkit, "runtime");
            var detail = visible(visiblePage(table), javax.swing.JTextArea.class);
            expect("runtime preview wraps the full message", detail != null && detail.getLineWrap()
                    && detail.getWrapStyleWord() && detail.getText().contains("LogStreaming")
                    && detail.getText().endsWith("before cooking the map.")
                    && detail.getForeground().equals(LogStyle.color(Level.ERROR)));
            verifyMessageScroll(table, "runtime");
            detail.select(0, 3);
            var scroll = (javax.swing.JScrollPane) javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, table);
            scroll.getHorizontalScrollBar().setValue(90);
            expect("runtime warning message color", cell(table, 7, 3).equals(LogStyle.color(Level.WARNING)));
            expect("runtime error message color", cell(table, 14, 3).equals(LogStyle.color(Level.ERROR)));
            var levels = options(visiblePage(table), "column.level");
            toggle(levels, LogStyle.label(Level.INFO));
            expect("runtime warning + error", table.getRowCount() == 4);
            expect("filter retains the selected preview", detail.getSelectionEnd() == 3);
            expect("auto-scroll preserves horizontal position", scroll.getViewport().getViewPosition().x == 90);
            var categories = options(visiblePage(table), "column.category");
            button(categories, "filter.hide.all").doClick(0);
            expect("select none", table.getRowCount() == 0);
            expect("filtered-out preview is hidden", visible(visiblePage(table), javax.swing.JTextArea.class) == null);
            toggle(categories, "LogStreaming");
            toggle(categories, "LogHarbor");
            expect("combined category and severity filters", table.getRowCount() == 3);
            visible(toolkit, com.intellij.ui.components.JBTextField.class).setText("Beacon");
            expect("runtime search", table.getRowCount() == 2);
            visible(toolkit, com.intellij.ui.components.JBTextField.class).setText("fallback mesh");
            layoutTree(toolkit);
            expect("short results fit without horizontal scrolling", table.getRowCount() == 1
                    && !scroll.getHorizontalScrollBar().isVisible() && scroll.getViewport().getViewPosition().x == 0);
            toolkit.selectBuild(UEBuildProgressService.View.PROBLEMS);
            expect("build navigation", toolkit.isBuildSelected());
            verifyFailure(service);
            verifyLinkNavigation(toolkit, service.getProject());
        });
    }

    private static void verifyLinkNavigation(ToolkitPanel toolkit, Project project) {
        toolkit.selectBuild(UEBuildProgressService.View.LOG);
        var log = visible(toolkit, com.uecpp.buildprogress.ui.LogView.class);
        var file = java.nio.file.Path.of(System.getProperty("uebuildprogress.selftest.descriptor"))
                .resolveSibling("Config/DefaultEngine.ini");
        log.update(List.of(new LogEntry(file + "(3,4): warning: Source link", Level.WARNING, 0)));
        screenshot(toolkit, "source-link");
        var pane = visible(log, javax.swing.JTextPane.class);
        try {
            var location = pane.modelToView2D(4);
            pane.dispatchEvent(new java.awt.event.MouseEvent(pane, java.awt.event.MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(), 0, (int)location.getX(), (int)location.getCenterY(), 1,
                    false, java.awt.event.MouseEvent.BUTTON1));
        } catch (javax.swing.text.BadLocationException e) {
            throw new AssertionError(e);
        }
        await("source link navigates to the exact file, line and column", () -> {
            var editor = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getSelectedTextEditor();
            if (editor == null) return false;
            var pos = editor.getCaretModel().getLogicalPosition();
            var target = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getFile(editor.getDocument());
            return pos.line == 2 && pos.column == 3 && target != null && file.equals(target.toNioPath());
        }, () -> {
            LOG.info("selftest ok: source link navigation");
            await("idle build host", () -> Boolean.FALSE.equals(RiderBuildState.isBuilding(project)),
                    () -> LOG.info("SELFTEST OK"));
        });
    }

    private static void verifyMessageScroll(javax.swing.JTable table, String page) {
        var scroll = (javax.swing.JScrollPane) javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, table);
        var bar = scroll.getHorizontalScrollBar();
        int longest = 0;
        for (int i = 0; i < table.getRowCount(); i++) {
            longest = Math.max(longest, table.getFontMetrics(table.getFont()).stringWidth(table.getValueAt(i, 3).toString()));
        }
        int width = table.getColumnModel().getColumn(3).getWidth();
        LOG.info("selftest: " + page + " longest=" + longest + " width=" + width + " range="
                + bar.getMaximum() + " extent=" + bar.getVisibleAmount());
        expect(page + " message column fits the longest row", width >= longest + 12);
        expect(page + " horizontal scroll available", bar.isVisible() && bar.getMaximum() > bar.getVisibleAmount());
        bar.setValue(bar.getMaximum());
        var viewport = scroll.getViewport();
        expect(page + " last character reachable", viewport.getViewPosition().x > 0
                && viewport.getViewRect().getMaxX() >= table.getCellRect(0, 3, true).getMaxX());
        int selected = table.getSelectedRow();
        var detail = visible(visiblePage(table), javax.swing.JTextArea.class);
        bar.setValue(0);
        clickMessage(table, 0);
        expect(page + " clicking text keeps the left edge", table.getSelectedRow() == 0
                && viewport.getViewPosition().x == 0 && detail.getText().contains(table.getValueAt(0, 3).toString()));
        bar.setValue((bar.getMaximum() - bar.getVisibleAmount()) / 2);
        int x = viewport.getViewPosition().x;
        clickMessage(table, selected);
        expect(page + " clicking text keeps manual scroll position", table.getSelectedRow() == selected
                && x > 0 && viewport.getViewPosition().x == x
                && detail.getText().contains(table.getValueAt(selected, 3).toString()));
        bar.setValue(0);
    }

    private static void clickMessage(javax.swing.JTable table, int row) {
        // The captured tool window is taller than the IDE frame. Use its own viewport for hit testing.
        var viewport = (javax.swing.JViewport) table.getParent();
        var rect = table.getCellRect(row, 3, true).intersection(viewport.getViewRect());
        expect("message cell is visible", !rect.isEmpty());
        click(table, rect.x + rect.width / 2, rect.y + rect.height / 2);
    }

    private static Component visiblePage(javax.swing.JTable table) {
        Component parent = table;
        while (parent.getParent() != null && !(parent.getParent().getLayout() instanceof java.awt.CardLayout))
            parent = parent.getParent();
        return parent;
    }

    private static java.awt.Color cell(javax.swing.JTable table, int row, int column) {
        return table.prepareRenderer(table.getCellRenderer(row, column), row, column).getForeground();
    }

    private static JButton button(Component panel, String key) {
        List<JButton> buttons = new ArrayList<>();
        collectButtons(panel, buttons, 0);
        String label = ToolkitBundle.msg(key);
        return buttons.stream().filter(b -> b.getText() != null && (b.getText().equals(label)
                || b.getText().startsWith(label + "  "))).findFirst().orElseThrow(() -> new AssertionError(key));
    }

    private static javax.swing.JPanel options(Component panel, String key) {
        return ((MultiSelectFilter<?>) button(panel, key)).createOptions();
    }

    private static boolean hasCount(Component panel, String title, long count) {
        String expected = title + "  (" + count + ")";
        return UIUtil.findComponentsOfType((javax.swing.JComponent) panel, javax.swing.JCheckBox.class).stream()
                .anyMatch(box -> expected.equals(box.getText()));
    }

    private static void toggle(javax.swing.JPanel choices, String text) {
        var boxes = UIUtil.findComponentsOfType(choices, javax.swing.JCheckBox.class);
        boxes.stream().filter(b -> b.getText().equals(text) || b.getText().startsWith(text + "  ("))
                .findFirst().orElseThrow(() -> new AssertionError(text)).doClick(0);
    }

    private static <T> T visible(Component parent, Class<T> type) {
        if (!parent.isVisible()) return null;
        if (type.isInstance(parent)) return type.cast(parent);
        if (parent instanceof java.awt.Container container) {
            for (var child : container.getComponents()) {
                T match = visible(child, type);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void screenshot(ToolkitPanel panel, String name) {
        capture(panel, new File(System.getProperty(IMAGE_FILE)).getParent() + "/" + name + ".png", name);
    }

    private static Project toolWindowProject() {
        for (Project candidate : ProjectManager.getInstance().getOpenProjects()) {
            if (!candidate.isDisposed() && toolWindow(candidate) != null) {
                return candidate;
            }
        }
        return null;
    }

    private static ToolWindow toolWindow(Project project) {
        return ToolWindowManager.getInstance(project).getToolWindow(UEBuildProgressService.TOOL_WINDOW_ID);
    }

    /**
     * The buttons are the tool window's title actions. The smoke run checks that wiring instead of trusting
     * plugin.xml: a missing id only shows up as a log warning at runtime, and the user would simply see no buttons.
     */
    private static void verifyHeader(Project project, ToolWindow window) {
        ActionManager manager = ActionManager.getInstance();
        AnAction configured = manager.getAction(GROUP_ID);
        expect("button group " + GROUP_ID + " is registered", configured instanceof ActionGroup);
        expect("header buttons are not contributed to the IDE main toolbar",
                !inGroup(manager, "MainToolBar", configured)
                        && !inGroup(manager, "MainToolbarRight", configured));

        Set<String> ids = new LinkedHashSet<>();
        expect("preset beside build", UEBuildHeaderActions.list(project).get(1) instanceof com.uecpp.buildprogress.ui.actions.BuildPresets);
        for (AnAction action : UEBuildHeaderActions.list(project)) ids.add(idOf(manager, action));
        LOG.info("selftest: header actions " + ids);
        for (String id : HEADER_ACTIONS) {
            expect("header exposes " + id, ids.contains(id));
        }
        for (String own : HEADER_ACTIONS) {
            if (own.startsWith("UEBuildProgress.")) {
                expect("header action is registered: " + own, manager.getAction(own) != null);
            }
        }
        if (window != null) {
            expect("tool window has exactly one page", window.getContentManager().getContents().length == 1);
            expect("tool window is visible", window.isVisible());
        }
        LOG.info("selftest: header belongs to the tool window of project " + project.getName());
    }

    /**
     * The platform draws the title actions in the header above this page, so the toolbar that carries them sits in an
     * ancestor of the page component. Climbing up from the page finds it; the id check then proves the buttons are
     * really rendered and not just registered.
     */
    private static void verifyTitleActions(ToolWindow window) {
        if (window == null) {
            LOG.info("selftest: no tool window, skipping the title action check");
            return;
        }
        Component page = window.getComponent();
        for (int level = 0; page != null && level < 6; level++) {
            LOG.info("selftest: page ancestor " + level + " " + page.getClass().getName()
                     + " bounds=" + page.getBounds() + " visible=" + page.isVisible());
            page = page.getParent();
        }
        Set<String> rendered = new LinkedHashSet<>();
        IdeFrame frame = WindowManager.getInstance().getIdeFrame(window.getProject());
        if (frame != null) {
            collectToolbars(frame.getComponent(), rendered, 0);
        }
        LOG.info("selftest: title bar toolbars show " + rendered.size() + " ids: " + rendered);
        for (String id : HEADER_ACTIONS) {
            if (id != null) {
                expect("the tool window title bar shows " + id, rendered.contains(id));
            }
        }
        LOG.info("selftest ok: the tool window title bar shows the header buttons");
    }

    /**
     * The problems page filters files, plugins and codes with checkbox menus that list whatever the build contains.
     * A broken label update would leave the user with an empty menu, so the buttons are checked by their text and the
     * page is painted into its own image.
     */
    private static void verifyFilters(Project project) {
        UEBuildProgressService service = UEBuildProgressService.getInstance(project);
        UEBuildPanel panel = new UEBuildPanel(service);
        try {
            panel.select(UEBuildProgressService.View.ACTIONS);
            var actions = visible(panel, com.uecpp.buildprogress.ui.ActionsView.class);
            var actionTable = visible(actions, javax.swing.JTable.class);
            var actionOptions = options(actions, "column.level");
            expect("action level count", hasCount(actionOptions, LogStyle.label(Level.WARNING),
                    service.snapshot().actions.stream().filter(action -> action.level == Level.WARNING).count()));
            button(actionOptions, "filter.hide.all").doClick(0);
            toggle(actionOptions, LogStyle.label(Level.WARNING));
            toggle(actionOptions, LogStyle.label(Level.ERROR));
            expect("action filter includes only warnings and errors", actionTable.getRowCount() > 0
                    && actionTable.getRowCount() < service.snapshot().actions.size()
                    && cell(actionTable, 0, 2).equals(LogStyle.color(Level.WARNING)));
            panel.select(UEBuildProgressService.View.PROBLEMS);
            List<JButton> buttons = new ArrayList<>();
            collectButtons(panel, buttons, 0);
            for (String title : List.of(ToolkitBundle.msg("problems.file"), ToolkitBundle.msg("problems.plugin"),
                    ToolkitBundle.msg("problems.code"))) {
                JButton button = null;
                for (JButton candidate : buttons) {
                    if (candidate.getText() != null && candidate.getText().startsWith(title + "  ")) {
                        button = candidate;
                        break;
                    }
                }
                expect("problems view has the " + title + " filter", button != null);
                String text = button.getText();
                LOG.info("selftest: " + title + " filter reads " + text);
                expect(title + " filter lists the values of the build (" + text + ")",
                        !text.endsWith("  0") && button.isEnabled());
            }
            var problems = UIUtil.findComponentOfType(panel, ProblemsView.class);
            var table = UIUtil.findComponentOfType(problems, javax.swing.JTable.class);
            var query = UIUtil.findComponentOfType(problems, com.intellij.ui.components.JBTextField.class);
            expect("build log button available on problems tab", button(panel, "build.open.log").isEnabled());
            expect("all diagnostics visible", table.getRowCount() == 118);
            var levels = options(problems, "column.level");
            toggle(levels, LogStyle.label(Level.WARNING));
            expect("warnings hidden", table.getRowCount() == 0);
            toggle(levels, LogStyle.label(Level.WARNING));
            expect("both problem levels restored", table.getRowCount() == 118);
            query.setText("no_such_code_xyz");
            expect("filter hides rows without changing totals", table.getRowCount() == 0
                    && service.snapshot().warningCount == 118);
            query.setText("");
            table.setRowSelectionInterval(1, 1);
            var detail = UIUtil.findComponentOfType(problems, javax.swing.JTextArea.class);
            expect("selected diagnostic detail", detail.getText().contains("C4996"));
            expect("problem message, code and detail share warning color",
                    cell(table, 1, 3).equals(LogStyle.color(Level.WARNING))
                    && cell(table, 1, 2).equals(detail.getForeground()));
            capture(panel, System.getProperty(FILTER_FILE), "problems");
            verifyMessageScroll(table, "problems");
            var tabs = UIUtil.findComponentOfType(panel, javax.swing.JTabbedPane.class);
            expect("build details always visible", tabs.getTabCount() == 3 && tabs.isVisible());
            panel.select(UEBuildProgressService.View.LOG);
            expect("selection reveals log", tabs.isVisible() && tabs.getSelectedIndex() == 2);
        } finally {
            panel.dispose();
        }
    }

    private static void verifyIgnore(ToolkitPanel toolkit, UEBuildProgressService service) throws Exception {
        toolkit.selectBuild(UEBuildProgressService.View.PROBLEMS);
        layoutTree(toolkit);
        var problems = visible(toolkit, ProblemsView.class);
        var table = visible(problems, javax.swing.JTable.class);
        var tabs = visible(toolkit, javax.swing.JTabbedPane.class);
        table.setRowSelectionInterval(0, 0);
        problemMenu(table, 1, "problems.ignore");
        expect("right click ignores only the clicked row", service.snapshot().diagnostics.get(1).ignored
                && !service.snapshot().diagnostics.getFirst().ignored && table.getRowCount() == 117
                && service.snapshot().warningCount == 117 && tabs.getTitleAt(1).endsWith("117"));
        expect("problem counts exclude hidden warnings", hasCount(problems, ToolkitBundle.msg("problems.show.ignored"), 1)
                && hasCount(options(problems, "column.level"), LogStyle.label(Level.WARNING), 117));
        var restored = new UEBuildProgressService(service.getProject());
        try {
            restored.consume(readSample(), System.currentTimeMillis());
            expect("ignored problem remembered for project", restored.snapshot().warningCount == 117
                    && restored.snapshot().diagnostics.get(1).ignored);
        } finally {
            restored.dispose();
        }
        toggle(problems, ToolkitBundle.msg("problems.show.ignored"));
        expect("show ignored preserves severity, color and counts", table.getRowCount() == 118
                && table.getValueAt(1, 0).equals(LogStyle.IGNORED_MARK)
                && ((javax.swing.JLabel) table.prepareRenderer(table.getCellRenderer(1, 0), 1, 0)).getIcon() != null
                && cell(table, 1, 3).equals(LogStyle.color(Level.WARNING))
                && service.snapshot().warningCount == 118 && tabs.getTitleAt(1).endsWith("118"));
        expect("shown ignored warning retains its level count",
                hasCount(problems, ToolkitBundle.msg("problems.show.ignored"), 1)
                && hasCount(options(problems, "column.level"), LogStyle.label(Level.WARNING), 118)
                && hasCount(options(problems, "column.level"), LogStyle.label(Level.ERROR), 0));
        screenshot(toolkit, "ignored");
        var query = visible(problems, com.intellij.ui.components.JBTextField.class);
        query.setText("C4996");
        long active = service.snapshot().diagnostics.stream().filter(d -> d.code.equals("C4996")).count();
        expect("matching and code counts include visible ignored problems",
                UIUtil.findComponentsOfType(problems, javax.swing.JLabel.class).stream().anyMatch(label ->
                        ToolkitBundle.msg("count.shown", active, 118).equals(label.getText()))
                && UIUtil.findComponentsOfType(options(problems, "problems.code"), javax.swing.JCheckBox.class)
                        .stream().anyMatch(box -> box.getText().equals("C4996  (" + active + ")")));
        var codes = options(problems, "problems.code");
        button(codes, "filter.hide.all").doClick(0);
        toggle(codes, "C4996");
        long now = System.currentTimeMillis();
        service.newFile(now);
        service.consume(readSample(), now);
        // Force the queued build refresh synchronously while this test owns the EDT.
        var first = service.snapshot().diagnostics.getFirst();
        service.setIgnored(first, true);
        service.setIgnored(first, false);
        toolkit.selectBuild(UEBuildProgressService.View.PROBLEMS);
        layoutTree(toolkit);
        expect("rebuild preserves search, ignored rows and totals", query.getText().equals("C4996")
                && table.getRowCount() == active && service.snapshot().warningCount == 118
                && service.snapshot().diagnostics.get(1).ignored);
        var reopened = new UEBuildPanel(service);
        try {
            reopened.select(UEBuildProgressService.View.ACTIONS);
            var actions = visible(reopened, com.uecpp.buildprogress.ui.ActionsView.class);
            var actionRows = visible(actions, javax.swing.JTable.class);
            expect("reopened actions restore levels", actionRows.getRowCount() > 0
                    && actionRows.getRowCount() < service.snapshot().actions.size());
            reopened.select(UEBuildProgressService.View.PROBLEMS);
            var restoredView = visible(reopened, ProblemsView.class);
            expect("reopened problems restore search and ignored visibility",
                    visible(restoredView, com.intellij.ui.components.JBTextField.class).getText().equals("C4996")
                    && visible(restoredView, javax.swing.JTable.class).getRowCount() == active);
        } finally {
            reopened.dispose();
        }
        query.setText("");
        expect("code selection survives rebuild", table.getRowCount() == active);
        button(options(problems, "problems.code"), "filter.show.all").doClick(0);
        problemMenu(table, 1, "problems.unignore");
        toggle(problems, ToolkitBundle.msg("problems.show.ignored"));
        expect("cleared ignored count", hasCount(problems, ToolkitBundle.msg("problems.show.ignored"), 0));
        expect("restore clicked problem", table.getRowCount() == 118 && service.snapshot().warningCount == 118
                && tabs.getTitleAt(1).endsWith("118") && table.getSelectedRow() == 1);
        toolkit.selectBuild(UEBuildProgressService.View.ACTIONS);
    }

    private static void problemMenu(javax.swing.JTable table, int row, String key) {
        var rect = table.getCellRect(row, 1, true);
        table.dispatchEvent(new java.awt.event.MouseEvent(table, java.awt.event.MouseEvent.MOUSE_RELEASED,
                System.currentTimeMillis(), 0, rect.x + 5, rect.y + 5, 1, true, java.awt.event.MouseEvent.BUTTON3));
        var menus = javax.swing.MenuSelectionManager.defaultManager();
        var popup = (javax.swing.JPopupMenu) menus.getSelectedPath()[0];
        var action = (javax.swing.JMenuItem) popup.getComponent(0);
        menus.clearSelectedPath();
        expect("problem menu " + key, action.getText().equals(ToolkitBundle.msg(key)));
        action.doClick(0);
    }

    private static void collectButtons(Component component, List<JButton> buttons, int depth) {
        if (component == null || depth > 40) {
            return;
        }
        if (component instanceof JButton button) {
            buttons.add(button);
        }
        if (component instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) {
                collectButtons(child, buttons, depth + 1);
            }
        }
    }

    private static void verifySettingsAndLog(UEBuildProgressService service) throws Exception {
        var project = service.getProject();
        var form = new com.uecpp.buildprogress.settings.UEBuildConfigurable(project);
        var page = form.createComponent();
        expect("settings reset", !form.isModified());
        var autoOpen = UIUtil.findComponentOfType(page, javax.swing.JCheckBox.class);
        boolean original = autoOpen.isSelected();
        autoOpen.setSelected(!original);
        expect("settings track edits", form.isModified());
        form.apply();
        expect("settings apply", UEBuildSettings.getInstance().getState().autoOpen != original);
        autoOpen.setSelected(original);
        form.apply();
        var rules = UIUtil.findComponentOfType(page, javax.swing.JTable.class);
        button(page, "ignore.add").doClick(0);
        if (rules.isEditing()) rules.getCellEditor().cancelCellEditing();
        rules.setValueAt("[", 0, 1);
        rules.setValueAt(true, 0, 2);
        try {
            form.apply();
            throw new AssertionError("invalid regex accepted");
        } catch (com.intellij.openapi.options.ConfigurationException expected) {
            expect("invalid regex leaves rules unchanged", service.ignoreRules().entries().isEmpty());
        }
        rules.setValueAt("^C499[6]$", 0, 1);
        form.apply();
        var ruleSearch = UIUtil.findComponentOfType(page, com.intellij.ui.components.JBTextField.class);
        ruleSearch.setText("c499[");
        expect("literal search of regex fragments does not change rules", rules.getRowCount() == 1 && !form.isModified());
        capture(page, new File(System.getProperty(IMAGE_FILE)).getParent() + "/settings.png", "settings");
        ruleSearch.setText("no_such_rule");
        expect("zero search results preserve all rules", rules.getRowCount() == 0 && !form.isModified());
        button(page, "ignore.add").doClick(0);
        if (rules.isEditing()) rules.getCellEditor().cancelCellEditing();
        expect("adding a rule reveals new row", rules.getRowCount() == 2);
        rules.setValueAt("TestRule", 1, 1);
        ruleSearch.setText("testrule");
        expect("rule search finds second row", rules.getRowCount() == 1 && rules.convertRowIndexToModel(0) == 1);
        rules.setRowSelectionInterval(0, 0);
        button(page, "ignore.remove").doClick(0);
        ruleSearch.setText("");
        expect("filtered deletion preserves unrelated rule", rules.getRowCount() == 1
                && "^C499[6]$".equals(rules.getValueAt(0, 1)) && !form.isModified());
        expect("settings update existing problems", service.snapshot().warningCount < 118);
        form.reset();
        rules.setRowSelectionInterval(0, 0);
        button(page, "ignore.remove").doClick(0);
        form.apply();
        expect("removing rule restores totals", service.snapshot().warningCount == 118);
        form.disposeUIResources();
        var log = new com.uecpp.buildprogress.ui.LogView(project);
        var entries = service.logEntries();
        log.update(entries.subList(0, 10));
        log.update(entries.subList(0, 20));
        var area = com.intellij.util.ui.UIUtil.findComponentOfType(log, javax.swing.JTextPane.class);
        // JTextPane.getText() converts internal newlines to platform-specific line separators.
        expect("log appends new lines", area != null && area.getText(0, area.getDocument().getLength()).contains(entries.get(19).text));
        var search = com.intellij.util.ui.UIUtil.findComponentOfType(log, com.intellij.ui.components.JBTextField.class);
        log.update(entries);
        search.setText("Running from a path");
        expect("search includes early entries", area.getText().contains(entries.get(0).text));
        log.update(entries.subList(1, entries.size()));
        expect("filtered log evicts expired matches", area.getText().isEmpty());
        search.setText("Result: Succeeded");
        expect("filtered count and results", area.getText().lines().count() == 1 && area.getText().contains("Result: Succeeded"));
        var restoredLog = new com.uecpp.buildprogress.ui.LogView(project);
        restoredLog.update(entries);
        expect("reopened build log restores search",
                UIUtil.findComponentOfType(restoredLog, javax.swing.JTextPane.class).getText().lines().count() == 1);
        search.setText("");
    }

    private static void verifyColoredLog(Project project) {
        var log = new com.uecpp.buildprogress.ui.LogView(project);
        var pane = UIUtil.findComponentOfType(log, javax.swing.JTextPane.class);
        var levels = options(log, "column.level");
        button(levels, "filter.hide.all").doClick(0);
        toggle(levels, LogStyle.label(Level.WARNING));
        toggle(levels, LogStyle.label(Level.ERROR));
        var entries = List.of(new LogEntry("start", Level.INFO, 0), new LogEntry("warn", Level.WARNING, 0),
                new LogEntry("failure", Level.ERROR, 0), new LogEntry("debug", Level.DEBUG, 0));
        log.update(entries.subList(0, 2));
        log.update(entries);
        var doc = pane.getStyledDocument();
        expect("live level menu counts appended rows including unchecked levels",
                hasCount(levels, LogStyle.label(Level.INFO), 1) && hasCount(levels, LogStyle.label(Level.WARNING), 1)
                && hasCount(levels, LogStyle.label(Level.ERROR), 1) && hasCount(levels, LogStyle.label(Level.DEBUG), 1));
        expect("two build log levels", pane.getText().lines().toList().equals(List.of("warn", "failure")));
        expect("styled build log appends warning and error",
                doc.getForeground(doc.getCharacterElement(0).getAttributes()).equals(LogStyle.color(Level.WARNING))
                && doc.getForeground(doc.getCharacterElement(doc.getLength() - 2).getAttributes()).equals(LogStyle.color(Level.ERROR)));
        log.update(entries.subList(2, 4));
        expect("level totals update on eviction", hasCount(levels, LogStyle.label(Level.INFO), 0)
                && hasCount(levels, LogStyle.label(Level.WARNING), 0) && hasCount(levels, LogStyle.label(Level.ERROR), 1));
        expect("styles survive eviction", pane.getText().strip().equals("failure")
                && doc.getForeground(doc.getCharacterElement(0).getAttributes()).equals(LogStyle.color(Level.ERROR)));
        button(levels, "filter.show.all").doClick(0);
        expect("all log levels restored", pane.getText().contains("debug"));
        log.update(List.of(new LogEntry("E:/Test Game/Source/A.cpp(18,2): error C1001: failed", Level.ERROR, 0)));
        expect("linked source keeps error text color", javax.swing.text.StyleConstants.isUnderline(doc.getCharacterElement(2).getAttributes())
                && !javax.swing.text.StyleConstants.isUnderline(doc.getCharacterElement(doc.getLength() - 3).getAttributes())
                && doc.getForeground(doc.getCharacterElement(doc.getLength() - 3).getAttributes()).equals(LogStyle.color(Level.ERROR)));
    }

    private static void verifyFailure(UEBuildProgressService service) {
        long now = System.currentTimeMillis();
        service.newFile(now);
        service.consume(List.of(
                "{\"message\":\"[1/2] Compile Sample.cpp\"}",
                "{\"level\":\"Warning\",\"message\":\"Sample.cpp(1): warning C4996: deprecated API\"}",
                "{\"level\":\"Error\",\"message\":\"Sample.cpp(2): error C1000: test\"}",
                "{\"message\":\"Result: Failed (OtherCompilationError)\"}"), now);
        var panel = new UEBuildPanel(service);
        try {
            var tabs = UIUtil.findComponentOfType(panel, javax.swing.JTabbedPane.class);
            expect("failure automatically selects problems", tabs.getSelectedIndex() == 1);
            expect("compiler error message color", cell(visible(panel, javax.swing.JTable.class), 0, 3)
                    .equals(LogStyle.color(Level.ERROR)));
            expect("new run has isolated log and counters", service.logEntries().size() == 4
                    && service.snapshot().errorCount == 1 && service.snapshot().warningCount == 1);
            panel.select(UEBuildProgressService.View.LOG);
            capture(panel, new File(System.getProperty(IMAGE_FILE)).getParent() + "/build-log.png", "build log");
        } finally {
            panel.dispose();
        }
    }

    private static void verifyBuildState(Project project) {
        Boolean building = RiderBuildState.isBuilding(project);
        LOG.info("selftest: rider build host reports building=" + building);
        expect("rider build host answers the build state", building != null);
    }

    private static void collectToolbars(Component component, Set<String> ids, int depth) {
        if (component == null || depth > 80) {
            return;
        }
        if (component instanceof ActionToolbar toolbar) {
            // The platform wraps tab actions in an anonymous group whose own id is null, so descend into the group
            // instead of only looking at its direct children.
            collectIds(toolbar.getActionGroup(), ids, 0);
        }
        if (component instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) {
                collectToolbars(child, ids, depth + 1);
            }
        }
    }

    private static void collectIds(AnAction action, Set<String> ids, int depth) {
        if (action == null || depth > 8) {
            return;
        }
        if (action instanceof ActionGroup group) {
            for (AnAction child : children(group)) {
                collectIds(child, ids, depth + 1);
            }
            return;
        }
        ids.add(idOf(ActionManager.getInstance(), action));
    }

    /** The Rider id a button performs; a forwarding button carries no id of its own. */
    private static @Nullable String idOf(ActionManager manager, AnAction action) {
        if (action instanceof UEBuildDelegateAction delegate) {
            return delegate.getDelegateId();
        }
        return manager.getId(action);
    }

    private static boolean inGroup(ActionManager manager, String groupId, AnAction action) {
        AnAction group = manager.getAction(groupId);
        if (group == null || action == null) {
            LOG.info("selftest: group " + groupId + " is not registered");
            return false;
        }
        String id = manager.getId(action);
        List<String> names = new ArrayList<>();
        try {
            for (AnAction child : children(group)) {
                names.add(manager.getId(child));
                if (child == action || (id != null && id.equals(manager.getId(child)))) {
                    LOG.info("selftest: " + groupId + " contains " + id);
                    return true;
                }
            }
        }
        catch (Throwable error) {
            LOG.warn("selftest: cannot list the children of " + groupId, error);
        }
        LOG.info("selftest: " + groupId + " does not contain " + id + ", children: " + names);
        return false;
    }

    /** Group content without an action event: the platform logs an error for {@code getChildren(null)}. */
    private static AnAction[] children(AnAction group) {
        if (group instanceof DefaultActionGroup) {
            return ((DefaultActionGroup) group).getChildActionsOrStubs();
        }
        return AnAction.EMPTY_ARRAY;
    }

    /** Paints a component into a PNG, so a smoke run produces something a human can look at. */
    private static void capture(Component component, String path, String what) {
        capture(component, path, what, new java.awt.Dimension(1280, 800));
    }

    private static void capture(Component component, String path, String what, java.awt.Dimension size) {
        if (component == null || path == null || path.isEmpty()) {
            return;
        }
        try {
            component.setSize(size);
            layoutTree(component);
            component.validate();
            BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(),
                    BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            component.paint(graphics);
            graphics.dispose();
            ImageIO.write(image, "png", new File(path));
            LOG.info("selftest " + what + " image: " + path + " (" + image.getWidth() + "x" + image.getHeight()
                     + ", " + new File(path).length() + " bytes)");
        }
        catch (Throwable error) {
            LOG.warn("selftest: cannot capture the " + what + " image", error);
        }
    }

    private static void layoutTree(Component component) {
        component.doLayout();
        if (component instanceof java.awt.Container) {
            for (Component child : ((java.awt.Container) component).getComponents()) {
                layoutTree(child);
            }
        }
    }

    private static void expect(String what, boolean condition) {
        if (!condition) {
            throw new IllegalStateException("selftest: " + what);
        }
        LOG.info("selftest ok: " + what);
    }

    private static List<String> readSample() throws Exception {
        String path = System.getProperty(LOG_FILE);
        if (path == null || path.isEmpty()) {
            throw new IllegalStateException("missing -D" + LOG_FILE + "<path>");
        }
        return Files.readAllLines(new File(path).toPath(), StandardCharsets.UTF_8);
    }
}
