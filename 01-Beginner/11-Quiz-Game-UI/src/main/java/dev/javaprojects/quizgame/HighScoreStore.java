package dev.javaprojects.quizgame;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Persists and orders the top-10 quiz high scores at an injectable file path. */
public final class HighScoreStore {
  /** Maximum retained leaderboard rows. */
  public static final int MAX_ENTRIES = 10;

  private final Path storePath;

  /** Creates a high-score store backed by {@code storePath}. */
  public HighScoreStore(Path storePath) {
    this.storePath = Objects.requireNonNull(storePath, "storePath must not be null");
  }

  /** Loads the sorted top-10 high scores from disk, or empty list if none exist yet. */
  public List<HighScoreEntry> loadTopTen() throws IOException {
    if (!Files.exists(storePath)) {
      return List.of();
    }
    List<String> lines = Files.readAllLines(storePath, StandardCharsets.UTF_8);
    List<HighScoreEntry> entries = new ArrayList<>();
    for (String line : lines) {
      String trimmed = line.trim();
      if (trimmed.isEmpty() || trimmed.startsWith("#")) {
        continue;
      }
      String[] parts = trimmed.split("\\|", -1);
      if (parts.length != 6) {
        continue;
      }
      try {
        entries.add(
            new HighScoreEntry(
                parts[0],
                parts[1],
                Integer.parseInt(parts[2]),
                Integer.parseInt(parts[3]),
                Double.parseDouble(parts[4]),
                Instant.parse(parts[5])));
      } catch (RuntimeException ignored) {
        // Ignore corrupt leaderboard row safely
      }
    }
    return sortAndTruncate(entries);
  }

  /** Records a new score, trims to top 10, persists to disk, and returns the updated board. */
  public List<HighScoreEntry> recordScore(HighScoreEntry entry) throws IOException {
    Objects.requireNonNull(entry, "entry must not be null");
    List<HighScoreEntry> merged = new ArrayList<>(loadTopTen());
    merged.add(entry);
    List<HighScoreEntry> topTen = sortAndTruncate(merged);

    Path parent = storePath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<String> lines = new ArrayList<>(topTen.size());
    for (HighScoreEntry item : topTen) {
      lines.add(
          sanitizePipe(item.playerName())
              + "|"
              + sanitizePipe(item.category())
              + "|"
              + item.score()
              + "|"
              + item.total()
              + "|"
              + item.percentage()
              + "|"
              + item.timestamp());
    }
    Files.write(storePath, lines, StandardCharsets.UTF_8);
    return topTen;
  }

  private static List<HighScoreEntry> sortAndTruncate(List<HighScoreEntry> entries) {
    List<HighScoreEntry> sorted = new ArrayList<>(entries);
    sorted.sort(
        Comparator.comparingDouble(HighScoreEntry::percentage)
            .reversed()
            .thenComparing(Comparator.comparingInt(HighScoreEntry::score).reversed())
            .thenComparing(HighScoreEntry::timestamp));
    if (sorted.size() > MAX_ENTRIES) {
      return List.copyOf(sorted.subList(0, MAX_ENTRIES));
    }
    return List.copyOf(sorted);
  }

  private static String sanitizePipe(String text) {
    return text.replace("|", "/").replace("\r", " ").replace("\n", " ").trim();
  }

  /** Single leaderboard score record. */
  public record HighScoreEntry(
      String playerName,
      String category,
      int score,
      int total,
      double percentage,
      Instant timestamp) {
    /** Validates high-score fields. */
    public HighScoreEntry {
      Objects.requireNonNull(playerName, "playerName must not be null");
      Objects.requireNonNull(category, "category must not be null");
      Objects.requireNonNull(timestamp, "timestamp must not be null");
      playerName = playerName.trim().isEmpty() ? "Player" : playerName.trim();
      category = category.trim().isEmpty() ? "All" : category.trim();
    }
  }
}
