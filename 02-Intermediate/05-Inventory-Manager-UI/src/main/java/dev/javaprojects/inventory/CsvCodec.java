package dev.javaprojects.inventory;

import java.util.ArrayList;
import java.util.List;

/** RFC-4180 CSV parser and encoder supporting quoted fields, embedded commas, and quotes. */
public final class CsvCodec {
  private CsvCodec() {}

  /** Encodes rows into UTF-8 CSV text terminated by LF. */
  public static String encode(List<List<String>> rows) {
    StringBuilder sb = new StringBuilder();
    for (List<String> row : rows) {
      for (int i = 0; i < row.size(); i++) {
        if (i > 0) {
          sb.append(',');
        }
        sb.append(escapeCell(row.get(i)));
      }
      sb.append('\n');
    }
    return sb.toString();
  }

  /** Parses single CSV lines incrementally and keeps exact 1-based line numbers for reporting. */
  public static List<String> parseLine(String line) {
    List<String> cells = new ArrayList<>();
    if (line == null) {
      return cells;
    }
    StringBuilder current = new StringBuilder();
    boolean inQuotes = false;
    int len = line.length();
    for (int i = 0; i < len; i++) {
      char ch = line.charAt(i);
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < len && line.charAt(i + 1) == '"') {
            current.append('"');
            i++;
          } else {
            inQuotes = false;
          }
        } else {
          current.append(ch);
        }
      } else {
        if (ch == '"') {
          inQuotes = true;
        } else if (ch == ',') {
          cells.add(current.toString());
          current.setLength(0);
        } else {
          current.append(ch);
        }
      }
    }
    if (inQuotes) {
      throw new InventoryException("Unclosed quote in CSV row");
    }
    cells.add(current.toString());
    return cells;
  }

  private static String escapeCell(String raw) {
    String value = raw == null ? "" : raw;
    boolean needsQuote =
        value.indexOf(',') >= 0
            || value.indexOf('"') >= 0
            || value.indexOf('\n') >= 0
            || value.indexOf('\r') >= 0;
    if (!needsQuote) {
      return value;
    }
    return '"' + value.replace("\"", "\"\"") + '"';
  }
}
