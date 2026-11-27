package dev.javaprojects.fileexplorer;

import java.io.Serial;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.table.AbstractTableModel;

/**
 * Typed Swing {@link AbstractTableModel} backing sortable Name, Size, Type, and Modified columns.
 */
public final class FileTableModel extends AbstractTableModel {
  @Serial private static final long serialVersionUID = 1L;

  private static final String[] COLUMNS = {"Name", "Size (bytes)", "Type", "Modified"};
  private static final DateTimeFormatter TS_FMT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

  private transient List<FileOps.FileEntry> entries = List.of();

  /** Replaces rows shown in the table cleanly. */
  public void setEntries(List<FileOps.FileEntry> nextEntries) {
    this.entries = nextEntries == null ? List.of() : List.copyOf(nextEntries);
    fireTableDataChanged();
  }

  /** Returns entry at model index {@code modelRow}. */
  public FileOps.FileEntry entryAt(int modelRow) {
    return entries.get(modelRow);
  }

  @Override
  public int getRowCount() {
    return entries.size();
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
      case 1 -> Long.class;
      default -> String.class;
    };
  }

  @Override
  public Object getValueAt(int rowIndex, int columnIndex) {
    FileOps.FileEntry entry = entries.get(rowIndex);
    return switch (columnIndex) {
      case 0 -> entry.name();
      case 1 -> entry.directory() ? -1L : entry.sizeBytes();
      case 2 -> entry.typeLabel();
      case 3 -> TS_FMT.format(entry.modifiedAt());
      default -> "";
    };
  }
}
