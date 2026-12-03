package fuellog;

import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerDateModel;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Window;
import java.io.File;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

import static fuellog.I18n.t;

/** Small dialogs for the custom date range and the export options. */
final class FilterDialogs {
    private FilterDialogs() {
    }

    /** An inclusive date range; either end may be null. */
    static final class Range {
        final LocalDate from;
        final LocalDate to;

        Range(LocalDate from, LocalDate to) {
            this.from = from;
            this.to = to;
        }
    }

    static JSpinner dateSpinner(LocalDate value) {
        JSpinner spinner = new JSpinner(new SpinnerDateModel(Date.from((value == null ? LocalDate.now() : value)
            .atStartOfDay(ZoneId.systemDefault()).toInstant()), null, null, Calendar.DAY_OF_MONTH));
        spinner.setEditor(new JSpinner.DateEditor(spinner, "yyyy-MM-dd"));
        return spinner;
    }

    static LocalDate value(JSpinner spinner) {
        return ((Date) spinner.getValue()).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    /** Asks for a custom date range. Returns null when cancelled. */
    static Range customRange(Window owner, LocalDate from, LocalDate to) {
        JSpinner start = dateSpinner(from == null ? LocalDate.now().minusMonths(1) : from);
        JSpinner end = dateSpinner(to);
        Range[] result = {null};
        EditDialog d = new EditDialog(owner, t("Custom period"), t("Apply")) {
            @Override
            void validate() throws Invalid {
                if (value(start).isAfter(value(end))) throw new Invalid(t("Enter a valid date range with the start on or before the end."), start);
                result[0] = new Range(value(start), value(end));
            }

            @Override
            void submit() {
                // Nothing to send; the range is applied by the caller.
            }
        };
        d.form.add(t("From:"), start);
        d.form.add(t("To:"), end);
        return d.run(owner) ? result[0] : null;
    }

    /** Chosen export options. */
    static final class Export {
        final String format;
        final String sort;
        final File file;

        Export(String format, String sort, File file) {
            this.format = format;
            this.sort = sort;
            this.file = file;
        }
    }

    static final String[][] FORMATS = {
        {"csv", "CSV (Excel, LibreOffice)"}, {"xlsx", "Excel workbook (.xlsx)"}, {"docx", "Word document (.docx)"},
        {"txt", "Tab-separated text (.txt)"}, {"json", "JSON"},
    };
    static final String[][] SORTS = {
        {"date_desc", "Newest first"}, {"date_asc", "Oldest first"}, {"distance_desc", "Longest distance"},
        {"economy_asc", "Most efficient first"}, {"economy_desc", "Least efficient first"}, {"paid_desc", "Highest amount paid"},
    };

    /** Asks for format, order and file. Returns null when cancelled. */
    static Export export(Window owner, Config config, String filterSummary) {
        JComboBox<MainWindow.Choice> format = new JComboBox<>();
        for (String[] f : FORMATS) format.addItem(new MainWindow.Choice(f[0], t(f[1])));
        format.setSelectedItem(new MainWindow.Choice(config.get("export_format", "csv"), ""));
        JComboBox<MainWindow.Choice> sort = new JComboBox<>();
        for (String[] s : SORTS) sort.addItem(new MainWindow.Choice(s[0], t(s[1])));
        Form form = new Form();
        form.add(t("Format:"), format);
        form.add(t("Order:"), sort);
        form.full(Form.note(String.format(t("Exports the fill-ups shown now (%s), in the units and currency of your account preferences."), filterSummary), 320));
        Mnemonics.assign(form, java.util.Set.of());
        JPanel panel = new JPanel(new java.awt.BorderLayout());
        panel.add(form);
        int answer = JOptionPane.showConfirmDialog(owner, panel, t("Export fill-ups"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) return null;
        String f = ((MainWindow.Choice) format.getSelectedItem()).value;
        config.put("export_format", f);
        JFileChooser chooser = new JFileChooser(config.get("export_dir", System.getProperty("user.home")));
        chooser.setDialogTitle(t("Export fill-ups"));
        chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), "fuel-log-fillups-" + LocalDate.now() + "." + f));
        chooser.setFileFilter(new FileNameExtensionFilter(f.toUpperCase(java.util.Locale.ROOT), f));
        if (chooser.showSaveDialog(owner) != JFileChooser.APPROVE_OPTION) return null;
        File file = chooser.getSelectedFile();
        if (!file.getName().toLowerCase(java.util.Locale.ROOT).endsWith("." + f)) file = new File(file.getParentFile(), file.getName() + "." + f);
        if (file.exists() && JOptionPane.showConfirmDialog(owner, String.format(t("%s already exists. Replace it?"), file.getName()),
            t("Export fill-ups"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) {
            return null;
        }
        if (file.getParentFile() != null) config.put("export_dir", file.getParentFile().getAbsolutePath());
        return new Export(f, ((MainWindow.Choice) sort.getSelectedItem()).value, file);
    }
    /**
     * Asks for the fill-up filters, with ranges in {@code units}. Returns the new filters,
     * {@link FillupFilter#NONE} for Clear, or null when cancelled.
     */
    static FillupFilter fillupFilter(Window owner, FillupFilter current, List<Row> stations, Units units, String currency) {
        FillupFilter f = current.in(units);
        JComboBox<MainWindow.Choice> station = new JComboBox<>();
        station.addItem(new MainWindow.Choice("", t("All stations")));
        for (Row r : stations) {
            station.addItem(new MainWindow.Choice(r.id(), r.text("name") + (r.text("location").isEmpty() ? "" : " · " + r.text("location"))));
        }
        if (!f.stationId.isEmpty()) {
            MainWindow.Choice selected = new MainWindow.Choice(f.stationId, f.stationName);
            station.setSelectedItem(selected);
            if (!selected.equals(station.getSelectedItem())) {
                station.addItem(selected);
                station.setSelectedItem(selected);
            }
        }
        JComboBox<MainWindow.Choice> fuel = choices(t("All fuel types"), DirectoryDialogs.FUEL_TYPES, f.fuelType);
        JComboBox<MainWindow.Choice> flag = choices(t("All fill-ups"), FillupFilter.FLAGS, f.flag);
        JTextField[] fields = new JTextField[6];
        for (int i = 0; i < 6; i++) {
            Double v = i % 2 == 0 ? f.min(i / 2) : f.max(i / 2);
            fields[i] = new JTextField(Fmt.plain(v, 3), 7);
        }
        String[] labels = {String.format(t("Fuel added (%s):"), units.volume), String.format(t("Price (%s):"), currency + "/" + units.volume),
            String.format(t("Paid (%s):"), currency)};
        Form form = new Form();
        form.add(t("Station:"), station);
        form.add(t("Fuel type:"), fuel);
        form.add(t("Show:"), flag);
        for (int i = 0; i < 3; i++) {
            JPanel range = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 0));
            fields[i * 2].setToolTipText(t("Minimum"));
            fields[i * 2 + 1].setToolTipText(t("Maximum"));
            range.add(fields[i * 2]);
            range.add(new javax.swing.JLabel("–"));
            range.add(fields[i * 2 + 1]);
            JLabel label = form.add(labels[i], range);
            label.setLabelFor(fields[i * 2]);
        }
        form.full(Form.note(t("Leave a field empty for no limit. Distance and economy are still measured from each vehicle's previous fill-up, even when that one is hidden."), 340));
        Mnemonics.assign(form, java.util.Set.of());
        Object[] options = {t("Apply"), t("Clear filters"), t("Cancel")};
        while (true) {
            int answer = JOptionPane.showOptionDialog(owner, form, t("Filter fill-ups"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, options, options[0]);
            if (answer == 1) return FillupFilter.NONE;
            if (answer != 0) return null;
            Double[] bounds = new Double[6];
            String error = null;
            for (int i = 0; i < 6 && error == null; i++) {
                String text = fields[i].getText().trim();
                if (text.isEmpty()) continue;
                bounds[i] = Fmt.parse(text);
                if (bounds[i] == null) error = String.format(t("Check the value entered for %s."), labels[i / 2].replace(":", ""));
            }
            if (error == null) {
                try {
                    MainWindow.Choice st = (MainWindow.Choice) station.getSelectedItem();
                    return new FillupFilter(st == null ? "" : st.value, st == null || st.value.isEmpty() ? "" : st.label,
                        ((MainWindow.Choice) fuel.getSelectedItem()).value, ((MainWindow.Choice) flag.getSelectedItem()).value, bounds, units);
                } catch (IllegalArgumentException ex) {
                    error = ex.getMessage();
                }
            }
            JOptionPane.showMessageDialog(owner, error, t("Filter fill-ups"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private static JComboBox<MainWindow.Choice> choices(String all, String[][] table, String selected) {
        JComboBox<MainWindow.Choice> combo = new JComboBox<>();
        combo.addItem(new MainWindow.Choice("", all));
        for (String[] row : table) combo.addItem(new MainWindow.Choice(row[0], t(row[1])));
        combo.setSelectedItem(new MainWindow.Choice(selected, ""));
        if (combo.getSelectedIndex() < 0) combo.setSelectedIndex(0);
        return combo;
    }
}
