package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.SwingConstants;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static fuellog.I18n.t;

/** Summary cards plus the fuel economy chart. */
public final class DashboardPanel extends JPanel {
    private final Map<String, JLabel> values = new LinkedHashMap<>();
    private final Map<String, JLabel> titles = new LinkedHashMap<>();
    private final EconomyChart chart = new EconomyChart();
    private final JLabel chartTitle = new JLabel();
    private final JButton maintenanceNotice = new JButton();

    private static final class ScrollableColumn extends JPanel implements Scrollable {
        ScrollableColumn() {
            super(new BorderLayout(0, 12));
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
            return r.height;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() > getPreferredSize().height;
        }
    }

    public DashboardPanel(Consumer<Row> onSelect) {
        super(new BorderLayout());
        JPanel column = new ScrollableColumn();
        column.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel top = new JPanel(new BorderLayout(0, 12));
        top.add(section(t("Overview"), new String[][] {
            {"total_liters", t("Fuel added")}, {"total_paid", t("Total spent")}, {"distance_km", t("Distance")},
            {"avg_consumption", t("Average economy")}, {"fill_count", t("Fill-ups")}, {"avg_price_per_liter", t("Average price")},
            {"cost_per_km", t("Cost per distance")}, {"since_last", t("Since last fill-up")},
        }), BorderLayout.NORTH);
        top.add(section(t("Between fill-ups"), new String[][] {
            {"avg_distance_km", t("Average distance")}, {"avg_days", t("Average interval")},
            {"best_consumption", t("Best economy")}, {"worst_consumption", t("Worst economy")},
        }), BorderLayout.CENTER);
        maintenanceNotice.setHorizontalAlignment(SwingConstants.LEFT);
        maintenanceNotice.setForeground(MaintenancePanel.SOON);
        maintenanceNotice.setFont(maintenanceNotice.getFont().deriveFont(Font.BOLD));
        maintenanceNotice.setVisible(false);
        JPanel head = new JPanel(new BorderLayout(0, 10));
        head.add(maintenanceNotice, BorderLayout.NORTH);
        head.add(top, BorderLayout.CENTER);
        column.add(head, BorderLayout.NORTH);

        JPanel chartPanel = new JPanel(new BorderLayout(0, 6));
        chartTitle.setFont(chartTitle.getFont().deriveFont(Font.BOLD, chartTitle.getFont().getSize2D() + 1f));
        chartPanel.add(chartTitle, BorderLayout.NORTH);
        chart.setOnSelect(onSelect);
        chart.setBorder(BorderFactory.createLineBorder(border()));
        chartPanel.add(chart, BorderLayout.CENTER);
        JLabel hint = new JLabel(t("Hover a point for details; click it to open the fill-up. Keyboard: Tab to the chart, ← → to move, Enter to open."));
        hint.setFont(hint.getFont().deriveFont(hint.getFont().getSize2D() - 1f));
        chartPanel.add(hint, BorderLayout.SOUTH);
        column.add(chartPanel, BorderLayout.CENTER);

        JScrollPane scroll = new JScrollPane(column);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);
    }

    /** Shows which maintenance tasks are due soon or overdue; clicking runs {@code open}. Hidden when none are due. */
    public void setMaintenance(List<Row> due, Units units, Runnable open) {
        for (java.awt.event.ActionListener l : maintenanceNotice.getActionListeners()) maintenanceNotice.removeActionListener(l);
        maintenanceNotice.addActionListener(e -> open.run());
        maintenanceNotice.setVisible(!due.isEmpty());
        if (due.isEmpty()) return;
        List<String> items = new java.util.ArrayList<>();
        boolean overdue = false;
        for (Row r : due.subList(0, Math.min(3, due.size()))) {
            items.add(String.format(t("%s (%s): %s"), r.text("name"), r.text("car_name"), MaintenancePanel.remaining(r, units)));
        }
        for (Row r : due) overdue |= "overdue".equals(r.text("status"));
        String more = due.size() > 3 ? " " + String.format(t("and %d more"), due.size() - 3) : "";
        maintenanceNotice.setForeground(overdue ? MaintenancePanel.OVERDUE : MaintenancePanel.SOON);
        maintenanceNotice.setText(t("Maintenance due:") + " " + String.join("; ", items) + more);
        maintenanceNotice.setToolTipText(t("Open the Maintenance tab"));
    }

    private static Color border() {
        Color c = UIManager.getColor("nimbusBorder");
        return c != null ? c : Color.LIGHT_GRAY;
    }

    private JPanel section(String title, String[][] metrics) {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        JLabel heading = new JLabel(title);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, heading.getFont().getSize2D() + 1f));
        panel.add(heading, BorderLayout.NORTH);
        JPanel grid = new JPanel(new GridLayout(0, 4, 10, 10));
        for (String[] m : metrics) grid.add(card(m[0], m[1]));
        panel.add(grid, BorderLayout.CENTER);
        return panel;
    }

    private JPanel card(String key, String title) {
        JPanel card = new JPanel(new BorderLayout(0, 2));
        Color bg = UIManager.getColor("Table.background");
        // Copy the colour: Nimbus replaces UIResource colours when it updates the component.
        card.setBackground(new Color(bg != null ? bg.getRGB() : 0xFFFFFF));
        card.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(border()),
            BorderFactory.createEmptyBorder(8, 12, 10, 12)));
        JLabel name = new JLabel(title);
        name.setFont(name.getFont().deriveFont(name.getFont().getSize2D() - 1f));
        name.setForeground(UIManager.getColor("textInactiveText") != null ? UIManager.getColor("textInactiveText").darker() : Color.GRAY);
        JLabel value = new JLabel(Fmt.DASH);
        value.setFont(value.getFont().deriveFont(Font.BOLD, value.getFont().getSize2D() + 6f));
        card.add(name, BorderLayout.NORTH);
        card.add(value, BorderLayout.CENTER);
        values.put(key, value);
        titles.put(key, name);
        card.getAccessibleContext().setAccessibleName(title);
        return card;
    }

    public void update(Row stats, List<Row> fills, Units units, String currency) {
        Row s = stats == null ? new Row(null) : stats;
        set("total_liters", Fmt.withUnit(units.volume(s.number("total_liters")), units.volume));
        set("total_paid", Fmt.money(s.number("total_paid"), currency));
        set("distance_km", Fmt.withUnit(units.distance(s.number("distance_km")), units.distance, 0));
        set("avg_consumption", Fmt.withUnit(units.economy(s.number("avg_consumption")), units.economy));
        set("fill_count", Fmt.number(s.number("fill_count"), 0));
        Double price = units.price(s.number("avg_price_per_liter"));
        set("avg_price_per_liter", price == null ? Fmt.DASH : Fmt.number(price, 3) + " " + currency + "/" + units.volume);
        Double cost = units.costPerDistance(s.number("cost_per_km"));
        set("cost_per_km", cost == null ? Fmt.DASH : Fmt.number(cost, 3) + " " + currency + "/" + units.distance);
        set("avg_distance_km", Fmt.withUnit(units.distance(s.number("avg_distance_km")), units.distance, 0));
        Double days = s.number("avg_days");
        set("avg_days", days == null ? Fmt.DASH : Fmt.number(days, 1) + " " + t("days"));
        set("best_consumption", Fmt.withUnit(units.economy(s.number("best_consumption")), units.economy));
        set("worst_consumption", Fmt.withUnit(units.economy(s.number("worst_consumption")), units.economy));

        LocalDate latest = null;
        for (Row f : fills) {
            LocalDate d = f.date();
            if (d != null && (latest == null || d.isAfter(latest))) latest = d;
        }
        if (latest == null) {
            set("since_last", Fmt.DASH);
        } else {
            long since = ChronoUnit.DAYS.between(latest, LocalDate.now());
            set("since_last", since == 0 ? t("Today") : since == 1 ? t("1 day") : String.format(t("%d days"), since));
        }
        chartTitle.setText(t("Fuel economy") + " · " + units.economy);
        chart.setData(fills, units);
    }

    private void set(String key, String text) {
        JLabel label = values.get(key);
        label.setText(text);
        label.setToolTipText(titles.get(key).getText() + ": " + text);
    }

    public void focusChart() {
        chart.requestFocusInWindow();
    }
}
