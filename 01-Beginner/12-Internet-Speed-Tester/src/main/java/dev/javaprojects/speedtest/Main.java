package dev.javaprojects.speedtest;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;

/**
 * CLI entry point for measuring latency, jitter, and HTTP download speed (or {@code --mock}).
 */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /**
   * Runs the speed test using {@code config.properties}, appending results to {@code history.csv}.
   */
  public static void main(String[] args) {
    boolean mock = false;
    Path configPath = Path.of("config.properties");
    Path historyPath = Path.of("history.csv");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--mock" -> mock = true;
        case "--config" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing path after --config");
            System.exit(1);
            return;
          }
          configPath = Path.of(args[++i]);
        }
        case "--history" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing path after --history");
            System.exit(1);
            return;
          }
          historyPath = Path.of(args[++i]);
        }
        case "--help", "-h" -> {
          System.out.println(
              "Usage: internet-speed-tester [--mock] [--config path] [--history path]");
          return;
        }
        default -> {
          System.err.println("Unknown argument: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    Config config;
    try {
      config = Config.load(configPath);
    } catch (IOException | IllegalArgumentException ex) {
      System.err.println("Invalid configuration: " + ex.getMessage());
      System.exit(1);
      return;
    }

    final HttpGateway gateway =
        mock ? new FakeHttpGateway() : new JdkHttpGateway(config.requestTimeout());
    String mode = mock ? "MOCK" : "LIVE";
    System.out.println("=== Internet Speed Tester (" + mode + ") ===");
    System.out.println("Ping URL    : " + config.pingUrl());
    System.out.println("Download URL: " + config.downloadUrl());

    try {
      SpeedTestRunner runner =
          new SpeedTestRunner(config, gateway, new HistoryStore(historyPath), Clock.systemUTC());
      HistoryStore.SpeedTestReport report =
          runner.run(
              mode,
              (bytes, nanos) ->
                  System.out.printf(
                      Locale.ROOT,
                      "\rDownloaded %d bytes (%.2f s)...",
                      bytes,
                      nanos / 1_000_000_000.0));
      System.out.println();
      System.out.printf(
          Locale.ROOT,
          "Latency (ms): min=%.2f, avg=%.2f, max=%.2f, jitter=%.2f%n",
          report.latency().minMs(),
          report.latency().avgMs(),
          report.latency().maxMs(),
          report.latency().jitterMs());
      System.out.printf(
          Locale.ROOT,
          "Download    : %d bytes in %.3f s -> %.3f Mbps%s%n",
          report.bytesDownloaded(),
          report.elapsedSeconds(),
          report.mbps(),
          report.capped() ? " (time-capped)" : "");
      System.out.println("Appended result to: " + historyPath.toAbsolutePath().normalize());
    } catch (SpeedTestException ex) {
      LOGGER.log(System.Logger.Level.WARNING, "Speed test failed", ex);
      System.err.println("Speed test failed: " + ex.getMessage());
      System.exit(1);
    }
  }
}
