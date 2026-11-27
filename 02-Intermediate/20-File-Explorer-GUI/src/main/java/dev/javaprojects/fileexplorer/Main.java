package dev.javaprojects.fileexplorer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;

/** Swing GUI and headless verification entry point for File Explorer GUI. */
public final class Main {
  private Main() {}

  /** Launches the Swing file explorer or runs deterministic {@code --demo} file operations. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (ExplorerException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    Path startDir = Path.of(System.getProperty("user.home"));
    boolean demo = false;
    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--demo" -> demo = true;
        case "--dir" -> {
          if (index + 1 >= args.length) {
            throw new ExplorerException("Missing path after --dir");
          }
          startDir = Path.of(args[++index]);
        }
        default -> throw new ExplorerException("Unknown option: " + arg);
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    final Path initial = startDir;
    if (!Files.isDirectory(initial)) {
      throw new ExplorerException("Initial directory does not exist: " + initial);
    }
    SwingUtilities.invokeLater(() -> new ExplorerFrame(initial).setVisible(true));
  }

  private static void runDemo() {
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("explorer-demo-");
      Path src = FileOps.createDirectory(tempDir, "source");
      Path dst = FileOps.createDirectory(tempDir, "dest");
      Path doc = FileOps.createFile(src, "report.txt");
      Files.writeString(doc, "sample payload", StandardCharsets.UTF_8);
      Files.writeString(dst.resolve("report.txt"), "existing", StandardCharsets.UTF_8);

      long copied =
          FileOps.copyInto(
              doc, dst, (s, t) -> FileOps.CollisionAction.KEEP_BOTH, new AtomicBoolean(false), null);
      FileOps.PropertiesSummary props =
          FileOps.computeProperties(dst, new AtomicBoolean(false));
      List<FileOps.FileEntry> hits =
          FileOps.searchSubtree(tempDir, "report", false, new AtomicBoolean(false));
      System.out.printf(
          Locale.ROOT,
          "Demo Copied=%d DestFiles=%d DestBytes=%d SearchHits=%d%n",
          copied,
          props.fileCount(),
          props.totalBytes(),
          hits.size());
    } catch (Exception ex) {
      throw new ExplorerException("Explorer demo failed: " + ex.getMessage(), ex);
    } finally {
      deleteQuietly(tempDir);
    }
  }

  private static void deleteQuietly(Path dir) {
    if (dir != null && Files.exists(dir)) {
      FileOps.deleteRecursive(dir);
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar file-explorer-gui-1.0.0.jar [options]
          --dir <path>  Initial folder shown at startup (default user home)
          --demo        Run deterministic copy/collision/search/properties showcase
          -h, --help    Show help
        """);
  }
}
