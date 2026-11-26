package dev.javaprojects.inventory;

import java.util.List;
import javax.swing.table.AbstractTableModel;

/** Table model exposing {@link InventoryItem} rows to Swing {@code JTable} and sorters. */
public final class ItemTableModel extends AbstractTableModel {
  private static final long serialVersionUID = 1L;

  private static final String[] COLUMNS = {
    "SKU", "Name", "Category", "Unit Price", "Qty", "Reorder Level", "Valuation", "Stock Status"
  };

  private transient List<InventoryItem> rows = List.of();

  /** Replaces displayed rows and notifies bound {@code JTable} listeners cleanly. */
  public void setItems(List<InventoryItem> items) {
    this.rows = List.copyOf(items);
    fireTableDataChanged();
  }

  /** Returns the domain item at model index {@code modelRow}. */
  public InventoryItem getItemAt(int modelRow) {
    return rows.get(modelRow);
  }

  @Override
  public int getRowCount() {
    return rows.size();
  }

  @Override
  public int getColumnCount() {
    return COLUMNS.length;
  }

  @Override
  public String getColumnName(int column) {
    return COLUMNS[column];
  }

  @Override
  public Class<?> getColumnClass(int columnIndex) {
    return switch (columnIndex) {
      case 3, 6 -> Long.class;
      case 4, 5 -> Integer.class;
      default -> String.class;
    };
  }

  @Override
  public Object getValueAt(int rowIndex, int columnIndex) {
    InventoryItem item = rows.get(rowIndex);
    return switch (columnIndex) {
      case 0 -> item.sku();
      case 1 -> item.name();
      case 2 -> item.categoryName();
      case 3 -> item.unitPriceCents();
      case 4 -> item.quantity();
      case 5 -> item.reorderLevel();
      case 6 -> item.totalValuationCents();
      case 7 -> item.isLowStock() ? "LOW STOCK" : "OK";
      default -> "";
    };
  }
}
