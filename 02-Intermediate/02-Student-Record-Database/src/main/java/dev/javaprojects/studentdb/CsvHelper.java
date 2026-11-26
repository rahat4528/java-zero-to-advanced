package dev.javaprojects.studentdb;

import java.util.ArrayList;
import java.util.List;

/** Minimal RFC-4180 CSV parser and formatter avoiding external dependencies. */
public final class CsvHelper {
  private CsvHelper() {}

  /** Parses one CSV record line into trimmed fields, respecting double-quoted cells. */
  public static List<String> parseLine(String line) {
    List<String> fields = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    boolean inQuotes = false;
    for (int i = 0; i < line.length(); i++) {
      char ch = line.charAt(i);
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
            current.append('"');
            i++;
          } else {
            inQuotes = false;
          }
        } else {
          current.append(ch);
        }
      } else if (ch == '"') {
        if (!current.isEmpty()) {
          throw new StudentDbException("Unexpected quote inside unquoted CSV field");
        }
        inQuotes = true;
      } else if (ch == ',') {
        fields.add(current.toString().trim());
        current.setLength(0);
      } else {
        current.append(ch);
      }
    }
    if (inQuotes) {
      throw new StudentDbException("Unterminated quoted field in CSV row");
    }
    fields.add(current.toString().trim());
    return fields;
  }

  /** Escapes one CSV field using RFC-4180 quoting rules when needed. */
  public static String escape(String value) {
    if (value == null) {
      return "";
    }
    boolean needsQuote =
        value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r");
    if (!needsQuote) {
      return value;
    }
    return "\"" + value.replace("\"", "\"\"") + "\"";
  }
}
