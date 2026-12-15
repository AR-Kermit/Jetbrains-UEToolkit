package com.uecpp.toolkit.ui;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Controls {
    static final Color MUTED = new JBColor(0x626B78, 0xA7AFBE);
    static final Color ACCENT = new JBColor(0x175EB5, 0x80B4FF);
    static final Color GOOD = new JBColor(0x17704C, 0x63CFAC);
    static final Color WARN = new JBColor(0x9A5D00, 0xF2B55F);
    static final Color ERROR = new JBColor(0xB42635, 0xFF8589);
    private Controls() {}

    static JButton button(String text, Runnable action) {
        JButton button = new JButton(text);
        button.addActionListener(e -> action.run());
        return button;
    }

    static JPanel row(JComponent... children) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(6), 0));
        row.setOpaque(false);
        for (var child : children) row.add(child);
        return row;
    }

    static JLabel muted(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(MUTED);
        return label;
    }

    static JPanel heading(JLabel title, JLabel subtitle, JComponent... commands) {
        title.setFont(JBUI.Fonts.label().deriveFont(Font.BOLD, JBUI.Fonts.label().getSize2D() + 2));
        JPanel labels = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        labels.add(title, BorderLayout.NORTH);
        labels.add(subtitle, BorderLayout.SOUTH);
        JPanel header = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        header.setBorder(JBUI.Borders.empty(10, 14, 6, 6));
        header.add(labels, BorderLayout.CENTER);
        header.add(row(commands), BorderLayout.EAST);
        return header;
    }

    static void copy(String value) {
        CopyPasteManager.getInstance().setContents(new StringSelection(value));
    }

    public static void open(Project project, Path path, int line) {
        if (project.isDisposed()) return;
        var file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path);
        if (file == null) {
            Messages.showInfoMessage(project, msg("file.missing", path), "UE Toolkit");
            return;
        }
        new OpenFileDescriptor(project, file, Math.max(0, line - 1), 0).navigate(true);
    }

    static void folder(Project project, Path directory) {
        try {
            if (!Files.isDirectory(directory)) throw new java.io.IOException();
            Desktop.getDesktop().open(directory.toFile());
        } catch (Exception e) {
            Messages.showInfoMessage(project, msg("folder.error", directory), "UE Toolkit");
        }
    }
}
