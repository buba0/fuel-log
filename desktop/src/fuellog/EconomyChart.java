package fuellog;

import javax.swing.JPanel;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static fuellog.I18n.t;

/**
 * Fuel economy over time, drawn with Java2D. One coloured series per vehicle; hover shows a tooltip
 * and clicking a point opens that fill-up.
 */
public final class EconomyChart extends JPanel {
    private static final Color[] PALETTE = {
        new Color(0xE8710A), new Color(0x1F77B4), new Color(0x2CA02C), new Color(0x9467BD),
        new Color(0xD62728), new Color(0x17BECF), new Color(0x8C564B), new Color(0xBCBD22),
    };
    private static final int PAD_LEFT = 58;
    private static final int PAD_RIGHT = 16;
    private static final int PAD_TOP = 28;
    private static final int PAD_BOTTOM = 34;

    private static final class Point2 {
        final Row fill;
        final LocalDate date;
        final double value;
        final String car;
        double x;
        double y;

        Point2(Row fill, LocalDate date, double value, String car) {
            this.fill = fill;
            this.date = date;
            this.value = value;
            this.car = car;
        }
    }

    private final List<Point2> points = new ArrayList<>();
    private final Map<String, Color> colors = new LinkedHashMap<>();
    private Units units = Units.METRIC;
    private Consumer<Row> onSelect = r -> { };
    private Point2 hover;

