package dev.javaprojects.codeeditor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import javax.swing.SwingUtilities;

/** Entry point launching the tabbed Swing editor or deterministic {@code --demo} checks. */
public final class Main {
  private Main() {}

  /** Parses CLI flags and opens files or executes the headless {@code --demo} suite. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (EditorException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    Path settingsPath =
        Path.of(System.getProperty("user.home"), ".java-code-editor", "settings.json");
    Path openTarget = null;
    boolean demo = false;

    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--demo" -> demo = true;
        case "--settings" -> {
          if (index + 1 >= args.length) {
            throw new EditorException("Missing path after --settings");
          }
          settingsPath = Path.of(args[++index]);
        }
        default -> {
          if (arg.startsWith("-")) {
            throw new EditorException("Unknown option: " + arg);
          }
          openTarget = Path.of(arg);
        }
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    final Path resolvedSettings = settingsPath;
    final Path fileToOpen = openTarget;
    SwingUtilities.invokeLater(
        () -> {
          EditorFrame frame = new EditorFrame(new Settings(resolvedSettings));
          if (fileToOpen != null) {
            frame.openFile(fileToOpen);
          }
          frame.setVisible(true);
        });
  }

  private static void runDemo() {
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("code-editor-demo-");
      List<LanguageDefinition> langs = LanguageDefinition.loadBundledAll();
      LanguageDefinition javaLang = langs.get(0);

      String snippet =
          """
          /* header comment
             with // inside */
          public class Demo {
            String msg = "url://not-comment {ignored}";
            String block = \"\"\"
              multiline
              text block
              \"\"\";
            int n = 42;
          }
          """;
      List<Tokenizer.LineResult> tokens = Tokenizer.tokenizeAll(snippet, javaLang);
      int totalSpans = tokens.stream().mapToInt(r -> r.spans().size()).sum();
      int bracePartner = EditorAlgorithms.findMatchingBracket(snippet, snippet.indexOf('{'), javaLang);

      Path bomFile = tempDir.resolve("crlf_bom.java");
      DocumentIO.save(bomFile, snippet, true, DocumentIO.EolStyle.CRLF);
      DocumentIO.LoadedDocument loaded = DocumentIO.load(bomFile);
      FindEngine.ReplaceResult replaced =
          FindEngine.replaceAll(loaded.text(), "42", "99", false, true, true);

      System.out.printf(
          Locale.ROOT,
          "Languages=%d Lines=%d Spans=%d MatchBrace=%d Bom=%s Eol=%s Replaced=%d%n",
          langs.size(),
          tokens.size(),
          totalSpans,
          bracePartner,
          loaded.hasUtf8Bom(),
          loaded.eolStyle(),
          replaced.replacementCount());
    } catch (Exception ex) {
      throw new EditorException("Code editor demo failed: " + ex.getMessage(), ex);
    } finally {
      deleteQuietly(tempDir);
    }
  }

  private static void deleteQuietly(Path dir) {
    if (dir == null) {
      return;
    }
    try (var walk = Files.walk(dir)) {
      List<Path> paths = walk.sorted((left, right) -> right.compareTo(left)).toList();
      for (Path p : paths) {
        Files.deleteIfExists(p);
      }
    } catch (Exception ignored) {
      // Best-effort cleanup of demo dir.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar java-code-editor.jar [options] [file]
          --settings <file>  Custom JSON settings/session persistence path
          --demo             Run headless lexer, BOM/CRLF, bracket, and find/replace showcase
          -h, --help         Show help
        """);
  }
}
