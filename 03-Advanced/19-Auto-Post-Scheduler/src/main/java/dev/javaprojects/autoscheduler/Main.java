package dev.javaprojects.autoscheduler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Stream;

/** CLI entry point ({@code aps}) supporting scheduling, daemon ticks, and {@code --demo}. */
public final class Main {
  private Main() {}

  /** Main CLI entrypoint returning non-zero exit codes on invalid arguments or runtime errors. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (SchedulerException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(ex.exitCode());
    }
  }

  static void run(String[] args) {
    if (args.length == 0) {
      printUsage();
      throw new SchedulerException(2, "Missing command. Use --demo, schedule, or run-once.");
    }
    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      default -> throw new SchedulerException(2, "Unknown option or command: " + args[0]);
    }
  }

  private static void runDemo() {
    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("aps-demo-");
      PostRepository repo = new PostRepository(tmp.resolve("aps.db"));
      Path outDir = tmp.resolve("published");
      PublishChannel fileChan = new PublishChannel.FileChannel("file", outDir);
      Clock clock = Clock.systemUTC();

      Instant now = Instant.now(clock);
      long p1 =
          repo.schedulePost(
              "Release v2.0 Announcement",
              "New Java 21 release notes live!",
              "file",
              "0 9 * * *",
              MissedPolicy.RUN_ONCE_IMMEDIATELY,
              300L,
              now.minusSeconds(10),
              3);

      try (SchedulerEngine engine =
          new SchedulerEngine(
              "demo-worker", repo, Map.of("file", fileChan), clock, Duration.ofMinutes(5))) {
        int ticks = engine.runTick();
        System.out.println(
            "Processed="
                + ticks
                + " PostStatus="
                + repo.getStatus(p1)
                + " HistoryRows="
                + repo.countPublishHistory());
      }
    } catch (IOException ex) {
      throw new SchedulerException(1, "Demo failed", ex);
    } finally {
      deleteTree(tmp);
    }
  }

  private static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                  // Best-effort temp cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar auto-post-scheduler-1.0.0.jar [options]
          --demo        Run SQLite atomic scheduling + FileChannel delivery demo
          -h, --help    Show help text
        """);
  }
}
