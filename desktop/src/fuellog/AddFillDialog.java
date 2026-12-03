package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SpinnerDateModel;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import static fuellog.I18n.t;

/**
 * New or edited fill-up form. Loads vehicles, stations and defaults from {@code resource=fill-form}, converts the
 * display units back to km/L before posting, and never retries automatically.
 */
final class AddFillDialog {
    private AddFillDialog() {
    }

    /** Returns true when a fill-up was created. */
    static boolean show(Window owner, ApiClient api, Units units) {
        return show(owner, api, units, null);
    }

    /** Edits {@code existing} (a fill-up row from the snapshot), or creates a new one when it is null. Returns true when saved. */
    static boolean show(Window owner, ApiClient api, Units units, Row existing) {
        return new State(owner, api, units, existing).run();
    }

    private static final class State {
        final Window owner;
        final ApiClient api;
        final Units units;
        /** The fill-up being edited, or null for a new one. */
        final Row existing;
        final JDialog dialog;
        boolean created;
        List<Row> cars = List.of();
        java.util.Map<String, List<ApiClient.Reading>> history = java.util.Map.of();
        /** True while the odometer field holds an estimate rather than a reading. */
        boolean estimated;
        boolean settingOdometer;
        final JButton estimate = new JButton(t("Estimate"));
        final JLabel estimateNote = new JLabel(" ");
        String currency = "";

        final JComboBox<MainWindow.Choice> car = new JComboBox<>();
        final JComboBox<MainWindow.Choice> station = new JComboBox<>();
        final JSpinner date = new JSpinner(new SpinnerDateModel(new Date(), null, null, Calendar.DAY_OF_MONTH));
        final JTextField amount = new JTextField(10);
        final JTextField price = new JTextField(10);
        final JTextField odometer = new JTextField(10);
        final JSlider tank = new JSlider(0, 100, 0);
        final JLabel tankLabel = new JLabel();
        final JTextField reported = new JTextField(10);
        final JLabel reportedLabel;
        final JLabel total = new JLabel(Fmt.DASH);
        final JLabel priceLabel;
        final JLabel message = new JLabel(" ");
        final JButton save = new JButton(t("Save"));
        final JButton cancel = new JButton(t("Cancel"));

