package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.KeyEvent;

import static fuellog.I18n.t;

/** Details of one fill-up with edit, delete and vehicle-filter actions. */
final class DetailsDialog {
    enum Result { CLOSE, EDIT, DELETE, FILTER_VEHICLE }

    private DetailsDialog() {
    }

    static Result show(Window owner, Row fill, Units units, String currency) {
        JDialog dialog = new JDialog(owner, t("Fill-up details"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        Result[] result = {Result.CLOSE};

        Form form = new Form();
        JLabel title = new JLabel(fill.text("car_name"));
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 5f));
        form.full(title);
        String location = fill.text("station_name");
        form.full(new JLabel(location + " · " + Fmt.date(fill.date())));

        form.heading(t("Measurements"));
        form.add(t("Fuel added"), value(Fmt.withUnit(units.volume(fill.number("liters")), units.volume)));
        Double price = units.price(fill.number("price_per_liter"));
        form.add(t("Price per unit"), value(price == null ? Fmt.DASH : Fmt.number(price, 3) + " " + currency + "/" + units.volume));
        form.add(t("Amount paid"), value(Fmt.money(fill.number("total_paid"), currency)));
        form.add(t("Odometer"), value(Fmt.withUnit(units.distance(fill.number("odometer_km")), units.distance, 1)));
        Double percent = fill.number("tank_before_percent");
        String before = Fmt.withUnit(units.volume(fill.number("tank_before_liters")), units.volume)
            + (percent == null ? "" : " (" + Fmt.number(percent, 0) + "%)");
        form.add(t("Fuel before filling"), value(before));
        Double reported = fill.number("reported_consumption");
        if (reported != null) form.add(t("Vehicle-reported economy"), value(Fmt.withUnit(units.economy(reported), units.economy)));

        form.heading(t("Since previous fill-up"));
        form.add(t("Distance"), value(Fmt.withUnit(units.distance(fill.number("calculated_distance_km")), units.distance, 1)));
        form.add(t("Economy"), value(Fmt.withUnit(units.economy(fill.number("calculated_consumption_l_100km")), units.economy)));
        Double days = fill.number("calculated_interval_days");
        form.add(t("Days since previous"), value(days == null ? Fmt.DASH : Fmt.number(days, 0)));
        if ("1".equals(fill.text("estimated_odometer")) || "1".equals(fill.text("estimated_tank"))) {
            form.full(Form.note(t("Some values of this fill-up were estimated."), 280));
        }

        JButton edit = new JButton(t("Edit…"));
        edit.addActionListener(e -> {
            result[0] = Result.EDIT;
            dialog.dispose();
        });
        JButton delete = new JButton(t("Delete fill-up…"));
        JButton filter = new JButton(t("Show only this vehicle"));
        JButton close = new JButton(t("Close"));
        delete.addActionListener(e -> {
            result[0] = Result.DELETE;
            dialog.dispose();
        });
        filter.addActionListener(e -> {
            result[0] = Result.FILTER_VEHICLE;
            dialog.dispose();
        });
        close.addActionListener(e -> dialog.dispose());

        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setBorder(BorderFactory.createEmptyBorder(6, 10, 10, 10));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.add(edit);
        left.add(delete);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.add(filter);
        right.add(close);
        buttons.add(left, BorderLayout.WEST);
        buttons.add(right, BorderLayout.EAST);

        dialog.getContentPane().add(form, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(close);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        Runnable deleteAction = delete::doClick;
        dialog.getRootPane().registerKeyboardAction(e -> edit.doClick(), KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.getRootPane().registerKeyboardAction(e -> deleteAction.run(), KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.getRootPane().registerKeyboardAction(e -> deleteAction.run(), KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        Mnemonics.assign(dialog.getContentPane(), java.util.Set.of());
        dialog.pack();
        dialog.setMinimumSize(dialog.getSize());
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return result[0];
    }

    private static JLabel value(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        return label;
    }
}
