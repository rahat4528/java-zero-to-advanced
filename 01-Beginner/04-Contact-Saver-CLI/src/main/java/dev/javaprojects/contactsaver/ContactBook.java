package dev.javaprojects.contactsaver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * In-memory and CSV-persisted contact book with monotonically increasing IDs, duplicate phone
 * warnings, search, edit, delete, and export operations.
 */
public final class ContactBook {
  private static final List<String> HEADER = List.of("id", "name", "phone", "email", "note");

  private final Map<Long, Contact> contactsById = new LinkedHashMap<>();
  private long nextId = 1L;

  /**
   * Adds a validated contact and reports whether its normalized phone matches an existing entry.
   */
  public AddResult add(String name, String phone, String email, String note) {
    String cleanPhone = Validators.requireValidPhone(phone);
    boolean duplicate = hasDuplicatePhone(cleanPhone, -1L);
    long assignedId = nextId++;
    Contact contact = new Contact(assignedId, name, cleanPhone, email, note);
    contactsById.put(assignedId, contact);
    return new AddResult(contact, duplicate);
  }

  /** Returns all contacts sorted case-insensitively by name, breaking ties by id. */
  public List<Contact> listSortedByName() {
    List<Contact> list = new ArrayList<>(contactsById.values());
    list.sort(
        Comparator.comparing((Contact c) -> c.name().toLowerCase(Locale.ROOT))
            .thenComparingLong(Contact::id));
    return List.copyOf(list);
  }

  /** Searches across name, phone, and email using case-insensitive substring matching. */
  public List<Contact> search(String query) {
    Objects.requireNonNull(query, "query must not be null");
    String needle = query.trim().toLowerCase(Locale.ROOT);
    if (needle.isEmpty()) {
      return listSortedByName();
    }
    List<Contact> matches = new ArrayList<>();
    for (Contact contact : listSortedByName()) {
      if (contact.name().toLowerCase(Locale.ROOT).contains(needle)
          || contact.phone().toLowerCase(Locale.ROOT).contains(needle)
          || contact.email().toLowerCase(Locale.ROOT).contains(needle)) {
        matches.add(contact);
      }
    }
    return List.copyOf(matches);
  }

  /** Looks up a contact by id. */
  public Optional<Contact> findById(long id) {
    return Optional.ofNullable(contactsById.get(id));
  }

  /** Replaces an existing contact while keeping its original id. */
  public AddResult edit(long id, String name, String phone, String email, String note) {
    if (!contactsById.containsKey(id)) {
      throw new ContactValidationException("Contact not found with id: " + id);
    }
    String cleanPhone = Validators.requireValidPhone(phone);
    boolean duplicate = hasDuplicatePhone(cleanPhone, id);
    Contact updated = new Contact(id, name, cleanPhone, email, note);
    contactsById.put(id, updated);
    return new AddResult(updated, duplicate);
  }

  /** Deletes a contact by id without ever reusing its id. Returns {@code true} if removed. */
  public boolean delete(long id) {
    return contactsById.remove(id) != null;
  }

  /** Returns the current number of stored contacts. */
  public int size() {
    return contactsById.size();
  }

  /** Saves all contacts to a CSV file (ordered by id). */
  public void saveTo(Path path) throws IOException {
    Objects.requireNonNull(path, "path must not be null");
    Path parent = path.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<List<String>> rows = new ArrayList<>();
    rows.add(HEADER);
    for (Contact contact : contactsById.values()) {
      rows.add(
          List.of(
              Long.toString(contact.id()),
              contact.name(),
              contact.phone(),
              contact.email(),
              contact.note()));
    }
    Files.writeString(path, CsvCodec.encodeAll(rows), StandardCharsets.UTF_8);
  }

  /** Exports contacts sorted by name to a user-chosen CSV file. */
  public void exportSortedCsv(Path exportPath) throws IOException {
    Objects.requireNonNull(exportPath, "exportPath must not be null");
    Path parent = exportPath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<List<String>> rows = new ArrayList<>();
    rows.add(HEADER);
    for (Contact contact : listSortedByName()) {
      rows.add(
          List.of(
              Long.toString(contact.id()),
              contact.name(),
              contact.phone(),
              contact.email(),
              contact.note()));
    }
    Files.writeString(exportPath, CsvCodec.encodeAll(rows), StandardCharsets.UTF_8);
  }

  /**
   * Loads contacts from {@code path}. A missing file produces an empty contact book with zero
   * warnings. Corrupt rows are skipped and counted.
   */
  public static LoadResult loadFrom(Path path) throws IOException {
    Objects.requireNonNull(path, "path must not be null");
    ContactBook book = new ContactBook();
    if (!Files.exists(path)) {
      return new LoadResult(book, 0, List.of());
    }
    String raw = Files.readString(path, StandardCharsets.UTF_8);
    List<CsvCodec.ParsedRow> parsedRows = CsvCodec.parseRows(raw);
    int skipped = 0;
    List<String> warnings = new ArrayList<>();
    long highestId = 0L;

    for (int i = 0; i < parsedRows.size(); i++) {
      CsvCodec.ParsedRow row = parsedRows.get(i);
      if (i == 0 && isHeaderRow(row.fields())) {
        continue;
      }
      if (row.malformed() || row.fields().size() != 5) {
        skipped++;
        warnings.add("Line " + row.startLine() + ": malformed CSV row");
        continue;
      }
      try {
        long id = Long.parseLong(row.fields().get(0).trim());
        Contact contact =
            new Contact(
                id,
                row.fields().get(1),
                row.fields().get(2),
                row.fields().get(3),
                row.fields().get(4));
        if (book.contactsById.containsKey(id)) {
          skipped++;
          warnings.add("Line " + row.startLine() + ": duplicate contact id " + id);
          continue;
        }
        book.contactsById.put(id, contact);
        if (id > highestId) {
          highestId = id;
        }
      } catch (RuntimeException ex) {
        skipped++;
        warnings.add("Line " + row.startLine() + ": " + ex.getMessage());
      }
    }
    book.nextId = highestId + 1L;
    return new LoadResult(book, skipped, List.copyOf(warnings));
  }

  private boolean hasDuplicatePhone(String phone, long excludeId) {
    String candidateDigits = Validators.normalizeDigits(phone);
    for (Contact existing : contactsById.values()) {
      if (existing.id() != excludeId
          && Validators.normalizeDigits(existing.phone()).equals(candidateDigits)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isHeaderRow(List<String> fields) {
    return fields.size() == 5
        && "id".equalsIgnoreCase(fields.get(0).trim())
        && "name".equalsIgnoreCase(fields.get(1).trim());
  }

  /** Result of adding or editing a contact, including duplicate-phone flag. */
  public record AddResult(Contact contact, boolean duplicatePhoneWarning) {}

  /** Result of loading a CSV storage file, including any skipped corrupt lines. */
  public record LoadResult(ContactBook book, int skippedLines, List<String> warnings) {}
}
