package fuellog;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Assigns Alt+letter mnemonics automatically, so every translation gets unique underlined letters
 * without hand-picking them.
 *
 * <p>Within one scope (a window, or the items of one menu) each mnemonic is used once. Mnemonics
 * that are already set are kept. A letter that starts a word is preferred, then any other letter or
 * digit; non-ASCII letters (ł, ó …) are skipped because they have no portable key code.
 */
final class Mnemonics {
    private Mnemonics() {
    }

    /** Menu bar: unique letters for the top-level menus, then recursively inside each menu. */
    static void assign(JMenuBar bar) {
        List<AbstractButton> menus = new ArrayList<>();
        for (int i = 0; i < bar.getMenuCount(); i++) {
            if (bar.getMenu(i) != null) menus.add(bar.getMenu(i));
        }
        assignButtons(menus, new HashSet<>());
        for (AbstractButton menu : menus) assign((JMenu) menu);
    }

    static void assign(JMenu menu) {
        List<AbstractButton> items = new ArrayList<>();
        for (Component c : menu.getMenuComponents()) {
            if (c instanceof JMenuItem) items.add((JMenuItem) c);
        }
        assignButtons(items, new HashSet<>());
        for (AbstractButton item : items) {
            if (item instanceof JMenu) assign((JMenu) item);
        }
    }

    /**
     * Window contents: buttons and labels that point at a focusable field. Letters already used by
     * the menu bar ({@code reserved}) and by existing mnemonics are avoided.
     */
    static void assign(Container root, Set<Character> reserved) {
        Set<Character> used = new HashSet<>(reserved);
        List<JComponent> targets = new ArrayList<>();
        collect(root, targets, used);
        for (JComponent c : targets) {
            String text = c instanceof JLabel ? ((JLabel) c).getText() : ((AbstractButton) c).getText();
            int index = pick(text, used);
            if (index < 0) continue;
            char key = Character.toUpperCase(text.charAt(index));
            used.add(key);
            if (c instanceof JLabel) {
                ((JLabel) c).setDisplayedMnemonic(key);
                ((JLabel) c).setDisplayedMnemonicIndex(index);
            } else {
                ((AbstractButton) c).setMnemonic(key);
                ((AbstractButton) c).setDisplayedMnemonicIndex(index);
            }
        }
    }

    /** Letters used by a menu bar's top-level menus. */
    static Set<Character> of(JMenuBar bar) {
        Set<Character> set = new HashSet<>();
        if (bar == null) return set;
        for (int i = 0; i < bar.getMenuCount(); i++) {
            JMenu m = bar.getMenu(i);
            if (m != null && m.getMnemonic() != 0) set.add((char) m.getMnemonic());
        }
        return set;
    }

    private static void collect(Container parent, List<JComponent> targets, Set<Character> used) {
        if (parent instanceof JTabbedPane) {
            JTabbedPane tabs = (JTabbedPane) parent;
            for (int i = 0; i < tabs.getTabCount(); i++) {
                if (tabs.getMnemonicAt(i) != 0) used.add((char) tabs.getMnemonicAt(i));
            }
        }
        for (Component c : parent.getComponents()) {
            if (c instanceof JMenuBar || c instanceof JPopupMenu) continue;
            if (c instanceof AbstractButton && !(c instanceof JMenuItem)) {
                AbstractButton b = (AbstractButton) c;
                if (b.getMnemonic() != 0) used.add((char) b.getMnemonic());
                else if (hasText(b.getText())) targets.add(b);
            } else if (c instanceof JLabel) {
                JLabel l = (JLabel) c;
                if (l.getDisplayedMnemonic() != 0) used.add((char) l.getDisplayedMnemonic());
                else if (isInput(l.getLabelFor()) && hasText(l.getText())) targets.add(l);
            }
            if (c instanceof Container) collect((Container) c, targets, used);
        }
    }

    /** A field a label mnemonic can usefully jump to (not another label showing a value). */
    private static boolean isInput(Component c) {
        return c != null && c.isFocusable() && !(c instanceof JLabel);
    }

    private static void assignButtons(List<AbstractButton> buttons, Set<Character> used) {
        for (AbstractButton b : buttons) {
            if (b.getMnemonic() != 0) used.add((char) b.getMnemonic());
        }
        for (AbstractButton b : buttons) {
            if (b.getMnemonic() != 0 || !hasText(b.getText())) continue;
            int index = pick(b.getText(), used);
            if (index < 0) continue;
            char key = Character.toUpperCase(b.getText().charAt(index));
            used.add(key);
            b.setMnemonic(key);
            b.setDisplayedMnemonicIndex(index);
        }
    }

    private static boolean hasText(String text) {
        return text != null && !text.isBlank() && !text.startsWith("<html");
    }

    /** Index of the best unused mnemonic character in {@code text}, or -1. */
    static int pick(String text, Set<Character> used) {
        if (text == null) return -1;
        // Pass 1: first letter of a word. Pass 2: any letter or digit.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < text.length(); i++) {
                char c = Character.toUpperCase(text.charAt(i));
                boolean usable = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
                if (!usable || used.contains(c)) continue;
                boolean wordStart = i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1));
                if (pass == 1 || wordStart) return i;
            }
        }
        return -1;
    }
}
