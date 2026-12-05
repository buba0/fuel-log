package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import static fuellog.I18n.t;

/** Account → Preferences (the web app's settings) and Account → API tokens. */
final class AccountDialogs {
    private AccountDialogs() {
    }

    static final String[] DIMENSIONS = {"distance", "volume", "economy", "price"};

    /**
     * Edits the account preferences stored on the server. These control the web app and downloads;
     * the desktop app keeps its own display units (View → Units). Returns true when saved.
     */
    @SuppressWarnings("unchecked")
    static boolean preferences(Window owner, ApiClient api, Row settings, List<Row> cars, List<Row> stations) {
        JComboBox<MainWindow.Choice> defaultCar = new JComboBox<>();
        defaultCar.addItem(new MainWindow.Choice("", t("Use last fill-up")));
        for (Row c : cars) defaultCar.addItem(new MainWindow.Choice(c.id(), c.text("name")));
        defaultCar.setSelectedItem(new MainWindow.Choice(settings.text("default_car_id"), ""));
        JComboBox<MainWindow.Choice> defaultStation = new JComboBox<>();
        defaultStation.addItem(new MainWindow.Choice("", t("Use last fill-up")));
        for (Row s : stations) {
            String loc = s.text("location");
            defaultStation.addItem(new MainWindow.Choice(s.id(), s.text("name") + (loc.isEmpty() ? "" : " · " + loc)));
        }
        defaultStation.setSelectedItem(new MainWindow.Choice(settings.text("default_station_id"), ""));
        JComboBox<MainWindow.Choice> language = new JComboBox<>(new MainWindow.Choice[] {
            new MainWindow.Choice("en", "English"), new MainWindow.Choice("pl", "Polski")});
        language.setSelectedItem(new MainWindow.Choice(settings.text("language"), ""));
        JComboBox<MainWindow.Choice> theme = new JComboBox<>(new MainWindow.Choice[] {
            new MainWindow.Choice("system", t("System")), new MainWindow.Choice("light", t("Light")), new MainWindow.Choice("dark", t("Dark"))});
        theme.setSelectedItem(new MainWindow.Choice(settings.text("theme"), ""));
        JTextField currency = new JTextField(settings.text("currency"), 5);
        DirectoryDialogs.limit(currency, 3);
        JComboBox<MainWindow.Choice> preset = new JComboBox<>(new MainWindow.Choice[] {
            new MainWindow.Choice("metric", t("Metric")), new MainWindow.Choice("us", t("US imperial")),
            new MainWindow.Choice("uk", t("UK imperial")), new MainWindow.Choice("custom", t("Custom"))});
        preset.setSelectedItem(new MainWindow.Choice(settings.text("preset"), ""));

        Object optionsValue = settings.raw("unit_options");
        Map<String, Object> options = optionsValue instanceof Map ? (Map<String, Object>) optionsValue : Map.of();
        Map<String, Object> presets = settings.raw("presets") instanceof Map ? (Map<String, Object>) settings.raw("presets") : Map.of();
        Row current = Row.of(settings.raw("units"));
        Map<String, JComboBox<MainWindow.Choice>> unitBoxes = new LinkedHashMap<>();
        for (String dim : DIMENSIONS) {
            JComboBox<MainWindow.Choice> box = new JComboBox<>();
            Object dimOptions = options.get(dim);
            if (dimOptions instanceof Map) {
                for (Map.Entry<String, Object> e : ((Map<String, Object>) dimOptions).entrySet()) {
                    String label = String.valueOf(e.getValue());
                    box.addItem(new MainWindow.Choice(e.getKey(), dim.equals("price") ? String.format(t("Per %s"), label) : label));
                }
            }
            box.setSelectedItem(new MainWindow.Choice(current.text(dim), ""));
            unitBoxes.put(dim, box);
        }
        Runnable syncUnits = () -> {
            String p = ((MainWindow.Choice) preset.getSelectedItem()).value;
            Row values = Row.of(presets.get(p));
            for (String dim : DIMENSIONS) {
                JComboBox<MainWindow.Choice> box = unitBoxes.get(dim);
                box.setEnabled(p.equals("custom"));
                if (!p.equals("custom") && !values.text(dim).isEmpty()) box.setSelectedItem(new MainWindow.Choice(values.text(dim), ""));
            }
        };
        preset.addActionListener(e -> syncUnits.run());
        syncUnits.run();

        Map<String, Object> body = new LinkedHashMap<>();
        EditDialog d = new EditDialog(owner, t("Account preferences"), t("Save preferences")) {
            @Override
            void validate() throws Invalid {
                String code = text(currency).toUpperCase(java.util.Locale.ROOT);
                if (!code.matches("[A-Z]{3}")) throw new Invalid(t("Enter a three-letter currency code, for example PLN, EUR or USD."), currency);
                body.clear();
                body.put("default_car_id", ((MainWindow.Choice) defaultCar.getSelectedItem()).value);
                body.put("default_station_id", ((MainWindow.Choice) defaultStation.getSelectedItem()).value);
                body.put("language", ((MainWindow.Choice) language.getSelectedItem()).value);
                body.put("theme", ((MainWindow.Choice) theme.getSelectedItem()).value);
                body.put("currency", code);
                body.put("preset", ((MainWindow.Choice) preset.getSelectedItem()).value);
                for (String dim : DIMENSIONS) {
                    MainWindow.Choice c = (MainWindow.Choice) unitBoxes.get(dim).getSelectedItem();
                    if (c != null) body.put(dim, c.value);
                }
            }

            @Override
            void submit() throws Exception {
                api.saveSettings(body);
            }
        };
        d.form.full(Form.note(t("These preferences are stored in your account and apply to the web app and downloads. The language also applies to this app; its display units are under View → Units."), 360));
        d.form.heading(t("Fill-up defaults"));
        d.form.add(t("Default vehicle:"), defaultCar);
        d.form.add(t("Default station:"), defaultStation);
        d.form.heading(t("Web app"));
        d.form.add(t("Language:"), language);
        d.form.full(Form.note(t("Also the language of this app."), 360));
        d.form.add(t("Theme:"), theme);
        d.form.add(t("Currency code:"), currency);
        d.form.full(Form.note(t("Changing the code relabels your recorded amounts; it does not convert them."), 360));
        d.form.heading(t("Units"));
        d.form.add(t("Unit preset:"), preset);
        d.form.add(t("Distance and odometer:"), unitBoxes.get("distance"));
        d.form.add(t("Fuel volume and tank capacity:"), unitBoxes.get("volume"));
        d.form.add(t("Fuel economy:"), unitBoxes.get("economy"));
        d.form.add(t("Price per fuel unit:"), unitBoxes.get("price"));
        return d.run(owner);
    }

