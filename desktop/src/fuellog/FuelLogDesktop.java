package fuellog;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;

/** Entry point: applies the Nimbus look and feel and opens the main window. */
public final class FuelLogDesktop {
    public static final String VERSION = "1.4.0";

    private FuelLogDesktop() {
    }

    public static void main(String[] args) {
        if (System.getProperty("os.name", "").startsWith("Mac")) {
            // Use the macOS menu bar and show the app's name there and in the Dock. Must be set before AWT starts.
            System.setProperty("apple.laf.useScreenMenuBar", "true");
            System.setProperty("apple.awt.application.name", "Fuel Log");
        }
        if ((args.length == 2 || args.length == 3 && args[2].equals("--restart")) && args[0].equals("--install-update")) {
            // Scripted install of a downloaded package, used by packaging/update-test.sh.
            System.exit(installUpdate(java.nio.file.Path.of(args[1]), args.length == 3));
        }
        for (String arg : args) {
            if (arg.equals("--version")) {
                System.out.println("Fuel Log Desktop " + VERSION);
                return;
            }
            if (arg.equals("--help") || arg.equals("-h")) {
                System.out.println("Usage: java -jar fuel-log-desktop.jar [--version]\n\n"
                    + "Settings and the API token are stored in " + Config.defaultDirectory() + "\n"
                    + "(override with the FUEL_LOG_DESKTOP_HOME environment variable).");
                return;
            }
        }
        // Smoother text on Linux desktops that do not advertise their font settings to Java.
        if (System.getProperty("awt.useSystemAAFontSettings") == null) {
            System.setProperty("awt.useSystemAAFontSettings", "on");
        }
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            error.printStackTrace();
            SwingUtilities.invokeLater(() -> javax.swing.JOptionPane.showMessageDialog(null,
                "Unexpected error: " + error, "Fuel Log", javax.swing.JOptionPane.ERROR_MESSAGE));
        });
        Config config = new Config(Config.defaultDirectory());
        I18n.setLanguage(config.language());
        SwingUtilities.invokeLater(() -> {
            applyNimbus();
            TextEditing.install();
            openWindow(config);
        });
    }

    private static int installUpdate(java.nio.file.Path file, boolean restart) {
        Updater.Mode mode = Updater.currentMode();
        System.out.println("Update mode: " + mode);
        try {
            if (!java.nio.file.Files.isRegularFile(file)) throw new java.io.IOException("No such file: " + file);
            Updater.install(mode, file.toAbsolutePath(), restart);
            System.out.println("Installing " + file + " after this process exits.");
            return 0;
        } catch (java.io.IOException ex) {
            System.err.println(ex.getMessage());
            return 2;
        }
    }

    static void applyNimbus() {
        try {
            for (UIManager.LookAndFeelInfo info : UIManager.getInstalledLookAndFeels()) {
                if ("Nimbus".equals(info.getName())) {
                    UIManager.setLookAndFeel(info.getClassName());
                    return;
                }
            }
            UIManager.setLookAndFeel("javax.swing.plaf.nimbus.NimbusLookAndFeel");
        } catch (ClassNotFoundException | InstantiationException | IllegalAccessException | UnsupportedLookAndFeelException ex) {
            System.err.println("Nimbus look and feel is unavailable; using the default: " + ex.getMessage());
        }
    }

    static void openWindow(Config config) {
        new MainWindow(config).start();
    }
}
