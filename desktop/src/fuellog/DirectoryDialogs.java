package fuellog;

import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import java.awt.Window;
import java.util.LinkedHashMap;
import java.util.Map;

import static fuellog.I18n.t;

/** Add/edit forms for vehicles and stations, matching the web app's fields and limits. */
final class DirectoryDialogs {
    private DirectoryDialogs() {
    }

    static final String[][] VEHICLE_TYPES = {
        {"car", "Car"}, {"moped", "Moped"}, {"motorcycle", "Motorcycle"}, {"truck", "Truck"}, {"van", "Van"}, {"other", "Other"},
    };
    static final String[][] FUEL_TYPES = {
        {"petrol", "Petrol"}, {"diesel", "Diesel"}, {"lpg", "LPG"}, {"hybrid", "Hybrid"}, {"electric", "Electric"}, {"other", "Other"},
    };

    /** Translated label for a vehicle or fuel type code. */
    static String label(String[][] table, String code) {
        for (String[] row : table) if (row[0].equals(code)) return t(row[1]);
        return code;
    }

    private static JComboBox<MainWindow.Choice> combo(String[][] table, String selected) {
        JComboBox<MainWindow.Choice> box = new JComboBox<>();
        for (String[] row : table) box.addItem(new MainWindow.Choice(row[0], t(row[1])));
        box.setSelectedItem(new MainWindow.Choice(selected, ""));
        return box;
    }

    /** Edits {@code car} (a row from the vehicles list) or adds a vehicle when it is null. Returns true when saved. */
    static boolean vehicle(Window owner, ApiClient api, Units units, Row car) {
        boolean editing = car != null;
        Row r = editing ? car : new Row(null);
        JTextField name = new JTextField(r.text("name"), 24);
        Double capacityLiters = r.number("tank_capacity_liters");
        JTextField capacity = new JTextField(capacityLiters == null ? "" : Fmt.plain(units.volume(capacityLiters)), 10);
        String originalCapacity = capacity.getText();
        JComboBox<MainWindow.Choice> type = combo(VEHICLE_TYPES, editing ? r.text("vehicle_type") : "car");
        JComboBox<MainWindow.Choice> fuel = combo(FUEL_TYPES, editing ? r.text("fuel_type") : "other");
        JTextField make = new JTextField(r.text("make"), 24);
        JTextField model = new JTextField(r.text("model"), 24);
        JTextField year = new JTextField(r.text("model_year"), 6);
        JTextField engine = new JTextField(r.text("engine"), 24);
        JTextField registration = new JTextField(r.text("registration"), 12);
        JCheckBox metering = new JCheckBox(t("Supports fuel economy metering"), "1".equals(r.text("fuel_metering")));
        Map<String, Object> body = new LinkedHashMap<>();

        EditDialog d = new EditDialog(owner, editing ? t("Edit vehicle") : t("Add vehicle"), t("Save vehicle")) {
            @Override
            void validate() throws Invalid {
                String n = text(name);
                if (n.isEmpty() || n.codePointCount(0, n.length()) > 100) throw new Invalid(t("Enter a vehicle name (up to 100 characters)."), name);
                Double c = Fmt.parse(capacity.getText());
                if (c == null || c <= 0) throw new Invalid(t("Enter the tank capacity (greater than zero)."), capacity);
                String y = text(year);
                if (!y.isEmpty() && !y.matches("\\d{4}")) throw new Invalid(t("Enter a whole year, for example 2018."), year);
                body.clear();
                body.put("name", n);
                // An untouched capacity is sent exactly as stored, so unit conversion cannot change it.
                body.put("capacity", editing && capacity.getText().equals(originalCapacity) && capacityLiters != null
                    ? Fmt.api(capacityLiters) : Fmt.api(units.volumeToLiters(c)));
                body.put("vehicle_type", ((MainWindow.Choice) type.getSelectedItem()).value);
                body.put("fuel_type", ((MainWindow.Choice) fuel.getSelectedItem()).value);
                body.put("make", text(make));
                body.put("model", text(model));
                body.put("model_year", y);
                body.put("engine", text(engine));
                body.put("registration", text(registration));
                body.put("fuel_metering", metering.isSelected());
            }

            @Override
            void submit() throws Exception {
                api.saveCar(editing ? car.id() : null, body);
            }
        };
        d.form.heading(t("Vehicle"));
        d.form.add(t("Vehicle name:"), name);
        d.form.add(t("Tank capacity") + " (" + units.volume + "):", capacity);
        d.form.add(t("Vehicle type:"), type);
        d.form.add(t("Fuel type:"), fuel);
        d.form.full(metering);
        d.form.full(Form.note(t("Turn on metering if the vehicle shows its own fuel economy; you can then record that reading with each fill-up."), 340));
        d.form.heading(t("Details (optional)"));
        d.form.add(t("Make:"), make);
        d.form.add(t("Model:"), model);
        d.form.add(t("Model year:"), year);
        d.form.add(t("Engine:"), engine);
        d.form.add(t("Registration:"), registration);
        limit(name, 100);
        limit(make, 60);
        limit(model, 60);
        limit(engine, 100);
        limit(registration, 30);
        limit(year, 4);
        return d.run(owner);
    }

    /** Edits {@code station} or adds one when it is null. Returns true when saved. */
    static boolean station(Window owner, ApiClient api, Row station) {
        boolean editing = station != null;
        Row r = editing ? station : new Row(null);
        JTextField name = new JTextField(r.text("name"), 24);
        JTextField location = new JTextField(r.text("location"), 24);
        Map<String, Object> body = new LinkedHashMap<>();
        EditDialog d = new EditDialog(owner, editing ? t("Edit station") : t("Add station"), t("Save station")) {
            @Override
            void validate() throws Invalid {
                String n = text(name);
                if (n.isEmpty() || n.codePointCount(0, n.length()) > 100) throw new Invalid(t("Enter a station name (up to 100 characters)."), name);
                body.clear();
                body.put("name", n);
                body.put("location", text(location));
            }

            @Override
            void submit() throws Exception {
                api.saveStation(editing ? station.id() : null, body);
            }
        };
        d.form.add(t("Station name:"), name);
        d.form.add(t("Location:"), location);
        d.form.full(Form.note(t("Optional. Add a street or town to tell apart stations with the same name."), 300));
        limit(name, 100);
        limit(location, 150);
        return d.run(owner);
    }

    /** Stops typing past {@code max} characters (the server's limit). */
    static void limit(JTextField field, int max) {
        ((javax.swing.text.AbstractDocument) field.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override
            public void insertString(FilterBypass fb, int offset, String string, javax.swing.text.AttributeSet attr)
                throws javax.swing.text.BadLocationException {
                replace(fb, offset, 0, string, attr);
            }

            @Override
            public void replace(FilterBypass fb, int offset, int length, String text, javax.swing.text.AttributeSet attrs)
                throws javax.swing.text.BadLocationException {
                if (text == null) text = "";
                int room = max - (fb.getDocument().getLength() - length);
                if (room <= 0) return;
                super.replace(fb, offset, length, text.length() > room ? text.substring(0, room) : text, attrs);
            }
        });
    }
}