    public EconomyChart() {
        setPreferredSize(new Dimension(600, 260));
        setOpaque(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                Point2 p = nearest(e.getPoint());
                if (p != hover) {
                    hover = p;
                    repaint();
                }
                setCursor(java.awt.Cursor.getPredefinedCursor(p == null ? java.awt.Cursor.DEFAULT_CURSOR : java.awt.Cursor.HAND_CURSOR));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = null;
                repaint();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                Point2 p = nearest(e.getPoint());
                if (p != null) onSelect.accept(p.fill);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        getAccessibleContext().setAccessibleName(t("Fuel economy chart"));
    }

    public void setOnSelect(Consumer<Row> onSelect) {
        this.onSelect = onSelect;
    }

    public void setData(List<Row> fills, Units units) {
        this.units = units;
        points.clear();
        colors.clear();
        hover = null;
        for (Row f : fills) {
            Double economy = units.economy(f.number("calculated_consumption_l_100km"));
            LocalDate date = f.date();
            if (economy == null || date == null) continue;
            String car = f.text("car_name");
            colors.computeIfAbsent(car, k -> PALETTE[colors.size() % PALETTE.length]);
            points.add(new Point2(f, date, economy, car));
        }
        points.sort((a, b) -> a.date.compareTo(b.date));
        repaint();
    }

    public boolean hasData() {
        return !points.isEmpty();
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        Point2 p = nearest(e.getPoint());
        if (p == null) return null;
        return "<html><b>" + escape(p.car) + "</b><br>" + escape(Fmt.date(p.date)) + "<br>"
            + escape(Fmt.withUnit(p.value, units.economy)) + "<br>" + escape(p.fill.text("station_name")) + "</html>";
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private Point2 nearest(Point at) {
        Point2 best = null;
        double bestDistance = 12 * 12;
        for (Point2 p : points) {
            double d = (p.x - at.x) * (p.x - at.x) + (p.y - at.y) * (p.y - at.y);
            if (d <= bestDistance) {
                bestDistance = d;
                best = p;
            }
        }
        return best;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            paintChart(g);
        } finally {
            g.dispose();
        }
    }

    private void paintChart(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Color background = UIManager.getColor("Table.background");
        Color text = UIManager.getColor("Label.foreground");
        Color grid = UIManager.getColor("Table.gridColor");
        g.setColor(background != null ? background : Color.WHITE);
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(text != null ? text : Color.DARK_GRAY);
        Font base = getFont() != null ? getFont() : UIManager.getFont("Label.font");
        g.setFont(base);
        FontMetrics fm = g.getFontMetrics();

        if (points.isEmpty()) {
            String msg = t("Two usable fill-ups are needed to calculate fuel economy.");
            g.drawString(msg, (getWidth() - fm.stringWidth(msg)) / 2, getHeight() / 2);
            return;
        }

        int w = getWidth() - PAD_LEFT - PAD_RIGHT;
        int h = getHeight() - PAD_TOP - PAD_BOTTOM;
        if (w < 40 || h < 40) return;

        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (Point2 p : points) {
            min = Math.min(min, p.value);
            max = Math.max(max, p.value);
        }
        double span = max - min;
        if (span < 1e-9) span = Math.max(1, Math.abs(max) * 0.2);
        double step = niceStep(span / 4);
        double lo = Math.floor((min - span * 0.08) / step) * step;
        double hi = Math.ceil((max + span * 0.08) / step) * step;
        if (lo < 0 && min >= 0) lo = 0;

        LocalDate first = points.get(0).date;
        LocalDate last = points.get(points.size() - 1).date;
        long days = Math.max(1, ChronoUnit.DAYS.between(first, last));

        // Grid and Y labels
        g.setStroke(new BasicStroke(1f));
        for (double v = lo; v <= hi + step / 2; v += step) {
            int y = PAD_TOP + (int) Math.round(h - (v - lo) / (hi - lo) * h);
            g.setColor(grid != null ? grid : new Color(0xDDDDDD));
            g.drawLine(PAD_LEFT, y, PAD_LEFT + w, y);
            g.setColor(text);
            String label = Fmt.number(v, 1);
            g.drawString(label, PAD_LEFT - 8 - fm.stringWidth(label), y + fm.getAscent() / 2 - 1);
        }
        // X labels: first, middle, last date
        g.setColor(text);
        LocalDate[] ticks = points.size() == 1 ? new LocalDate[] {first}
            : new LocalDate[] {first, first.plusDays(days / 2), last};
        for (LocalDate d : ticks) {
            int x = PAD_LEFT + (int) Math.round((double) ChronoUnit.DAYS.between(first, d) / days * w);
            String label = Fmt.date(d);
            int lx = Math.max(PAD_LEFT - 20, Math.min(x - fm.stringWidth(label) / 2, getWidth() - PAD_RIGHT - fm.stringWidth(label)));
            g.drawString(label, lx, getHeight() - PAD_BOTTOM + fm.getAscent() + 8);
        }
        // Axis title
        g.setFont(base.deriveFont(Font.BOLD));
        g.drawString(units.economy + (units.higherEconomyIsBetter() ? "  ↑ " + t("better") : "  ↓ " + t("better")), PAD_LEFT, PAD_TOP - 10);

        // Position points
        for (Point2 p : points) {
            p.x = PAD_LEFT + (points.size() == 1 ? w / 2.0 : (double) ChronoUnit.DAYS.between(first, p.date) / days * w);
            p.y = PAD_TOP + h - (p.value - lo) / (hi - lo) * h;
        }
        // Series lines
        for (Map.Entry<String, Color> series : colors.entrySet()) {
            Path2D path = new Path2D.Double();
            boolean started = false;
            for (Point2 p : points) {
                if (!p.car.equals(series.getKey())) continue;
                if (started) path.lineTo(p.x, p.y); else path.moveTo(p.x, p.y);
                started = true;
            }
            Color c = series.getValue();
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 120));
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path);
        }
        // Points
        for (Point2 p : points) {
            double r = p == hover ? 6 : 4;
            Ellipse2D dot = new Ellipse2D.Double(p.x - r, p.y - r, r * 2, r * 2);
            g.setColor(colors.get(p.car));
            g.fill(dot);
            g.setColor(background != null ? background : Color.WHITE);
            g.setStroke(new BasicStroke(1.5f));
            g.draw(dot);
        }
        // Legend (top right)
        g.setFont(base);
        int lx = getWidth() - PAD_RIGHT;
        List<Map.Entry<String, Color>> entries = new ArrayList<>(colors.entrySet());
        for (int i = entries.size() - 1; i >= 0; i--) {
            String name = entries.get(i).getKey();
            lx -= fm.stringWidth(name);
            g.setColor(text);
            g.drawString(name, lx, PAD_TOP - 10);
            lx -= 14;
            g.setColor(entries.get(i).getValue());
            g.fillOval(lx, PAD_TOP - 10 - fm.getAscent() / 2 - 4, 9, 9);
            lx -= 14;
        }
    }

    private static double niceStep(double raw) {
        double exp = Math.pow(10, Math.floor(Math.log10(raw)));
        double f = raw / exp;
        double nice = f < 1.5 ? 1 : f < 3 ? 2 : f < 7 ? 5 : 10;
        return nice * exp;
    }
}
