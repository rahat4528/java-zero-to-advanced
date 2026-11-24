package dev.javaprojects.library;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Minimal RFC-4180 CSV line codec for repository persistence. */
public final class CsvLineCodec {
  private CsvLineCodec() {}

  /** Encodes fields into a single RFC-4180 CSV line. */
  public static String encodeRow(List<String> fields) {
    Objects.requireNonNull(fields, "fields must not be null");
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < fields.size(); i++) {
      if (i > 0) {
        sb.append(',');
      }
      String val = Objects.requireNonNullElse(fields.get(i), "");
      boolean quote = val.indexOf(',') >= 0 || val.indexOf('"') >= 0 || val.indexOf('\n') >= 0;
      if (!quote) {
        sb.append(val);
      } else {
        sb.append('"');
        for (int j = 0; j < val.length(); j++) {
          char ch = val.charAt(j);
          if (ch == '"') {
            sb.append("\"\"");
          } else {
            sb.append(ch);
          }
        }
        sb.append('"');
      }
    }
    return sb.toString();
  }

  /** Decodes a single CSV line into unescaped field strings. */
  public static List<String> decodeRow(String line) {
    Objects.requireNonNull(line, "line must not be null");
    List<String> fields = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    boolean inQuotes = false;
    int i = 0;
    while (i < line.length()) {
      char ch = line.charAt(i);
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
            current.append('"');
            i += 2;
            continue;
          }
          inQuotes = false;
          i++;
        } else {
          current.append(ch);
          i++;
        }
      } else if (ch == '"' && current.isEmpty()) {
        inQuotes = true;
        i++;
      } else if (ch == ',') {
        fields.add(current.toString());
        current.setLength(0);
        i++;
      } else {
        current.append(ch);
        i++;
      }
    }
    fields.add(current.toString());
    return fields;
  }
}
