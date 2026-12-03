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

/** Main application window: toolbar filters, Dashboard and Fill-ups tabs, status bar. */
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
    private final JComboBox<Choice> period = new JComboBox<>();
    private final JComboBox<Choice> vehicle = new JComboBox<>();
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
        fillups = new FillupsPanel(this::showDetails, this::confirmDelete);
        tabs.addTab(t("Dashboard"), dashboard);
        tabs.addTab(t("Fill-ups"), fillups);
        tabs.setMnemonicAt(0, KeyEvent.VK_1);
        tabs.setMnemonicAt(1, KeyEvent.VK_2);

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
        file.add(new JMenuItem(addAction));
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
        JMenu language = new JMenu(t("Language"));
        ButtonGroup languageGroup = new ButtonGroup();
        String[][] languages = {{"system", t("System")}, {"en", "English"}, {"pl", "Polski"}};
        for (String[] l : languages) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(l[1], config.language().equals(l[0]));
            item.addActionListener(e -> {
                if (config.language().equals(l[0])) return;
                config.put("language", l[0]);
                I18n.setLanguage(l[0]);
                saveBounds();
                dispose();
                FuelLogDesktop.openWindow(config);
            });
            languageGroup.add(item);
            language.add(item);
        }
        view.add(units);
        view.add(language);
        JMenuItem dash = new JMenuItem(t("Dashboard"));
        dash.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_1, mask));
        dash.addActionListener(e -> tabs.setSelectedIndex(0));
        JMenuItem list = new JMenuItem(t("Fill-ups"));
        list.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_2, mask));
        list.addActionListener(e -> tabs.setSelectedIndex(1));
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
        view.add(dash);
        view.add(list);
        view.add(search);
        view.add(chart);
        view.addSeparator();
        view.add(periodItem);
        view.add(vehicleItem);
        view.add(allVehicles);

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
        help.add(shortcuts);
        help.addSeparator();
        help.add(about);

        bar.add(file);
        bar.add(view);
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
        period.addItem(new Choice("0", t("Lifetime")));
        period.addItem(new Choice("30", t("Last 30 days")));
        period.addItem(new Choice("90", t("Last 90 days")));
        period.addItem(new Choice("365", t("Last 365 days")));
        period.setSelectedItem(new Choice(config.get("period", "0"), ""));
        period.addActionListener(e -> {
            Choice c = (Choice) period.getSelectedItem();
            if (c != null) config.put("period", c.value);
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
        int days = p == null ? 0 : Integer.parseInt(p.value);
        String from = days > 0 ? LocalDate.now().minusDays(days).toString() : null;
        String carId = v == null ? "" : v.value;
        busy.setVisible(true);
        refreshAction.setEnabled(false);
        setStatus(t("Updating…"), false);
        new SwingWorker<ApiClient.Snapshot, Void>() {
            @Override
            protected ApiClient.Snapshot doInBackground() throws Exception {
                return api.snapshot(from, carId);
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
        } else if (result == DetailsDialog.Result.FILTER_VEHICLE) {
            vehicle.setSelectedItem(new Choice(fill.text("car_id"), fill.text("car_name")));
            if (!new Choice(fill.text("car_id"), "").equals(vehicle.getSelectedItem())) {
                updatingVehicles = true;
                vehicle.addItem(new Choice(fill.text("car_id"), fill.text("car_name")));
                updatingVehicles = false;
                vehicle.setSelectedItem(new Choice(fill.text("car_id"), ""));
            }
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
        if (client == null && config.server().isEmpty()) {
            SwingUtilities.invokeLater(this::openConnection);
        }
    }
}
