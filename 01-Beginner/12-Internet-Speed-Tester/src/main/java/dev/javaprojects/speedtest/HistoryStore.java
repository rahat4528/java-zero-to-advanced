package dev.javaprojects.speedtest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Appends speed-test measurements to {@code history.csv}. */
public final class HistoryStore {
  private static final String HEADER =
      "timestamp,mode,min_ms,avg_ms,max_ms,jitter_ms,bytes,seconds,mbps";
  private final Path csvPath;

  /** Creates a store backed by {@code csvPath}. */
  public HistoryStore(Path csvPath) {
    this.csvPath = Objects.requireNonNull(csvPath, "csvPath must not be null");
  }

  /** Appends one speed-test measurement row, writing the CSV header when newly created. */
  public void append(SpeedTestReport report) throws IOException {
    Objects.requireNonNull(report, "report must not be null");
    Path parent = csvPath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    boolean writeHeader = !Files.exists(csvPath) || Files.size(csvPath) == 0L;
    StringBuilder sb = new StringBuilder();
    if (writeHeader) {
      sb.append(HEADER).append('\n');
    }
    sb.append(
        String.format(
            Locale.ROOT,
            "%s,%s,%.2f,%.2f,%.2f,%.2f,%d,%.3f,%.3f%n",
            report.timestamp(),
            report.mode(),
            report.latency().minMs(),
            report.latency().avgMs(),
            report.latency().maxMs(),
            report.latency().jitterMs(),
            report.bytesDownloaded(),
            report.elapsedSeconds(),
            report.mbps()));
    Files.writeString(
        csvPath,
        sb.toString(),
        StandardCharsets.UTF_8,
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND);
  }

  /** Reads all lines currently recorded in {@code csvPath}. */
  public List<String> readLines() throws IOException {
    if (!Files.exists(csvPath)) {
      return List.of();
    }
    return Files.readAllLines(csvPath, StandardCharsets.UTF_8);
  }

  /** Complete result of one speed-test run. */
  public record SpeedTestReport(
      Instant timestamp,
      String mode,
      SpeedCalculator.LatencyStats latency,
      long bytesDownloaded,
      double elapsedSeconds,
      double mbps,
      boolean capped) {}
}
