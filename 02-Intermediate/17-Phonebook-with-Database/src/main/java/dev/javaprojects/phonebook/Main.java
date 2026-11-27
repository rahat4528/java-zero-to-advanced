package dev.javaprojects.phonebook;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

/** CLI entry point supporting interactive phonebook menu, {@code --cmd} scripting, and demo. */
public final class Main {
  private Main() {}

  /** Executes phonebook CLI flags and exits non-zero on invalid options or domain failures. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (PhonebookException | IOException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) throws IOException {
    Path dbPath = Path.of(System.getProperty("user.home"), ".phonebook-app", "phonebook.db");
    String countryCode = "1";
    String scriptCmd = null;
    boolean demo = false;

    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--db" -> dbPath = Path.of(nextArg(args, ++index, "--db"));
        case "--country" -> countryCode = nextArg(args, ++index, "--country");
        case "--cmd" -> scriptCmd = nextArg(args, ++index, "--cmd");
        case "--demo" -> demo = true;
        default -> throw new PhonebookException("Unknown option: " + arg);
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    final PrintWriter out =
        new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
    Database db = new Database(dbPath);
    ContactRepository repo = new ContactRepository(db, Clock.systemUTC(), countryCode);
    Menu menu = new Menu(repo, countryCode, out);

    if (scriptCmd != null) {
      menu.executeCommand(scriptCmd);
      return;
    }

    BufferedReader reader =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    menu.runInteractive(reader);
  }

  private static void runDemo() {
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("phonebook-demo-");
      Path dbFile = tempDir.resolve("demo.db");
      final PrintWriter out =
          new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
      Database db = new Database(dbFile);
      ContactRepository repo = new ContactRepository(db, Clock.systemUTC(), "1");
      Menu menu = new Menu(repo, "1", out);
      menu.executeCommand("add \"Alice Carter\" \"(555) 123-4567\" Acme alice@example.com Work");
      menu.executeCommand("add \"Alice C.\" \"+1 555 123 4567\" Acme alice2@example.com Friends");
      menu.executeCommand("duplicates");
      menu.executeCommand("merge 1 2");
      menu.executeCommand("search \"5551234567\"");
      out.println("SchemaVersion=" + db.schemaVersion() + " ActiveContacts=" + repo.countActive());
      out.flush();
    } catch (IOException ex) {
      throw new PhonebookException("Demo failed: " + ex.getMessage(), ex);
    } finally {
      deleteDirectoryQuietly(tempDir);
    }
  }

  private static void deleteDirectoryQuietly(Path dir) {
    if (dir == null) {
      return;
    }
    try (var walk = Files.walk(dir)) {
      List<Path> paths = walk.sorted((left, right) -> right.compareTo(left)).toList();
      for (Path p : paths) {
        Files.deleteIfExists(p);
      }
    } catch (IOException ignored) {
      // Best-effort cleanup of temp demo directory.
    }
  }

  private static String nextArg(String[] args, int index, String flag) {
    if (index >= args.length) {
      throw new PhonebookException("Missing argument after " + flag);
    }
    return args[index];
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar phonebook-database.jar [options]
          --db <path>       SQLite database path (default ~/.phonebook-app/phonebook.db)
          --country <code>  Default country code digits for local numbers (default: 1)
          --cmd "<line>"    Execute one scripting command and exit
          --demo            Run deterministic add/duplicate/merge/search SQLite showcase
          -h, --help        Show help
        """);
  }
}
