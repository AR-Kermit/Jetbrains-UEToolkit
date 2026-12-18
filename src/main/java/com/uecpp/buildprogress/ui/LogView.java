package com.uecpp.buildprogress.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import com.uecpp.buildprogress.core.Fmt;
import com.uecpp.buildprogress.core.LogEntry;
import com.uecpp.buildprogress.core.LogEntry.Level;
import com.intellij.openapi.project.Project;
import com.uecpp.toolkit.ui.FilterState;
import com.uecpp.toolkit.ui.LogStyle;
import com.uecpp.toolkit.ui.LogLinks;
import com.uecpp.toolkit.ui.MultiSelectFilter;

import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Font;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;

/** Live tail of the UnrealBuildTool JSON log, with search and level filtering. */
public final class LogView extends JPanel {
    private static final int MAX_DISPLAYED_LINES = 5000;

    private final JTextPane area = new JTextPane() {
        @Override public boolean getScrollableTracksViewportWidth() {
            return getParent() == null || getUI().getPreferredSize(this).width <= getParent().getWidth();
        }
    };
    private final com.intellij.ui.components.JBTextField search = ViewControls.search(msg("log.search"), this::filterChanged);
    private final MultiSelectFilter<Level> level = LogStyle.buildFilter(this::filterChanged);
    private final JCheckBox follow = new JCheckBox(msg("log.follow"), true);
    private final JLabel countLabel = new JLabel();
    private List<LogEntry> previous = List.of();
    private final java.util.EnumMap<Level, Integer> counts = new java.util.EnumMap<>(Level.class);
    private int matches;
    private final ArrayDeque<Integer> lengths = new ArrayDeque<>();

    public LogView(Project project) {
        this(project, "log", () -> null, () -> null);
    }

    public LogView(Project project, String page, java.util.function.Supplier<java.nio.file.Path> root,
                   java.util.function.Supplier<java.nio.file.Path> engine) {
        super(new BorderLayout());
        var state = new FilterState(project, page);
        state.bind("level", level);
        state.bind("follow", follow);
        state.bind("search", search);
        level.setToolTipText(msg("log.filter"));
        follow.addActionListener(e -> scrollToEnd());
        add(ViewControls.toolbar(countLabel, level, search, follow), BorderLayout.NORTH);
        area.setEditable(false);
        LogLinks.install(area, project, root, engine);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.scale(13)));
        area.setBorder(JBUI.Borders.empty(6, 10));
        if (area.getCaret() instanceof javax.swing.text.DefaultCaret caret) {
            caret.setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        add(new JBScrollPane(area), BorderLayout.CENTER);
    }

    private void filterChanged() {
        render(previous, 0);
    }

    public void update(List<LogEntry> entries) {
        // LogEntry objects survive eviction of older records. Locate the previous tail
        // so a full ring buffer still only appends the new suffix to the Swing document.
        int size = previous.size();
        int overlap = size == 0 ? 0 : entries.lastIndexOf(previous.get(size - 1)) + 1;
        if (overlap == size && size > 0 && size == entries.size()) return;
        render(entries, overlap);
        previous = entries;
    }

    // Search the entire retained log. Keep only the last 5,000 matches in the text document.
    private void render(List<LogEntry> entries, int start) {
        String query = search.getText().trim().toLowerCase(Locale.ROOT);
        if (start == 0) {
            counts.clear();
            matches = 0;
            lengths.clear();
        }
        ArrayDeque<LogEntry> pending = new ArrayDeque<>();
        int drop = 0;
        if (start > 0) {
            for (int i = 0; i < previous.size() - start; i++) {
                LogEntry expired = previous.get(i);
                counts.merge(expired.level, -1, Integer::sum);
                if (!accept(expired, query)) continue;
                if (matches == lengths.size()) drop += lengths.removeFirst();
                matches--;
            }
        }
        for (int i = start; i < entries.size(); i++) {
            LogEntry entry = entries.get(i);
            counts.merge(entry.level, 1, Integer::sum);
            if (!accept(entry, query)) continue;
            matches++;
            pending.addLast(entry);
            if (pending.size() > MAX_DISPLAYED_LINES) pending.removeFirst();
        }
        level.setCounts(counts);
        while (lengths.size() + pending.size() > MAX_DISPLAYED_LINES) drop += lengths.removeFirst();
        StyledDocument doc = area.getStyledDocument();
        try {
            doc.remove(0, start == 0 ? doc.getLength() : drop);
            // Batch adjacent entries with the same level into one document edit.
            StringBuilder run = new StringBuilder();
            while (!pending.isEmpty()) {
                Level severity = pending.getFirst().level;
                do {
                    int before = run.length();
                    run.append(format(pending.removeFirst())).append('\n');
                    lengths.addLast(run.length() - before);
                } while (!pending.isEmpty() && pending.getFirst().level == severity);
                var attributes = new SimpleAttributeSet();
                StyleConstants.setForeground(attributes, LogStyle.color(severity));
                LogLinks.append(doc, run.toString(), attributes);
                run.setLength(0);
            }
        } catch (BadLocationException e) {
            throw new IllegalStateException("Unexpected log document offset", e);
        }
        String summary = query.isEmpty() && !level.isFiltered()
                ? msg("count.rows", matches) : msg("count.match", matches, entries.size());
        countLabel.setText(summary + (matches > MAX_DISPLAYED_LINES ? "  ·  " + msg("log.limit") : ""));
        scrollToEnd();
    }

    private void scrollToEnd() {
        if (follow.isSelected()) area.setCaretPosition(area.getDocument().getLength());
    }

    private boolean accept(LogEntry entry, String text) {
        return level.includes(entry.level) && (text.isEmpty() || entry.text.toLowerCase(Locale.ROOT).contains(text));
    }

    private static String format(LogEntry entry) {
        String prefix = entry.timeMillis > 0 ? Fmt.clock(entry.timeMillis) + "  " : "";
        return prefix + entry.text;
    }

}
