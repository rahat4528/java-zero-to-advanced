package dev.javaprojects.phonebook;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * RFC 2426 vCard 3.0 serializer and parser supporting UTF-8 text, comma/semicolon/newline escaping,
 * and 75-character CRLF line folding and unfolding.
 */
public final class VCardCodec {
  private static final int MAX_LINE_LEN = 75;

  private VCardCodec() {}

  /** Exports contacts as UTF-8 vCard 3.0 entries with 75-character folded lines. */
  public static String exportContacts(List<Contact> contacts) {
    Objects.requireNonNull(contacts, "contacts");
    final StringBuilder out = new StringBuilder();
    for (Contact contact : contacts) {
      appendFoldedLine(out, "BEGIN:VCARD");
      appendFoldedLine(out, "VERSION:3.0");
      appendFoldedLine(out, "FN:" + escapeValue(contact.fullName()));
      appendFoldedLine(out, "N:" + escapeValue(contact.fullName()) + ";;;;");
      if (!contact.nickname().isEmpty()) {
        appendFoldedLine(out, "NICKNAME:" + escapeValue(contact.nickname()));
      }
      if (!contact.company().isEmpty()) {
        appendFoldedLine(out, "ORG:" + escapeValue(contact.company()));
      }
      for (Contact.LabeledValue phone : contact.phones()) {
        String type = phone.label().isBlank() ? "VOICE" : phone.label().toUpperCase(Locale.ROOT);
        appendFoldedLine(out, "TEL;TYPE=" + escapeParam(type) + ":" + phone.value());
      }
      for (Contact.LabeledValue email : contact.emails()) {
        String type =
            email.label().isBlank() ? "INTERNET" : email.label().toUpperCase(Locale.ROOT);
        appendFoldedLine(out, "EMAIL;TYPE=" + escapeParam(type) + ":" + email.value());
      }
      if (!contact.groups().isEmpty()) {
        List<String> escapedGroups =
            contact.groups().stream().map(VCardCodec::escapeValue).toList();
        appendFoldedLine(out, "CATEGORIES:" + String.join(",", escapedGroups));
      }
      if (!contact.note().isEmpty()) {
        appendFoldedLine(out, "NOTE:" + escapeValue(contact.note()));
      }
      appendFoldedLine(out, "END:VCARD");
    }
    return out.toString();
  }

  /** Parses one or more vCard 3.0 blocks, unfolding continuation lines and unescaping values. */
  public static List<Contact.Draft> importDrafts(String rawVCard, String defaultCountryCode) {
    if (rawVCard == null || rawVCard.isBlank()) {
      return List.of();
    }
    List<String> lines = unfoldLines(rawVCard);
    final List<Contact.Draft> out = new ArrayList<>();

    boolean inside = false;
    String fullName = null;
    String nickname = "";
    String company = "";
    String note = "";
    List<Contact.LabeledValue> phones = new ArrayList<>();
    List<Contact.LabeledValue> emails = new ArrayList<>();
    List<String> groups = new ArrayList<>();

    for (String line : lines) {
      if (line.isBlank()) {
        continue;
      }
      if (line.equalsIgnoreCase("BEGIN:VCARD")) {
        inside = true;
        fullName = null;
        nickname = "";
        company = "";
        note = "";
        phones = new ArrayList<>();
        emails = new ArrayList<>();
        groups = new ArrayList<>();
        continue;
      }
      if (line.equalsIgnoreCase("END:VCARD")) {
        if (!inside) {
          throw new PhonebookException("Unexpected END:VCARD without matching BEGIN:VCARD");
        }
        String resolvedName = fullName == null || fullName.isBlank() ? "Unnamed" : fullName;
        out.add(
            new Contact.Draft(
                resolvedName, nickname, company, note, false, phones, emails, groups));
        inside = false;
        continue;
      }
      if (!inside) {
        continue;
      }
      int colon = line.indexOf(':');
      if (colon <= 0) {
        continue;
      }
      String header = line.substring(0, colon);
      String value = line.substring(colon + 1);
      String propName = propertyName(header);
      String label = extractTypeParam(header);
      switch (propName) {
        case "FN" -> fullName = unescapeValue(value);
        case "N" -> {
          if (fullName == null) {
            List<String> parts = splitUnescaped(value, ';');
            fullName = String.join(" ", parts).trim();
          }
        }
        case "NICKNAME" -> nickname = unescapeValue(value);
        case "ORG" -> company = String.join(" ", splitUnescaped(value, ';')).trim();
        case "NOTE" -> note = unescapeValue(value);
        case "TEL" -> {
          String rawNum = unescapeValue(value).trim();
          if (!rawNum.isEmpty()) {
            String normalized = PhoneNormalizer.normalize(rawNum, defaultCountryCode);
            phones.add(
                new Contact.LabeledValue(
                    label.isEmpty() ? "mobile" : label.toLowerCase(Locale.ROOT),
                    rawNum,
                    normalized));
          }
        }
        case "EMAIL" -> {
          String addr = unescapeValue(value).trim();
          if (!addr.isEmpty()) {
            emails.add(
                new Contact.LabeledValue(
                    label.isEmpty() ? "personal" : label.toLowerCase(Locale.ROOT),
                    addr,
                    addr.toLowerCase(Locale.ROOT)));
          }
        }
        case "CATEGORIES" -> {
          for (String group : splitUnescaped(value, ',')) {
            if (!group.isBlank()) {
              groups.add(group.trim());
            }
          }
        }
        default -> {
          // Ignore unrelated vCard metadata fields safely.
        }
      }
    }
    if (inside) {
      throw new PhonebookException("Unterminated vCard block missing END:VCARD");
    }
    return List.copyOf(out);
  }