        State(Window owner, ApiClient api, Units units, Row existing) {
            this.owner = owner;
            this.api = api;
            this.units = units;
            this.existing = existing;
            dialog = new JDialog(owner, existing == null ? t("New fill-up") : t("Edit fill-up"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);

            date.setEditor(new JSpinner.DateEditor(date, "yyyy-MM-dd"));
            tank.setMajorTickSpacing(25);
            tank.setMinorTickSpacing(5);
            tank.setPaintTicks(true);
            tank.setPaintLabels(true);

            Form form = new Form();
            form.heading(t("Visit"));
            form.add(t("Vehicle:"), car);
            form.add(t("Station:"), station);
            form.add(t("Date:"), date);
            form.heading(t("Fuel and cost"));
            form.add(t("Fuel added") + " (" + units.volume + "):", amount);
            priceLabel = form.add(t("Price per unit") + ":", price);
            form.add(t("Total paid:"), total);
            form.full(Form.note(t("Enter zero price for gifted fuel. Fuel economy is calculated from consecutive fill-ups."), 340));
            form.heading(t("Odometer and tank"));
            JPanel odometerRow = new JPanel(new BorderLayout(6, 0));
            odometerRow.add(odometer, BorderLayout.CENTER);
            odometerRow.add(estimate, BorderLayout.EAST);
            estimate.setToolTipText(t("Uses previous distance per day. Check the estimate before saving."));
            JLabel odometerLabel = form.add(t("Odometer") + " (" + units.distance + "):", odometerRow);
            odometerLabel.setLabelFor(odometer);
            form.full(estimateNote);
            form.add(t("Fuel before filling:"), tank);
            form.full(tankLabel);
            reportedLabel = form.add(t("Vehicle-reported economy") + " (" + units.economy + "):", reported);
            form.full(message);

            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            buttons.setBorder(BorderFactory.createEmptyBorder(4, 10, 10, 10));
            buttons.add(cancel);
            buttons.add(save);
            dialog.getContentPane().add(form, BorderLayout.CENTER);
            dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
            dialog.getRootPane().setDefaultButton(save);
            int shortcut = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
            for (KeyStroke k : new KeyStroke[] {KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcut), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, shortcut)}) {
                dialog.getRootPane().registerKeyboardAction(e -> { if (save.isEnabled()) save.doClick(); }, k, JComponent.WHEN_IN_FOCUSED_WINDOW);
            }
            Mnemonics.assign(dialog.getContentPane(), java.util.Set.of());
            dialog.getRootPane().registerKeyboardAction(e -> { if (cancel.isEnabled()) dialog.dispose(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
            dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
            dialog.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosing(java.awt.event.WindowEvent e) {
                    if (cancel.isEnabled()) dialog.dispose();
                }
            });

            cancel.addActionListener(e -> dialog.dispose());
            save.addActionListener(e -> save());
            estimate.addActionListener(e -> estimateOdometer());
            car.addActionListener(e -> updateDerived());
            tank.addChangeListener(e -> updateDerived());
            DocumentListener listener = new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    updateDerived();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    updateDerived();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    updateDerived();
                }
            };
            amount.getDocument().addDocumentListener(listener);
            price.getDocument().addDocumentListener(listener);
            odometer.getDocument().addDocumentListener(listener);
            // Typing a reading replaces an estimate.
            odometer.getDocument().addDocumentListener(new DocumentListener() {
                private void changed() {
                    if (!settingOdometer && estimated) {
                        estimated = false;
                        estimateNote.setText(" ");
                    }
                }

                @Override
                public void insertUpdate(DocumentEvent e) {
                    changed();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    changed();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    changed();
                }
            });
        }

        boolean run() {
            setBusy(true, t("Loading vehicles and stations…"));
            updateDerived();
            dialog.pack();
            dialog.setLocationRelativeTo(owner);
            load();
            dialog.setVisible(true);
            return created;
        }

        void load() {
            new SwingWorker<ApiClient.FillForm, Void>() {
                @Override
                protected ApiClient.FillForm doInBackground() throws Exception {
                    return api.fillForm();
                }

                @Override
                protected void done() {
                    try {
                        ApiClient.FillForm form = get();
                        cars = form.cars;
                        currency = form.currency;
                        history = form.history;
                        for (Row c : form.cars) car.addItem(new MainWindow.Choice(c.id(), c.text("name")));
                        for (Row s : form.stations) {
                            String loc = s.text("location");
                            station.addItem(new MainWindow.Choice(s.id(), s.text("name") + (loc.isEmpty() ? "" : " · " + loc)));
                        }
                        car.setSelectedItem(new MainWindow.Choice(form.defaults.text("car_id"), ""));
                        station.setSelectedItem(new MainWindow.Choice(form.defaults.text("station_id"), ""));
                        Double p = units.price(form.defaults.number("price"));
                        if (p != null) price.setText(Fmt.number(p, 3));
                        priceLabel.setText(t("Price per unit") + " (" + currency + "/" + units.volume + "):");
                        if (existing != null) prefill();
                        if (form.cars.isEmpty() || form.stations.isEmpty()) {
                            setBusy(false, null);
                            showMessage(t("Add a vehicle and a station first (Vehicles and Stations tabs), then reopen this form."), true);
                            save.setEnabled(false);
                            return;
                        }
                        setBusy(false, " ");
                        amount.requestFocusInWindow();
                    } catch (ExecutionException ex) {
                        setBusy(false, null);
                        save.setEnabled(false);
                        showMessage(ex.getCause().getMessage(), true);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    updateDerived();
                    dialog.pack();
                }
            }.execute();
        }

        /** Field text right after prefill, so untouched fields send their exact stored value. */
        final java.util.Map<JTextField, String> originalText = new java.util.HashMap<>();

        /** The canonical stored value when the field was not edited, otherwise the converted input. */
        String canonical(JTextField field, String storedKey, double converted) {
            if (existing != null && field.getText().equals(originalText.get(field))) {
                Double stored = existing.number(storedKey);
                if (stored != null) return Fmt.api(stored);
            }
            return Fmt.api(converted);
        }

        /** Fills the form from the fill-up being edited, converting to display units. */
        void prefill() {
            car.setSelectedItem(new MainWindow.Choice(existing.text("car_id"), ""));
            station.setSelectedItem(new MainWindow.Choice(existing.text("station_id"), ""));
            LocalDate day = existing.date();
            if (day != null) date.setValue(Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant()));
            Double v = units.volume(existing.number("liters"));
            if (v != null) amount.setText(Fmt.plain(v));
            Double p = units.price(existing.number("price_per_liter"));
            if (p != null) price.setText(Fmt.plain(p));
            Double o = units.distance(existing.number("odometer_km"));
            settingOdometer = true;
            if (o != null) odometer.setText(Fmt.plain(o));
            settingOdometer = false;
            estimated = "1".equals(existing.text("estimated_odometer"));
            if (estimated) estimateNote.setText(t("The odometer reading was estimated."));
            Double percent = existing.number("tank_before_percent");
            if (percent != null) tank.setValue((int) Math.round(percent));
            Double r = existing.number("reported_consumption");
            if (r != null) {
                Double shown = units.economy(r);
                if (shown != null) reported.setText(Fmt.plain(shown));
            }
            for (JTextField f : new JTextField[] {amount, price, odometer, reported}) originalText.put(f, f.getText());
        }

        /** Estimates the odometer from earlier readings of the selected vehicle, like the web form. */
        void estimateOdometer() {
            MainWindow.Choice c = (MainWindow.Choice) car.getSelectedItem();
            LocalDate day = ((Date) date.getValue()).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
            Double km = c == null ? null : ApiClient.estimateOdometer(history.get(c.value), day);
            if (km == null) {
                estimateNote.setText(t("At least two earlier fill-ups on different days are needed."));
                return;
            }
            settingOdometer = true;
            odometer.setText(Fmt.plain(units.distance(km), 1));
            settingOdometer = false;
            estimated = true;
            estimateNote.setText(t("Estimated from previous distance per day. Check it before saving."));
            odometer.requestFocusInWindow();
        }

        Row selectedCar() {
            MainWindow.Choice c = (MainWindow.Choice) car.getSelectedItem();
            if (c == null) return null;
            for (Row r : cars) if (r.id().equals(c.value)) return r;
            return null;
        }

        void updateDerived() {
            Double a = Fmt.parse(amount.getText());
            Double p = Fmt.parse(price.getText());
            total.setText(a != null && p != null ? Fmt.money(a * p, currency) : Fmt.DASH);
            Row selected = selectedCar();
            Double capacity = selected == null ? null : selected.number("tank_capacity_liters");
            String text = tank.getValue() + "%";
            if (capacity != null) {
                text += " ≈ " + Fmt.withUnit(units.volume(capacity * tank.getValue() / 100.0), units.volume) + " " + t("remaining before filling");
            }
            tankLabel.setText(text);
            boolean metering = selected != null && Double.valueOf(1).equals(selected.number("fuel_metering"));
            reported.setVisible(metering);
            reportedLabel.setVisible(metering);
            if (!metering) reported.setText("");
        }

        void setBusy(boolean busy, String text) {
            for (JComponent c : new JComponent[] {car, station, date, amount, price, odometer, estimate, tank, reported, save}) c.setEnabled(!busy);
            if (text != null) showMessage(text, false);
        }

        void showMessage(String text, boolean error) {
            message.setForeground(error ? new Color(0xC62828) : javax.swing.UIManager.getColor("Label.foreground"));
            message.setText("<html><div style='width:340px'>" + text.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>") + "</div></html>");
        }

        void save() {
            MainWindow.Choice c = (MainWindow.Choice) car.getSelectedItem();
            MainWindow.Choice s = (MainWindow.Choice) station.getSelectedItem();
            Double a = Fmt.parse(amount.getText());
            Double p = Fmt.parse(price.getText());
            Double o = Fmt.parse(odometer.getText());
            if (c == null || s == null) {
                showMessage(t("Choose a vehicle and a station."), true);
                return;
            }
            if (a == null || a <= 0) {
                showMessage(t("Enter the amount of fuel added (greater than zero)."), true);
                amount.requestFocusInWindow();
                return;
            }
            if (p == null || p < 0) {
                showMessage(t("Enter the price per unit (zero or more)."), true);
                price.requestFocusInWindow();
                return;
            }
            if (o == null || o < 0) {
                showMessage(t("Enter the odometer reading."), true);
                odometer.requestFocusInWindow();
                return;
            }
            LocalDate day = ((Date) date.getValue()).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
            Map<String, String> body = new LinkedHashMap<>();
            body.put("car_id", c.value);
            body.put("station_id", s.value);
            body.put("filled_at", day.toString());
            body.put("volume", canonical(amount, "liters", units.volumeToLiters(a)));
            body.put("price", canonical(price, "price_per_liter", units.priceToPerLiter(p)));
            body.put("odometer", canonical(odometer, "odometer_km", units.distanceToKm(o)));
            Double originalPercent = existing == null ? null : existing.number("tank_before_percent");
            // Keep a fractional level (for example from an applied estimate) unless the slider was moved.
            boolean keepPercent = originalPercent != null && Math.round(originalPercent) == tank.getValue();
            body.put("tank_level", keepPercent ? Fmt.api(originalPercent) : Integer.toString(tank.getValue()));
            body.put("estimated_odometer", estimated ? "1" : "0");
            if (reported.isVisible() && !reported.getText().isBlank()) {
                Double r = Fmt.parse(reported.getText());
                if (r == null || r <= 0) {
                    showMessage(t("Enter a positive vehicle-reported economy or leave it empty."), true);
                    reported.requestFocusInWindow();
                    return;
                }
                body.put("reported_consumption", canonical(reported, "reported_consumption", units.economyToLitersPer100Km(r)));
            }
            setBusy(true, t("Saving…"));
            cancel.setEnabled(false);
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() throws Exception {
                    if (existing == null) return api.createFill(body);
                    api.updateFill(existing.id(), body);
                    return existing.id();
                }

                @Override
                protected void done() {
                    cancel.setEnabled(true);
                    try {
                        get();
                        created = true;
                        dialog.dispose();
                    } catch (ExecutionException ex) {
                        setBusy(false, null);
                        Throwable cause = ex.getCause();
                        showMessage(cause.getMessage(), true);
                        if (cause instanceof ApiClient.ApiException && ((ApiClient.ApiException) cause).uncertain) {
                            JOptionPane.showMessageDialog(dialog, cause.getMessage(), dialog.getTitle(), JOptionPane.WARNING_MESSAGE);
                        }
                        dialog.pack();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
            }.execute();
        }
    }
}
