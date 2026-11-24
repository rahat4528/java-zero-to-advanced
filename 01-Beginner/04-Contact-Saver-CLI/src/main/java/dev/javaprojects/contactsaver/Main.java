package dev.javaprojects.contactsaver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Scanner;

/** Interactive CLI entry point for managing contacts stored in a CSV file. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Runs the contact manager CLI, optionally accepting a storage CSV path as {@code args[0]}. */
  public static void main(String[] args) {
    Path storagePath = Path.of(args.length > 0 ? args[0] : "contacts.csv");
    ContactBook book;
    try {
      ContactBook.LoadResult loadResult = ContactBook.loadFrom(storagePath);
      book = loadResult.book();
      System.out.println(
          "Loaded " + book.size() + " contact(s) from " + storagePath.toAbsolutePath().normalize());
      if (loadResult.skippedLines() > 0) {
        System.out.println(
            "Warning: skipped " + loadResult.skippedLines() + " corrupt CSV row(s).");
      }
    } catch (IOException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Unable to read storage file", ex);
      System.err.println("Failed to open storage file: " + ex.getMessage());
      System.exit(1);
      return;
    }

    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      boolean running = true;
      while (running) {
        printMenu();
        if (!scanner.hasNextLine()) {
          break;
        }
        String choice = scanner.nextLine().trim();
        switch (choice) {
          case "1" -> handleAdd(scanner, book, storagePath);
          case "2" -> printContacts(book.listSortedByName());
          case "3" -> handleSearch(scanner, book);
          case "4" -> handleEdit(scanner, book, storagePath);
          case "5" -> handleDelete(scanner, book, storagePath);
          case "6" -> handleExport(scanner, book);
          case "7", "q", "Q" -> running = false;
          default -> System.out.println("Unknown option. Choose 1-7.");
        }
      }
      System.out.println("Goodbye.");
    }
  }

  private static void handleAdd(Scanner scanner, ContactBook book, Path storagePath) {
    String name = readLine(scanner, "Name (required): ");
    String phone = readLine(scanner, "Phone (7-15 digits): ");
    String email = readLine(scanner, "Email (optional): ");
    String note = readLine(scanner, "Note (optional): ");
    try {
      ContactBook.AddResult res = book.add(name, phone, email, note);
      book.saveTo(storagePath);
      System.out.println("Added contact #" + res.contact().id() + ": " + res.contact().name());
      if (res.duplicatePhoneWarning()) {
        System.out.println("Warning: another contact already uses this phone number.");
      }
    } catch (ContactValidationException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void handleSearch(Scanner scanner, ContactBook book) {
    String query = readLine(scanner, "Search term (name/phone/email): ");
    printContacts(book.search(query));
  }

  private static void handleEdit(Scanner scanner, ContactBook book, Path storagePath) {
    Long id = readId(scanner, "Contact ID to edit: ");
    if (id == null) {
      return;
    }
    Optional<Contact> existingOpt = book.findById(id);
    if (existingOpt.isEmpty()) {
      System.out.println("No contact found with id " + id);
      return;
    }
    Contact existing = existingOpt.get();
    String name = readWithDefault(scanner, "Name", existing.name());
    String phone = readWithDefault(scanner, "Phone", existing.phone());
    String email = readWithDefault(scanner, "Email", existing.email());
    String note = readWithDefault(scanner, "Note", existing.note());
    try {
      ContactBook.AddResult res = book.edit(id, name, phone, email, note);
      book.saveTo(storagePath);
      System.out.println("Updated contact #" + id);
      if (res.duplicatePhoneWarning()) {
        System.out.println("Warning: another contact already uses this phone number.");
      }
    } catch (ContactValidationException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void handleDelete(Scanner scanner, ContactBook book, Path storagePath) {
    Long id = readId(scanner, "Contact ID to delete: ");
    if (id == null) {
      return;
    }
    Optional<Contact> existing = book.findById(id);
    if (existing.isEmpty()) {
      System.out.println("No contact found with id " + id);
      return;
    }
    String confirm =
        readLine(
                scanner,
                "Delete contact #" + id + " (" + existing.get().name() + ")? [y/N]: ")
            .toLowerCase(Locale.ROOT);
    if (!"y".equals(confirm) && !"yes".equals(confirm)) {
      System.out.println("Deletion cancelled.");
      return;
    }
    book.delete(id);
    try {
      book.saveTo(storagePath);
      System.out.println("Deleted contact #" + id);
    } catch (IOException ex) {
      System.out.println("Failed to save after delete: " + ex.getMessage());
    }
  }

  private static void handleExport(Scanner scanner, ContactBook book) {
    String target = readLine(scanner, "Export CSV path: ");
    if (target.isEmpty()) {
      System.out.println("Export path cannot be empty.");
      return;
    }
    try {
      Path exportPath = Path.of(target);
      book.exportSortedCsv(exportPath);
      System.out.println("Exported " + book.size() + " contact(s) to " + exportPath);
    } catch (IOException | IllegalArgumentException ex) {
      System.out.println("Export failed: " + ex.getMessage());
    }
  }

  private static Long readId(Scanner scanner, String prompt) {
    String raw = readLine(scanner, prompt);
    try {
      return Long.parseLong(raw);
    } catch (NumberFormatException ex) {
      System.out.println("Invalid numeric ID.");
      return null;
    }
  }

  private static String readWithDefault(Scanner scanner, String label, String current) {
    String raw = readLine(scanner, label + " [" + current + "]: ");
    return raw.isEmpty() ? current : raw;
  }

  private static String readLine(Scanner scanner, String prompt) {
    System.out.print(prompt);
    return scanner.hasNextLine() ? scanner.nextLine().trim() : "";
  }

  private static void printContacts(List<Contact> contacts) {
    if (contacts.isEmpty()) {
      System.out.println("No matching contacts.");
      return;
    }
    System.out.printf("%-4s %-22s %-18s %-26s %s%n", "ID", "Name", "Phone", "Email", "Note");
    System.out.println("-".repeat(86));
    for (Contact c : contacts) {
      System.out.printf(
          "%-4d %-22s %-18s %-26s %s%n",
          c.id(), c.name(), c.phone(), c.email(), c.note().replace('\n', ' '));
    }
  }

  private static void printMenu() {
    System.out.println("\n=== Contact Saver CLI ===");
    System.out.println("1. Add contact    2. List sorted    3. Search");
    System.out.println("4. Edit by ID     5. Delete by ID   6. Export CSV");
    System.out.println("7. Exit");
    System.out.print("Choose option: ");
  }
}
