package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;

import static fuellog.I18n.t;

/** Server address and personal API token entry. The connection is tested before anything is saved. */
final class ConnectionDialog {
    private ConnectionDialog() {
    }

    /** Returns true when new settings were saved. */
    static boolean show(Window owner, Config config) {
        JDialog dialog = new JDialog(owner, t("Connect account"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        boolean[] saved = {false};
        String existingToken = config.token();

        JTextField server = new JTextField(config.server(), 32);
        server.setToolTipText("https://fuel.example.com/");
        JPasswordField token = new JPasswordField(32);
        JLabel error = new JLabel(" ");
        error.setForeground(new Color(0xC62828));

        Form form = new Form();
        form.heading(t("Server"));
        form.add(t("Address:"), server);
        form.full(Form.note(t("For example https://fuel.example.com/ — HTTPS is required except for local hostnames (.local, .home, no dots) and private IPv4 addresses. Redirects are not followed."), 380));
        form.heading(t("API token"));
        form.add(t("Personal token:"), token);
        form.full(Form.note(existingToken.isEmpty()
            ? t("Create a personal API token in the web app under Preferences → API access and paste it here.")
            : t("A token is already saved for this address. Leave this empty to keep it, or paste a new one to replace it. Changing the address requires pasting a token again."), 380));
        form.full(Form.note(String.format(t("The token is stored in %s and readable only by your user account."),
            config.directory().resolve("token")), 380));
        form.full(error);

        JButton save = new JButton(t("Test and save"));
        JButton cancel = new JButton(t("Cancel"));
        cancel.addActionListener(e -> dialog.dispose());
        save.addActionListener(e -> {
            String address = server.getText().trim();
            char[] chars = token.getPassword();
            String credential = new String(chars).trim().toLowerCase();
            Arrays.fill(chars, '\0');
            try {
                ApiClient.validateAddress(address);
            } catch (ApiClient.ApiException ex) {
                error.setText(ex.getMessage());
                return;
            }
            // Reuse the saved token only for the same server, so it is never sent to a different host.
            if (credential.isEmpty() && address.equals(config.server())) credential = existingToken;
            if (!Config.TOKEN_PATTERN.matcher(credential).matches()) {
                error.setText(t("Enter the 64-character personal API token."));
                return;
            }
            String finalToken = credential;
            save.setEnabled(false);
            error.setForeground(javax.swing.UIManager.getColor("Label.foreground"));
            error.setText(t("Testing connection…"));
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    try {
                        new ApiClient(address, finalToken).fillForm();
                    } catch (ApiClient.ApiException ex) {
                        // An older server without the fill-form resource still answers with API data (HTTP 200).
                        if (ex.status != 200) throw ex;
                    }
                    return null;
                }

                @Override
                protected void done() {
                    save.setEnabled(true);
                    error.setForeground(new Color(0xC62828));
                    try {
                        get();
                        config.saveToken(finalToken);
                        config.put("server", address);
                        saved[0] = true;
                        dialog.dispose();
                    } catch (ExecutionException ex) {
                        error.setText("<html>" + String.valueOf(ex.getCause().getMessage()).replace("<", "&lt;").replace("\n", "<br>") + "</html>");
                        dialog.pack();
                    } catch (IOException ex) {
                        error.setText(t("Could not save the token: ") + ex.getMessage());
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
            }.execute();
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.setBorder(BorderFactory.createEmptyBorder(4, 10, 10, 10));
        buttons.add(cancel);
        buttons.add(save);
        dialog.getContentPane().add(form, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(save);
        int shortcut = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        for (KeyStroke k : new KeyStroke[] {KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcut), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, shortcut)}) {
            dialog.getRootPane().registerKeyboardAction(e -> { if (save.isEnabled()) save.doClick(); }, k, JComponent.WHEN_IN_FOCUSED_WINDOW);
        }
        Mnemonics.assign(dialog.getContentPane(), java.util.Set.of());
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return saved[0];
    }
}
