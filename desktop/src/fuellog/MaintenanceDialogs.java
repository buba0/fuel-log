package fuellog;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import static fuellog.I18n.t;

/** Forms for maintenance tasks: add or edit a task, record a service, and browse or prune its history. */
final class MaintenanceDialogs {
    private MaintenanceDialogs() {
    }

    /** Suggested task names, the same list the web form offers. */
    static final String[] SUGGESTIONS = {
        "Oil change", "Oil filter", "Air filter", "Cabin filter", "Fuel filter", "Spark plugs", "Brake fluid", "Brake pads",
        "Coolant", "Timing belt", "Tyre rotation", "Seasonal tyre change", "Chain lubrication", "Technical inspection", "Insurance renewal",
    };

    /** The latest odometer reading of a vehicle from the fill-form history, or null. */
    static ApiClient.Reading latest(Map<String, List<ApiClient.Reading>> readings, String carId) {
        List<ApiClient.Reading> list = readings == null ? null : readings.get(carId);
        return list == null || list.isEmpty() ? null : list.get(list.size() - 1);
    }

    /**
     * Adds a task ({@code task} null) or edits one. A new task also asks when it was last done, which
     * starts its service history. {@code readings} pre-fills the odometer. Returns true when saved.
     */
    static boolean task(Window owner, ApiClient api, Units units, List<Row> cars, Row task, Map<String, List<ApiClient.Reading>> readings) {
        boolean editing = task != null;
        Row r = editing ? task : new Row(null);
        JComboBox<MainWindow.Choice> car = new JComboBox<>();
        for (Row c : cars) car.addItem(new MainWindow.Choice(c.id(), c.text("name")));
        if (editing) car.setSelectedItem(new MainWindow.Choice(r.text("car_id"), ""));
        JComboBox<String> name = new JComboBox<>();
        name.setEditable(true);
        for (String s : SUGGESTIONS) name.addItem(t(s));
        name.setSelectedItem(editing ? r.text("name") : "");
        Double intervalKm = r.number("interval_km");
        JTextField distance = new JTextField(intervalKm == null ? "" : Fmt.plain(units.distance(intervalKm), 3), 10);
        String originalDistance = distance.getText();
        JTextField months = new JTextField(r.number("interval_months") == null ? "" : String.valueOf(r.number("interval_months").intValue()), 5);
        JTextField notes = new JTextField(r.text("notes"), 28);
        JSpinner lastDone = FilterDialogs.dateSpinner(LocalDate.now());
        JTextField odometer = new JTextField(12);
        double[] prefilledKm = {Double.NaN};
        Runnable prefill = () -> {
            MainWindow.Choice c = (MainWindow.Choice) car.getSelectedItem();
            ApiClient.Reading reading = c == null ? null : latest(readings, c.value);
            prefilledKm[0] = reading == null ? Double.NaN : reading.km;
            odometer.setText(reading == null ? "" : Fmt.plain(units.distance(reading.km), 1));
        };
        String[] prefilledText = {""};
        if (!editing) {
            prefill.run();
            prefilledText[0] = odometer.getText();
            car.addActionListener(e -> {
                prefill.run();
                prefilledText[0] = odometer.getText();
            });
        }
        Map<String, Object> body = new LinkedHashMap<>();

        EditDialog d = new EditDialog(owner, editing ? t("Edit maintenance task") : t("Add maintenance task"), t("Save task")) {
            @Override
            void validate() throws Invalid {
                MainWindow.Choice c = (MainWindow.Choice) car.getSelectedItem();
                if (c == null) throw new Invalid(t("Choose a vehicle."), car);
                Object selected = name.getEditor().getItem();
                String n = selected == null ? "" : selected.toString().trim();
                if (n.isEmpty() || n.codePointCount(0, n.length()) > 100) throw new Invalid(t("Enter a task name (up to 100 characters)."), name);
                Double km = null;
                if (!distance.getText().trim().isEmpty()) {
                    Double v = Fmt.parse(distance.getText());
                    if (v == null || v <= 0) throw new Invalid(t("Enter the distance interval as a number greater than zero."), distance);
                    km = editing && distance.getText().equals(originalDistance) && intervalKm != null ? intervalKm : units.distanceToKm(v);
                }
                Integer m = null;
                if (!months.getText().trim().isEmpty()) {
                    String text = months.getText().trim();
                    if (!text.matches("\\d{1,3}") || Integer.parseInt(text) < 1 || Integer.parseInt(text) > 600) {
                        throw new Invalid(t("Enter the time interval in whole months (1–600)."), months);
                    }
                    m = Integer.parseInt(text);
                }
                if (km == null && m == null) throw new Invalid(t("Enter a distance interval, a time interval, or both."), distance);
                body.clear();
                body.put("car_id", c.value);
                body.put("name", n);
                if (km != null) body.put("interval_distance", Fmt.api(km));
                if (m != null) body.put("interval_months", m);
                body.put("notes", text(notes));
                if (!editing) {
                    LocalDate date = FilterDialogs.value(lastDone);
                    if (date.isAfter(LocalDate.now())) throw new Invalid(t("Enter the service date (today or earlier)."), lastDone);
                    body.put("last_done_at", date.toString());
                    Double reading = odometerKm(odometer, prefilledText[0], prefilledKm[0], units);
                    if (reading == null && !odometer.getText().trim().isEmpty()) throw new Invalid(t("Check the odometer reading."), odometer);
                    if (reading == null && km != null) throw new Invalid(t("Enter the odometer reading. This task is due by distance."), odometer);
                    if (reading != null) body.put("odometer", Fmt.api(reading));
                }
            }

            @Override
            void submit() throws Exception {
                api.saveMaintenanceTask(editing ? task.id() : null, body);
            }
        };
        d.form.add(t("Vehicle:"), car);
        d.form.add(t("Task:"), name);
        d.form.add(String.format(t("Every … (%s):"), units.distance), distance);
        d.form.add(t("Every … (months):"), months);
        d.form.full(Form.note(t("Fill in one or both. With both, the task is due at whichever comes first."), 340));
        if (!editing) {
            d.form.heading(t("Last done"));
            d.form.add(t("Date:"), lastDone);
            d.form.add(String.format(t("Odometer (%s):"), units.distance), odometer);
            d.form.full(Form.note(t("Pre-filled from the latest fill-up. Required when the task is due by distance."), 340));
        }
        d.form.add(t("Notes:"), notes);
        DirectoryDialogs.limit(notes, 500);
        DirectoryDialogs.limit(months, 3);
        if (name.getEditor().getEditorComponent() instanceof JTextField) {
            DirectoryDialogs.limit((JTextField) name.getEditor().getEditorComponent(), 100);
        }
        return d.run(owner);
    }