    /**
     * Lists, creates and revokes personal API tokens. {@code onCurrentRevoked} runs when the token this
     * app uses was revoked, so the app can disconnect.
     */
    static void tokens(Window owner, ApiClient api, Runnable onCurrentRevoked) {
        JDialog dialog = new JDialog(owner, t("API tokens"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        DefaultTableModel model = new DefaultTableModel(new Object[] {t("Name"), t("Created"), t("Used by this app")}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        List<String> ids = new ArrayList<>();
        List<Boolean> current = new ArrayList<>();
        JTable table = new JTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setRowHeight(table.getRowHeight() + 6);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new java.awt.Dimension(520, 180));
        JLabel status = new JLabel(" ");
        JTextField name = new JTextField(20);
        DirectoryDialogs.limit(name, 80);
        JButton create = new JButton(t("Create token"));
        JButton revoke = new JButton(t("Revoke…"));
        JButton close = new JButton(t("Close"));
        JTextField created = new JTextField(40);
        created.setEditable(false);
        JButton copy = new JButton(t("Copy"));
        JPanel newToken = new JPanel(new BorderLayout(6, 4));
        newToken.add(new JLabel(t("New token (shown only once):")), BorderLayout.NORTH);
        newToken.add(created, BorderLayout.CENTER);
        newToken.add(copy, BorderLayout.EAST);
        newToken.setVisible(false);
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(created.getText()), null);
            status.setText(t("Token copied to the clipboard."));
        });

