package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import static fuellog.I18n.t;

/**
 * Help → Check for updates, the daily automatic check, the "update available" prompt and the
 * download progress dialog. The work itself is in {@link Updater}.
 */
final class UpdateDialogs {
    static final long CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000;
    /** The main window is rebuilt when the language changes; check automatically only once per run. */
    private static final AtomicBoolean AUTO_CHECKED = new AtomicBoolean();

    private UpdateDialogs() {
    }

    static boolean automatic(Config config) {
        return !"false".equals(config.get("update_auto", "true"));
    }

    /** Checks in the background when automatic checks are on and the last check is a day old. */
    static void checkAutomatically(JFrame owner, Config config, Runnable beforeExit) {
        if (!automatic(config) || AUTO_CHECKED.getAndSet(true)) return;
        long last;
        try {
            last = Long.parseLong(config.get("update_last_check", "0"));
        } catch (NumberFormatException ex) {
            last = 0;
        }
        long now = System.currentTimeMillis();
        if (now - last < CHECK_INTERVAL_MS && last <= now) return;
        check(owner, config, beforeExit, false);
    }

    /** Help → Check for updates: always asks and always reports the result. */
    static void checkNow(JFrame owner, Config config, Runnable beforeExit) {
        check(owner, config, beforeExit, true);
    }

    private static void check(JFrame owner, Config config, Runnable beforeExit, boolean manual) {
        new SwingWorker<Updater.Release, Void>() {
            @Override
            protected Updater.Release doInBackground() throws Exception {
                return Updater.check();
            }

            @Override
            protected void done() {
                Updater.Release release;
                try {
                    release = get();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    if (manual) {
                        JOptionPane.showMessageDialog(owner, t("Could not check for updates:") + " " + message(cause),
                            t("Check for updates"), JOptionPane.WARNING_MESSAGE);
                    } else {
                        System.err.println("Update check failed: " + cause);
                    }
                    return;
                }
                config.put("update_last_check", Long.toString(System.currentTimeMillis()));
                if (release == null) {
                    if (manual) {
                        JOptionPane.showMessageDialog(owner, String.format(t("Fuel Log Desktop %s is the latest version."), FuelLogDesktop.VERSION),
                            t("Check for updates"), JOptionPane.INFORMATION_MESSAGE);
                    }
                    return;
                }
                if (!manual && release.version().equals(config.get("update_skipped", ""))) return;
                offer(owner, config, release, beforeExit);
            }
        }.execute();
    }

    private static String message(Throwable ex) {
        if (ex instanceof java.net.ConnectException || ex instanceof java.net.UnknownHostException
            || ex instanceof java.net.http.HttpConnectTimeoutException) {
            return t("Could not reach GitHub. Check your internet connection.");
        }
        return ex.getMessage() == null ? ex.toString() : ex.getMessage();
    }

    /** The "update available" prompt: install (or download), skip this version, or later. */
    static void offer(JFrame owner, Config config, Updater.Release release, Runnable beforeExit) {
        Updater.Mode mode = Updater.currentMode();
        String os = System.getProperty("os.name", "");
        String arch = System.getProperty("os.arch", "");
        Updater.Asset asset = mode == Updater.Mode.JAR ? null : release.asset(Updater.assetName(mode, os, arch, release.version()));
        String explanation;
        String primary;
        if (asset == null) {
            explanation = t("Download it from the releases page.");
            primary = t("Open download page");
        } else if (mode == Updater.Mode.MANUAL) {
            explanation = t("This copy of the app cannot replace itself (a portable copy or a read-only folder). The update is downloaded, verified and shown in its folder.");
            primary = t("Download");
        } else {
            explanation = t("The update is downloaded and verified. Fuel Log then closes, installs it and starts again.");
            primary = t("Install and restart");
        }
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.add(new JLabel("<html><b>" + String.format(t("Fuel Log Desktop %s is available."), release.version()) + "</b><br>"
            + String.format(t("You have version %s."), FuelLogDesktop.VERSION) + "</html>"), BorderLayout.NORTH);
        String notes = release.notes() == null ? "" : release.notes().strip();
        if (!notes.isEmpty()) {
            JTextArea area = new JTextArea(notes.length() > 4000 ? notes.substring(0, 4000) + "…" : notes);
            area.setEditable(false);
            area.setLineWrap(true);
            area.setWrapStyleWord(true);
            area.setCaretPosition(0);
            JScrollPane scroll = new JScrollPane(area);
            scroll.setPreferredSize(new Dimension(460, 140));
            panel.add(scroll, BorderLayout.CENTER);
        }
        panel.add(new JLabel("<html><div style='width:340px'>" + explanation + "</div></html>"), BorderLayout.SOUTH);
        String[] options = {primary, t("Skip this version"), t("Later")};
        int choice = JOptionPane.showOptionDialog(owner, panel, t("Update available"), JOptionPane.DEFAULT_OPTION,
            JOptionPane.INFORMATION_MESSAGE, Icons.appIcon(48), options, options[0]);
        if (choice == 1) {
            config.put("update_skipped", release.version());
        } else if (choice == 0) {
            config.put("update_skipped", null);
            if (asset == null) browse(owner, release.page());
            else download(owner, config, asset, mode, beforeExit);
        }
    }