    /** The odometer field in km: the exact pre-filled value when unchanged, null when empty or invalid. */
    private static Double odometerKm(JTextField field, String prefilledText, double prefilledKm, Units units) {
        String text = field.getText().trim();
        if (text.isEmpty()) return null;
        if (field.getText().equals(prefilledText) && !Double.isNaN(prefilledKm)) return prefilledKm;
        Double v = Fmt.parse(text);
        return v == null || v < 0 ? null : units.distanceToKm(v);
    }

    /** Records that {@code task} was done. Returns true when saved. */
    static boolean done(Window owner, ApiClient api, Units units, String currency, Row task, Map<String, List<ApiClient.Reading>> readings) {
        JSpinner date = FilterDialogs.dateSpinner(LocalDate.now());
        ApiClient.Reading reading = latest(readings, task.text("car_id"));
        double prefilledKm = reading != null ? reading.km : task.number("current_km") != null ? task.number("current_km") : Double.NaN;
        JTextField odometer = new JTextField(Double.isNaN(prefilledKm) ? "" : Fmt.plain(units.distance(prefilledKm), 1), 12);
        String prefilledText = odometer.getText();
        JTextField cost = new JTextField(10);
        JTextField notes = new JTextField(28);
        boolean byDistance = task.number("interval_km") != null;
        Map<String, Object> body = new LinkedHashMap<>();
        EditDialog d = new EditDialog(owner, t("Mark maintenance done"), t("Save service record")) {
            @Override
            void validate() throws Invalid {
                LocalDate when = FilterDialogs.value(date);
                if (when.isAfter(LocalDate.now())) throw new Invalid(t("Enter the service date (today or earlier)."), date);
                Double km = odometerKm(odometer, prefilledText, prefilledKm, units);
                if (km == null && !odometer.getText().trim().isEmpty()) throw new Invalid(t("Check the odometer reading."), odometer);
                if (km == null && byDistance) throw new Invalid(t("Enter the odometer reading. This task is due by distance."), odometer);
                Double amount = null;
                if (!cost.getText().trim().isEmpty()) {
                    amount = Fmt.parse(cost.getText());
                    if (amount == null || amount < 0) throw new Invalid(t("Enter the cost as a number, or leave it empty."), cost);
                }
                body.clear();
                body.put("done_at", when.toString());
                if (km != null) body.put("odometer", Fmt.api(km));
                if (amount != null) body.put("cost", Fmt.api(amount));
                body.put("notes", text(notes));
            }

            @Override
            void submit() throws Exception {
                api.markMaintenanceDone(task.id(), body);
            }
        };
        d.form.heading(task.text("name") + " · " + task.text("car_name"));
        d.form.add(t("Done on:"), date);
        d.form.add(String.format(t("Odometer (%s):"), units.distance), odometer);
        if (reading != null) {
            d.form.full(Form.note(String.format(t("Latest fill-up reading: %s on %s."), MaintenancePanel.distance(reading.km, units), Fmt.date(reading.date)), 340));
        }
        d.form.add(currency.isEmpty() ? t("Cost:") : String.format(t("Cost (%s):"), currency), cost);
        d.form.add(t("Notes:"), notes);
        DirectoryDialogs.limit(notes, 500);
        return d.run(owner);
    }