        Runnable[] reload = new Runnable[1];
        java.util.function.BiConsumer<String, Boolean> show = (text, error) -> {
            status.setText(text == null || text.isEmpty() ? " " : text);
            status.setForeground(error ? new Color(0xC62828) : javax.swing.UIManager.getColor("Label.foreground"));
        };
        reload[0] = () -> new SwingWorker<Row, Void>() {
            @Override
            protected Row doInBackground() throws Exception {
                return api.tokens();
            }

            @Override
            protected void done() {
                try {
                    Row r = get();
                    model.setRowCount(0);
                    ids.clear();
                    current.clear();
                    Object list = r.raw("tokens");
                    if (list instanceof List) {
                        for (Object o : (List<?>) list) {
                            Row token = Row.of(o);
                            ids.add(token.id());
                            boolean mine = "true".equals(token.text("current"));
                            current.add(mine);
                            model.addRow(new Object[] {token.text("name"), token.text("created_at"), mine ? t("Yes") : ""});
                        }
                    }
                    if ("true".equals(r.text("legacy"))) {
                        boolean mine = "true".equals(r.text("legacy_current"));
                        ids.add("legacy");
                        current.add(mine);
                        model.addRow(new Object[] {t("Existing API token"), "", mine ? t("Yes") : ""});
                    }
                    revoke.setEnabled(table.getSelectedRow() >= 0);
                } catch (ExecutionException ex) {
                    show.accept(ex.getCause().getMessage(), true);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();

        table.getSelectionModel().addListSelectionListener(e -> revoke.setEnabled(table.getSelectedRow() >= 0));
        revoke.setEnabled(false);
        create.addActionListener(e -> {
            String n = name.getText().trim();
            create.setEnabled(false);
            show.accept(t("Saving…"), false);
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() throws Exception {
                    return api.createToken(n);
                }

                @Override
                protected void done() {
                    create.setEnabled(true);
                    try {
                        created.setText(get());
                        newToken.setVisible(true);
                        name.setText("");
                        show.accept(t("Copy the new token now. It cannot be shown again."), false);
                        dialog.pack();
                        created.selectAll();
                        created.requestFocusInWindow();
                        reload[0].run();
                    } catch (ExecutionException ex) {
                        show.accept(ex.getCause().getMessage(), true);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
            }.execute();
        });
        revoke.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (row < 0) return;
            int index = table.convertRowIndexToModel(row);
            String id = ids.get(index);
            boolean mine = current.get(index);
            String question = "<html><b>" + String.format(t("Revoke the token “%s”?"), String.valueOf(model.getValueAt(index, 0)).replace("<", "&lt;")) + "</b><br>"
                + t("Apps and scripts using it will stop working.")
                + (mine ? "<br><br><b>" + t("This app uses this token. It will be disconnected.") + "</b>" : "") + "</html>";
            if (JOptionPane.showConfirmDialog(dialog, question, t("Revoke token"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
            revoke.setEnabled(false);
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    api.revokeToken(id);
                    return null;
                }

                @Override
                protected void done() {
                    try {
                        get();
                        if (mine) {
                            dialog.dispose();
                            onCurrentRevoked.run();
                            return;
                        }
                        show.accept(t("Token revoked."), false);
                        reload[0].run();
                    } catch (ExecutionException ex) {
                        show.accept(ex.getCause().getMessage(), true);
                        revoke.setEnabled(true);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
            }.execute();
        });
        close.addActionListener(e -> dialog.dispose());

        Form form = new Form();
        form.full(Form.note(t("Each personal token can read your data and make changes. Give each device or script its own token, and revoke the ones you no longer need."), 480));
        form.full(scroll);
        form.heading(t("Create a token"));
        JPanel createRow = new JPanel(new BorderLayout(6, 0));
        createRow.add(name, BorderLayout.CENTER);
        createRow.add(create, BorderLayout.EAST);
        JLabel nameLabel = form.add(t("Token name:"), createRow);
        nameLabel.setLabelFor(name);
        form.full(newToken);
        form.full(status);
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setBorder(BorderFactory.createEmptyBorder(4, 10, 10, 10));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.add(revoke);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.add(close);
        buttons.add(left, BorderLayout.WEST);
        buttons.add(right, BorderLayout.EAST);
        dialog.getContentPane().add(form, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "revoke");
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "revoke");
        table.getActionMap().put("revoke", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (revoke.isEnabled()) revoke.doClick();
            }
        });
        name.addActionListener(e -> create.doClick());
        Mnemonics.assign(dialog.getContentPane(), java.util.Set.of());
        reload[0].run();
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }
}
