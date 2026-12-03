package fuellog;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A titled, sortable table of API rows with action buttons, used for vehicles, stations and alerts.
 * Double-click or Enter runs the first "row" action.
 */
class RecordsPanel extends JPanel {
    /** One table column. */
    static final class Column {
        final java.util.function.Supplier<String> header;
        final Class<?> type;
        final Function<Row, Object> value;

        Column(java.util.function.Supplier<String> header, Class<?> type, Function<Row, Object> value) {
            this.header = header;
            this.type = type;
            this.value = value;
        }
    }

    private final List<Column> columns = new ArrayList<>();
    private final Model model = new Model();
    protected final JTable table = new JTable(model);
    private final JLabel title = new JLabel();
    private final JLabel message = new JLabel(" ");
    private final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
    private final List<JButton> rowButtons = new ArrayList<>();
    private Consumer<Row> primary;

    private final class Model extends AbstractTableModel {
        List<Row> rows = new ArrayList<>();

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.size();
        }

        @Override
        public String getColumnName(int column) {
            return columns.get(column).header.get();
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return columns.get(column).type;
        }

        @Override
        public Object getValueAt(int row, int column) {
            return columns.get(column).value.apply(rows.get(row));
        }
    }

    RecordsPanel(String heading, String description) {
        super(new BorderLayout(0, 8));
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        title.setText(heading);
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 2f));
        JPanel top = new JPanel(new BorderLayout(0, 2));
        JPanel left = new JPanel(new BorderLayout(0, 2));
        left.add(title, BorderLayout.NORTH);
        if (description != null) left.add(new JLabel(description), BorderLayout.CENTER);
        top.add(left, BorderLayout.WEST);
        top.add(buttons, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setRowHeight(table.getRowHeight() + 6);
        table.setRowSorter(new TableRowSorter<>(model));
        DefaultTableCellRenderer numbers = new DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setHorizontalAlignment(SwingConstants.RIGHT);
                setText(value == null ? Fmt.DASH : value instanceof Double ? Fmt.number((Double) value, 2) : value.toString());
            }
        };
        table.setDefaultRenderer(Double.class, numbers);
        table.setDefaultRenderer(Integer.class, numbers);
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.rowAtPoint(e.getPoint()) >= 0) runPrimary();
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "primary");
        table.getActionMap().put("primary", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                runPrimary();
            }
        });
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(message, BorderLayout.SOUTH);
    }

    void column(String header, Class<?> type, Function<Row, Object> value) {
        column(() -> header, type, value);
    }

    /** A column whose header can change, for example when it shows the current unit. */
    void column(java.util.function.Supplier<String> header, Class<?> type, Function<Row, Object> value) {
        columns.add(new Column(header, type, value));
        model.fireTableStructureChanged();
    }

    /** A button that always works (for example "Add vehicle…"). */
    JButton action(String label, Runnable run) {
        JButton b = new JButton(label);
        b.addActionListener(e -> run.run());
        buttons.add(b);
        return b;
    }

    /** A button that needs a selected row. The first one is also run by double-click and Enter. */
    JButton rowAction(String label, Consumer<Row> run) {
        JButton b = new JButton(label);
        b.addActionListener(e -> {
            Row r = selected();
            if (r != null) run.accept(r);
        });
        if (primary == null) primary = run;
        rowButtons.add(b);
        buttons.add(b);
        updateButtons();
        return b;
    }

    /** Stops double-click and Enter from running the first row action (for destructive-only lists). */
    void clearPrimary() {
        primary = null;
    }

    void setRows(List<Row> rows) {
        String selectedId = selected() == null ? null : selected().id();
        model.rows = new ArrayList<>(rows);
        model.fireTableDataChanged();
        if (selectedId != null) select(selectedId);
        if (table.getSelectedRow() < 0 && table.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
        updateButtons();
    }

    void select(String id) {
        for (int i = 0; i < model.rows.size(); i++) {
            if (model.rows.get(i).id().equals(id)) {
                int view = table.convertRowIndexToView(i);
                if (view >= 0) {
                    table.setRowSelectionInterval(view, view);
                    table.scrollRectToVisible(table.getCellRect(view, 0, true));
                }
                return;
            }
        }
    }

    List<Row> rows() {
        return model.rows;
    }

    /** Shows {@code details} between the table and the message line. */
    void setDetails(JComponent details) {
        remove(message);
        JPanel south = new JPanel(new BorderLayout(0, 6));
        south.add(details, BorderLayout.CENTER);
        south.add(message, BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);
    }

    void setMessage(String text, boolean error) {
        message.setText(text == null || text.isEmpty() ? " " : text);
        message.setForeground(error ? new Color(0xC62828) : javax.swing.UIManager.getColor("Label.foreground"));
    }

    void setTitle(String text) {
        title.setText(text);
    }

    Row selected() {
        int view = table.getSelectedRow();
        if (view < 0) return null;
        int index = table.convertRowIndexToModel(view);
        return index >= 0 && index < model.rows.size() ? model.rows.get(index) : null;
    }

    void focusTable() {
        table.requestFocusInWindow();
    }

    /** Re-reads the column headers (after a unit or language change). */
    void refreshHeaders() {
        model.fireTableStructureChanged();
    }

    private void runPrimary() {
        Row r = selected();
        if (r != null && primary != null) primary.accept(r);
    }

    protected void updateButtons() {
        boolean has = selected() != null;
        for (JButton b : rowButtons) b.setEnabled(has);
    }
}
