package fuellog;

import javax.swing.InputMap;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.JTextComponent;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

import static fuellog.I18n.t;

/**
 * Makes copy and paste work everywhere.
 *
 * <p>Nimbus binds clipboard keys to Ctrl, so on macOS ⌘C/⌘V/⌘X/⌘A do nothing. This adds the
 * platform shortcut key (⌘ on macOS, Ctrl elsewhere) to every input map, and gives all text
 * fields a right-click menu with Cut, Copy, Paste and Select All.
 */
final class TextEditing {
    private TextEditing() {
    }

    /** Call once after the look and feel is set. */
    static void install() {
        addPlatformShortcuts(UIManager.getLookAndFeelDefaults());
        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            MouseEvent e = (MouseEvent) event;
            if (e.isPopupTrigger() && e.getComponent() instanceof JTextComponent) {
                showMenu((JTextComponent) e.getComponent(), e);
            }
        }, AWTEvent.MOUSE_EVENT_MASK);
    }

    /** Adds shortcut-key copies of all Ctrl bindings in every input map (text fields, tables, lists…). Returns how many were added. */
    static int addPlatformShortcuts(UIDefaults defaults) {
        int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        int added = 0;
        List<Object> keys = new ArrayList<>(defaults.keySet());
        for (Object key : keys) {
            if (!(key instanceof String) || !((String) key).contains("InputMap")) continue;
            Object value = defaults.get(key);
            if (!(value instanceof InputMap)) continue;
            added += addPlatformShortcuts((InputMap) value, mask);
        }
        return added;
    }

    static int addPlatformShortcuts(InputMap map, int mask) {
        if (mask == InputEvent.CTRL_DOWN_MASK || map.keys() == null) return 0;
        int added = 0;
        for (KeyStroke stroke : map.keys()) {
            // getModifiers() reports both the old (CTRL_MASK) and extended bits; keep only extended ones.
            int mods = stroke.getModifiers() & (InputEvent.SHIFT_DOWN_MASK | InputEvent.CTRL_DOWN_MASK
                | InputEvent.META_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.ALT_GRAPH_DOWN_MASK);
            if ((mods & InputEvent.CTRL_DOWN_MASK) == 0) continue;
            KeyStroke platform = KeyStroke.getKeyStroke(stroke.getKeyCode(),
                (mods & ~InputEvent.CTRL_DOWN_MASK) | mask, stroke.isOnKeyRelease());
            if (map.get(platform) == null) {
                map.put(platform, map.get(stroke));
                added++;
            }
        }
        return added;
    }

    private static void showMenu(JTextComponent field, MouseEvent e) {
        if (!field.isEnabled()) return;
        field.requestFocusInWindow();
        boolean editable = field.isEditable();
        boolean hasSelection = field.getSelectionStart() != field.getSelectionEnd();
        // Password fields never copy or cut their contents.
        boolean secret = field instanceof JPasswordField;

        JPopupMenu menu = new JPopupMenu();
        menu.add(item(field, t("Cut"), DefaultEditorKit.cutAction, editable && hasSelection && !secret));
        menu.add(item(field, t("Copy"), DefaultEditorKit.copyAction, hasSelection && !secret));
        menu.add(item(field, t("Paste"), DefaultEditorKit.pasteAction, editable));
        menu.addSeparator();
        menu.add(item(field, t("Select All"), DefaultEditorKit.selectAllAction, field.getDocument().getLength() > 0));
        java.awt.Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), field);
        menu.show(field, p.x, p.y);
    }

    private static JMenuItem item(JTextComponent field, String label, String actionName, boolean enabled) {
        JMenuItem item = new JMenuItem(label);
        item.setEnabled(enabled);
        item.addActionListener(a -> {
            javax.swing.Action action = field.getActionMap().get(actionName);
            if (action != null) {
                action.actionPerformed(new java.awt.event.ActionEvent(field, java.awt.event.ActionEvent.ACTION_PERFORMED, actionName));
            }
        });
        return item;
    }
}
