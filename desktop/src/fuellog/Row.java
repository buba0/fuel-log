package fuellog;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.Map;

/**
 * Read-only view of one JSON object returned by the API (a fill-up, vehicle or station).
 *
 * <p>PDO returns DECIMAL columns as JSON strings ("34.39000") and integer columns as numbers,
 * so {@link #number(String)} accepts either form.
 */
public final class Row {
    private final Map<String, Object> fields;

    public Row(Map<String, Object> fields) {
        this.fields = fields == null ? Collections.emptyMap() : fields;
    }

    @SuppressWarnings("unchecked")
    public static Row of(Object value) {
        return new Row(value instanceof Map ? (Map<String, Object>) value : null);
    }

    public String text(String key) {
        Object value = fields.get(key);
        if (value == null) return "";
        if (value instanceof Double) {
            double d = (Double) value;
            if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
        }
        return value.toString();
    }

    /** Numeric value or {@code null} when the field is missing, null or not numeric. */
    public Double number(String key) {
        Object value = fields.get(key);
        if (value instanceof Number) return ((Number) value).doubleValue();
        if (value instanceof String) {
            try {
                double d = Double.parseDouble(((String) value).trim());
                return Double.isFinite(d) ? d : null;
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    /** The raw JSON value (map, list, string, number, boolean or null). */
    public Object raw(String key) {
        return fields.get(key);
    }

    public String id() {
        return text("id");
    }

    /** The {@code filled_at} date, or {@code null} when absent or malformed. */
    public LocalDate date() {
        try {
            return LocalDate.parse(text("filled_at"));
        } catch (DateTimeParseException ex) {
            return null;
        }
    }
}