    private static void browse(JFrame owner, URI uri) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(uri);
                return;
            }
        } catch (IOException | UnsupportedOperationException ex) {
            // Fall through to showing the address.
        }
        JOptionPane.showMessageDialog(owner, String.format(t("Open %s in your browser."), uri), t("Update available"), JOptionPane.INFORMATION_MESSAGE);
    }

    private static void download(JFrame owner, Config config, Updater.Asset asset, Updater.Mode mode, Runnable beforeExit) {
        JDialog dialog = new JDialog(owner, t("Downloading update"), true);
        JProgressBar bar = new JProgressBar(0, 1000);
        bar.setStringPainted(true);
        bar.setIndeterminate(asset.size() <= 0);
        JButton cancel = new JButton(t("Cancel"));
        AtomicBoolean cancelled = new AtomicBoolean();
        JPanel body = new JPanel(new BorderLayout(0, 10));
        body.setBorder(BorderFactory.createEmptyBorder(14, 14, 10, 14));
        body.add(new JLabel(String.format(t("Downloading %s…"), asset.name())), BorderLayout.NORTH);
        body.add(bar, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.add(cancel);
        body.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(body);
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                cancelled.set(true);
            }
        });
        cancel.addActionListener(e -> cancelled.set(true));
        dialog.getRootPane().registerKeyboardAction(e -> cancelled.set(true),
            javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setSize(440, 150);
        dialog.setLocationRelativeTo(owner);

        SwingWorker<Path, Long> worker = new SwingWorker<>() {
            @Override
            protected Path doInBackground() throws Exception {
                return Updater.download(asset, Updater.downloadDirectory(config), this::publish, cancelled::get);
            }

            @Override
            protected void process(List<Long> chunks) {
                if (asset.size() <= 0) return;
                long done = chunks.get(chunks.size() - 1);
                bar.setValue((int) (done * 1000 / asset.size()));
                bar.setString(Fmt.number(done / 1048576.0, 1) + " / " + Fmt.number(asset.size() / 1048576.0, 1) + " MB");
            }

            @Override
            protected void done() {
                dialog.dispose();
                Path file;
                try {
                    file = get();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    JOptionPane.showMessageDialog(owner, t("The update could not be downloaded:") + " " + message(cause),
                        t("Update available"), JOptionPane.ERROR_MESSAGE);
                    return;
                }
                if (file == null) return; // cancelled
                finish(owner, file, mode, beforeExit);
            }
        };
        worker.execute();
        dialog.setVisible(true);
    }

    private static void finish(JFrame owner, Path file, Updater.Mode mode, Runnable beforeExit) {
        if (mode == Updater.Mode.MANUAL) {
            reveal(file);
            JOptionPane.showMessageDialog(owner, String.format(t("The update was saved to %s. Install it, then delete the old copy."), file),
                t("Update available"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            Updater.install(mode, file, true);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(owner, t("The update could not be installed:") + " " + message(ex),
                t("Update available"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        beforeExit.run();
        owner.dispose();
        System.exit(0);
    }

    private static void reveal(Path file) {
        try {
            if (!Desktop.isDesktopSupported()) return;
            Desktop desktop = Desktop.getDesktop();
            if (desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR)) {
                desktop.browseFileDirectory(file.toFile());
            } else if (desktop.isSupported(Desktop.Action.OPEN)) {
                desktop.open(file.getParent().toFile());
            }
        } catch (IOException | UnsupportedOperationException | SecurityException ex) {
            // The message shows the path anyway.
        }
    }
}
