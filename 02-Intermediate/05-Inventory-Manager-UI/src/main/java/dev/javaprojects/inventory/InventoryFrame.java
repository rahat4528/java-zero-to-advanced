package dev.javaprojects.inventory;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;

/**
 * Interactive Swing inventory workbench with live search/category/low-stock {@link TableRowSorter}
 * filtering, low-stock highlighting, atomic stock in/out dialogs, movement history, and CSV I/O.
 */
public final class InventoryFrame extends JFrame {
  private static final long serialVersionUID = 1L;
  private static final Color LOW_STOCK_BG = new Color(254, 226, 226);
  private static final Color LOW_STOCK_FG = new Color(185, 28, 28);

  private final transient InventoryService service;
  private final ItemTableModel tableModel = new ItemTableModel();
  private final transient TableRowSorter<ItemTableModel> sorter = new TableRowSorter<>(tableModel);
  private final JTable table = new JTable(tableModel);

  private final JLabel dashboardLabel = new JLabel("Loading inventory...");
  private final JTextField searchField = new JTextField(16);
  private final JComboBox<String> categoryFilter = new JComboBox<>();
  private final JCheckBox lowStockOnlyBox = new JCheckBox("Low Stock Only");

  /** Constructs the main inventory frame backed by {@code service}. */
  public InventoryFrame(InventoryService service) {
    super("Inventory Manager");
    this.service = Objects.requireNonNull(service, "service must not be null");
    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    setLayout(new BorderLayout(8, 8));
    setPreferredSize(new Dimension(980, 560));

    buildTopPanel();
    buildTable();
    buildBottomActions();

    reloadData();
    pack();
    setLocationRelativeTo(null);
  }

  /** Reloads items, categories, and dashboard totals from the persistence layer. */
  public void reloadData() {
    List<InventoryItem> items = service.listItems();
    tableModel.setItems(items);
    refreshCategoryFilter(service.listCategories());
    InventoryService.DashboardStats stats = service.dashboardStats();
    dashboardLabel.setText(
        String.format(
            Locale.ROOT,
            "SKUs: %d  |  Total Units: %d  |  Low Stock: %d  |  Inventory Valuation: %s",
            stats.totalItems(),
            stats.totalUnits(),
            stats.lowStockCount(),
            new Money(stats.totalValuationCents()).format()));
    applyFilters();
  }

  /** Sets search query text programmatically (triggers {@code TableRowSorter} filter). */
  public void setSearchFilter(String query) {
    searchField.setText(query == null ? "" : query);
    applyFilters();
  }

  /** Returns visible row count after sorting and filtering. */
  public int visibleRowCount() {
    return table.getRowCount();
  }

  /** Returns current dashboard summary text. */
  public String dashboardSummaryText() {
    return dashboardLabel.getText();
  }

