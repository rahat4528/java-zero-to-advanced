package dev.javaprojects.contactsaver;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Hand-written RFC-4180 CSV encoder and decoder supporting quoted commas, doubled quotes, and
 * embedded newlines.
 */
public final class CsvCodec {
  private CsvCodec() {}

  /** Formats one row of fields according to RFC-4180 quoting rules. */
  public static String encodeRow(List<String> fields) {
    Objects.requireNonNull(fields, "fields must not be null");
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < fields.size(); i++) {
      if (i > 0) {
        sb.append(',');
      }
      sb.append(quoteField(Objects.requireNonNullElse(fields.get(i), "")));
    }
    return sb.toString();
  }

  /** Serializes a header row and all data rows using {@code \n} record separators. */
  public static String encodeAll(List<List<String>> rows) {
    Objects.requireNonNull(rows, "rows must not be null");
    StringBuilder sb = new StringBuilder();
    for (List<String> row : rows) {
      sb.append(encodeRow(row)).append('\n');
    }
    return sb.toString();
  }

  /** Parses RFC-4180 CSV text into individual rows while preserving line-level error reporting. */
  public static List<ParsedRow> parseRows(String content) {
    Objects.requireNonNull(content, "content must not be null");
    List<ParsedRow> rows = new ArrayList<>();
    List<String> currentFields = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean inQuotes = false;
    boolean fieldStartedQuoted = false;
    boolean malformed = false;
    int recordStartLine = 1;
    int lineNumber = 1;
    int i = 0;
    int len = content.length();

    while (i < len) {
      char ch = content.charAt(i);
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < len && content.charAt(i + 1) == '"') {
            field.append('"');
            i += 2;
            continue;
          }
          inQuotes = false;
          i++;
          continue;
        }
        if (ch == '\r') {
          if (i + 1 < len && content.charAt(i + 1) == '\n') {
            field.append('\n');
            lineNumber++;
            i += 2;
            continue;
          }
          field.append('\n');
          lineNumber++;
          i++;
          continue;
        }
        if (ch == '\n') {
          lineNumber++;
        }
        field.append(ch);
        i++;
      } else {
        if (ch == '"' && field.isEmpty() && !fieldStartedQuoted) {
          inQuotes = true;
          fieldStartedQuoted = true;
          i++;
        } else if (ch == '"') {
          malformed = true;
          field.append(ch);
          i++;
        } else if (ch == ',') {
          currentFields.add(field.toString());
          field.setLength(0);
          fieldStartedQuoted = false;
          i++;
        } else if (ch == '\r' || ch == '\n') {
          currentFields.add(field.toString());
          if (!isCompletelyEmptyTrailingRow(currentFields)) {
            rows.add(new ParsedRow(recordStartLine, List.copyOf(currentFields), malformed));
          }
          currentFields.clear();
          field.setLength(0);
          fieldStartedQuoted = false;
          malformed = false;
          if (ch == '\r' && i + 1 < len && content.charAt(i + 1) == '\n') {
            i += 2;
          } else {
            i++;
          }
          lineNumber++;
          recordStartLine = lineNumber;
        } else {
          if (fieldStartedQuoted) {
            malformed = true;
          }
          field.append(ch);
          i++;
        }
      }
    }

    if (inQuotes) {
      malformed = true;
    }
    if (!field.isEmpty() || !currentFields.isEmpty() || fieldStartedQuoted || malformed) {
      currentFields.add(field.toString());
      rows.add(new ParsedRow(recordStartLine, List.copyOf(currentFields), malformed));
    }
    return rows;
  }

  private static boolean isCompletelyEmptyTrailingRow(List<String> fields) {
    return fields.size() == 1 && fields.get(0).isEmpty();
  }

  private static String quoteField(String value) {
    boolean needsQuotes =
        value.indexOf(',') >= 0
            || value.indexOf('"') >= 0
            || value.indexOf('\n') >= 0
            || value.indexOf('\r') >= 0;
    if (!needsQuotes) {
      return value;
    }
    StringBuilder sb = new StringBuilder(value.length() + 4);
    sb.append('"');
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch == '"') {
        sb.append("\"\"");
      } else {
        sb.append(ch);
      }
    }
    sb.append('"');
    return sb.toString();
  }

  /** One decoded CSV record along with its starting 1-based line number and syntax flag. */
  public record ParsedRow(int startLine, List<String> fields, boolean malformed) {}
}
