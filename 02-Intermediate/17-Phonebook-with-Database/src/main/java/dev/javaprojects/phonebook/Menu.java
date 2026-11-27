package dev.javaprojects.phonebook;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Interactive CLI menu and single-line {@code --cmd} command interpreter for the SQLite phonebook.
 */
public final class Menu {
  private final ContactRepository repository;
  private final String defaultCountryCode;
  private final PrintWriter out;

  /** Creates a CLI menu / command runner writing output to {@code out}. */
  public Menu(ContactRepository repository, String defaultCountryCode, PrintWriter out) {
    this.repository = Objects.requireNonNull(repository, "repository");
    this.defaultCountryCode = defaultCountryCode == null ? "" : defaultCountryCode;
    this.out = Objects.requireNonNull(out, "out");
  }

  /**
   * Executes one {@code --cmd} instruction (for scripting/automation), printing readable output
   * and returning cleanly on success.
   */
  public void executeCommand(String commandLine) {
    if (commandLine == null || commandLine.isBlank()) {
      throw new PhonebookException("Empty command string");
    }
    List<String> tokens = splitQuoted(commandLine.trim());
    String cmd = tokens.get(0).toLowerCase(Locale.ROOT);
    switch (cmd) {
      case "add" -> handleCmdAdd(tokens);
      case "list" -> handleList(tokens);
      case "search" -> {
        String query = tokens.size() >= 2 ? tokens.get(1) : "";
        printContacts(repository.search(query));
      }
      case "group" -> {
        String group = requireToken(tokens, 1, "group <name>");
        printContacts(repository.findByGroup(group));
      }
      case "favorite" -> {
        long id = parseId(requireToken(tokens, 1, "favorite <id> <true|false>"));
        boolean fav =
            tokens.size() < 3 || Boolean.parseBoolean(tokens.get(2).trim());
        out.println("Favorite updated=" + repository.setFavorite(id, fav));
      }
      case "delete" -> {
        long id = parseId(requireToken(tokens, 1, "delete <id>"));
        out.println("Soft-deleted=" + repository.softDelete(id));
      }
      case "undo" -> {
        long id = tokens.size() >= 2 ? parseId(tokens.get(1)) : -1L;
        if (id > 0) {
          out.println("Restored id " + id + "=" + repository.restoreDeleted(id));
        } else {
          Optional<Contact> restored = repository.undoLastDelete();
          out.println(
              restored
                  .map(c -> "Restored contact #" + c.id() + ": " + c.fullName())
                  .orElse("Nothing to undo."));
        }
      }
      case "duplicates" -> printDuplicateClusters(repository.findDuplicateClusters());
      case "merge" -> {
        long primaryId = parseId(requireToken(tokens, 1, "merge <primaryId> <secondaryId>"));
        long secondaryId = parseId(requireToken(tokens, 2, "merge <primaryId> <secondaryId>"));
        Contact merged = repository.mergeContacts(primaryId, secondaryId);
        out.println(
            "Merged into #" + merged.id() + " (" + merged.fullName() + "), phones="
                + merged.phones().size());
      }
      case "export-vcard" -> {
        Path file = Path.of(requireToken(tokens, 1, "export-vcard <file.vcf>"));
        List<Contact> all = repository.list("name", 1, 500);
        writeUtf8(file, VCardCodec.exportContacts(all));
        out.println("Exported " + all.size() + " contact(s) to " + file);
      }
      case "import-vcard" -> {
        Path file = Path.of(requireToken(tokens, 1, "import-vcard <file.vcf>"));
        List<Contact.Draft> drafts =
            VCardCodec.importDrafts(readUtf8(file), defaultCountryCode);
        int count = repository.importBatch(drafts);
        out.println("Imported " + count + " contact(s) from vCard.");
      }
      case "export-csv" -> {
        Path file = Path.of(requireToken(tokens, 1, "export-csv <file.csv>"));
        List<Contact> all = repository.list("name", 1, 500);
        writeUtf8(file, CsvCodec.exportCsv(all));
        out.println("Exported " + all.size() + " contact(s) to " + file);
      }
      case "import-csv" -> {
        Path file = Path.of(requireToken(tokens, 1, "import-csv <file.csv>"));
        List<Contact.Draft> drafts =
            CsvCodec.importCsv(readUtf8(file), defaultCountryCode);
        int count = repository.importBatch(drafts);
        out.println("Imported " + count + " contact(s) from CSV.");
      }
      case "help" -> printCommandHelp();
      default -> throw new PhonebookException("Unknown --cmd command: " + cmd);
    }
    out.flush();
  }

  /** Runs an interactive line-driven terminal menu loop until {@code exit} or EOF. */
  public void runInteractive(BufferedReader in) throws IOException {
    out.println("Phonebook CLI (type 'help' for commands, 'exit' to quit)");
    out.flush();
    String line;
    while ((line = in.readLine()) != null) {
      String trimmed = line.trim();
      if (trimmed.isEmpty()) {
        continue;
      }
      if ("exit".equalsIgnoreCase(trimmed) || "quit".equalsIgnoreCase(trimmed)) {
        out.println("Goodbye.");
        out.flush();
        break;
      }
      try {
        executeCommand(trimmed);
      } catch (PhonebookException ex) {
        out.println("Error: " + ex.getMessage());
        out.flush();
      }
    }
  }

