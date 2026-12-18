package com.uecpp.toolkit.assist;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.function.Consumer;

/** Standalone bootstrap, without Rider, IntelliJ classes or RiderLink. */
public final class GameAssistDesktop implements AssistPanel.Launcher, AssistPanel.Preferences {
    private final ResourceBundle strings = ResourceBundle.getBundle("messages.UEToolkitBundle");
    private final JFrame frame = new JFrame(strings.getString("page.assist"));
    private final Path settings = Path.of(System.getProperty("user.home"), ".ue-toolkit", "assist.properties");
    private final Properties prefs = new Properties();
    private JDialog pairing;
    private Path file;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); }
            catch (ReflectiveOperationException | UnsupportedLookAndFeelException ignored) { /* Swing fallback */ }
            new GameAssistDesktop().show();
        });
    }

    private void show() {
        try {
            if (Files.isRegularFile(settings)) try (var stream = Files.newInputStream(settings)) { prefs.load(stream); }
        } catch (IOException e) { JOptionPane.showMessageDialog(frame, e.getMessage()); }
        var panel = new AssistPanel(strings::getString, this, this);
        frame.setContentPane(panel);
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) {
                panel.dispose();
                try {
                    Files.createDirectories(settings.getParent());
                    try (var stream = Files.newOutputStream(settings)) { prefs.store(stream, "UE Toolkit Game Assist"); }
                } catch (IOException e) { JOptionPane.showMessageDialog(null, e.getMessage()); }
            }
        });
        frame.setSize(1120, 690);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    @Override public String read(String key) { return prefs.getProperty(key, ""); }
    @Override public void write(String key, String value) { prefs.setProperty(key, value); }

    @Override public void launch(String script, Consumer<String> fail) {
        try {
            file = Files.createTempFile("UE-Game-Assist-", ".py");
            Files.writeString(file, script);
            file.toFile().deleteOnExit();
            String command = "py \"" + file.toString().replace('\\', '/') + "\"";
            var code = new JTextField(command, 54);
            code.setEditable(false);
            code.setCaretPosition(0);
            var copy = new JButton(strings.getString("assist.copy"));
            copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(command), null));
            var ui = new JPanel(new BorderLayout(8, 12));
            ui.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
            ui.add(new JLabel(strings.getString("assist.pair.hint")), BorderLayout.NORTH);
            ui.add(code, BorderLayout.CENTER);
            ui.add(copy, BorderLayout.EAST);
            pairing = new JDialog(frame, strings.getString("assist.pairing"), false);
            pairing.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent event) { fail.accept(strings.getString("assist.offline")); }
            });
            pairing.setContentPane(ui);
            pairing.pack();
            pairing.setLocationRelativeTo(frame);
            pairing.setVisible(true);
        } catch (IOException e) { fail.accept(e.toString()); }
    }

    @Override public void finished() {
        if (pairing != null) { pairing.dispose(); pairing = null; }
        if (file != null) {
            try { Files.deleteIfExists(file); } catch (IOException ignored) { /* Retry on JVM exit. */ }
            file = null;
        }
    }
}
