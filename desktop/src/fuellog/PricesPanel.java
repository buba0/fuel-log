package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static fuellog.I18n.t;

/**
 * Fuel prices like the web app's Prices page: average, lowest, highest and latest price, then average
 * price by station and by month. Computed from the loaded fill-ups (current period and vehicle);
 * gifted fuel (price zero) is left out.
 */
final class PricesPanel extends JPanel {
    private final JLabel[] values = new JLabel[4];
    private final JLabel[] titles = new JLabel[4];
    private final DefaultTableModel byStation = readOnlyModel();
    private final DefaultTableModel byMonth = readOnlyModel();
    private final JLabel note = new JLabel();
    final JTable stationTable = new JTable(byStation);
    final JTable monthTable = new JTable(byMonth);

    PricesPanel() {
        super(new BorderLayout(0, 10));
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel cards = new JPanel(new GridLayout(1, 4, 10, 10));
        String[] names = {t("Average fuel price"), t("Lowest price"), t("Highest price"), t("Latest price")};
        for (int i = 0; i < 4; i++) {
            titles[i] = new JLabel(names[i]);
            values[i] = new JLabel(Fmt.DASH);
            cards.add(card(titles[i], values[i]));
        }
        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.add(cards, BorderLayout.CENTER);
        note.setText(t("Gifted fuel is excluded from price statistics. Uses the period and vehicle chosen in the toolbar."));
        note.setFont(note.getFont().deriveFont(note.getFont().getSize2D() - 1f));
        top.add(note, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        JPanel tables = new JPanel(new GridLayout(1, 2, 12, 0));
        tables.add(titled(t("Average prices by station"), stationTable));
        tables.add(titled(t("Monthly price trend"), monthTable));
        add(tables, BorderLayout.CENTER);
    }

    private static DefaultTableModel readOnlyModel() {
        return new DefaultTableModel() {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int column) {
                return column == 0 ? String.class : column == 2 ? Integer.class : Double.class;
            }
        };
    }

    private static JPanel titled(String title, JTable table) {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        JLabel heading = new JLabel(title);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, heading.getFont().getSize2D() + 1f));
        p.add(heading, BorderLayout.NORTH);
        table.setFillsViewportHeight(true);
        table.setRowHeight(table.getRowHeight() + 6);
        table.setAutoCreateRowSorter(true);
        DefaultTableCellRenderer right = new DefaultTableCellRenderer() {
            @Override
            public java.awt.Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                super.getTableCellRendererComponent(t, value, selected, focus, row, column);
                setHorizontalAlignment(SwingConstants.RIGHT);
                // Model column 1 is a price (3 decimals), column 3 a volume (2 decimals).
                int model = t.convertColumnIndexToModel(column);
                setText(value instanceof Double ? Fmt.number((Double) value, model == 1 ? 3 : 2) : value == null ? Fmt.DASH : value.toString());
                return this;
            }
        };
        table.setDefaultRenderer(Double.class, right);
        table.setDefaultRenderer(Integer.class, right);
        p.add(new JScrollPane(table), BorderLayout.CENTER);
        return p;
    }

    private static JPanel card(JLabel title, JLabel value) {
        JPanel card = new JPanel(new BorderLayout(0, 2));
        Color bg = UIManager.getColor("Table.background");
        card.setBackground(new Color(bg != null ? bg.getRGB() : 0xFFFFFF));
        Color border = UIManager.getColor("nimbusBorder");
        card.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(border != null ? border : Color.LIGHT_GRAY),
            BorderFactory.createEmptyBorder(8, 12, 10, 12)));
        title.setFont(title.getFont().deriveFont(title.getFont().getSize2D() - 1f));
        value.setFont(value.getFont().deriveFont(Font.BOLD, value.getFont().getSize2D() + 5f));
        card.add(title, BorderLayout.NORTH);
        card.add(value, BorderLayout.CENTER);
        return card;
    }

    /** Price statistics for a list of fill-ups, in canonical units (per litre). */
    static final class Summary {
        Double average;
        Double lowest;
        Double highest;
        Double latest;
        /** Name → {cost, litres, count}, sorted by name. */
        final Map<String, double[]> stations = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        /** YYYY-MM → {cost, litres, count}, oldest first. */
        final Map<String, double[]> months = new TreeMap<>();
    }

    static Summary summarize(List<Row> fills) {
        Summary s = new Summary();
        List<Row> paid = new ArrayList<>();
        for (Row f : fills) {
            Double p = f.number("price_per_liter");
            if (p != null && p > 0 && f.date() != null) paid.add(f);
        }
        paid.sort((a, b) -> a.date().compareTo(b.date()));
        double cost = 0;
        double liters = 0;
        for (Row f : paid) {
            double p = f.number("price_per_liter");
            double l = f.number("liters") == null ? 0 : f.number("liters");
            double c = f.number("total_paid") == null ? p * l : f.number("total_paid");
            s.lowest = s.lowest == null ? p : Math.min(s.lowest, p);
            s.highest = s.highest == null ? p : Math.max(s.highest, p);
            s.latest = p;
            cost += c;
            liters += l;
            add(s.stations, f.text("station_name"), c, l);
            add(s.months, f.date().toString().substring(0, 7), c, l);
        }
        s.average = liters > 0 ? cost / liters : null;
        return s;
    }

    private static void add(Map<String, double[]> map, String key, double cost, double liters) {
        double[] v = map.computeIfAbsent(key, k -> new double[3]);
        v[0] += cost;
        v[1] += liters;
        v[2]++;
    }

    void update(List<Row> fills, Units units, String currency) {
        Summary s = summarize(fills);
        String unit = currency + "/" + units.volume;
        Double[] numbers = {s.average, s.lowest, s.highest, s.latest};
        for (int i = 0; i < 4; i++) values[i].setText(Fmt.withUnit(units.price(numbers[i]), unit, 3));
        String[] headers = {t("Station"), t("Average price") + " (" + unit + ")", t("Fill-ups"), t("Fuel") + " (" + units.volume + ")"};
        fill(byStation, headers, s.stations, units);
        headers[0] = t("Month");
        fill(byMonth, headers, s.months, units);
    }

    private static void fill(DefaultTableModel model, String[] headers, Map<String, double[]> groups, Units units) {
        Object[][] data = new Object[groups.size()][];
        int i = 0;
        for (Map.Entry<String, double[]> e : groups.entrySet()) {
            double[] v = e.getValue();
            data[i++] = new Object[] {e.getKey(), units.price(v[1] > 0 ? v[0] / v[1] : null), (int) v[2], units.volume(v[1])};
        }
        model.setDataVector(data, headers);
    }
}
