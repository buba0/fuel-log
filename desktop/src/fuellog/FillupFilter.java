package fuellog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static fuellog.I18n.t;

/**
 * Fill-up filters beyond period and vehicle: station, fuel type, kind of fill-up, and ranges for the
 * amount, price per unit and total paid. The server applies them (API parameters station_id,
 * fuel_type, flag, min_/max_volume, min_/max_price, min_/max_total), so the dashboard, the lists and
 * exports agree. Ranges are in {@link #units}, sent as {@code range_units}.
 */
final class FillupFilter {
    static final String[][] FLAGS = {
        {"alert", "With an alert"}, {"estimated", "With estimated values"}, {"gifted", "Gifted fuel (zero price)"}, {"paid", "Paid fuel"},
    };
    static final String[] RANGES = {"volume", "price", "total"};
    static final FillupFilter NONE = new FillupFilter("", "", "", "", new Double[6], Units.METRIC);

    final String stationId;
    final String stationName;
    final String fuelType;
    final String flag;
    /** min/max volume, min/max price, min/max total; null when open. */
    private final Double[] bounds;
    final Units units;

    FillupFilter(String stationId, String stationName, String fuelType, String flag, Double[] bounds, Units units) {
        this.stationId = stationId == null ? "" : stationId;
        this.stationName = stationName == null ? "" : stationName;
        this.fuelType = fuelType == null ? "" : fuelType;
        this.flag = flag == null ? "" : flag;
        if (bounds.length != 6) throw new IllegalArgumentException("Six bounds expected");
        this.bounds = bounds.clone();
        this.units = units;
        for (int i = 0; i < 6; i += 2) {
            if (this.bounds[i] != null && this.bounds[i] < 0 || this.bounds[i + 1] != null && this.bounds[i + 1] < 0) {
                throw new IllegalArgumentException(t("Enter zero or a positive number for each range."));
            }
            if (this.bounds[i] != null && this.bounds[i + 1] != null && this.bounds[i] > this.bounds[i + 1]) {
                throw new IllegalArgumentException(t("Enter each range with the minimum at or below the maximum."));
            }
        }
    }

    Double min(int range) {
        return bounds[range * 2];
    }

    Double max(int range) {
        return bounds[range * 2 + 1];
    }

    /** The number of active criteria; a range counts once. */
    int count() {
        int n = (stationId.isEmpty() ? 0 : 1) + (fuelType.isEmpty() ? 0 : 1) + (flag.isEmpty() ? 0 : 1);
        for (int i = 0; i < 3; i++) if (min(i) != null || max(i) != null) n++;
        return n;
    }

    boolean active() {
        return count() > 0;
    }

    /** API query parameters; empty when no filter is set. */
    Map<String, String> query() {
        Map<String, String> q = new LinkedHashMap<>();
        if (!stationId.isEmpty()) q.put("station_id", stationId);
        if (!fuelType.isEmpty()) q.put("fuel_type", fuelType);
        if (!flag.isEmpty()) q.put("flag", flag);
        boolean ranges = false;
        for (int i = 0; i < 3; i++) {
            if (min(i) != null) q.put("min_" + RANGES[i], Fmt.api(min(i)));
            if (max(i) != null) q.put("max_" + RANGES[i], Fmt.api(max(i)));
            ranges |= min(i) != null || max(i) != null;
        }
        if (ranges) q.put("range_units", units.name().toLowerCase(java.util.Locale.ROOT));
        return q;
    }

    /** The same ranges in other display units, for editing after View → Units changed. */
    FillupFilter in(Units target) {
        if (target == units) return this;
        Double[] b = bounds.clone();
        for (int i = 0; i < 2; i++) {
            Double v = b[i];
            if (v != null) b[i] = target.volume(units.volumeToLiters(v));
            v = b[2 + i];
            if (v != null) b[2 + i] = target.price(units.priceToPerLiter(v));
        }
        return new FillupFilter(stationId, stationName, fuelType, flag, b, target);
    }

    /** A short description such as "Shell · Paid fuel · fuel added 20–40 L", for the toolbar and messages. */
    String describe(String currency) {
        List<String> parts = new ArrayList<>();
        if (!stationName.isEmpty()) parts.add(stationName);
        if (!fuelType.isEmpty()) parts.add(DirectoryDialogs.label(DirectoryDialogs.FUEL_TYPES, fuelType));
        if (!flag.isEmpty()) parts.add(DirectoryDialogs.label(FLAGS, flag));
        String[] names = {t("fuel added"), t("price"), t("paid")};
        String[] unit = {units.volume, currency + "/" + units.volume, currency};
        for (int i = 0; i < 3; i++) {
            if (min(i) == null && max(i) == null) continue;
            String range = min(i) != null && max(i) != null ? Fmt.number(min(i)) + "–" + Fmt.number(max(i))
                : min(i) != null ? "≥ " + Fmt.number(min(i)) : "≤ " + Fmt.number(max(i));
            parts.add(names[i] + " " + range + " " + unit[i]);
        }
        return String.join(" · ", parts);
    }
}
