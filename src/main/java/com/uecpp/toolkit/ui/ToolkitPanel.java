package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataProvider;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import com.uecpp.buildprogress.UEBuildProgressService;
import com.uecpp.buildprogress.settings.UEBuildSettings;
import com.uecpp.buildprogress.ui.UEBuildPanel;
import com.uecpp.toolkit.ProjectSelection;
import com.uecpp.toolkit.model.UnrealProject;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;

/** Shared navigation and descriptor selection. Each tool retains its own filters. */
public final class ToolkitPanel extends JPanel implements Disposable, DataProvider {
    private static final String COLLAPSED_KEY = "com.arkermit.uetoolkit.sidebar.collapsed";
    private static final String VISIBLE_KEY = "com.arkermit.uetoolkit.sidebar.visible.";

    public enum Page {
        BUILD(msg("page.build"), "build"), RUNTIME(msg("page.runtime"), "runtime"),
        EDITOR(msg("page.editor"), "editor"), ASSIST(msg("page.assist"), "assist"),
        PACKAGE(msg("page.package"), "package"),
        CONFIG(msg("page.config"), "config");

        public final String label;
        final String icon;
        Page(String label, String icon) { this.label = label; this.icon = icon; }
        boolean initiallyVisible() { return this != PACKAGE && this != ASSIST; }
        public boolean inSidebar(Project project) {
            return PropertiesComponent.getInstance(project).getBoolean(VISIBLE_KEY + name(), initiallyVisible());
        }
        @Override public String toString() { return label; }
    }

    private final UEBuildProgressService service;
    private final Project project;
    private final UEBuildPanel build;
    private final ConfigPage config;
    private final RuntimePage runtime;
    private final EditorControlPage editor;
    private final GameAssistPage assist;
    private final PackagePage packaging;
    private final JPanel sidebar = new JPanel(new BorderLayout());
    private final JButton toggle = new JButton();
    private boolean collapsed;
    private Page activePage;
    private final JBList<Page> navigation = new JBList<>() {
        @Override public boolean getScrollableTracksViewportWidth() { return true; }

        @Override protected void processMouseEvent(MouseEvent event) {
            // Right-clicking another row must not navigate to it before the popup opens.
            if (event.isPopupTrigger() || SwingUtilities.isRightMouseButton(event)) {
                if (event.isPopupTrigger()) {
                    int row = locationToIndex(event.getPoint());
                    showSidebarMenu(event, row < 0 ? null : getModel().getElementAt(row));
                }
                return;
            }
            super.processMouseEvent(event);
        }

        @Override public String getToolTipText(MouseEvent event) {
            int row = locationToIndex(event.getPoint());
            if (row < 0) return null;
            Page item = getModel().getElementAt(row);
            if (item == Page.BUILD && collapsed) return item.label + " · " + indicator.getText();
            return collapsed ? item.label : null;
        }

        @Override public int locationToIndex(Point point) {
            // JList normally returns the nearest row even below the last item.
            int row = super.locationToIndex(point);
            Rectangle bounds = row < 0 ? null : getCellBounds(row, row);
            return bounds != null && bounds.contains(point) ? row : -1;
        }
    };
    private final CardLayout cards = new CardLayout();
    private final JPanel host = new JPanel(cards);
    private final JLabel empty = Controls.muted(msg("project.discover"));
    private final JLabel indicator = Controls.muted("");
    private final JButton projectName = new JButton(msg("project.select"));
    private final Runnable onBuild = this::updateIndicator;
    private Future<?> job;
    private int revision;
    private UnrealProject index;
    private boolean loading;
    private boolean disposed;

