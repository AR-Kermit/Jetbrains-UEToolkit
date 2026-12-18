package com.uecpp.toolkit.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.uecpp.toolkit.ProjectSelection;
import com.uecpp.toolkit.model.SourceLink;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;

public final class LogLinks {
    private static final Object LINK = new Object();
    private LogLinks() {}

    public static void append(StyledDocument document, String text, AttributeSet style) throws BadLocationException {
        int start = 0;
        for (var link : SourceLink.find(text)) {
            if (link.start() > start) document.insertString(document.getLength(), text.substring(start, link.start()), style);
            var attrs = new SimpleAttributeSet(style);
            attrs.addAttribute(LINK, link);
            StyleConstants.setUnderline(attrs, true);
            StyleConstants.setForeground(attrs, Controls.ACCENT);
            document.insertString(document.getLength(), text.substring(link.start(), link.end()), attrs);
            start = link.end();
        }
        if (start < text.length()) document.insertString(document.getLength(), text.substring(start), style);
    }

    public static void install(JTextPane pane, Project project, Supplier<Path> projectRoot, Supplier<Path> engineRoot) {
        var mouse = new MouseAdapter() {
            private SourceLink at(MouseEvent e) {
                int offset = pane.viewToModel2D(e.getPoint());
                if (offset < 0 || offset >= pane.getDocument().getLength()) return null;
                return (SourceLink) pane.getStyledDocument().getCharacterElement(offset).getAttributes().getAttribute(LINK);
            }
            @Override public void mouseMoved(MouseEvent e) {
                pane.setCursor(Cursor.getPredefinedCursor(at(e) == null ? Cursor.TEXT_CURSOR : Cursor.HAND_CURSOR));
            }
            @Override public void mouseClicked(MouseEvent e) {
                var link = at(e);
                if (link == null || !SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 1) return;
                Path root = projectRoot.get(), engine = engineRoot.get();
                AppExecutorUtil.getAppExecutorService().execute(() -> {
                    Path target = resolve(project, link.file(), root, engine);
                    if (target == null || project.isDisposed()) return;
                    var file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(target);
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (project.isDisposed()) return;
                        if (file == null) Controls.open(project, target, link.line());
                        else new OpenFileDescriptor(project, file, Math.max(0, link.line() - 1),
                                Math.max(0, link.column() - 1)).navigate(true);
                    });
                });
            }
        };
        pane.addMouseListener(mouse);
        pane.addMouseMotionListener(mouse);
    }

    private static Path resolve(Project project, String name, Path root, Path engine) {
        try {
            Path file = Path.of(name);
            if (file.isAbsolute()) return file.normalize();
            Path descriptor = null;
            if (root == null) {
                var projects = ProjectSelection.candidates(project);
                if (projects.size() == 1) {
                    descriptor = projects.getFirst();
                    root = descriptor.getParent();
                }
                else if (project.getBasePath() != null) root = Path.of(project.getBasePath());
            }
            if (root == null) return null;
            Path result = root.resolve(file).normalize();
            if (Files.isRegularFile(result)) return result;
            if (engine == null && descriptor != null) engine = com.uecpp.toolkit.model.PackagePlan.detectEngine(descriptor);
            if (engine != null) {
                for (var base : new Path[]{engine, engine.resolve("Engine"), engine.resolve("Engine/Source")}) {
                    var candidate = base.resolve(file).normalize();
                    if (Files.isRegularFile(candidate)) return candidate;
                }
            }
            return result;
        } catch (java.nio.file.InvalidPathException invalid) {
            return null;
        }
    }
}
