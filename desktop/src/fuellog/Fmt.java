package fuellog;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;

/** Locale-aware number and date formatting helpers. */
public final class Fmt {
    private Fmt() {
    }

    public static final String DASH = "—";

    public static String number(Double value, int maxFraction) {
        if (value == null) return DASH;
        NumberFormat f = NumberFormat.getNumberInstance(I18n.locale());
        f.setMinimumFractionDigits(0);
        f.setMaximumFractionDigits(maxFraction);
        return f.format(value);
    }

    public static String number(Double value) {
        return number(value, 2);
    }

    public static String withUnit(Double value, String unit) {
        return withUnit(value, unit, 2);
    }

    public static String withUnit(Double value, String unit, int maxFraction) {
        if (value == null) return DASH;
        return unit == null || unit.isEmpty() ? number(value, maxFraction) : number(value, maxFraction) + " " + unit;
    }

    public static String money(Double value, String currency) {
        if (value == null) return DASH;
        NumberFormat f = NumberFormat.getNumberInstance(I18n.locale());
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return f.format(value) + (currency == null || currency.isEmpty() ? "" : " " + currency);
    }

    public static String date(LocalDate date) {
        if (date == null) return DASH;
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(I18n.locale()).format(date);
    }

    /**
     * Parses user input, accepting both "1.5" and "1,5" regardless of locale.
     * Returns {@code null} for empty, malformed or non-finite input.
     */
    public static Double parse(String text) {
        if (text == null) return null;
        String s = text.trim().replace(' ', ' ').replace(" ", "");
        if (s.isEmpty()) return null;
        if (s.indexOf(',') >= 0 && s.indexOf('.') < 0) {
            s = s.replace(',', '.');
        } else {
            // Treat whichever separator appears last as the decimal point; drop the other as grouping.
            int lastComma = s.lastIndexOf(',');
            int lastDot = s.lastIndexOf('.');
            if (lastComma > lastDot) {
                s = s.replace(".", "").replace(',', '.');
            } else {
                s = s.replace(",", "");
            }
        }
        if (!s.matches("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)")) return null;
        try {
            double d = Double.parseDouble(s);
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Editable number for input fields: locale decimal separator, no grouping, up to {@code maxFraction} decimals. */
    public static String plain(Double value, int maxFraction) {
        if (value == null) return "";
        NumberFormat f = NumberFormat.getNumberInstance(I18n.locale());
        f.setGroupingUsed(false);
        f.setMinimumFractionDigits(0);
        f.setMaximumFractionDigits(maxFraction);
        return f.format(value);
    }

    public static String plain(Double value) {
        return plain(value, 6);
    }

    /** Plain machine format for API payloads: no grouping, dot decimal, up to 7 decimals. */
    public static String api(double value) {
        NumberFormat f = NumberFormat.getNumberInstance(java.util.Locale.ROOT);
        f.setGroupingUsed(false);
        f.setMinimumFractionDigits(0);
        f.setMaximumFractionDigits(7);
        return f.format(value);
    }
}