    /**
     * Shows a task's service history and lets the user delete records (all but the last one, which
     * is the baseline for the next due date). Returns true when anything was deleted.
     */
    static boolean history(Window owner, ApiClient api, Units units, String currency, Row task) {
        JDialog dialog = new JDialog(owner, String.format(t("Service history: %s"), task.text("name")), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        List<Row> entries = new ArrayList<>(ApiClient.history(task));
        boolean[] changed = {false};
        RecordsPanel panel = new RecordsPanel(task.text("name") + " · " + task.text("car_name"), MaintenancePanel.interval(task, units));
        panel.column(t("Date"), LocalDate.class, h -> MaintenancePanel.parse(h.text("done_at")));
        panel.column(String.format(t("Odometer (%s)"), units.distance), Double.class, h -> units.distance(h.number("odometer_km")));
        panel.column(currency.isEmpty() ? t("Cost") : String.format(t("Cost (%s)"), currency), Double.class, h -> h.number("cost"));
        panel.column(t("Notes"), String.class, h -> h.text("notes"));
        panel.table.setDefaultRenderer(LocalDate.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setText(value == null ? Fmt.DASH : Fmt.date((LocalDate) value));
            }
        });
        panel.table.getColumnModel().getColumn(2).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setHorizontalAlignment(javax.swing.SwingConstants.RIGHT);
                setText(Fmt.money((Double) value, ""));
            }
        });
        JButton[] delete = {null};
        delete[0] = panel.rowAction(t("Delete record…"), h -> {
            if (entries.size() <= 1) {
                panel.setMessage(t("A task needs at least one service record. Record the correct service first, or delete the task."), true);
                return;
            }
            String question = String.format(t("Delete the service record from %s?"), MaintenancePanel.entry(h, units, currency));
            if (JOptionPane.showConfirmDialog(dialog, question, t("Delete service record"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
            panel.setMessage(t("Saving…"), false);
            delete[0].setEnabled(false);
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    api.deleteMaintenanceEntry(h.id());
                    return null;
                }

                @Override
                protected void done() {
                    try {
                        get();
                        entries.removeIf(e -> e.id().equals(h.id()));
                        changed[0] = true;
                        panel.setRows(entries);
                        panel.setMessage(t("Service record deleted."), false);
                    } catch (ExecutionException ex) {
                        panel.setMessage(ex.getCause().getMessage(), true);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    delete[0].setEnabled(panel.selected() != null);
                }
            }.execute();
        });
        panel.clearPrimary();
        panel.table.getInputMap(javax.swing.JComponent.WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_DELETE, 0), "deleteRecord");
        panel.table.getActionMap().put("deleteRecord", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (delete[0].isEnabled()) delete[0].doClick();
            }
        });
        panel.setRows(entries);
        JButton close = new JButton(t("Close"));
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 10, 10, 10));
        buttons.add(close);
        dialog.getContentPane().add(panel, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(close);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
            javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
        Mnemonics.assign(dialog.getContentPane(), java.util.Set.of());
        dialog.setSize(640, 380);
        dialog.setLocationRelativeTo(owner);
        if (!entries.isEmpty()) panel.select(entries.get(0).id());
        dialog.setVisible(true);
        return changed[0];
    }
}
