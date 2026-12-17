package com.uecpp.toolkit.ui;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import com.intellij.ui.DocumentAdapter;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.event.DocumentEvent;
import javax.swing.text.JTextComponent;

/** Project-local view preferences, independent of the lifetime of a build or tool window. */
public final class FilterState {
    private final PropertiesComponent storage;
    private final String prefix;

    public FilterState(Project project, String page) {
        storage = PropertiesComponent.getInstance(project);
        prefix = "com.uecpp.toolkit.filters." + page + ".";
    }

    public void bind(String name, JTextComponent field) {
        bindText(storage, prefix + name, field);
    }

    static void bindText(PropertiesComponent storage, String key, JTextComponent field) {
        field.setText(storage.getValue(key, ""));
        field.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override protected void textChanged(DocumentEvent e) {
                storage.setValue(key, field.getText(), "");
            }
        });
    }

    public void bind(String name, AbstractButton button) {
        String key = prefix + name;
        boolean initial = button.isSelected();
        button.setSelected(storage.getBoolean(key, initial));
        button.addItemListener(e -> storage.setValue(key, button.isSelected(), initial));
    }

    public void bind(String name, JComboBox<?> combo) {
        String key = prefix + name;
        int index = storage.getInt(key, 0);
        if (index >= 0 && index < combo.getItemCount()) combo.setSelectedIndex(index);
        combo.addActionListener(e -> storage.setValue(key, combo.getSelectedIndex(), 0));
    }

    public void bind(String name, MultiSelectFilter<?> filter) {
        filter.bind(storage, prefix + name);
    }
}
