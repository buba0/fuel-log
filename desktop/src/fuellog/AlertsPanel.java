package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.UIManager;
import java.awt.Color;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

import static fuellog.I18n.t;

/**
 * Fuel-economy alerts from the server (an interval much worse than the vehicle's average), with the
 * same choices as the web app: apply the suggested tank level, dismiss, or edit the fill-up.
 */
final class AlertsPanel extends RecordsPanel {
    private final JLabel details = new JLabel();
    private final JButton apply;
    private Units units = Units.METRIC;

    AlertsPanel(Consumer<Row> onApply, Consumer<Row> onDismiss, Consumer<Row> onEdit, Runnable onRecalculate) {
        super(t("Fuel economy alerts"), t("Intervals that used much more fuel than the vehicle's previous average."));
        column(t("Date"), LocalDate.class, r -> parse(r.text("filled_at")));
        column(t("Vehicle"), String.class, r -> r.text("car_name"));
        column(t("Station"), String.class, r -> r.text("station_name"));
        column(() -> t("This interval") + " (" + units.economy + ")", Double.class, r -> units.economy(r.number("current_economy")));
        column(() -> t("Previous average") + " (" + units.economy + ")", Double.class, r -> units.economy(r.number("avg_economy")));
        column(t("Gap (days)"), Double.class, r -> r.number("interval_days"));
        column(t("Suggested tank level (%)"), Double.class, r -> r.number("suggested_percent"));
        table.setDefaultRenderer(LocalDate.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setText(value == null ? Fmt.DASH : Fmt.date((LocalDate) value));
            }
        });
        rowAction(t("Edit fill-up…"), onEdit);
        apply = rowAction(t("Apply estimate"), onApply);
        rowAction(t("Dismiss"), onDismiss);
        action(t("Recalculate alerts"), onRecalculate).setToolTipText(t("Show dismissed alerts again."));
        details.setVerticalAlignment(JLabel.TOP);
        details.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(border()),
            BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        setDetails(details);
        table.getSelectionModel().addListSelectionListener(e -> showDetails());
        showDetails();
    }

    private static Color border() {
        Color c = UIManager.getColor("nimbusBorder");
        return c != null ? c : Color.LIGHT_GRAY;
    }

    private static LocalDate parse(String s) {
        try {
            return LocalDate.parse(s);
        } catch (java.time.format.DateTimeParseException ex) {
            return null;
        }
    }

    void update(List<Row> alerts, Units units) {
        boolean headers = this.units != units;
        this.units = units;
        if (headers) refreshHeaders();
        setRows(alerts);
        setTitle(alerts.isEmpty() ? t("Fuel economy alerts") : String.format(t("Fuel economy alerts (%d)"), alerts.size()));
        setMessage(alerts.isEmpty() ? t("No alerts. Fuel economy looks consistent.") : "", false);
        showDetails();
    }

    @Override
    protected void updateButtons() {
        super.updateButtons();
        Row r = selected();
        if (apply != null) apply.setEnabled(r != null && r.number("suggested_percent") != null);
    }

    /** The explanation the web app shows for the selected alert. */
    static String explain(Row a, Units units) {
        String current = Fmt.withUnit(units.economy(a.number("current_economy")), units.economy);
        String average = Fmt.withUnit(units.economy(a.number("avg_economy")), units.economy);
        StringBuilder html = new StringBuilder("<html><div style='width:640px'>");
        html.append("<b>").append(esc(t("Check this fuel economy estimate"))).append("</b><br>");
        html.append(esc(String.format(t("This interval is %s, compared with a previous average of %s."), current, average))).append("<br>");
        html.append(esc(String.format(t("The gap is %s days; your previous average is %s days."),
            Fmt.number(a.number("interval_days"), 1), Fmt.number(a.number("avg_days"), 1)))).append("<br>");
        if ("true".equals(a.text("suspected_missing"))) {
            html.append(esc(t("The longer gap may indicate a missing fill-up. Check your receipts and add any missing entry before applying an estimate."))).append("<br>");
        }
        Double percent = a.number("suggested_percent");
        if (percent != null) {
            html.append(esc(String.format(t("Using your previous average suggests %s%% fuel remained before this fill-up. Applying this estimate updates this entry and recalculates later intervals."),
                Fmt.number(percent, 2))));
        } else {
            html.append(esc(t("Review the odometer, fuel amount and tank levels for this and the preceding entry.")));
        }
        html.append("<br><i>").append(esc(t("This is an approximation. Driving conditions and fuel estimates can also change consumption."))).append("</i>");
        return html.append("</div></html>").toString();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;");
    }

    private void showDetails() {
        Row r = selected();
        details.setText(r == null ? " " : explain(r, units));
        details.setVisible(r != null);
    }
}