    public ToolkitPanel(UEBuildProgressService service) {
        super(new BorderLayout());
        this.service = service;
        project = service.getProject();
        build = new UEBuildPanel(service);
        runtime = new RuntimePage(service);
        editor = new EditorControlPage(project);
        assist = new GameAssistPage(project);
        packaging = new PackagePage(project, busy -> projectName.setEnabled(!busy));
        config = new ConfigPage(project, this::reload);
        host.add(build, Page.BUILD.name());
        host.add(runtime, Page.RUNTIME.name());
        host.add(editor, Page.EDITOR.name());
        host.add(assist, Page.ASSIST.name());
        host.add(packaging, Page.PACKAGE.name());
        host.add(config, Page.CONFIG.name());
        host.add(emptyState(), "EMPTY");
        host.add(new JLabel(msg("sidebar.empty"), SwingConstants.CENTER), "NO_TOOLS");
        setupSidebar();
        add(sidebar, BorderLayout.WEST);
        add(host, BorderLayout.CENTER);
        navigation.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting() || navigation.getSelectedValue() == null) return;
            activePage = navigation.getSelectedValue();
            display();
        });
        service.addListener(onBuild);
        setCollapsed(PropertiesComponent.getInstance(project).getBoolean(COLLAPSED_KEY, false));
        Page preferred = service.snapshot().isActive() && Page.BUILD.inSidebar(project)
                ? Page.BUILD : UEBuildSettings.getInstance().startPage();
        rebuildSidebar(preferred, 0);
        reload();
    }

    private void setupSidebar() {
        sidebar.setBorder(JBUI.Borders.customLineRight(new JBColor(0xDADDE3, 0x393D45)));
        projectName.setIcon(IconLoader.getIcon("/icons/toolkit.svg", getClass()));
        projectName.setIconTextGap(JBUI.scale(6));
        projectName.setFont(JBUI.Fonts.label().deriveFont(Font.BOLD));
        projectName.setPreferredSize(JBUI.size(40, 36));
        projectName.setContentAreaFilled(false);
        projectName.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        projectName.addActionListener(e -> {
            JPopupMenu menu = new JPopupMenu();
            menu.add(msg("project.choose")).addActionListener(event -> chooseProject());
            menu.add(msg("project.auto")).addActionListener(event -> scan(null, true));
            menu.show(projectName, 0, projectName.getHeight());
        });
        sidebar.add(projectName, BorderLayout.NORTH);
        navigation.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        navigation.getEmptyText().clear();
        navigation.setFixedCellHeight(JBUI.scale(30));
        ToolTipManager.sharedInstance().registerComponent(navigation);
        navigation.setOpaque(false);
        navigation.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int row,
                                                                       boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, row, selected, focus);
                Page item = (Page) value;
                setIcon(IconLoader.getIcon("/icons/" + item.icon + ".svg", ToolkitPanel.class));
                setText(collapsed ? "" : item.label);
                getAccessibleContext().setAccessibleName(item.label);
                setHorizontalAlignment(collapsed ? SwingConstants.CENTER : SwingConstants.LEFT);
                setIconTextGap(JBUI.scale(7));
                setOpaque(selected);
                setBorder(JBUI.Borders.empty(2, collapsed ? 0 : 9));
                if (selected) {
                    setBackground(new JBColor(0xDAE9FC, 0x253E60));
                    setForeground(new JBColor(0x174887, 0xDDEBFF));
                } else setForeground(JBColor.foreground());
                return this;
            }
        });
        var scroll = new JBScrollPane(navigation, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(JBUI.Borders.empty());
        sidebar.add(scroll, BorderLayout.CENTER);
        indicator.setFont(JBUI.Fonts.smallFont());
        indicator.setBorder(JBUI.Borders.emptyLeft(9));
        toggle.setPreferredSize(JBUI.size(38, 30));
        toggle.setBorder(JBUI.Borders.empty());
        toggle.setContentAreaFilled(false);
        toggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        toggle.addActionListener(e -> {
            setCollapsed(!collapsed);
            PropertiesComponent.getInstance(project).setValue(COLLAPSED_KEY, collapsed, false);
        });
        JPanel footer = new JPanel(new BorderLayout());
        footer.add(indicator, BorderLayout.CENTER);
        footer.add(toggle, BorderLayout.EAST);
        sidebar.add(footer, BorderLayout.SOUTH);
        var blankMenu = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) showSidebarMenu(e, null); }
            @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) showSidebarMenu(e, null); }
        };
        for (var area : List.of(sidebar, scroll.getViewport(), footer, indicator)) area.addMouseListener(blankMenu);
    }

    private void showSidebarMenu(MouseEvent event, Page clicked) {
        var menu = new JPopupMenu();
        if (clicked != null) {
            menu.add(msg("sidebar.hide", clicked.label)).addActionListener(e -> setVisibleInSidebar(clicked, false));
            menu.addSeparator();
        }
        for (Page page : Page.values()) {
            var item = new JCheckBoxMenuItem(page.label, page.inSidebar(project));
            item.addActionListener(e -> setVisibleInSidebar(page, item.isSelected()));
            menu.add(item);
        }
        menu.show(event.getComponent(), event.getX(), event.getY());
    }

    private void setVisibleInSidebar(Page page, boolean visible) {
        PropertiesComponent.getInstance(project).setValue(VISIBLE_KEY + page.name(), visible, page.initiallyVisible());
        rebuildSidebar(activePage, Math.max(0, navigation.getSelectedIndex()));
    }

    private void rebuildSidebar(Page preferred, int fallbackIndex) {
        Page[] pages = Arrays.stream(Page.values()).filter(page -> page.inSidebar(project)).toArray(Page[]::new);
        navigation.setListData(pages);
        if (pages.length == 0) select(null);
        else if (preferred != null && preferred.inSidebar(project)) select(preferred);
        else select(pages[Math.min(fallbackIndex, pages.length - 1)]);
    }

    private void setCollapsed(boolean value) {
        collapsed = value;
        sidebar.setPreferredSize(JBUI.size(collapsed ? 40 : 151, 156));
        toggle.setIcon(collapsed ? AllIcons.General.ChevronRight : AllIcons.General.ChevronLeft);
        String label = collapsed ? msg("sidebar.expand") : msg("sidebar.collapse");
        toggle.setToolTipText(label);
        toggle.getAccessibleContext().setAccessibleName(label);
        updateProjectButton();
        updateIndicator();
        revalidate();
        repaint();
    }

    private void updateProjectButton() {
        String label = index == null ? msg("project.select") : index.name() + " ▾";
        projectName.setText(collapsed ? "" : label);
        projectName.setHorizontalAlignment(collapsed ? SwingConstants.CENTER : SwingConstants.LEFT);
        projectName.setBorder(collapsed ? JBUI.Borders.empty() : JBUI.Borders.empty(0, 9, 0, 3));
        projectName.getAccessibleContext().setAccessibleName(label);
        projectName.setToolTipText(index == null ? msg("project.tooltip") : index.descriptor().toString());
    }

    private void updateIndicator() {
        var state = service.snapshot();
        indicator.setText(switch (state.phase) {
            case IDLE -> msg("build.wait");
            case RUNNING -> state.hasKnownTotal() ? msg("build.progress", state.done, state.total) : msg("build.busy");
            case FAILED -> msg("build.failure");
            case CANCELLED -> msg("build.cancelled");
            case SUCCEEDED -> msg("build.success");
            case INCOMPLETE -> msg("build.unknown");
        });
        indicator.setForeground(switch (state.phase) {
            case RUNNING -> Controls.ACCENT;
            case SUCCEEDED -> Controls.GOOD;
            case FAILED -> Controls.ERROR;
            default -> Controls.MUTED;
        });
        indicator.setVisible(!collapsed && activePage != Page.BUILD && Page.BUILD.inSidebar(project));
    }

    private JPanel emptyState() {
        JPanel state = new JPanel(new GridBagLayout());
        JPanel content = new JPanel(new BorderLayout(0, JBUI.scale(12)));
        empty.setHorizontalAlignment(SwingConstants.CENTER);
        content.add(empty, BorderLayout.NORTH);
        var buttons = Controls.row(Controls.button(msg("project.browse"), this::chooseProject),
                Controls.button(msg("project.retry"), () -> scan(null, true)));
        ((FlowLayout) buttons.getLayout()).setAlignment(FlowLayout.CENTER);
        content.add(buttons, BorderLayout.CENTER);
        state.add(content);
        return state;
    }

    private void chooseProject() {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, false, false, false, false, false)
                .withTitle(msg("project.dialog")).withFileFilter(file -> "uproject".equalsIgnoreCase(file.getExtension()));
        FileChooser.chooseFile(descriptor, project, null, file -> scan(Path.of(file.getPath()), false));
    }

    private void reload() { scan(null, false); }

    private void scan(Path requested, boolean reset) {
        if (reset) ProjectSelection.remember(project, null);
        int generation = ++revision;
        if (job != null) job.cancel(true);
        loading = true;
        empty.setText(msg("project.loading"));
        display();
        job = AppExecutorUtil.getAppExecutorService().submit(() -> {
            try {
                List<Path> candidates = requested == null ? ProjectSelection.candidates(project) : List.of(requested);
                if (candidates.size() != 1) {
                    finish(generation, null, candidates.isEmpty() ? msg("project.not.found")
                            : msg("project.multiple", candidates.size()), false);
                    return;
                }
                UnrealProject result = UnrealProject.load(candidates.getFirst());
                finish(generation, result, "", requested != null);
            } catch (CancellationException ignored) {
                // A newer choice superseded this scan.
            } catch (UnrealProject.DescriptorException e) {
                finish(generation, null, e.invalid ? msg("project.invalid") : msg("project.missing"), false);
            } catch (Exception e) {
                finish(generation, null, msg("project.read.error", e.getMessage()), false);
            }
        });
    }

    private void finish(int generation, UnrealProject result, String message, boolean remember) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed || project.isDisposed() || generation != revision) return;
            loading = false;
            index = result;
            editor.showProject(result);
            assist.showProject(result);
            empty.setText(message);
            updateProjectButton();
            if (result != null) {
                if (remember) ProjectSelection.remember(project, result.descriptor());
                packaging.showProject(result);
                runtime.showProject(result);
                config.showProject(result);
            }
            display();
        });
    }

    private void display() {
        Page page = activePage;
        updateIndicator();
        if (page == null) {
            cards.show(host, "NO_TOOLS");
            return;
        }
        if (page == Page.EDITOR) editor.refresh();
        cards.show(host, page == Page.BUILD || page == Page.EDITOR || (index != null && !loading) ? page.name() : "EMPTY");
    }

    public void select(@Nullable Page page) {
        // Tools menu and shortcuts can open a hidden page without changing the sidebar preference.
        activePage = page;
        if (page != null && page.inSidebar(project)) navigation.setSelectedValue(page, true);
        else navigation.clearSelection();
        display();
    }

    public boolean isBuildSelected() { return activePage == Page.BUILD; }

    public void selectBuild(UEBuildProgressService.View view) {
        select(Page.BUILD);
        if (view != null) build.select(view);
    }

    @Override public @Nullable Object getData(@NotNull String dataId) {
        return CommonDataKeys.PROJECT.is(dataId) ? project : null;
    }

    @Override public void dispose() {
        disposed = true;
        ToolTipManager.sharedInstance().unregisterComponent(navigation);
        if (job != null) job.cancel(true);
        service.removeListener(onBuild);
        editor.dispose();
        assist.dispose();
        packaging.dispose();
        runtime.dispose();
        build.dispose();
    }
}
