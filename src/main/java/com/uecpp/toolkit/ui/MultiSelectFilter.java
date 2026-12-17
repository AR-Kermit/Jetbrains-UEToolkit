package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;
import java.lang.ref.WeakReference;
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
    private final Map<T, WeakReference<JCheckBox>> levelBoxes = new LinkedHashMap<>();
    private final Set<String> exceptions = new HashSet<>();
    private Runnable save = () -> {};
    private java.util.function.Consumer<JBTextField> bindSearch = field -> {};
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
        for (T value : values) filter.choices.put(value, 0);
        filter.updateLabel();
        return filter;
    }

    public static MultiSelectFilter<String> searchable(String title, Runnable changed) {
        return new MultiSelectFilter<>(title, Function.identity(), null, changed, true);
    }

    /** Replacing the live counts does not reset the user's filter or fire a change event. */
    public void setCounts(Map<T, Integer> counts) {
        if (searchable) {
            choices.clear();
            choices.putAll(counts);
            updateLabel();
            return;
        }
        // Keep every fixed level in its original order, including levels with no current entries.
        choices.replaceAll((value, old) -> counts.getOrDefault(value, 0));
        levelBoxes.forEach((value, ref) -> {
            JCheckBox box = ref.get();
            if (box != null) box.setText(optionText(value, choices.get(value)));
        });
    }

    void bind(PropertiesComponent storage, String key) {
        bindSearch = field -> FilterState.bindText(storage, key + ".search", field);
        defaultOn = storage.getBoolean(key + ".default", true);
        var saved = storage.getList(key);
        exceptions.clear();
        if (saved != null) exceptions.addAll(saved);
        save = () -> {
            storage.setValue(key + ".default", defaultOn, true);
            storage.setList(key, java.util.List.copyOf(exceptions));
        };
        updateLabel();
    }

    private void notifyChanged() {
        save.run();
        changed.run();
    }

    public boolean includes(T value) { return defaultOn != exceptions.contains(value.toString()); }
    public boolean isFiltered() { return !defaultOn || !exceptions.isEmpty(); }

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

    private String optionText(T value, int count) {
        return label.apply(value) + "  (" + count + ")";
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
            box.setText(optionText(value, count));
            if (!searchable) levelBoxes.put(value, new WeakReference<>(box));
            box.setSelected(includes(value));
            box.setOpaque(false);
            box.setBorder(JBUI.Borders.empty(4, 6));
            if (color != null) box.setForeground(color.apply(value));
            box.addActionListener(e -> {
                if (box.isSelected() == defaultOn) exceptions.remove(value.toString());
                else exceptions.add(value.toString());
                // A changing list may temporarily omit saved values. Only explicit All/None clears them.
                if (!searchable && exceptions.size() == choices.size()) selectAll(!defaultOn);
                updateLabel();
                notifyChanged();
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
            bindSearch.accept(search);
            panel.add(search, BorderLayout.NORTH);
            JBScrollPane scroll = new JBScrollPane(list);
            scroll.setBorder(JBUI.Borders.empty());
            scroll.setPreferredSize(JBUI.size(280, Math.min(310, Math.max(60, boxes.size() * 28))));
            panel.add(scroll, BorderLayout.CENTER);
        } else {
            panel.add(list, BorderLayout.CENTER);
        }
        JPanel buttons = Controls.row(Controls.button(msg("filter.show.all"), () -> {
            selectAll(true);
            boxes.values().forEach(box -> box.setSelected(true));
            notifyChanged();
        }), Controls.button(msg("filter.hide.all"), () -> {
            selectAll(false);
            boxes.values().forEach(box -> box.setSelected(false));
            notifyChanged();
        }));
        panel.add(buttons, BorderLayout.SOUTH);
        return panel;
    }
}
