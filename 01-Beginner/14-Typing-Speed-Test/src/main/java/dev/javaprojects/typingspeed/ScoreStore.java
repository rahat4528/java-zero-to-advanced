package dev.javaprojects.typingspeed;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Persists typing test runs to {@code scores.csv} and queries the personal best score. */
public final class ScoreStore {
  private static final String HEADER = "timestamp,difficulty,wpm,accuracy_pct,seconds";
  private final Path csvPath;

  /** Creates a score store backed by {@code csvPath}. */
  public ScoreStore(Path csvPath) {
    this.csvPath = Objects.requireNonNull(csvPath, "csvPath must not be null");
  }

  /** Appends a completed run to {@code scores.csv}. */
  public void append(ScoreEntry entry) throws IOException {
    Objects.requireNonNull(entry, "entry must not be null");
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
            "%s,%s,%.2f,%.2f,%.2f%n",
            entry.timestamp(),
            entry.difficulty().name(),
            entry.wpm(),
            entry.accuracyPercent(),
            entry.elapsedSeconds()));
    Files.writeString(
        csvPath,
        sb.toString(),
        StandardCharsets.UTF_8,
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND);
  }

  /** Loads all recorded score entries from {@code scores.csv}. */
  public List<ScoreEntry> loadAll() throws IOException {
    if (!Files.exists(csvPath)) {
      return List.of();
    }
    List<String> lines = Files.readAllLines(csvPath, StandardCharsets.UTF_8);
    List<ScoreEntry> entries = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      String trimmed = lines.get(i).trim();
      if (trimmed.isEmpty() || (i == 0 && trimmed.equalsIgnoreCase(HEADER))) {
        continue;
      }
      String[] parts = trimmed.split(",", -1);
      if (parts.length != 5) {
        continue;
      }
      try {
        entries.add(
            new ScoreEntry(
                Instant.parse(parts[0]),
                Difficulty.valueOf(parts[1]),
                Double.parseDouble(parts[2]),
                Double.parseDouble(parts[3]),
                Double.parseDouble(parts[4])));
      } catch (RuntimeException ignored) {
        // Ignore corrupt history line safely
      }
    }
    return List.copyOf(entries);
  }

  /** Returns the highest-WPM score recorded so far, breaking ties by accuracy. */
  public Optional<ScoreEntry> bestScore() throws IOException {
    return loadAll().stream()
        .max(
            Comparator.comparingDouble(ScoreEntry::wpm)
                .thenComparingDouble(ScoreEntry::accuracyPercent));
  }

  /** One recorded typing score entry. */
  public record ScoreEntry(
      Instant timestamp,
      Difficulty difficulty,
      double wpm,
      double accuracyPercent,
      double elapsedSeconds) {}
}
