package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.concurrent.ExecutionException;

import static fuellog.I18n.t;

/**
 * Shared shell for small edit forms: a {@link Form}, a message line, Cancel/Save buttons, Enter,
 * Ctrl+S and Ctrl+Enter to save, Esc to cancel, and saving on a background thread.
 */
abstract class EditDialog {
    /** Thrown by {@link #validate()} to show a message next to the buttons. */
    static final class Invalid extends Exception {
        final JComponent focus;

        Invalid(String message, JComponent focus) {
            super(message);
            this.focus = focus;
        }
    }

    final JDialog dialog;
    final Form form = new Form();
    final JLabel message = new JLabel(" ");
    final JButton save;
    final JButton cancel = new JButton(t("Cancel"));
    private boolean saved;

    EditDialog(Window owner, String title, String saveLabel) {
        dialog = new JDialog(owner, title, java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        save = new JButton(saveLabel);
    }

    /** Checks the inputs and prepares what {@link #submit()} sends. Runs on the event thread. */
    abstract void validate() throws Invalid;

    /** Sends the change to the server. Runs on a background thread. */
    abstract void submit() throws Exception;

    /** Lays out the dialog, shows it and returns true when the change was saved. */
    boolean run(Window owner) {
        form.full(message);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.setBorder(BorderFactory.createEmptyBorder(4, 10, 10, 10));
        buttons.add(cancel);
        buttons.add(save);
        dialog.getContentPane().add(form, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(save);
        cancel.addActionListener(e -> dialog.dispose());
        save.addActionListener(e -> save());
        dialog.getRootPane().registerKeyboardAction(e -> { if (cancel.isEnabled()) dialog.dispose(); },
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        int shortcut = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        for (KeyStroke k : new KeyStroke[] {KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcut), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, shortcut)}) {
            dialog.getRootPane().registerKeyboardAction(e -> { if (save.isEnabled()) save.doClick(); }, k, JComponent.WHEN_IN_FOCUSED_WINDOW);
        }
        Mnemonics.assign(dialog.getContentPane(), java.util.Set.of());
        dialog.pack();
        dialog.setMinimumSize(dialog.getSize());
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return saved;
    }

    void showMessage(String text, boolean error) {
        message.setForeground(error ? new Color(0xC62828) : javax.swing.UIManager.getColor("Label.foreground"));
        message.setText("<html><div style='width:340px'>" + text.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>") + "</div></html>");
        dialog.pack();
    }

    private void save() {
        try {
            validate();
        } catch (Invalid ex) {
            showMessage(ex.getMessage(), true);
            if (ex.focus != null) ex.focus.requestFocusInWindow();
            return;
        }
        save.setEnabled(false);
        cancel.setEnabled(false);
        showMessage(t("Saving…"), false);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                submit();
                return null;
            }

            @Override
            protected void done() {
                save.setEnabled(true);
                cancel.setEnabled(true);
                try {
                    get();
                    saved = true;
                    dialog.dispose();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    showMessage(cause.getMessage(), true);
                    if (cause instanceof ApiClient.ApiException && ((ApiClient.ApiException) cause).uncertain) {
                        JOptionPane.showMessageDialog(dialog, cause.getMessage(), dialog.getTitle(), JOptionPane.WARNING_MESSAGE);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    /** Text of a field, trimmed. */
    static String text(javax.swing.text.JTextComponent field) {
        return field.getText().trim();
    }
}
