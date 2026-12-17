package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.ui.JBColor;
import com.uecpp.buildprogress.core.LogEntry.Level;

import java.awt.Color;
import java.util.List;

/** One theme-aware palette and the same severity names across the log and diagnostics views. */
public final class LogStyle {
    private LogStyle() {}

    public static final String IGNORED_MARK = "⊘";

    public static String showIgnoredLabel(int count) {
        return msg("problems.show.ignored") + "  (" + count + ")";
    }

    public static String levelText(Level level, boolean ignored) {
        return label(level) + (ignored ? "  " + IGNORED_MARK : "");
    }

    public static Color color(Level level) {
        return switch (level) {
            case ERROR -> Controls.ERROR;
            case WARNING -> Controls.WARN;
            case DEBUG -> Controls.MUTED;
            default -> JBColor.foreground();
        };
    }

    public static String label(Level level) {
        return switch (level) {
            case ERROR -> msg("level.error");
            case WARNING -> msg("level.warning");
            case INFO -> msg("level.info");
            case DEBUG -> msg("level.debug");
            case OTHER -> msg("level.other");
        };
    }

    public static MultiSelectFilter<Level> buildFilter(Runnable changed) {
        return filter(changed, Level.ERROR, Level.WARNING, Level.INFO, Level.DEBUG, Level.OTHER);
    }

    public static MultiSelectFilter<Level> filter(Runnable changed, Level... levels) {
        var filter = MultiSelectFilter.fixed(msg("column.level"), List.of(levels),
                LogStyle::label, LogStyle::color, changed);
        filter.setToolTipText(msg("filter.severity"));
        return filter;
    }
}
