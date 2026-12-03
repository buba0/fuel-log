package fuellog;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JTabbedPane;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;

import static fuellog.I18n.t;

/** Main application window: toolbar filters, the Dashboard, Fill-ups, Vehicles, Stations, Fuel prices, Alerts and Maintenance tabs, status bar. */
public final class MainWindow extends JFrame {
    /** A labelled choice for combo boxes. */
    static final class Choice {
        final String value;
        final String label;

        Choice(String value, String label) {
            this.value = value;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Choice && ((Choice) o).value.equals(value);
        }

        @Override
        public int hashCode() {
            return value.hashCode();
        }
    }

    private final Config config;
    private ApiClient client;
    private ApiClient.Snapshot snapshot;
    /** Incremented per refresh so slower, older responses are ignored. */
    private int generation;
    /** Incremented per connect/disconnect so responses for a previous server or token are ignored. */
    private int connection;
    private boolean updatingVehicles;

    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final JTabbedPane tabs = new JTabbedPane();
    private final DashboardPanel dashboard;
    private final FillupsPanel fillups;
    private final RecordsPanel vehicles;
    private final RecordsPanel stations;
    private final PricesPanel prices;
    private final AlertsPanel alerts;
    private final MaintenancePanel maintenance;
    private List<Row> maintenanceRows = List.of();
    /** Why maintenance could not be loaded (for example an older server), or null. */
    private String maintenanceError;
    private static final int MAINTENANCE_TAB = 6;
    private List<Row> carRows = List.of();
    private List<Row> stationRows = List.of();
    private List<Row> alertRows = List.of();
    private String previousPeriod;
    private boolean updatingPeriod;
    private final JComboBox<Choice> period = new JComboBox<>();
    private final JComboBox<Choice> vehicle = new JComboBox<>();
    private final JButton filterButton = new JButton();
    /** Station, fuel type, kind and range filters for fill-ups; not saved between runs. */
    private FillupFilter fillupFilter = FillupFilter.NONE;
    private final JLabel status = new JLabel(" ");
    private final JProgressBar busy = new JProgressBar();
    private final Action refreshAction;
    private final Action addAction;
    private JButton welcomeButton;

    public MainWindow(Config config) {
        super("Fuel Log");
        this.config = config;
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        setIconImages(Icons.appIcons());
        setMinimumSize(new Dimension(820, 560));

        refreshAction = action(t("Refresh"), KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), e -> refresh());
        addAction = action(t("Add fill-up…"), KeyStroke.getKeyStroke(KeyEvent.VK_N, java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()), e -> addFill());

        dashboard = new DashboardPanel(this::showDetails);
        fillups = new FillupsPanel(this::showDetails, this::editFill, this::confirmDelete, this::exportFillups);
        vehicles = vehiclesPanel();
        stations = stationsPanel();
        prices = new PricesPanel();
        alerts = new AlertsPanel(a -> reviewAlert(a, "apply"), a -> reviewAlert(a, "dismiss"), this::editAlertFill, this::recalculateAlerts);
        tabs.addTab(t("Dashboard"), dashboard);
        tabs.addTab(t("Fill-ups"), fillups);
        tabs.addTab(t("Vehicles"), vehicles);
        tabs.addTab(t("Stations"), stations);
        tabs.addTab(t("Fuel prices"), prices);
        tabs.addTab(t("Alerts"), alerts);
        maintenance = new MaintenancePanel(this::editMaintenance, this::markMaintenanceDone, this::maintenanceHistory,
            this::deleteMaintenance, () -> editMaintenance(null));
        tabs.addTab(t("Maintenance"), maintenance);
        for (int i = 0; i < tabs.getTabCount(); i++) tabs.setMnemonicAt(i, KeyEvent.VK_1 + i);

        JPanel connected = new JPanel(new BorderLayout());
        connected.add(toolbar(), BorderLayout.NORTH);
        connected.add(tabs, BorderLayout.CENTER);
        content.add(welcome(), "welcome");
        content.add(connected, "main");

        JPanel statusBar = new JPanel(new BorderLayout(8, 0));
        statusBar.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        busy.setIndeterminate(true);
        busy.setVisible(false);
        busy.setPreferredSize(new Dimension(90, 12));
        statusBar.add(status, BorderLayout.CENTER);
        statusBar.add(busy, BorderLayout.EAST);

