package com.uecpp.buildprogress.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.CustomStatusBarWidget;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;
import com.uecpp.buildprogress.UEBuildProgressService;
import com.uecpp.buildprogress.UEBuildUi;
import com.uecpp.buildprogress.core.BuildSnapshot;
import com.uecpp.buildprogress.core.Fmt;
import com.uecpp.buildprogress.core.UbtOutputParser;
import org.jetbrains.annotations.NotNull;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * Status bar entry with the "UE 23/66" counter and a thin progress bar.
 *
 * <p>Implemented as a {@link CustomStatusBarWidget} with plain Swing components instead of a text presentation:
 * the presentation API of this platform version returns Kotlin function types, which are awkward from Java, and a
 * custom component also lets us hide the bar while no build runs and animate it while the action total is still
 * unknown.</p>
 */
public final class UEBuildStatusBarWidget implements CustomStatusBarWidget {
    public static final String ID = "UEBuildProgress";
    private static final int BAR_WIDTH = 64;
    private static final int BAR_HEIGHT = 6;
    private static final int ANIMATION_DELAY = 60;

    private static final Color IDLE = JBColor.namedColor("Component.infoForeground", new JBColor(0x7A7E85, 0x8C9099));
    private static final Color RUNNING = JBColor.namedColor("ProgressBar.progressColor", new JBColor(0x3574F0, 0x548AF7));
    private static final Color FAILED = JBColor.namedColor("Component.errorFocusColor", new JBColor(0xC7222D, 0xDB5C5C));
    private static final Color DONE = JBColor.namedColor("Component.successForeground", new JBColor(0x1F8B4C, 0x62B543));

    private final Project project;
    private final JLabel label = new JLabel();
    private final ProgressBarComponent bar = new ProgressBarComponent();
    private final JPanel component = new JPanel();
    private final Timer animation = new Timer(ANIMATION_DELAY, e -> bar.advance());
    private final Runnable listener = this::updateText;

    public UEBuildStatusBarWidget(@NotNull Project project) {
        this.project = project;
        label.setBorder(JBUI.Borders.empty(0, 6, 0, 0));
        label.setOpaque(false);
        label.setAlignmentY(Component.CENTER_ALIGNMENT);
        label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        label.setToolTipText(msg("status.toggle"));
        MouseAdapter click = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                UEBuildUi.toggleToolWindow(project);
            }
        };
        label.addMouseListener(click);
        bar.setPreferredSize(new Dimension(JBUI.scale(BAR_WIDTH), JBUI.scale(BAR_HEIGHT)));
        bar.setMaximumSize(new Dimension(JBUI.scale(BAR_WIDTH), JBUI.scale(BAR_HEIGHT)));
        bar.setMinimumSize(new Dimension(JBUI.scale(BAR_WIDTH), JBUI.scale(BAR_HEIGHT)));
        bar.setAlignmentY(Component.CENTER_ALIGNMENT);
        bar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        bar.addMouseListener(click);
        bar.setVisible(false);
        component.setLayout(new BoxLayout(component, BoxLayout.X_AXIS));
        component.setOpaque(false);
        component.add(label);
        component.add(Box.createHorizontalStrut(JBUI.scale(6)));
        component.add(bar);
        component.setBorder(JBUI.Borders.empty(0, JBUI.scale(2), 0, JBUI.scale(6)));
    }

    @Override
    public @NotNull String ID() {
        return ID;
    }

    @Override
    public void install(@NotNull StatusBar statusBar) {
        UEBuildProgressService service = UEBuildProgressService.getInstance(project);
        if (service != null) {
            service.addListener(listener);
        }
        updateText();
    }

    @Override
    public @NotNull JComponent getComponent() {
        return component;
    }

    @Override
    public void dispose() {
        animation.stop();
        UEBuildProgressService service = UEBuildProgressService.getInstance(project);
        if (service != null) {
            service.removeListener(listener);
        }
    }

    private void updateText() {
        UEBuildProgressService service = UEBuildProgressService.getInstance(project);
        if (service == null) {
            return;
        }
        BuildSnapshot snapshot = service.snapshot();
        String text;
        Color color;
        boolean running = snapshot.phase == UbtOutputParser.Phase.RUNNING && snapshot.isActive();
        if (!snapshot.hasData() && !snapshot.isActive()) {
            text = "";
            color = IDLE;
        } else if (running) {
            text = snapshot.hasKnownTotal() ? "UE " + snapshot.done + "/" + snapshot.total : msg("status.running");
            color = RUNNING;
        } else if (snapshot.phase == UbtOutputParser.Phase.FAILED) {
            text = msg("status.failed");
            color = FAILED;
        } else if (snapshot.phase == UbtOutputParser.Phase.CANCELLED) {
            text = msg("status.cancelled");
            color = IDLE;
        } else if (snapshot.phase == UbtOutputParser.Phase.INCOMPLETE) {
            text = msg("status.unknown");
            color = IDLE;
        } else {
            text = "UE " + (snapshot.hasKnownTotal() ? snapshot.done + "/" + snapshot.total : msg("build.success"))
                    + (snapshot.elapsedMillis() > 0 ? " · " + Fmt.shortDuration(snapshot.elapsedMillis()) : "");
            color = snapshot.errorCount > 0 ? FAILED : DONE;
        }
        label.setText(text);
        label.setForeground(color);

        bar.setVisible(running);
        bar.update(snapshot);
        if (running && !snapshot.hasKnownTotal()) {
            if (!animation.isRunning()) {
                animation.start();
            }
        } else {
            animation.stop();
        }

        if (snapshot.isActive()) {
            label.setToolTipText(snapshot.currentAction.isEmpty()
                    ? msg("status.running")
                    : msg("build.latest", snapshot.currentAction));
        } else {
            label.setToolTipText(msg("status.toggle"));
        }
        component.revalidate();
        component.repaint();
    }

    /** Called when the look and feel changes; the label colors are theme aware already. */
    void refresh() {
        ApplicationManager.getApplication().invokeLater(this::updateText);
    }
}
