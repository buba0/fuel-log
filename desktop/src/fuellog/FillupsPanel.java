package fuellog;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static fuellog.I18n.t;

/** Searchable, sortable table of fill-ups with details, edit, delete and export actions. */
public final class FillupsPanel extends JPanel {
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);
    private final JTextField search = new JTextField(22);
    private final JLabel count = new JLabel();
    private final JPanel searchPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    private final JButton details = new JButton(t("Details…"));
    private final JButton edit = new JButton(t("Edit…"));
    private final JButton delete = new JButton(t("Delete…"));
    private final JButton export = new JButton(t("Export…"));
    private final Consumer<Row> onDetails;
    private final Consumer<Row> onDelete;

    /** Column definitions: header, type, value extractor. */
    private final class Model extends AbstractTableModel {
        List<Row> rows = new ArrayList<>();
        Units units = Units.METRIC;
        String currency = "";

        String[] headers() {
            return new String[] {
                t("Date"), t("Vehicle"), t("Station"),
                t("Fuel") + " (" + units.volume + ")",
                t("Price") + " (" + currency + "/" + units.volume + ")",
                t("Total") + " (" + currency + ")",
                t("Odometer") + " (" + units.distance + ")",
                t("Distance") + " (" + units.distance + ")",
                t("Economy") + " (" + units.economy + ")",
            };
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 9;
        }

        @Override
        public String getColumnName(int column) {
            return headers()[column];
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 0 ? LocalDate.class : column <= 2 ? String.class : Double.class;
        }

        @Override
        public Object getValueAt(int row, int column) {
            Row f = rows.get(row);
            switch (column) {
                case 0: return f.date();
                case 1: return f.text("car_name");
                case 2: return f.text("station_name");
                case 3: return units.volume(f.number("liters"));
                case 4: return units.price(f.number("price_per_liter"));
                case 5: return f.number("total_paid");
                case 6: return units.distance(f.number("odometer_km"));
                case 7: return units.distance(f.number("calculated_distance_km"));
                case 8: return units.economy(f.number("calculated_consumption_l_100km"));
                default: return null;
            }
        }
    }

    public FillupsPanel(Consumer<Row> onDetails, Consumer<Row> onEdit, Consumer<Row> onDelete, Runnable onExport) {
        super(new BorderLayout(0, 8));
        this.onDetails = onDetails;
        this.onDelete = onDelete;
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        JPanel top = new JPanel(new BorderLayout());
        JLabel searchLabel = new JLabel(t("Search:"));
        searchLabel.setLabelFor(search);
        searchLabel.setDisplayedMnemonic(KeyEvent.VK_S);
        search.setToolTipText(t("Vehicle or station"));
        searchPanel.add(searchLabel);
        searchPanel.add(search);
        searchPanel.add(count);
        top.add(searchPanel, BorderLayout.WEST);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.add(details);
        actions.add(edit);
        actions.add(delete);
        actions.add(javax.swing.Box.createHorizontalStrut(12));
        actions.add(export);
        top.add(actions, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        table.setRowSorter(sorter);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setRowHeight(table.getRowHeight() + 6);
        table.setAutoCreateRowSorter(false);
        table.setDefaultRenderer(LocalDate.class, new DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setText(value == null ? Fmt.DASH : Fmt.date((LocalDate) value));
            }
        });
        DefaultTableCellRenderer numbers = new DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setHorizontalAlignment(SwingConstants.RIGHT);
                setText(value == null ? Fmt.DASH : Fmt.number((Double) value, 2));
            }
        };
        table.setDefaultRenderer(Double.class, numbers);
        sorter.setComparator(0, (a, b) -> ((LocalDate) a).compareTo((LocalDate) b));
        sorter.setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.DESCENDING)));
        sorter.setSortsOnUpdates(true);
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.rowAtPoint(e.getPoint()) >= 0) openSelected();
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "details");
        table.getActionMap().put("details", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openSelected();
            }
        });
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "delete");
        // Mac keyboards label Backspace "delete".
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "delete");
        table.getActionMap().put("delete", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Row r = selected();
                if (r != null) onDelete.accept(r);
            }
        });
        add(new JScrollPane(table), BorderLayout.CENTER);

        details.addActionListener(e -> openSelected());
        edit.addActionListener(e -> {
            Row r = selected();
            if (r != null) onEdit.accept(r);
        });
        export.addActionListener(e -> onExport.run());
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "edit");
        table.getActionMap().put("edit", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Row r = selected();
                if (r != null) onEdit.accept(r);
            }
        });
        delete.addActionListener(e -> {
            Row r = selected();
            if (r != null) onDelete.accept(r);
        });
        // Esc clears the search; Down or Enter moves into the table.
        search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "clear-search");
        search.getActionMap().put("clear-search", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (search.getText().isEmpty()) {
                    table.requestFocusInWindow();
                } else {
                    search.setText("");
                }
            }
        });
        search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "to-table");
        search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "to-table");
        search.getActionMap().put("to-table", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (table.getRowCount() == 0) return;
                if (table.getSelectedRow() < 0) table.setRowSelectionInterval(0, 0);
                table.requestFocusInWindow();
            }
        });
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyFilter();
            }
        });
        updateButtons();
    }

    public void update(List<Row> rows, Units units, String currency) {
        String selectedId = selected() == null ? null : selected().id();
        model.rows = new ArrayList<>(rows);
        boolean headersChanged = model.units != units || !model.currency.equals(currency);
        model.units = units;
        model.currency = currency;
        if (headersChanged) {
            List<? extends RowSorter.SortKey> keys = sorter.getSortKeys();
            model.fireTableStructureChanged();
            sorter.setSortKeys(keys);
        } else {
            model.fireTableDataChanged();
        }
        if (selectedId != null) {
            for (int i = 0; i < model.rows.size(); i++) {
                if (model.rows.get(i).id().equals(selectedId)) {
                    int view = table.convertRowIndexToView(i);
                    if (view >= 0) table.setRowSelectionInterval(view, view);
                }
            }
        }
        applyFilter();
    }

    private void applyFilter() {
        String q = search.getText().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            sorter.setRowFilter(null);
        } else {
            sorter.setRowFilter(new RowFilter<Model, Integer>() {
                @Override
                public boolean include(Entry<? extends Model, ? extends Integer> entry) {
                    Row f = model.rows.get(entry.getIdentifier());
                    return (f.text("car_name") + " " + f.text("station_name")).toLowerCase(Locale.ROOT).contains(q);
                }
            });
        }
        int shown = table.getRowCount();
        count.setText(shown == model.rows.size() ? String.format(t("%d fill-ups"), shown)
            : String.format(t("%d of %d fill-ups"), shown, model.rows.size()));
        updateButtons();
    }

    /** Adds a control after the fill-up count, such as the filters button. */
    public void addSearchTool(java.awt.Component tool) {
        searchPanel.add(javax.swing.Box.createHorizontalStrut(6));
        searchPanel.add(tool);
    }

    public void focusSearch() {
        search.requestFocusInWindow();
        search.selectAll();
    }

    private Row selected() {
        int view = table.getSelectedRow();
        if (view < 0) return null;
        int index = table.convertRowIndexToModel(view);
        return index >= 0 && index < model.rows.size() ? model.rows.get(index) : null;
    }

    private void openSelected() {
        Row r = selected();
        if (r != null) onDetails.accept(r);
    }

    private void updateButtons() {
        boolean has = selected() != null;
        details.setEnabled(has);
        edit.setEnabled(has);
        delete.setEnabled(has);
    }
}