  private void handleCmdAdd(List<String> tokens) {
    String name = requireToken(tokens, 1, "add \"<name>\" \"<phone>\" [company] [email] [group]");
    String phone = requireToken(tokens, 2, "add \"<name>\" \"<phone>\" [company] [email] [group]");
    String company = tokens.size() >= 4 ? tokens.get(3) : "";
    String email = tokens.size() >= 5 ? tokens.get(4) : "";
    String group = tokens.size() >= 6 ? tokens.get(5) : "";

    String normalized = PhoneNormalizer.normalize(phone, defaultCountryCode);
    List<Contact.LabeledValue> phones = List.of(new Contact.LabeledValue("mobile", phone, normalized));
    List<Contact.LabeledValue> emails =
        email.isBlank()
            ? List.of()
            : List.of(
                new Contact.LabeledValue("personal", email, email.toLowerCase(Locale.ROOT)));
    List<String> groups = group.isBlank() ? List.of() : List.of(group);
    Contact saved =
        repository.create(
            new Contact.Draft(name, "", company, "", false, phones, emails, groups));
    out.println(
        "Created contact #" + saved.id() + ": " + saved.fullName() + " [" + normalized + "]");
  }

  private void handleList(List<String> tokens) {
    String sort = tokens.size() >= 2 ? tokens.get(1) : "name";
    int page = tokens.size() >= 3 ? (int) parseId(tokens.get(2)) : 1;
    int size = tokens.size() >= 4 ? (int) parseId(tokens.get(3)) : 20;
    printContacts(repository.list(sort, page, size));
  }

  private void printContacts(List<Contact> contacts) {
    if (contacts.isEmpty()) {
      out.println("No matching contacts.");
      return;
    }
    for (Contact contact : contacts) {
      String favMark = contact.favorite() ? "*" : " ";
      String primaryPhone =
          contact.phones().isEmpty() ? "(no phone)" : contact.phones().get(0).value();
      out.printf(
          Locale.ROOT,
          "#%d [%s] %s | %s | company=%s | groups=%s%n",
          contact.id(),
          favMark,
          contact.fullName(),
          primaryPhone,
          contact.company(),
          contact.groups());
    }
  }

  private void printDuplicateClusters(List<List<Contact>> clusters) {
    if (clusters.isEmpty()) {
      out.println("No duplicate phone clusters detected.");
      return;
    }
    out.println("Duplicate clusters found: " + clusters.size());
    for (List<Contact> cluster : clusters) {
      List<String> summary =
          cluster.stream().map(c -> "#" + c.id() + " " + c.fullName()).toList();
      out.println("  Cluster: " + String.join(" <-> ", summary));
    }
  }

  private void printCommandHelp() {
    out.println(
        """
        Commands:
          add "<name>" "<phone>" [company] [email] [group]
          list [name|company|recent|favorites] [page] [size]
          search "<query>"
          group "<name>"
          favorite <id> <true|false>
          delete <id>
          undo [id]
          duplicates
          merge <primaryId> <secondaryId>
          export-vcard <file.vcf> | import-vcard <file.vcf>
          export-csv <file.csv>   | import-csv <file.csv>
        """.stripTrailing());
  }

  private static String requireToken(List<String> tokens, int idx, String usage) {
    if (idx >= tokens.size() || tokens.get(idx).isBlank()) {
      throw new PhonebookException("Missing argument. Usage: " + usage);
    }
    return tokens.get(idx);
  }

  private static long parseId(String raw) {
    try {
      long value = Long.parseLong(raw.trim());
      if (value <= 0) {
        throw new PhonebookException("Expected positive integer, got: " + raw);
      }
      return value;
    } catch (NumberFormatException ex) {
      throw new PhonebookException("Invalid integer: " + raw, ex);
    }
  }

  private static String readUtf8(Path file) {
    try {
      return Files.readString(file, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new PhonebookException("Failed reading file: " + file, ex);
    }
  }

  private static void writeUtf8(Path file, String content) {
    try {
      Path parent = file.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.writeString(file, content, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new PhonebookException("Failed writing file: " + file, ex);
    }
  }

  static List<String> splitQuoted(String input) {
    final List<String> tokens = new ArrayList<>();
    final StringBuilder current = new StringBuilder();
    boolean inQuotes = false;
    for (int index = 0; index < input.length(); index++) {
      char ch = input.charAt(index);
      if (ch == '"') {
        inQuotes = !inQuotes;
      } else if (Character.isWhitespace(ch) && !inQuotes) {
        if (current.length() > 0) {
          tokens.add(current.toString());
          current.setLength(0);
        }
      } else {
        current.append(ch);
      }
    }
    if (inQuotes) {
      throw new PhonebookException("Unclosed quote in command: " + input);
    }
    if (current.length() > 0) {
      tokens.add(current.toString());
    }
    return tokens;
  }
}