        getContentPane().add(content, BorderLayout.CENTER);
        getContentPane().add(statusBar, BorderLayout.SOUTH);
        setJMenuBar(menu());
        restoreBounds();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                saveBounds();
            }
        });
        int mask = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        javax.swing.InputMap keys = getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), "refresh");
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_R, mask), "refresh");
        getRootPane().getActionMap().put("refresh", refreshAction);
        Mnemonics.assign(getJMenuBar());
        Mnemonics.assign(getContentPane(), Mnemonics.of(getJMenuBar()));

        connect(false);
    }

    private static Action action(String name, KeyStroke key, java.util.function.Consumer<ActionEvent> handler) {
        Action a = new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                handler.accept(e);
            }
        };
        if (key != null) a.putValue(Action.ACCELERATOR_KEY, key);
        return a;
    }

    private JMenuBar menu() {
        JMenuBar bar = new JMenuBar();
        int mask = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

        JMenu file = new JMenu(t("File"));
        file.setMnemonic(KeyEvent.VK_F);
        JMenuItem connect = new JMenuItem(t("Connection settings…"));
        connect.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_COMMA, mask));
        connect.addActionListener(e -> openConnection());
        JMenuItem disconnect = new JMenuItem(t("Disconnect"));
        disconnect.addActionListener(e -> disconnect());
        JMenuItem quit = new JMenuItem(t("Exit"));
        quit.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q, mask));
        quit.addActionListener(e -> dispose());
        JMenuItem addVehicle = new JMenuItem(t("Add vehicle…"));
        addVehicle.addActionListener(e -> editVehicle(null));
        JMenuItem addStation = new JMenuItem(t("Add station…"));
        addStation.addActionListener(e -> editStation(null));
        JMenuItem export = new JMenuItem(t("Export fill-ups…"));
        export.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_E, mask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        export.addActionListener(e -> exportFillups());
        file.add(new JMenuItem(addAction));
        file.add(addVehicle);
        file.add(addStation);
        JMenuItem addTask = new JMenuItem(t("Add maintenance task…"));
        addTask.addActionListener(e -> editMaintenance(null));
        file.add(addTask);
        file.addSeparator();
        file.add(export);
        file.add(new JMenuItem(refreshAction));
        file.addSeparator();
        file.add(connect);
        file.add(disconnect);
        file.addSeparator();
        file.add(quit);

        JMenu view = new JMenu(t("View"));
        view.setMnemonic(KeyEvent.VK_V);
        JMenu units = new JMenu(t("Units"));
        ButtonGroup unitGroup = new ButtonGroup();
        String[][] unitChoices = {{"METRIC", t("Metric (km, L, L/100 km)")}, {"US", t("US (mi, US gal, mpg)")}, {"UK", t("UK (mi, UK gal, mpg)")}};
        for (String[] u : unitChoices) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(u[1], config.units().name().equals(u[0]));
            item.addActionListener(e -> {
                config.put("units", u[0]);
                render();
            });
            unitGroup.add(item);
            units.add(item);
        }
        // One language setting: the account's, shared with the web app. Choosing here saves it to the account.
        JMenu language = new JMenu(t("Language"));
        ButtonGroup languageGroup = new ButtonGroup();
        String current = I18n.locale().getLanguage().equals("pl") ? "pl" : "en";
        for (String[] l : new String[][] {{"en", "English"}, {"pl", "Polski"}}) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(l[1], current.equals(l[0]));
            item.setToolTipText(t("Saved to your account, so the web app uses the same language."));
            item.addActionListener(e -> chooseLanguage(l[0]));
            languageGroup.add(item);
            language.add(item);
        }
        view.add(units);
        view.add(language);
        List<JMenuItem> tabItems = new java.util.ArrayList<>();
        for (int i = 0; i < tabs.getTabCount(); i++) {
            int index = i;
            JMenuItem item = new JMenuItem(tabs.getTitleAt(i));
            item.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_1 + i, mask));
            item.addActionListener(e -> tabs.setSelectedIndex(index));
            tabItems.add(item);
        }
        JMenuItem search = new JMenuItem(t("Search fill-ups"));
        search.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F, mask));
        search.addActionListener(e -> {
            if (client == null) return;
            tabs.setSelectedIndex(1);
            fillups.focusSearch();
        });
        JMenuItem chart = new JMenuItem(t("Focus chart"));
        chart.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_G, mask));
        chart.addActionListener(e -> {
            if (client == null) return;
            tabs.setSelectedIndex(0);
            dashboard.focusChart();
        });
        JMenuItem periodItem = new JMenuItem(t("Choose period"));
        periodItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_P, mask));
        periodItem.addActionListener(e -> openCombo(period));
        JMenuItem vehicleItem = new JMenuItem(t("Choose vehicle"));
        vehicleItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_E, mask));
        vehicleItem.addActionListener(e -> openCombo(vehicle));
        JMenuItem allVehicles = new JMenuItem(t("Show all vehicles"));
        allVehicles.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_0, mask));
        allVehicles.addActionListener(e -> {
            if (client != null && vehicle.getItemCount() > 0) vehicle.setSelectedIndex(0);
        });
        view.addSeparator();
        for (JMenuItem item : tabItems) view.add(item);
        view.addSeparator();
        view.add(search);
        view.add(chart);
        view.addSeparator();
        JMenuItem filterItem = new JMenuItem(t("Filter fill-ups…"));
        filterItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F, mask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        filterItem.addActionListener(e -> chooseFillupFilter());
        JMenuItem clearFilter = new JMenuItem(t("Clear fill-up filters"));
        clearFilter.addActionListener(e -> setFillupFilter(FillupFilter.NONE));
        view.add(periodItem);
        view.add(vehicleItem);
        view.add(allVehicles);
        view.add(filterItem);
        view.add(clearFilter);

        JMenu account = new JMenu(t("Account"));
        JMenuItem preferences = new JMenuItem(t("Preferences…"));
        preferences.addActionListener(e -> openPreferences());
        JMenuItem tokens = new JMenuItem(t("API tokens…"));
        tokens.addActionListener(e -> {
            if (client != null) AccountDialogs.tokens(this, client, this::currentTokenRevoked);
        });
        JMenuItem recalculate = new JMenuItem(t("Recalculate alerts"));
        recalculate.addActionListener(e -> recalculateAlerts());
        account.add(preferences);
        account.add(tokens);
        account.addSeparator();
        account.add(recalculate);

        JMenu help = new JMenu(t("Help"));
        help.setMnemonic(KeyEvent.VK_H);
        JMenuItem about = new JMenuItem(t("About Fuel Log Desktop"));
        about.addActionListener(e -> JOptionPane.showMessageDialog(this,
            "<html><b>Fuel Log Desktop " + FuelLogDesktop.VERSION + "</b><br><br>"
                + t("A native Java Swing client for a Fuel Log server.") + "<br>"
                + t("Settings folder:") + " " + config.directory() + "<br>"
                + "Java " + System.getProperty("java.version") + " · " + UIManager.getLookAndFeel().getName() + "</html>",
            t("About Fuel Log Desktop"), JOptionPane.INFORMATION_MESSAGE, Icons.appIcon(64)));
        JMenuItem shortcuts = new JMenuItem(t("Keyboard shortcuts"));
        shortcuts.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0));
        shortcuts.addActionListener(e -> Shortcuts.show(this));
        JMenuItem updates = new JMenuItem(t("Check for updates…"));
        updates.addActionListener(e -> UpdateDialogs.checkNow(this, config, this::saveBounds));
        javax.swing.JCheckBoxMenuItem autoUpdates = new javax.swing.JCheckBoxMenuItem(t("Check for updates automatically"), UpdateDialogs.automatic(config));
        autoUpdates.addActionListener(e -> config.put("update_auto", Boolean.toString(autoUpdates.isSelected())));
        help.add(shortcuts);
        help.addSeparator();
        help.add(updates);
        help.add(autoUpdates);
        help.addSeparator();
        help.add(about);

        bar.add(file);
        bar.add(view);
        bar.add(account);
        bar.add(help);
        return bar;
    }

    /** Focuses a toolbar filter and opens its list, so arrow keys and Enter pick a value. */
    private void openCombo(JComboBox<Choice> combo) {
        if (client == null) return;
        combo.requestFocusInWindow();
        SwingUtilities.invokeLater(() -> {
            if (combo.isShowing()) combo.showPopup();
        });
    }

    private JToolBar toolbar() {
        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        bar.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        JButton add = new JButton(addAction);
        add.setFont(add.getFont().deriveFont(Font.BOLD));
        bar.add(add);
        bar.add(Box.createHorizontalStrut(6));
        bar.add(new JButton(refreshAction));
        bar.addSeparator(new Dimension(18, 0));
        JLabel periodLabel = new JLabel(t("Period:") + " ");
        periodLabel.setLabelFor(period);
        bar.add(periodLabel);
        // Arrow keys move through the open list without applying each entry; Enter or a click applies it.
        period.putClientProperty("JComboBox.isTableCellEditor", Boolean.TRUE);
        vehicle.putClientProperty("JComboBox.isTableCellEditor", Boolean.TRUE);
        period.addItem(new Choice("0", t("Lifetime")));
        period.addItem(new Choice("30", t("Last 30 days")));
        period.addItem(new Choice("90", t("Last 90 days")));
        period.addItem(new Choice("365", t("Last 365 days")));
        period.addItem(new Choice("year", t("This year")));
        period.addItem(new Choice("custom", customLabel()));
        period.setSelectedItem(new Choice(config.get("period", "0"), ""));
        if (period.getSelectedIndex() < 0) period.setSelectedIndex(0);
        previousPeriod = ((Choice) period.getSelectedItem()).value;
        period.addActionListener(e -> {
            if (updatingPeriod) return;
            Choice c = (Choice) period.getSelectedItem();
            if (c == null) return;
            if (c.value.equals("custom") && !chooseCustomRange()) {
                setPeriod(previousPeriod);
                return;
            }
            previousPeriod = c.value;
            config.put("period", c.value);
            refresh();
        });
        period.setMaximumSize(period.getPreferredSize());
        bar.add(period);
        bar.add(Box.createHorizontalStrut(12));
        JLabel vehicleLabel = new JLabel(t("Vehicle:") + " ");
        vehicleLabel.setLabelFor(vehicle);
        bar.add(vehicleLabel);
        vehicle.addItem(new Choice("", t("All vehicles")));
        vehicle.setPrototypeDisplayValue(new Choice("x", "XXXXXXXXXXXXXXXXXXXXXXX"));
        vehicle.setMaximumSize(vehicle.getPreferredSize());
        vehicle.addActionListener(e -> {
            if (!updatingVehicles) refresh();
        });
        bar.add(vehicle);
        bar.add(Box.createHorizontalStrut(8));
        filterButton.addActionListener(e -> chooseFillupFilter());
        filterButton.setFocusable(false);
        bar.add(filterButton);
        updateFilterButton();
        bar.add(Box.createHorizontalGlue());
        return bar;
    }

    private JPanel welcome() {
        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.insets = new Insets(6, 6, 6, 6);
        panel.add(new JLabel(Icons.appIcon(96)), c);
        JLabel title = new JLabel("Fuel Log");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 26f));
        panel.add(title, c);
        JLabel text = new JLabel(t("Connect your account to view your fuel history and statistics."), SwingConstants.CENTER);
        panel.add(text, c);
        JButton connect = new JButton(t("Connect account…"));
        connect.addActionListener(e -> openConnection());
        welcomeButton = connect;
        c.insets = new Insets(16, 6, 6, 6);
        panel.add(connect, c);
        return panel;
    }

    /** Creates the API client from saved settings and shows either the welcome screen or the data. */
    private void connect(boolean showErrors) {
        generation++;
        connection++;
        snapshot = null;
        client = null;
        carRows = List.of();
        fillupFilter = FillupFilter.NONE; // station IDs belong to the account
        updateFilterButton();
        stationRows = List.of();
        alertRows = List.of();
        maintenanceRows = List.of();
        maintenanceError = null;
        String server = config.server();
        String token = config.token();
        if (!server.isEmpty() && !token.isEmpty()) {
            try {
                client = new ApiClient(server, token);
            } catch (ApiClient.ApiException ex) {
                if (showErrors) JOptionPane.showMessageDialog(this, ex.getMessage(), "Fuel Log", JOptionPane.ERROR_MESSAGE);
            }
        }
        if (client == null) {
            cards.show(content, "welcome");
            getRootPane().setDefaultButton(welcomeButton);
            welcomeButton.requestFocusInWindow();
            setStatus(t("Not connected."), false);
            addAction.setEnabled(false);
            refreshAction.setEnabled(false);
            render();
            return;
        }
        cards.show(content, "main");
        getRootPane().setDefaultButton(null);
        addAction.setEnabled(true);
        refreshAction.setEnabled(true);
        loadVehicles();
        refresh();
    }

    private void openConnection() {
        if (ConnectionDialog.show(this, config)) {
            updatingVehicles = true;
            vehicle.removeAllItems();
            vehicle.addItem(new Choice("", t("All vehicles")));
            updatingVehicles = false;
            connect(true);
        }
    }

    private void disconnect() {
        if (client == null) return;
        int answer = JOptionPane.showConfirmDialog(this, t("Disconnect and delete the saved API token from this computer?"),
            t("Disconnect"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) return;
        config.deleteToken();
        connect(false);
    }

    /** Loads the vehicle list for the toolbar filter. */
    private void loadVehicles() {
        ApiClient api = client;
        int conn = connection;
        new SwingWorker<ApiClient.FillForm, Void>() {
            @Override
            protected ApiClient.FillForm doInBackground() throws Exception {
                return api.fillForm();
            }

            @Override
            protected void done() {
                if (conn != connection) return;
                try {
                    ApiClient.FillForm form = get();
                    Choice selected = (Choice) vehicle.getSelectedItem();
                    updatingVehicles = true;
                    vehicle.removeAllItems();
                    vehicle.addItem(new Choice("", t("All vehicles")));
                    for (Row car : form.cars) vehicle.addItem(new Choice(car.id(), car.text("name")));
                    vehicle.setSelectedItem(selected != null ? selected : vehicle.getItemAt(0));
                    if (vehicle.getSelectedIndex() < 0) vehicle.setSelectedIndex(0);
                    updatingVehicles = false;
                    if (selected != null && !Objects.equals(selected, vehicle.getSelectedItem())) refresh();
                } catch (InterruptedException | ExecutionException ignored) {
                    // The vehicle filter is optional; dashboard errors are reported by refresh().
                } finally {
                    updatingVehicles = false;
                }
            }
        }.execute();
    }

    /** Reloads statistics and fill-ups for the current filters. Older in-flight responses are discarded. */
    public void refresh() {
        if (client == null) return;
        ApiClient api = client;
        int gen = ++generation;
        Choice p = (Choice) period.getSelectedItem();
        Choice v = (Choice) vehicle.getSelectedItem();
        String[] range = range(p == null ? "0" : p.value);
        String from = range[0];
        String to = range[1];
        String carId = v == null ? "" : v.value;
        FillupFilter filter = fillupFilter;
        loadDirectory();
        loadAlerts();
        loadMaintenance();
        loadLanguage();
        busy.setVisible(true);
        refreshAction.setEnabled(false);
        setStatus(t("Updating…"), false);
        new SwingWorker<ApiClient.Snapshot, Void>() {
            @Override
            protected ApiClient.Snapshot doInBackground() throws Exception {
                return api.snapshot(from, to, carId, filter);
            }

            @Override
            protected void done() {
                if (gen != generation) return;
                busy.setVisible(false);
                refreshAction.setEnabled(true);
                try {
                    snapshot = get();
                    render();
                    setStatus(String.format(t("Signed in as %s · %s · updated %s"), snapshot.user, config.server(),
                        LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))), false);
                } catch (ExecutionException ex) {
                    String message = ex.getCause() instanceof ApiClient.ApiException ? ex.getCause().getMessage() : String.valueOf(ex.getCause());
                    setStatus(message + (snapshot != null ? "  " + t("Previously loaded values may be outdated.") : ""), true);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void render() {
        Units units = config.units();
        String currency = snapshot == null ? "" : snapshot.currency;
        List<Row> rows = snapshot == null ? List.of() : snapshot.fillups;
        dashboard.update(snapshot == null ? null : snapshot.statistics, rows, units, currency);
        fillups.update(rows, units, currency);
        prices.update(rows, units, currency);
        vehicles.refreshHeaders();
        vehicles.setRows(carRows);
        stations.setRows(stationRows);
        alerts.update(alertRows, units);
        tabs.setTitleAt(5, alertRows.isEmpty() ? t("Alerts") : String.format(t("Alerts (%d)"), alertRows.size()));
        maintenance.update(maintenanceRows, units, currency);
        if (maintenanceError != null) maintenance.setMessage(maintenanceError, true);
        List<Row> due = MaintenancePanel.due(maintenanceRows);
        tabs.setTitleAt(MAINTENANCE_TAB, due.isEmpty() ? t("Maintenance") : String.format(t("Maintenance (%d)"), due.size()));
        dashboard.setMaintenance(due, units, () -> tabs.setSelectedIndex(MAINTENANCE_TAB));
    }

    private void setStatus(String text, boolean error) {
        status.setText(text);
        status.setForeground(error ? new Color(0xC62828) : UIManager.getColor("Label.foreground"));
        status.setToolTipText(text);
    }

    private void addFill() {
        if (client == null) return;
        if (AddFillDialog.show(this, client, config.units())) {
            loadVehicles();
            refresh();
        }
    }

    private void showDetails(Row fill) {
        if (snapshot == null) return;
        DetailsDialog.Result result = DetailsDialog.show(this, fill, config.units(), snapshot.currency);
        if (result == DetailsDialog.Result.DELETE) {
            confirmDelete(fill);
        } else if (result == DetailsDialog.Result.EDIT) {
            editFill(fill);
        } else if (result == DetailsDialog.Result.FILTER_VEHICLE) {
            selectVehicle(fill.text("car_id"), fill.text("car_name"));
            tabs.setSelectedIndex(0);
        }
    }

    private void confirmDelete(Row fill) {
        if (client == null) return;
        String summary = fill.text("car_name") + " · " + fill.text("station_name") + " · " + Fmt.date(fill.date());
        int answer = JOptionPane.showConfirmDialog(this,
            "<html><b>" + t("Delete this fill-up?") + "</b><br>" + summary.replace("&", "&amp;").replace("<", "&lt;") + "<br><br>"
                + t("This permanently deletes the fill-up and recalculates your statistics. This cannot be undone.") + "</html>",
            t("Delete fill-up"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) return;
        ApiClient api = client;
        busy.setVisible(true);
        setStatus(t("Deleting…"), false);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                api.deleteFill(fill.id());
                return null;
            }

            @Override
            protected void done() {
                busy.setVisible(false);
                try {
                    get();
                    refresh();
                } catch (ExecutionException ex) {
                    String message = ex.getCause() instanceof ApiClient.ApiException ? ex.getCause().getMessage() : String.valueOf(ex.getCause());
                    setStatus(message, true);
                    JOptionPane.showMessageDialog(MainWindow.this, message, t("Delete fill-up"), JOptionPane.ERROR_MESSAGE);
                    refresh();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    // ----- Period -----

    /** From/to (YYYY-MM-DD or null) for a period choice. */
    private String[] range(String choice) {
        LocalDate today = LocalDate.now();
        switch (choice) {
            case "year":
                return new String[] {today.withDayOfYear(1).toString(), today.toString()};
            case "custom":
                String from = config.get("period_from", "");
                String to = config.get("period_to", "");
                return new String[] {from.isEmpty() ? null : from, to.isEmpty() ? null : to};
            default:
                int days;
                try {
                    days = Integer.parseInt(choice);
                } catch (NumberFormatException ex) {
                    days = 0;
                }
                return new String[] {days > 0 ? today.minusDays(days).toString() : null, null};
        }
    }

    private String customLabel() {
        String from = config.get("period_from", "");
        String to = config.get("period_to", "");
        if (from.isEmpty() && to.isEmpty()) return t("Custom range…");
        return Fmt.date(parseDate(from)) + " – " + Fmt.date(parseDate(to));
    }

    private static LocalDate parseDate(String s) {
        try {
            return s == null || s.isEmpty() ? null : LocalDate.parse(s);
        } catch (java.time.format.DateTimeParseException ex) {
            return null;
        }
    }

    /** Asks for the custom range; returns false when cancelled. */
    private boolean chooseCustomRange() {
        FilterDialogs.Range r = FilterDialogs.customRange(this, parseDate(config.get("period_from", "")), parseDate(config.get("period_to", "")));
        if (r == null) return false;
        config.put("period_from", r.from.toString());
        config.put("period_to", r.to.toString());
        updatingPeriod = true;
        int index = period.getItemCount() - 1;
        period.removeItemAt(index);
        period.addItem(new Choice("custom", customLabel()));
        period.setSelectedIndex(index);
        period.setMaximumSize(period.getPreferredSize());
        updatingPeriod = false;
        return true;
    }

    private void setPeriod(String value) {
        updatingPeriod = true;
        period.setSelectedItem(new Choice(value, ""));
        updatingPeriod = false;
    }

    /** A short description of the current filters, for messages. */
    private String filterSummary() {
        Choice p = (Choice) period.getSelectedItem();
        Choice v = (Choice) vehicle.getSelectedItem();
        String summary = (p == null ? t("Lifetime") : p.label) + ", " + (v == null ? t("All vehicles") : v.label);
        return fillupFilter.active() ? summary + ", " + fillupFilter.describe(snapshot == null ? "" : snapshot.currency) : summary;
    }

    /** View → Filter fill-ups and the toolbar button. */
    private void chooseFillupFilter() {
        if (client == null) return;
        FillupFilter chosen = FilterDialogs.fillupFilter(this, fillupFilter, stationRows == null ? List.of() : stationRows, config.units(),
            snapshot == null ? "" : snapshot.currency);
        if (chosen != null) setFillupFilter(chosen);
    }

    private void setFillupFilter(FillupFilter filter) {
        if (filter == fillupFilter || !filter.active() && !fillupFilter.active()) return;
        fillupFilter = filter;
        updateFilterButton();
        refresh();
    }

    private void updateFilterButton() {
        int n = fillupFilter.count();
        filterButton.setText(n == 0 ? t("Filters…") : String.format(t("Filters (%d)…"), n));
        filterButton.setFont(filterButton.getFont().deriveFont(n == 0 ? Font.PLAIN : Font.BOLD));
        filterButton.setToolTipText(n == 0 ? t("Filter fill-ups by station, fuel type, kind, amount, price or total")
            : fillupFilter.describe(snapshot == null ? "" : snapshot.currency));
    }

    // ----- Vehicles, stations, alerts -----

    private RecordsPanel vehiclesPanel() {
        RecordsPanel panel = new RecordsPanel(t("Vehicles"), t("Tank capacities and vehicles in your garage."));
        panel.column(t("Name"), String.class, r -> r.text("name"));
        panel.column(t("Details"), String.class, MainWindow::vehicleSummary);
        panel.column(t("Type"), String.class, r -> DirectoryDialogs.label(DirectoryDialogs.VEHICLE_TYPES, r.text("vehicle_type")));
        panel.column(t("Fuel type"), String.class, r -> DirectoryDialogs.label(DirectoryDialogs.FUEL_TYPES, r.text("fuel_type")));
        panel.column(() -> t("Tank capacity") + " (" + config.units().volume + ")", Double.class, r -> config.units().volume(r.number("tank_capacity_liters")));
        panel.column(t("Economy metering"), String.class, r -> "1".equals(r.text("fuel_metering")) ? t("Yes") : "");
        panel.column(t("Fill-ups"), Integer.class, r -> r.number("fill_count") == null ? null : r.number("fill_count").intValue());
        panel.rowAction(t("Edit…"), this::editVehicle);
        panel.rowAction(t("Show fill-ups"), r -> {
            selectVehicle(r.id(), r.text("name"));
            tabs.setSelectedIndex(1);
        });
        panel.action(t("Add vehicle…"), () -> editVehicle(null));
        return panel;
    }

    static String vehicleSummary(Row r) {
        String model = String.join(" ", r.text("make"), r.text("model"), r.text("model_year")).trim().replaceAll("\\s+", " ");
        List<String> parts = new java.util.ArrayList<>();
        for (String part : new String[] {model, r.text("engine"), r.text("registration")}) if (!part.isEmpty()) parts.add(part);
        return String.join(" · ", parts);
    }

    private RecordsPanel stationsPanel() {
        RecordsPanel panel = new RecordsPanel(t("Stations"), t("Save the stations where you refuel."));
        panel.column(t("Name"), String.class, r -> r.text("name"));
        panel.column(t("Location"), String.class, r -> r.text("location"));
        panel.column(t("Fill-ups"), Integer.class, r -> r.number("fill_count") == null ? null : r.number("fill_count").intValue());
        panel.rowAction(t("Edit…"), this::editStation);
        panel.action(t("Add station…"), () -> editStation(null));
        return panel;
    }

    private void selectVehicle(String id, String name) {
        vehicle.setSelectedItem(new Choice(id, name));
        if (!new Choice(id, "").equals(vehicle.getSelectedItem())) {
            updatingVehicles = true;
            vehicle.addItem(new Choice(id, name));
            updatingVehicles = false;
            vehicle.setSelectedItem(new Choice(id, ""));
        }
    }

    /** Loads vehicles and stations for their tabs. Older servers get a message instead. */
    private void loadDirectory() {
        ApiClient api = client;
        int conn = connection;
        new SwingWorker<List<List<Row>>, Void>() {
            @Override
            protected List<List<Row>> doInBackground() throws Exception {
                return List.of(api.cars(), api.stations());
            }

            @Override
            protected void done() {
                if (conn != connection) return;
                try {
                    List<List<Row>> result = get();
                    carRows = result.get(0);
                    stationRows = result.get(1);
                    vehicles.setMessage(carRows.isEmpty() ? t("Your garage is empty. Add your first vehicle and its tank capacity.") : "", false);
                    stations.setMessage(stationRows.isEmpty() ? t("No stations saved. Add a station to select it when you log a fill-up.") : "", false);
                    render();
                } catch (ExecutionException ex) {
                    vehicles.setMessage(ex.getCause().getMessage(), true);
                    stations.setMessage(ex.getCause().getMessage(), true);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void loadAlerts() {
        ApiClient api = client;
        int conn = connection;
        new SwingWorker<List<Row>, Void>() {
            @Override
            protected List<Row> doInBackground() throws Exception {
                return api.alerts();
            }

            @Override
            protected void done() {
                if (conn != connection) return;
                try {
                    alertRows = get();
                    render();
                } catch (ExecutionException ex) {
                    alerts.setMessage(ex.getCause().getMessage(), true);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void editVehicle(Row car) {
        if (client == null) return;
        if (DirectoryDialogs.vehicle(this, client, config.units(), car)) {
            setStatus(t("Vehicle saved."), false);
            loadVehicles();
            refresh();
        }
    }

    private void editStation(Row station) {
        if (client == null) return;
        if (DirectoryDialogs.station(this, client, station)) {
            setStatus(t("Station saved."), false);
            refresh();
        }
    }

    private void editFill(Row fill) {
        if (client == null) return;
        if (AddFillDialog.show(this, client, config.units(), fill)) {
            setStatus(t("Fill-up saved."), false);
            refresh();
        }
    }

    /** Opens the fill-up behind an alert, loading it if the current filters hide it. */
    private void editAlertFill(Row alert) {
        if (client == null) return;
        String id = alert.text("fill_id");
        if (snapshot != null) {
            for (Row f : snapshot.fillups) {
                if (f.id().equals(id)) {
                    editFill(f);
                    return;
                }
            }
        }
        ApiClient api = client;
        String carId = alert.text("car_id");
        background(t("Loading…"), () -> api.snapshot(null, null, carId), loaded -> {
            for (Row f : loaded.fillups) {
                if (f.id().equals(id)) {
                    editFill(f);
                    return;
                }
            }
            setStatus(t("This record could not be found."), true);
        });
    }

    private void reviewAlert(Row alert, String action) {
        if (client == null) return;
        if (action.equals("apply")) {
            String question = String.format(t("Set the tank level before this fill-up to %s%% and recalculate later intervals?"),
                Fmt.number(alert.number("suggested_percent"), 2));
            if (JOptionPane.showConfirmDialog(this, question, t("Apply estimate"), JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        }
        ApiClient api = client;
        background(t("Saving…"), () -> {
            api.reviewAlert(alert.text("fill_id"), action, alert.text("fingerprint"));
            return null;
        }, ignored -> {
            setStatus(t("Review saved."), false);
            refresh();
        });
    }

    private void recalculateAlerts() {
        if (client == null) return;
        ApiClient api = client;
        background(t("Saving…"), () -> {
            api.recalculateAlerts();
            return null;
        }, ignored -> {
            setStatus(t("Alerts recalculated."), false);
            tabs.setSelectedIndex(5);
            refresh();
        });
    }

    // ----- Maintenance -----

    /** Loads maintenance tasks. Older servers get a message in the tab instead of an error. */
    private void loadMaintenance() {
        ApiClient api = client;
        int conn = connection;
        new SwingWorker<List<Row>, Void>() {
            @Override
            protected List<Row> doInBackground() throws Exception {
                return api.maintenance();
            }

            @Override
            protected void done() {
                if (conn != connection) return;
                try {
                    maintenanceRows = get();
                    maintenanceError = null;
                    render();
                } catch (ExecutionException ex) {
                    maintenanceRows = List.of();
                    maintenanceError = ex.getCause().getMessage();
                    render();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    /** Adds a task ({@code task} null) or edits one; loads the latest odometer readings first. */
    private void editMaintenance(Row task) {
        if (client == null) return;
        if (carRows.isEmpty()) {
            setStatus(t("Add a vehicle first. Maintenance tasks belong to a vehicle."), true);
            return;
        }
        ApiClient api = client;
        background(t("Loading…"), api::fillForm, form -> {
            if (MaintenanceDialogs.task(this, api, config.units(), carRows, task, form.history)) {
                setStatus(t("Maintenance task saved."), false);
                tabs.setSelectedIndex(MAINTENANCE_TAB);
                loadMaintenance();
            }
        });
    }

    private void markMaintenanceDone(Row task) {
        if (client == null) return;
        ApiClient api = client;
        String currency = snapshot == null ? "" : snapshot.currency;
        background(t("Loading…"), api::fillForm, form -> {
            if (MaintenanceDialogs.done(this, api, config.units(), currency, task, form.history)) {
                setStatus(t("Service recorded."), false);
                loadMaintenance();
            }
        });
    }

    private void maintenanceHistory(Row task) {
        if (client == null) return;
        if (MaintenanceDialogs.history(this, client, config.units(), snapshot == null ? "" : snapshot.currency, task)) loadMaintenance();
    }

    private void deleteMaintenance(Row task) {
        if (client == null) return;
        String question = String.format(t("Delete “%s” (%s) and its service history?"), task.text("name"), task.text("car_name"));
        if (JOptionPane.showConfirmDialog(this, question, t("Delete maintenance task"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
        ApiClient api = client;
        background(t("Saving…"), () -> {
            api.deleteMaintenanceTask(task.id());
            return null;
        }, ignored -> {
            setStatus(t("Maintenance task deleted."), false);
            loadMaintenance();
        });
    }

    // ----- Account -----

    /**
     * Follows the account language (set here or in the web app). Servers without the preferences API
     * keep the language chosen locally.
     */
    private void loadLanguage() {
        ApiClient api = client;
        if (api == null) return;
        int conn = connection;
        new SwingWorker<Row, Void>() {
            @Override
            protected Row doInBackground() throws Exception {
                return api.settings();
            }

            @Override
            protected void done() {
                if (conn != connection) return;
                try {
                    applyLanguage(get().text("language"));
                } catch (ExecutionException ex) {
                    // Older server or a network problem: keep the current language.
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    /** Remembers the language and reopens the window in it when it changed. */
    private void applyLanguage(String language) {
        if (!language.equals("en") && !language.equals("pl")) return;
        if (language.equals(config.language())) return;
        boolean visibleChange = !language.equals(I18n.locale().getLanguage());
        config.put("language", language);
        if (!visibleChange) return;
        I18n.setLanguage(language);
        saveBounds();
        dispose();
        FuelLogDesktop.openWindow(config);
    }

    /** View → Language: saves the choice to the account (shared with the web app), then switches. */
    private void chooseLanguage(String language) {
        if (client == null) {
            config.put("language", language);
            I18n.setLanguage(language);
            saveBounds();
            dispose();
            FuelLogDesktop.openWindow(config);
            return;
        }
        ApiClient api = client;
        background(t("Saving…"), () -> {
            try {
                api.saveLanguage(language);
            } catch (ApiClient.ApiException ex) {
                // Servers without the preferences API: the language stays a local setting.
                if (!ApiClient.isOutdated(ex)) throw ex;
            }
            return null;
        }, ignored -> applyLanguage(language));
    }

    private void openPreferences() {
        if (client == null) return;
        ApiClient api = client;
        background(t("Loading…"), api::settings, settings -> {
            if (AccountDialogs.preferences(this, api, settings, carRows, stationRows)) {
                setStatus(t("Preferences saved."), false);
                loadLanguage();
            }
        });
    }

    private void currentTokenRevoked() {
        config.deleteToken();
        connect(false);
        JOptionPane.showMessageDialog(this, t("The token this app used was revoked. Connect again with another token."),
            t("API tokens"), JOptionPane.INFORMATION_MESSAGE);
    }

    private void exportFillups() {
        if (client == null) return;
        FilterDialogs.Export choice = FilterDialogs.export(this, config, filterSummary());
        if (choice == null) return;
        Choice p = (Choice) period.getSelectedItem();
        Choice v = (Choice) vehicle.getSelectedItem();
        String[] r = range(p == null ? "0" : p.value);
        String lang = I18n.locale().getLanguage().equals("pl") ? "pl" : "en";
        ApiClient api = client;
        FillupFilter filter = fillupFilter;
        background(t("Exporting…"), () -> {
            ApiClient.Download download = api.export(choice.format, r[0], r[1], v == null ? "" : v.value, choice.sort, lang, filter);
            java.nio.file.Files.write(choice.file.toPath(), download.data);
            return choice.file;
        }, file -> setStatus(String.format(t("Saved %s"), file.getAbsolutePath()), false));
    }

    /** A background task that may throw. */
    private interface Task<T> {
        T run() throws Exception;
    }

    /** Runs {@code task} off the event thread with the busy indicator, then {@code done} on success; errors go to a dialog. */
    private <T> void background(String label, Task<T> task, java.util.function.Consumer<T> done) {
        int conn = connection;
        busy.setVisible(true);
        setStatus(label, false);
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return task.run();
            }

            @Override
            protected void done() {
                busy.setVisible(false);
                if (conn != connection) return;
                try {
                    T value = get();
                    setStatus(" ", false);
                    done.accept(value);
                } catch (ExecutionException ex) {
                    String message = ex.getCause() instanceof ApiClient.ApiException || ex.getCause() instanceof java.io.IOException
                        ? ex.getCause().getMessage() : String.valueOf(ex.getCause());
                    setStatus(message, true);
                    JOptionPane.showMessageDialog(MainWindow.this, message, "Fuel Log", JOptionPane.ERROR_MESSAGE);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void restoreBounds() {
        try {
            String[] b = config.get("window", "").split(",");
            if (b.length == 4) {
                Rectangle r = new Rectangle(Integer.parseInt(b[0]), Integer.parseInt(b[1]), Integer.parseInt(b[2]), Integer.parseInt(b[3]));
                if (java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().intersects(r)) {
                    setBounds(r);
                    return;
                }
            }
        } catch (NumberFormatException ignored) {
            // Fall through to the default size.
        }
        setSize(1100, 760);
        setLocationRelativeTo(null);
    }

    private void saveBounds() {
        if ((getExtendedState() & MAXIMIZED_BOTH) != 0) return;
        Rectangle r = getBounds();
        config.put("window", r.x + "," + r.y + "," + r.width + "," + r.height);
    }

    /** Opens the window and, on first run, the connection dialog. */
    public void start() {
        setVisible(true);
        UpdateDialogs.checkAutomatically(this, config, this::saveBounds);
        if (client == null && config.server().isEmpty()) {
            SwingUtilities.invokeLater(this::openConnection);
        }
    }
}
