package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Live checkbox filter. A selection is keyed by value, never by its position in a changing list. */
public final class MultiSelectFilter<T> extends JButton {
    private final String title;
    private final Function<T, String> label;
    private final Function<T, Color> color;
    private final Runnable changed;
    private final Map<T, Integer> choices = new LinkedHashMap<>();
    private final Set<T> exceptions = new HashSet<>();
    private boolean defaultOn = true;
    private final boolean searchable;

    private MultiSelectFilter(String title, Function<T, String> label, Function<T, Color> color,
                              Runnable changed, boolean searchable) {
        this.title = title;
        this.label = label;
        this.color = color;
        this.changed = changed;
        this.searchable = searchable;
        setToolTipText(title);
        addActionListener(e -> showOptions());
        updateLabel();
    }

    public static <T> MultiSelectFilter<T> fixed(String title, java.util.List<T> values,
                                                 Function<T, String> label, Function<T, Color> color, Runnable changed) {
        var filter = new MultiSelectFilter<>(title, label, color, changed, false);
        for (T value : values) filter.choices.put(value, null);
        filter.updateLabel();
        return filter;
    }

    public static MultiSelectFilter<String> searchable(String title, Runnable changed) {
        return new MultiSelectFilter<>(title, Function.identity(), null, changed, true);
    }

    /** Replacing the live counts does not reset the user's filter or fire a change event. */
    public void setCounts(Map<T, Integer> counts) {
        choices.clear();
        choices.putAll(counts);
        updateLabel();
    }

    public boolean includes(T value) { return defaultOn != exceptions.contains(value); }
    public boolean isFiltered() { return !defaultOn || !exceptions.isEmpty(); }

    public void reset() { selectAll(true); }

    private void selectAll(boolean on) {
        defaultOn = on;
        exceptions.clear();
        updateLabel();
    }

    private void updateLabel() {
        long selected = choices.keySet().stream().filter(this::includes).count();
        String summary = isFiltered() ? selected + "/" + choices.size()
                : searchable ? String.valueOf(choices.size()) : msg("filter.all");
        setText(title + "  " + summary + " ▾");
        setEnabled(!choices.isEmpty() || isFiltered());
    }

    private void showOptions() {
        JPanel panel = createOptions();
        JComponent focus = searchable ? (JComponent) panel.getComponent(0)
                : (JComponent) ((JPanel) panel.getComponent(0)).getComponent(0);
        JBPopupFactory.getInstance().createComponentPopupBuilder(panel, focus)
                .setRequestFocus(true).setFocusable(true).setCancelOnClickOutside(true)
                .createPopup().showUnderneathOf(this);
    }

    public JPanel createOptions() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        panel.setBorder(JBUI.Borders.empty(6));
        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        Map<T, JCheckBox> boxes = new LinkedHashMap<>();
        choices.forEach((value, count) -> {
            JCheckBox box = new JCheckBox();
            box.putClientProperty("html.disable", true);
            box.setText(label.apply(value) + (count == null ? "" : "  (" + count + ")"));
            box.setSelected(includes(value));
            box.setOpaque(false);
            box.setBorder(JBUI.Borders.empty(4, 6));
            if (color != null) box.setForeground(color.apply(value));
            box.addActionListener(e -> {
                if (box.isSelected() == defaultOn) exceptions.remove(value);
                else exceptions.add(value);
                if (choices.keySet().stream().noneMatch(this::includes)) selectAll(false);
                else if (!defaultOn && choices.keySet().stream().allMatch(this::includes)) reset();
                updateLabel();
                changed.run();
            });
            boxes.put(value, box);
            list.add(box);
        });
        if (searchable) {
            JLabel empty = Controls.muted(msg("filter.no.match", title));
            empty.setVisible(boxes.isEmpty());
            list.add(empty);
            JBTextField search = new JBTextField();
            search.getEmptyText().setText(msg("filter.search", title));
            search.getDocument().addDocumentListener(new com.intellij.ui.DocumentAdapter() {
                @Override protected void textChanged(javax.swing.event.DocumentEvent e) {
                    String query = search.getText().strip().toLowerCase(java.util.Locale.ROOT);
                    boxes.forEach((value, box) -> box.setVisible(label.apply(value).toLowerCase(java.util.Locale.ROOT).contains(query)));
                    empty.setVisible(boxes.values().stream().noneMatch(Component::isVisible));
                    list.revalidate();
                    list.repaint();
                }
            });
            panel.add(search, BorderLayout.NORTH);
            JBScrollPane scroll = new JBScrollPane(list);
            scroll.setBorder(JBUI.Borders.empty());
            scroll.setPreferredSize(JBUI.size(280, Math.min(310, Math.max(60, boxes.size() * 28))));
            panel.add(scroll, BorderLayout.CENTER);
        } else {
            panel.add(list, BorderLayout.CENTER);
        }
        JPanel buttons = Controls.row(Controls.button(msg("filter.show.all"), () -> {
            reset();
            boxes.values().forEach(box -> box.setSelected(true));
            changed.run();
        }), Controls.button(msg("filter.hide.all"), () -> {
            selectAll(false);
            boxes.values().forEach(box -> box.setSelected(false));
            changed.run();
        }));
        panel.add(buttons, BorderLayout.SOUTH);
        return panel;
    }
}
