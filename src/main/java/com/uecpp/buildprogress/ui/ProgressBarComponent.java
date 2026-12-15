package com.uecpp.buildprogress.ui;

import com.intellij.ui.JBColor;
import com.uecpp.buildprogress.core.BuildSnapshot;
import com.uecpp.buildprogress.core.UbtOutputParser.Phase;
import com.intellij.util.ui.JBUI;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.RoundRectangle2D;

/**
 * Hand painted progress bar.
 *
 * <p>A plain {@link javax.swing.JProgressBar} is either determinate with a theme specific look or a
 * bouncing indeterminate animation that cannot be combined with a real fraction, and UBT gives us a
 * fraction only after the first action finished. This component draws both states itself.</p>
 */
public final class ProgressBarComponent extends JComponent {
    private static final Color TRACK = JBColor.namedColor("ProgressBar.trackColor", new JBColor(0xDFE1E5, 0x393B40));
    private static final Color ACCENT = JBColor.namedColor("ProgressBar.progressColor", new JBColor(0x3574F0, 0x548AF7));
    private static final Color SUCCESS = JBColor.namedColor("ProgressBar.finishedColor", new JBColor(0x1F8B4C, 0x62B543));
    private static final Color FAILURE = JBColor.namedColor("ProgressBar.failedColor", new JBColor(0xDB3B4B, 0xDB5C5C));

    private double fraction = -1;
    private Phase state = Phase.IDLE;
    private float phase;

    static Color color(Phase phase) {
        return switch (phase) {
            case RUNNING -> ACCENT;
            case SUCCEEDED -> SUCCESS;
            case FAILED -> FAILURE;
            case CANCELLED, INCOMPLETE -> new JBColor(0x986000, 0xE7AD52);
            case IDLE -> JBColor.foreground();
        };
    }

    void update(BuildSnapshot snapshot) {
        state = snapshot.phase;
        fraction = state == Phase.SUCCEEDED ? 1.0 : snapshot.fraction();
        repaint();
    }

    /** Advances the indeterminate animation; called from the UI timer. */
    public void advance() {
        phase = (phase + 0.025f) % 2;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = height;
            g.setColor(TRACK);
            g.fillRoundRect(0, 0, width, height, arc, arc);

            if (fraction < 0 || fraction == 0) {
                if (state == Phase.RUNNING && fraction < 0) {
                    int segment = Math.max(JBUI.scale(48), width / 4);
                    int x = Math.round((width - segment) * (1 - Math.abs(phase - 1)));
                    Shape clip = new RoundRectangle2D.Float(0, 0, width, height, arc, arc);
                    g.clip(clip);
                    g.setColor(ACCENT);
                    g.fillRoundRect(x, 0, segment, height, arc, arc);
                }
                return;
            }

            int filled = Math.max(Math.round(width * (float) Math.min(1.0, fraction)), height);
            g.setColor(color(state));
            g.fillRoundRect(0, 0, filled, height, arc, arc);
        } finally {
            g.dispose();
        }
    }
}
