package fuellog;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static fuellog.I18n.t;

/**
 * Maintenance reminders: one row per task with the status, last service and next due distance and
 * date that the server calculated, most urgent first, plus the selected task's notes and history.
 */
final class MaintenancePanel extends RecordsPanel {
    static final Color OVERDUE = new Color(0xC62828);
    static final Color SOON = new Color(0xB26A00);
    static final Color OK = new Color(0x2E7D32);

    private final JLabel details = new JLabel();
    private Units units = Units.METRIC;
    private String currency = "";

    MaintenancePanel(Consumer<Row> onEdit, Consumer<Row> onDone, Consumer<Row> onHistory, Consumer<Row> onDelete, Runnable onAdd) {
        super(t("Maintenance"), t("Service reminders by distance and time for each vehicle."));
        column(t("Status"), Status.class, r -> new Status(r.text("status")));
        column(t("Vehicle"), String.class, r -> r.text("car_name"));
        column(t("Task"), String.class, r -> r.text("name"));
        column(t("Interval"), String.class, r -> interval(r, units));
        column(t("Last done"), String.class, r -> last(r, units));
        column(t("Next due"), String.class, r -> next(r, units));
        column(t("Remaining"), String.class, r -> remaining(r, units));
        table.setDefaultRenderer(Status.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                super.getTableCellRendererComponent(t, value, selected, focus, row, column);
                Status s = (Status) value;
                setText(s == null ? "" : label(s.code));
                setFont(getFont().deriveFont(Font.BOLD));
                if (!selected) setForeground(s == null ? t.getForeground() : color(s.code, t.getForeground()));
                return this;
            }
        });
        widths();
        rowAction(t("Edit…"), onEdit);
        rowAction(t("Mark done…"), onDone);
        rowAction(t("History…"), onHistory);
        rowAction(t("Delete…"), onDelete);
        action(t("Add task…"), onAdd);
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteTask");
        table.getActionMap().put("deleteTask", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Row r = selected();
                if (r != null) onDelete.accept(r);
            }
        });
        details.setVerticalAlignment(JLabel.TOP);
        Color border = UIManager.getColor("nimbusBorder");
        details.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(border != null ? border : Color.LIGHT_GRAY),
            BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        setDetails(details);
        table.getSelectionModel().addListSelectionListener(e -> showDetails());
        showDetails();
    }

    private void widths() {
        int[] widths = {80, 110, 150, 200, 180, 180, 210};
        for (int i = 0; i < widths.length && i < table.getColumnCount(); i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
    }

    /** Status cell value; sorts most urgent first. */
    static final class Status implements Comparable<Status> {
        final String code;

        Status(String code) {
            this.code = code;
        }

        int rank() {
            switch (code) {
                case "overdue": return 0;
                case "soon": return 1;
                case "ok": return 2;
                default: return 3;
            }
        }

        @Override
        public int compareTo(Status o) {
            return Integer.compare(rank(), o.rank());
        }

        @Override
        public String toString() {
            return label(code);
        }
    }

    static String label(String status) {
        switch (status) {
            case "overdue": return t("Overdue");
            case "soon": return t("Due soon");
            case "ok": return t("OK");
            default: return t("No reading yet");
        }
    }

    static Color color(String status, Color fallback) {
        switch (status) {
            case "overdue": return OVERDUE;
            case "soon": return SOON;
            case "ok": return OK;
            default: return fallback;
        }
    }

    /** Tasks that are due soon or overdue. */
    static List<Row> due(List<Row> tasks) {
        List<Row> due = new ArrayList<>();
        for (Row r : tasks) if ("soon".equals(r.text("status")) || "overdue".equals(r.text("status"))) due.add(r);
        return due;
    }

    static String distance(Double km, Units units) {
        return km == null ? Fmt.DASH : Fmt.withUnit(units.distance(km), units.distance, 0);
    }

    static String months(int n) {
        return String.format(t(n == 1 ? "%d month" : "%d months"), n);
    }

    static String interval(Row r, Units units) {
        List<String> parts = new ArrayList<>();
        if (r.number("interval_km") != null) parts.add(distance(r.number("interval_km"), units));
        if (r.number("interval_months") != null) parts.add(months(r.number("interval_months").intValue()));
        return String.format(t("Every %s"), String.join(" " + t("or") + " ", parts));
    }

    static String last(Row r, Units units) {
        LocalDate date = parse(r.text("last_done_at"));
        if (date == null) return Fmt.DASH;
        return Fmt.date(date) + (r.number("last_done_km") != null ? " · " + distance(r.number("last_done_km"), units) : "");
    }

    static String next(Row r, Units units) {
        List<String> parts = new ArrayList<>();
        if (r.number("due_km") != null) parts.add(distance(r.number("due_km"), units));
        LocalDate due = parse(r.text("due_date"));
        if (due != null) parts.add(Fmt.date(due));
        return parts.isEmpty() ? Fmt.DASH : String.join(" · ", parts);
    }

    static String remaining(Row r, Units units) {
        List<String> parts = new ArrayList<>();
        Double km = r.number("remaining_km");
        if (km != null) parts.add(String.format(t(km > 0 ? "%s left" : "%s overdue"), distance(Math.abs(km), units)));
        Double days = r.number("remaining_days");
        if (days != null) {
            int d = days.intValue();
            parts.add(d == 0 ? t("due today") : String.format(t(d > 0 ? "%d days left" : "%d days overdue"), Math.abs(d)));
        }
        return parts.isEmpty() ? Fmt.DASH : String.join(" · ", parts);
    }

    static LocalDate parse(String s) {
        try {
            return s == null || s.isEmpty() ? null : LocalDate.parse(s);
        } catch (java.time.format.DateTimeParseException ex) {
            return null;
        }
    }

    void update(List<Row> tasks, Units units, String currency) {
        boolean headers = this.units != units;
        this.units = units;
        this.currency = currency == null ? "" : currency;
        if (headers) {
            refreshHeaders();
            widths();
        }
        setRows(tasks);
        int due = due(tasks).size();
        setTitle(due == 0 ? t("Maintenance") : String.format(t("Maintenance (%d due)"), due));
        setMessage(tasks.isEmpty() ? t("No maintenance tasks. Add tasks such as an oil change or inspection to be reminded when they are due.") : "", false);
        showDetails();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;");
    }

    private void showDetails() {
        Row r = selected();
        details.setVisible(r != null);
        if (r == null) {
            details.setText(" ");
            return;
        }
        StringBuilder html = new StringBuilder("<html><div style='width:640px'>");
        html.append("<b>").append(esc(r.text("name"))).append("</b> · ").append(esc(r.text("car_name"))).append(" · ")
            .append(esc(interval(r, units))).append("<br>");
        LocalDate readingDate = parse(r.text("current_km_date"));
        if (r.number("current_km") != null && readingDate != null) {
            html.append(esc(String.format(t("Odometer %s on %s (latest reading)."), distance(r.number("current_km"), units), Fmt.date(readingDate)))).append("<br>");
        }
        if (!r.text("notes").isEmpty()) html.append(esc(t("Notes:"))).append(" ").append(esc(r.text("notes"))).append("<br>");
        List<Row> history = ApiClient.history(r);
        html.append(esc(String.format(t("Service history (%d):"), history.size())));
        int shown = 0;
        for (Row h : history) {
            if (shown++ == 3) break;
            html.append("<br>• ").append(esc(entry(h, units, currency)));
        }
        details.setText(html.append("</div></html>").toString());
    }

    /** One service record as text: date · odometer · cost · notes. */
    static String entry(Row h, Units units, String currency) {
        List<String> parts = new ArrayList<>();
        LocalDate date = parse(h.text("done_at"));
        parts.add(date == null ? Fmt.DASH : Fmt.date(date));
        if (h.number("odometer_km") != null) parts.add(distance(h.number("odometer_km"), units));
        if (h.number("cost") != null) parts.add(Fmt.money(h.number("cost"), currency));
        if (!h.text("notes").isEmpty()) parts.add(h.text("notes"));
        return String.join(" · ", parts);
    }
}