  private static String propertyName(String header) {
    int semi = header.indexOf(';');
    return (semi < 0 ? header : header.substring(0, semi)).trim().toUpperCase(Locale.ROOT);
  }

  private static String extractTypeParam(String header) {
    String[] parts = header.split(";");
    for (int index = 1; index < parts.length; index++) {
      String part = parts[index].trim();
      if (part.toUpperCase(Locale.ROOT).startsWith("TYPE=")) {
        return part.substring("TYPE=".length()).trim();
      }
    }
    return "";
  }

  static List<String> unfoldLines(String raw) {
    String normalized = raw.replace("\r\n", "\n").replace("\r", "\n");
    String[] physical = normalized.split("\n", -1);
    final List<String> logical = new ArrayList<>();
    for (String line : physical) {
      if ((line.startsWith(" ") || line.startsWith("\t")) && !logical.isEmpty()) {
        int lastIdx = logical.size() - 1;
        logical.set(lastIdx, logical.get(lastIdx) + line.substring(1));
      } else {
        logical.add(line);
      }
    }
    return logical;
  }

  private static void appendFoldedLine(StringBuilder out, String logicalLine) {
    if (logicalLine.length() <= MAX_LINE_LEN) {
      out.append(logicalLine).append("\r\n");
      return;
    }
    int pos = 0;
    boolean first = true;
    while (pos < logicalLine.length()) {
      int sliceLimit = first ? MAX_LINE_LEN : MAX_LINE_LEN - 1;
      int end = Math.min(logicalLine.length(), pos + sliceLimit);
      if (first) {
        out.append(logicalLine, pos, end).append("\r\n");
        first = false;
      } else {
        out.append(' ').append(logicalLine, pos, end).append("\r\n");
      }
      pos = end;
    }
  }

  static String escapeValue(String value) {
    if (value == null) {
      return "";
    }
    return value
        .replace("\\", "\\\\")
        .replace(",", "\\,")
        .replace(";", "\\;")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n");
  }

  static String unescapeValue(String value) {
    final StringBuilder sb = new StringBuilder(value.length());
    for (int index = 0; index < value.length(); index++) {
      char ch = value.charAt(index);
      if (ch == '\\' && index + 1 < value.length()) {
        char next = value.charAt(++index);
        switch (next) {
          case 'n', 'N' -> sb.append('\n');
          case ',', ';', '\\' -> sb.append(next);
          default -> sb.append(next);
        }
      } else {
        sb.append(ch);
      }
    }
    return sb.toString();
  }

  private static List<String> splitUnescaped(String raw, char delimiter) {
    final List<String> out = new ArrayList<>();
    final StringBuilder current = new StringBuilder();
    boolean escaping = false;
    for (int index = 0; index < raw.length(); index++) {
      char ch = raw.charAt(index);
      if (escaping) {
        current.append('\\').append(ch);
        escaping = false;
      } else if (ch == '\\') {
        escaping = true;
      } else if (ch == delimiter) {
        out.add(unescapeValue(current.toString()));
        current.setLength(0);
      } else {
        current.append(ch);
      }
    }
    out.add(unescapeValue(current.toString()));
    return out;
  }

  private static String escapeParam(String value) {
    return value.replace(";", "").replace(":", "").trim();
  }
}