  private void buildTopPanel() {
    JPanel top = new JPanel(new BorderLayout(6, 6));
    top.setBorder(BorderFactory.createEmptyBorder(8, 10, 0, 10));

    dashboardLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
    top.add(dashboardLabel, BorderLayout.NORTH);

    JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    filters.add(new JLabel("Search (SKU/Name):"));
    filters.add(searchField);
    filters.add(new JLabel("Category:"));
    categoryFilter.addItem("All");
    categoryFilter.addActionListener(e -> applyFilters());
    filters.add(categoryFilter);
    lowStockOnlyBox.addActionListener(e -> applyFilters());
    filters.add(lowStockOnlyBox);

    searchField
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(DocumentEvent e) {
                applyFilters();
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                applyFilters();
              }

              @Override
              public void changedUpdate(DocumentEvent e) {
                applyFilters();
              }
            });

    top.add(filters, BorderLayout.SOUTH);
    add(top, BorderLayout.NORTH);
  }

  private void buildTable() {
    table.setRowSorter(sorter);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.setRowHeight(24);
    table.setFillsViewportHeight(true);

    InventoryCellRenderer cellRenderer = new InventoryCellRenderer();
    for (int col = 0; col < tableModel.getColumnCount(); col++) {
      table.getColumnModel().getColumn(col).setCellRenderer(cellRenderer);
    }
    add(new JScrollPane(table), BorderLayout.CENTER);
  }

  private void buildBottomActions() {
    JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
    actions.setBorder(BorderFactory.createEmptyBorder(0, 8, 6, 8));

    JButton addBtn = new JButton("Add Item");
    addBtn.addActionListener(e -> onAddItem());
    JButton editBtn = new JButton("Edit Item");
    editBtn.addActionListener(e -> onEditItem());
    JButton deleteBtn = new JButton("Delete Item");
    deleteBtn.addActionListener(e -> onDeleteItem());
    JButton stockInBtn = new JButton("Stock In (+)");
    stockInBtn.addActionListener(e -> onStockMovement(true));
    JButton stockOutBtn = new JButton("Stock Out (-)");
    stockOutBtn.addActionListener(e -> onStockMovement(false));
    JButton historyBtn = new JButton("History");
    historyBtn.addActionListener(e -> onShowHistory());
    JButton importBtn = new JButton("Import CSV");
    importBtn.addActionListener(e -> onImportCsv());
    JButton exportBtn = new JButton("Export CSV");
    exportBtn.addActionListener(e -> onExportCsv());

    actions.add(addBtn);
    actions.add(editBtn);
    actions.add(deleteBtn);
    actions.add(stockInBtn);
    actions.add(stockOutBtn);
    actions.add(historyBtn);
    actions.add(importBtn);
    actions.add(exportBtn);
    add(actions, BorderLayout.SOUTH);
  }

  private void refreshCategoryFilter(List<Category> categories) {
    final Object selected = categoryFilter.getSelectedItem();
    categoryFilter.removeAllItems();
    categoryFilter.addItem("All");
    for (Category c : categories) {
      categoryFilter.addItem(c.name());
    }
    if (selected != null) {
      categoryFilter.setSelectedItem(selected);
    }
  }

  private void applyFilters() {
    String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
    Object selectedCat = categoryFilter.getSelectedItem();
    String category = selectedCat == null ? "All" : selectedCat.toString();
    boolean onlyLow = lowStockOnlyBox.isSelected();

    List<RowFilter<ItemTableModel, Integer>> filters = new ArrayList<>();
    if (!query.isEmpty()) {
      filters.add(
          new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends ItemTableModel, ? extends Integer> entry) {
              String sku = entry.getStringValue(0).toLowerCase(Locale.ROOT);
              String name = entry.getStringValue(1).toLowerCase(Locale.ROOT);
              return sku.contains(query) || name.contains(query);
            }
          });
    }
    if (!"All".equals(category)) {
      filters.add(
          new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends ItemTableModel, ? extends Integer> entry) {
              return category.equalsIgnoreCase(entry.getStringValue(2));
            }
          });
    }
    if (onlyLow) {
      filters.add(
          new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends ItemTableModel, ? extends Integer> entry) {
              InventoryItem item = entry.getModel().getItemAt(entry.getIdentifier());
              return item.isLowStock();
            }
          });
    }
    sorter.setRowFilter(filters.isEmpty() ? null : RowFilter.andFilter(filters));
  }

  private InventoryItem selectedItem() {
    int viewRow = table.getSelectedRow();
    if (viewRow < 0) {
      return null;
    }
    int modelRow = table.convertRowIndexToModel(viewRow);
    return tableModel.getItemAt(modelRow);
  }

  private void onAddItem() {
    showItemDialog(null);
  }

  private void onEditItem() {
    InventoryItem selected = selectedItem();
    if (selected == null) {
      showError("Select an inventory item first.");
      return;
    }
    showItemDialog(selected);
  }

  private void showItemDialog(InventoryItem existing) {
    boolean editing = existing != null;
    final JTextField skuField = new JTextField(editing ? existing.sku() : "", 16);
    final JTextField nameField = new JTextField(editing ? existing.name() : "", 20);
    final JComboBox<String> categoryBox = new JComboBox<>();
    categoryBox.setEditable(true);
    for (Category c : service.listCategories()) {
      categoryBox.addItem(c.name());
    }
    if (editing) {
      categoryBox.setSelectedItem(existing.categoryName());
    }
    final JTextField priceField =
        new JTextField(
            editing ? new Money(existing.unitPriceCents()).toPlainDecimal() : "0.00", 10);
    final JTextField qtyField =
        new JTextField(editing ? Integer.toString(existing.quantity()) : "0", 8);
    qtyField.setEnabled(!editing);
    final JTextField reorderField =
        new JTextField(editing ? Integer.toString(existing.reorderLevel()) : "5", 8);

    JPanel panel = new JPanel(new GridLayout(0, 2, 6, 6));
    panel.add(new JLabel("SKU:"));
    panel.add(skuField);
    panel.add(new JLabel("Name:"));
    panel.add(nameField);
    panel.add(new JLabel("Category:"));
    panel.add(categoryBox);
    panel.add(new JLabel("Unit Price ($):"));
    panel.add(priceField);
    panel.add(new JLabel(editing ? "Quantity (use Stock In/Out):" : "Initial Quantity:"));
    panel.add(qtyField);
    panel.add(new JLabel("Reorder Level:"));
    panel.add(reorderField);

    int choice =
        JOptionPane.showConfirmDialog(
            this,
            panel,
            editing ? "Edit Item " + existing.sku() : "Add Inventory Item",
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE);
    if (choice != JOptionPane.OK_OPTION) {
      return;
    }
    try {
      Money price = Money.parseNonNegative(priceField.getText());
      int reorder = Integer.parseInt(reorderField.getText().trim());
      String cat =
          categoryBox.getSelectedItem() == null ? "" : categoryBox.getSelectedItem().toString();
      if (editing) {
        service.updateItem(
            existing.id(),
            skuField.getText(),
            nameField.getText(),
            cat,
            price.cents(),
            reorder);
      } else {
        int qty = Integer.parseInt(qtyField.getText().trim());
        service.addItem(
            skuField.getText(), nameField.getText(), cat, price.cents(), qty, reorder);
      }
      reloadData();
    } catch (NumberFormatException ex) {
      showError("Quantity and reorder level must be whole integers.");
    } catch (InventoryException ex) {
      showError(ex.getMessage());
    }
  }

  private void onDeleteItem() {
    InventoryItem selected = selectedItem();
    if (selected == null) {
      showError("Select an inventory item to delete.");
      return;
    }
    int confirm =
        JOptionPane.showConfirmDialog(
            this,
            "Delete SKU " + selected.sku() + " (" + selected.name() + ") and all history?",
            "Confirm Delete",
            JOptionPane.YES_NO_OPTION);
    if (confirm == JOptionPane.YES_OPTION) {
      service.deleteItem(selected.id());
      reloadData();
    }
  }

  private void onStockMovement(boolean stockIn) {
    InventoryItem selected = selectedItem();
    if (selected == null) {
      showError("Select an inventory item first.");
      return;
    }
    JTextField qtyField = new JTextField("1", 8);
    JTextField reasonField =
        new JTextField(stockIn ? "Restock purchase" : "Customer dispatch", 18);
    JTextField noteField = new JTextField("", 18);

    JPanel panel = new JPanel(new GridLayout(0, 2, 6, 6));
    panel.add(new JLabel("SKU:"));
    panel.add(new JLabel(selected.sku() + " (Current: " + selected.quantity() + ")"));
    panel.add(new JLabel(stockIn ? "Add Quantity:" : "Remove Quantity:"));
    panel.add(qtyField);
    panel.add(new JLabel("Reason:"));
    panel.add(reasonField);
    panel.add(new JLabel("Note:"));
    panel.add(noteField);

    int choice =
        JOptionPane.showConfirmDialog(
            this,
            panel,
            stockIn ? "Stock In (+)" : "Stock Out (-)",
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE);
    if (choice != JOptionPane.OK_OPTION) {
      return;
    }
    try {
      int amount = Integer.parseInt(qtyField.getText().trim());
      if (amount <= 0) {
        showError("Movement quantity must be greater than zero.");
        return;
      }
      int delta = stockIn ? amount : -amount;
      service.recordMovement(selected.id(), delta, reasonField.getText(), noteField.getText());
      reloadData();
    } catch (NumberFormatException ex) {
      showError("Quantity must be a positive integer.");
    } catch (InventoryException ex) {
      showError(ex.getMessage());
    }
  }

  private void onShowHistory() {
    InventoryItem selected = selectedItem();
    if (selected == null) {
      showError("Select an item to view its movement history.");
      return;
    }
    List<StockMovement> history = service.movementsForItem(selected.id());
    String[] cols = {"ID", "Delta", "Reason", "Timestamp (UTC)", "Note"};
    DefaultTableModel model = new DefaultTableModel(cols, 0);
    for (StockMovement m : history) {
      String deltaStr = m.delta() > 0 ? ("+" + m.delta()) : Integer.toString(m.delta());
      model.addRow(
          new Object[] {m.id(), deltaStr, m.reason(), m.timestamp().toString(), m.note()});
    }
    JTable historyTable = new JTable(model);
    historyTable.setEnabled(false);
    JScrollPane pane = new JScrollPane(historyTable);
    pane.setPreferredSize(new Dimension(640, 260));
    JOptionPane.showMessageDialog(
        this,
        pane,
        "Movement History: " + selected.sku() + " (" + selected.name() + ")",
        JOptionPane.INFORMATION_MESSAGE);
  }

  private void onImportCsv() {
    JFileChooser chooser = new JFileChooser();
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      Path file = chooser.getSelectedFile().toPath();
      try {
        InventoryService.CsvImportResult result = service.importCsv(file);
        reloadData();
        StringBuilder msg =
            new StringBuilder("Imported " + result.importedCount() + " row(s).");
        if (!result.errors().isEmpty()) {
          msg.append("\nSkipped invalid rows:\n");
          for (String err : result.errors()) {
            msg.append(" - ").append(err).append('\n');
          }
        }
        JOptionPane.showMessageDialog(this, msg.toString(), "CSV Import",
            JOptionPane.INFORMATION_MESSAGE);
      } catch (InventoryException ex) {
        showError(ex.getMessage());
      }
    }
  }

  private void onExportCsv() {
    JFileChooser chooser = new JFileChooser();
    if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
      Path file = chooser.getSelectedFile().toPath();
      try {
        service.exportCsv(file);
        JOptionPane.showMessageDialog(
            this, "Exported inventory to " + file, "CSV Export", JOptionPane.INFORMATION_MESSAGE);
      } catch (InventoryException ex) {
        showError(ex.getMessage());
      }
    }
  }

  private void showError(String message) {
    JOptionPane.showMessageDialog(this, message, "Inventory Error", JOptionPane.ERROR_MESSAGE);
  }

  private final class InventoryCellRenderer extends DefaultTableCellRenderer {
    private static final long serialVersionUID = 1L;

    @Override
    public Component getTableCellRendererComponent(
        JTable tbl, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
      Object formatted = value;
      if ((column == 3 || column == 6) && value instanceof Long cents) {
        formatted = new Money(cents).format();
      }
      Component comp =
          super.getTableCellRendererComponent(tbl, formatted, isSelected, hasFocus, row, column);
      if (column == 3 || column == 4 || column == 5 || column == 6) {
        setHorizontalAlignment(SwingConstants.RIGHT);
      } else {
        setHorizontalAlignment(SwingConstants.LEFT);
      }

      if (!isSelected) {
        int modelRow = tbl.convertRowIndexToModel(row);
        InventoryItem item = tableModel.getItemAt(modelRow);
        if (item.isLowStock()) {
          comp.setBackground(LOW_STOCK_BG);
          comp.setForeground(LOW_STOCK_FG);
        } else {
          comp.setBackground(tbl.getBackground());
          comp.setForeground(tbl.getForeground());
        }
      }
      return comp;
    }
  }
}
