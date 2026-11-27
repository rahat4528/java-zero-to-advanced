package dev.javaprojects.phonebook;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * RFC 4180 CSV serializer and parser supporting multi-value phones/emails/groups delimited by
 * {@code |} inside quoted fields cleanly.
 */
public final class CsvCodec {
  private static final String HEADER = "full_name,nickname,company,favorite,phones,emails,groups,note";

  private CsvCodec() {}

  /** Exports contacts as UTF-8 CSV including header row cleanly. */
  public static String exportCsv(List<Contact> contacts) {
    Objects.requireNonNull(contacts, "contacts");
    final StringBuilder out = new StringBuilder(HEADER).append('\n');
    for (Contact contact : contacts) {
      String phones =
          String.join(
              "|",
              contact.phones().stream().map(p -> p.label() + ":" + p.value()).toList());
      String emails =
          String.join(
              "|",
              contact.emails().stream().map(e -> e.label() + ":" + e.value()).toList());
      String groups = String.join("|", contact.groups());
      out.append(csvCell(contact.fullName()))
          .append(',')
          .append(csvCell(contact.nickname()))
          .append(',')
          .append(csvCell(contact.company()))
          .append(',')
          .append(contact.favorite() ? "true" : "false")
          .append(',')
          .append(csvCell(phones))
          .append(',')
          .append(csvCell(emails))
          .append(',')
          .append(csvCell(groups))
          .append(',')
          .append(csvCell(contact.note()))
          .append('\n');
    }
    return out.toString();
  }

  /** Parses CSV text (optional header row) into validated {@link Contact.Draft} objects. */
  public static List<Contact.Draft> importCsv(String csv, String defaultCountryCode) {
    if (csv == null || csv.isBlank()) {
      return List.of();
    }
    String normalized = csv.replace("\r\n", "\n").replace("\r", "\n");
    List<List<String>> rows = parseRows(normalized);
    final List<Contact.Draft> out = new ArrayList<>();
    for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
      List<String> cols = rows.get(rowIndex);
      if (cols.isEmpty() || (cols.size() == 1 && cols.get(0).isBlank())) {
        continue;
      }
      if (rowIndex == 0 && "full_name".equalsIgnoreCase(cols.get(0).trim())) {
        continue;
      }
      if (cols.size() < 8) {
        throw new PhonebookException(
            "CSV line " + (rowIndex + 1) + " expected 8 columns, got " + cols.size());
      }
      String fullName = cols.get(0);
      String nickname = cols.get(1);
      String company = cols.get(2);
      boolean favorite = Boolean.parseBoolean(cols.get(3).trim());
      List<Contact.LabeledValue> phones = parsePhones(cols.get(4), defaultCountryCode);
      List<Contact.LabeledValue> emails = parseEmails(cols.get(5));
      List<String> groups = parsePipeList(cols.get(6));
      String note = cols.get(7);
      out.add(
          new Contact.Draft(
              fullName, nickname, company, note, favorite, phones, emails, groups));
    }
    return List.copyOf(out);
  }

  private static List<Contact.LabeledValue> parsePhones(String raw, String countryCode) {
    final List<Contact.LabeledValue> out = new ArrayList<>();
    for (String entry : parsePipeList(raw)) {
      int sep = entry.indexOf(':');
      String label = sep > 0 ? entry.substring(0, sep).trim() : "mobile";
      String num = sep > 0 ? entry.substring(sep + 1).trim() : entry.trim();
      out.add(
          new Contact.LabeledValue(label, num, PhoneNormalizer.normalize(num, countryCode)));
    }
    return out;
  }

  private static List<Contact.LabeledValue> parseEmails(String raw) {
    final List<Contact.LabeledValue> out = new ArrayList<>();
    for (String entry : parsePipeList(raw)) {
      int sep = entry.indexOf(':');
      String label = sep > 0 ? entry.substring(0, sep).trim() : "personal";
      String email = sep > 0 ? entry.substring(sep + 1).trim() : entry.trim();
      out.add(new Contact.LabeledValue(label, email, email.toLowerCase(Locale.ROOT)));
    }
    return out;
  }

  private static List<String> parsePipeList(String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    final List<String> out = new ArrayList<>();
    for (String token : raw.split("\\|")) {
      if (!token.isBlank()) {
        out.add(token.trim());
      }
    }
    return out;
  }

  private static String csvCell(String raw) {
    String val = raw == null ? "" : raw;
    if (val.contains(",") || val.contains("\"") || val.contains("\n")) {
      return '"' + val.replace("\"", "\"\"") + '"';
    }
    return val;
  }

  private static List<List<String>> parseRows(String input) {
    final List<List<String>> rows = new ArrayList<>();
    List<String> currentRow = new ArrayList<>();
    StringBuilder cell = new StringBuilder();
    boolean inQuotes = false;

    for (int index = 0; index < input.length(); index++) {
      char ch = input.charAt(index);
      if (inQuotes) {
        if (ch == '"') {
          if (index + 1 < input.length() && input.charAt(index + 1) == '"') {
            cell.append('"');
            index++;
          } else {
            inQuotes = false;
          }
        } else {
          cell.append(ch);
        }
      } else if (ch == '"') {
        inQuotes = true;
      } else if (ch == ',') {
        currentRow.add(cell.toString());
        cell.setLength(0);
      } else if (ch == '\n') {
        currentRow.add(cell.toString());
        cell.setLength(0);
        rows.add(currentRow);
        currentRow = new ArrayList<>();
      } else {
        cell.append(ch);
      }
    }
    if (inQuotes) {
      throw new PhonebookException("Unterminated quoted cell in CSV");
    }
    if (cell.length() > 0 || !currentRow.isEmpty()) {
      currentRow.add(cell.toString());
      rows.add(currentRow);
    }
    return rows;
  }
}
