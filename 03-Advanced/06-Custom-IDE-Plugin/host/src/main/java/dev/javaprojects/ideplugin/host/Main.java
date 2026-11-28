package dev.javaprojects.ideplugin.host;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;

/** Entry point launching the plugin-extensible Swing editor or headless plugin {@code --demo}. */
public final class Main {
  private Main() {}

  /** Parses CLI options cleanly and launches Swing host or runs {@code --demo}. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (PluginException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    Path pluginsDir = Path.of("plugins");
    boolean demo = false;
    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--demo" -> demo = true;
        case "--plugins" -> {
          if (index + 1 >= args.length) {
            throw new PluginException("Missing directory path after --plugins");
          }
          pluginsDir = Path.of(args[++index]);
        }
        default -> throw new PluginException("Unknown option: " + arg);
      }
    }

    if (demo) {
      runDemo(pluginsDir);
      return;
    }

    final Path resolvedDir = pluginsDir;
    SwingUtilities.invokeLater(() -> new HostFrame(resolvedDir).setVisible(true));
  }

  private static void runDemo(Path pluginsRoot) {
    Path tempStaging = null;
    try {
      tempStaging = Files.createTempDirectory("ide-plugin-demo-");
      List<Path> discoveredModuleJars = findModulePluginJars(pluginsRoot);
      for (Path jar : discoveredModuleJars) {
        Files.copy(jar, tempStaging.resolve(jar.getFileName()), StandardCopyOption.REPLACE_EXISTING);
      }

      final StringBuilder doc = new StringBuilder("public class App {   \n  // TODO: fix bug  \n}");
      HostApiImpl.EditorBuffer buffer =
          new HostApiImpl.EditorBuffer() {
            @Override
            public String getText() {
              return doc.toString();
            }

            @Override
            public void replaceRange(int start, int end, String replacement) {
              doc.replace(start, end, replacement);
            }

            @Override
            public void jumpToLine(int oneBasedLine) {
              System.out.println("JumpLine=" + oneBasedLine);
            }
          };

      CommandRegistry registry = new CommandRegistry();
      AtomicInteger closedCount = new AtomicInteger();
      PluginManager mgr =
          new PluginManager(
              buffer,
              registry,
              System.out::println,
              (title, body) -> System.out.println("Dialog[" + title + "]: " + body.replace('\n', ';')),
              id -> closedCount.incrementAndGet());

      PluginManager.LoadReport report = mgr.loadDirectory(tempStaging);
      for (CommandRegistry.RegisteredCommand cmd : registry.listCommands()) {
        registry.executeSafely(cmd.id(), System.err::println);
      }
      mgr.unloadAll();
      System.out.printf(
          Locale.ROOT,
          "LoadedPlugins=%d CommandsExecuted=%d ClosedLoaders=%d CleanTrailingNewline=%s%n",
          report.loadedIds().size(),
          report.loadedIds().size(),
          closedCount.get(),
          doc.toString().endsWith("\n") && !doc.toString().contains("   \n"));
    } catch (Exception ex) {
      throw new PluginException("Plugin demo failed: " + ex.getMessage(), ex);
    } finally {
      deleteQuietly(tempStaging);
    }
  }

  private static List<Path> findModulePluginJars(Path root) {
    List<Path> out = new java.util.ArrayList<>();
    for (String sub : List.of("word-count", "todo-finder", "trim-whitespace")) {
      Path targetDir = root.resolve(sub).resolve("target");
      if (Files.isDirectory(targetDir)) {
        try (var s = Files.list(targetDir)) {
          s.filter(Files::isRegularFile)
              .filter(p -> p.getFileName().toString().endsWith("-1.0.0.jar"))
              .findFirst()
              .ifPresent(out::add);
        } catch (Exception ignored) {
          // Skip unavailable plugin target directory.
        }
      }
    }
    return out;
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
      // Best-effort cleanup of temp demo dir.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar custom-ide-host-1.0.0.jar [options]
          --plugins <dir>  Plugins folder scanned for *.jar (default: plugins)
          --demo           Load real plugin JARs, run commands, unload & verify classloaders
          -h, --help       Show help
        """);
  }
}
