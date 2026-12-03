package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import static fuellog.I18n.t;

/** Help → Keyboard shortcuts (F1): a reference of every shortcut, using ⌘ on macOS. */
final class Shortcuts {
    private Shortcuts() {
    }

    /** "Ctrl" on Windows and Linux, "⌘" on macOS. */
    static String mod() {
        return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() == InputEvent.META_DOWN_MASK ? "⌘" : "Ctrl";
    }

    /** Rows of {keys, description}; a row with null keys is a section heading. */
    static String[][] table() {
        String m = mod() + "+";
        return new String[][] {
            {null, t("Anywhere in the main window")},
            {m + "N", t("Add fill-up")},
            {"F5 / " + m + "R", t("Refresh")},
            {m + "1 … " + m + "7", t("Dashboard, Fill-ups, Vehicles, Stations, Fuel prices, Alerts, Maintenance")},
            {m + "Shift+E", t("Export fill-ups")},
            {m + "F", t("Search fill-ups")},
            {m + "Shift+F", t("Filter fill-ups")},
            {m + "G", t("Focus chart")},
            {m + "P", t("Choose period")},
            {m + "E", t("Choose vehicle")},
            {m + "0", t("Show all vehicles")},
            {m + ",", t("Connection settings")},
            {"F1", t("Keyboard shortcuts")},
            {m + "Q", t("Exit")},
            {"Alt+" + t("underlined letter"), t("Open a menu, press a button or jump to a field")},
            {null, t("Chart")},
            {"← → / ↑ ↓", t("Previous / next point")},
            {"Home / End", t("First / last point")},
            {"Enter / Space", t("Open the fill-up")},
            {"Esc", t("Hide the point details")},
            {null, t("Fill-ups table")},
            {"Enter", t("Open details")},
            {"F2", t("Edit fill-up")},
            {"Delete / Backspace", t("Delete fill-up (asks first)")},
            {m + "C", t("Copy selected row")},
            {"Esc " + t("(in search)"), t("Clear the search")},
            {"↓ / Enter " + t("(in search)"), t("Move to the table")},
            {null, t("Vehicles, Stations, Alerts and Maintenance tabs")},
            {"Enter / " + t("double-click"), t("Edit the selected row")},
            {"Delete " + t("(Maintenance tab)"), t("Delete the selected task (asks first)")},
            {null, t("Dialogs")},
            {"Enter / " + m + "Enter / " + m + "S", t("Save")},
            {"Esc", t("Cancel or close")},
            {"Delete", t("Delete fill-up (in details)")},
            {"F2", t("Edit fill-up (in details)")},
            {m + "C / " + m + "X / " + m + "V / " + m + "A", t("Copy, cut, paste, select all")},
            {t("Right-click"), t("Cut, copy and paste menu in text fields")},
        };
    }

    static void show(Window owner) {
        JDialog dialog = new JDialog(owner, t("Keyboard shortcuts"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        Form form = new Form();
        for (String[] row : table()) {
            if (row[0] == null) {
                form.heading(row[1]);
            } else {
                JLabel keys = new JLabel(row[0]);
                keys.setFont(keys.getFont().deriveFont(Font.BOLD));
                form.pair(keys, new JLabel(row[1]));
            }
        }
        JScrollPane scroll = new JScrollPane(form);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        JButton close = new JButton(t("Close"));
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 6));
        buttons.add(close);
        dialog.getContentPane().add(scroll, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(close);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();
        java.awt.Rectangle screen = owner.getGraphicsConfiguration().getBounds();
        dialog.setSize(dialog.getWidth() + 20, Math.min(dialog.getHeight(), screen.height - 120));
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }
}
