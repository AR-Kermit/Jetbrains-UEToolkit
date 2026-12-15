package com.uecpp.buildprogress.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.project.Project;
import com.intellij.ui.JBColor;
import com.uecpp.toolkit.ui.Controls;
import java.nio.file.Path;
import javax.swing.JButton;
import com.intellij.util.ui.JBUI;
import com.uecpp.buildprogress.UEBuildProgressService;
import com.uecpp.buildprogress.core.BuildSnapshot;
import com.uecpp.buildprogress.core.Fmt;
import com.uecpp.buildprogress.core.UbtOutputParser.Phase;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.util.StringJoiner;

final class BuildStrip extends JPanel {
    private static final Color MUTED = new JBColor(0x5B616C, 0xA8ADBD);
    private final JLabel status = new JLabel();
    private final JLabel target = new JLabel();
    private final JLabel count = new JLabel();
    private final JLabel detail = new JLabel();
    private final JLabel timing = new JLabel();
    private final ProgressBarComponent bar = new ProgressBarComponent();
    private final Timer animation = new Timer(50, e -> bar.advance());
    private BuildSnapshot build;
    private boolean showEta;

    BuildStrip(Project project) {
        super(new BorderLayout(0, JBUI.scale(8)));
        setBorder(JBUI.Borders.empty(10, 14, 8, 14));
        JPanel heading = new JPanel(new BorderLayout(JBUI.scale(14), 0));
        status.setFont(JBUI.Fonts.label().deriveFont(Font.BOLD));
        status.setIconTextGap(JBUI.scale(6));
        count.setFont(status.getFont());
        target.setFont(status.getFont());
        heading.add(status, BorderLayout.WEST);
        heading.add(target, BorderLayout.CENTER);
        JPanel commands = new JPanel(new BorderLayout(JBUI.scale(12), 0));
        commands.setOpaque(false);
        commands.add(count, BorderLayout.CENTER);
        Path json = UEBuildProgressService.unrealBuildToolLogPath();
        JButton open = new JButton(msg("build.open.log"), Icons.LOG);
        open.setEnabled(json != null);
        open.setToolTipText(json == null ? msg("build.no.path") : msg("build.open.log.tip", json.getParent()));
        open.addActionListener(e -> Controls.open(project, UEBuildProgressService.readableLog(json), 1));
        commands.add(open, BorderLayout.EAST);
        heading.add(commands, BorderLayout.EAST);
        add(heading, BorderLayout.NORTH);
        bar.setPreferredSize(JBUI.size(100, 6));
        add(bar, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout(JBUI.scale(12), 0));
        detail.setForeground(MUTED);
        timing.setForeground(MUTED);
        bottom.add(detail, BorderLayout.CENTER);
        bottom.add(timing, BorderLayout.EAST);
        add(bottom, BorderLayout.SOUTH);
        setToolTipText(String.valueOf(UEBuildProgressService.unrealBuildToolLogPath()));
    }

    void update(BuildSnapshot snapshot, boolean eta, boolean readError) {
        build = snapshot;
        showEta = eta;
        status.setIcon(null);
        switch (build.phase) {
            case IDLE -> status.setText(msg("build.idle"));
            case RUNNING -> { status.setText(msg("build.running")); status.setIcon(Icons.RUNNING); }
            case SUCCEEDED -> { status.setText(msg("build.success")); status.setIcon(Icons.SUCCESS); }
            case FAILED -> { status.setText(msg("build.failure")); status.setIcon(Icons.ERROR); }
            case CANCELLED -> status.setText(msg("build.cancelled.short"));
            case INCOMPLETE -> { status.setText(msg("build.unknown.short")); status.setIcon(Icons.WARNING); }
        }
        status.setForeground(ProgressBarComponent.color(build.phase));
        target.setText(build.subtitle);
        target.setToolTipText(build.subtitle.isEmpty() ? null : build.subtitle);
        count.setText(build.hasKnownTotal()
                ? build.done + " / " + build.total + "   ·   " + Fmt.percent(build.fraction()) : "");
        String message;
        if (readError) message = msg("build.retry");
        else if (UEBuildProgressService.unrealBuildToolLogPath() == null) message = msg("build.no.path");
        else if (!build.hasData()) message = msg("build.empty");
        else if (build.isActive()) message = build.currentAction.isEmpty() ? msg("build.preparing") : msg("build.latest", build.currentAction);
        else if (build.phase == Phase.SUCCEEDED && build.done > 0) {
            message = msg("build.summary", build.compileCount, build.linkCount, build.otherCount);
        } else message = switch (build.phase) {
            case INCOMPLETE -> msg("build.incomplete");
            case CANCELLED -> msg("build.cancelled");
            case SUCCEEDED -> build.upToDate ? msg("build.current") : msg("build.success");
            default -> build.statusText;
        };
        detail.setText(message);
        detail.setToolTipText(message);
        bar.setVisible(build.hasData() && (build.hasKnownTotal() || build.isActive() || build.phase == Phase.SUCCEEDED));
        bar.update(build);
        if (build.isActive() && !build.hasKnownTotal()) animation.start();
        else animation.stop();
        tick();
    }

    void tick() {
        StringJoiner parts = new StringJoiner("    ·    ");
        if (build.errorCount > 0) parts.add(msg("count.errors", build.errorCount));
        if (build.warningCount > 0) parts.add(msg("count.warnings", build.warningCount));
        if (build.hasData()) parts.add(msg("build.elapsed", Fmt.duration(build.elapsedMillis())));
        if (showEta && build.etaMillis > 0) parts.add(msg("build.eta", Fmt.duration(build.etaMillis)));
        timing.setText(parts.toString());
    }

    void dispose() { animation.stop(); }
}
