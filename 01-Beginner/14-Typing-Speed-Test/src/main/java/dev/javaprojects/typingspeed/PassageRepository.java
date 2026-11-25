package dev.javaprojects.typingspeed;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;

/**
 * Loads and filters typing passages from {@code passages.txt} or the bundled classpath resource.
 */
public final class PassageRepository {
  private final List<Passage> passages;

  /** Creates a repository wrapping an immutable list of passages. */
  public PassageRepository(List<Passage> passages) {
    Objects.requireNonNull(passages, "passages must not be null");
    if (passages.isEmpty()) {
      throw new TypingTestException("At least one passage is required");
    }
    this.passages = List.copyOf(passages);
  }

  /**
   * Loads passages strictly from {@code filePath}, throwing {@link TypingTestException} if missing.
   */
  public static PassageRepository loadFromFile(Path filePath) throws IOException {
    Objects.requireNonNull(filePath, "filePath must not be null");
    if (!Files.exists(filePath)) {
      throw new TypingTestException("Passages file not found: " + filePath);
    }
    String raw = Files.readString(filePath, StandardCharsets.UTF_8);
    return new PassageRepository(parse(raw));
  }

  /**
   * Loads from {@code optionalFile} if it exists, otherwise loads bundled {@code /passages.txt}.
   */
  public static PassageRepository loadDefaultOrFile(Path optionalFile) throws IOException {
    if (optionalFile != null && Files.exists(optionalFile)) {
      return loadFromFile(optionalFile);
    }
    try (InputStream in = PassageRepository.class.getResourceAsStream("/passages.txt")) {
      if (in == null) {
        throw new TypingTestException("Bundled /passages.txt resource not found");
      }
      return new PassageRepository(parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
    }
  }

  /** Parses {@code DIFFICULTY|text} passage lines while skipping {@code #} comments. */
  public static List<Passage> parse(String content) {
    Objects.requireNonNull(content, "content must not be null");
    String[] lines = content.split("\\R", -1);
    List<Passage> parsed = new ArrayList<>();
    for (int i = 0; i < lines.length; i++) {
      String trimmed = lines[i].trim();
      if (trimmed.isEmpty() || trimmed.startsWith("#")) {
        continue;
      }
      String[] parts = trimmed.split("\\|", 2);
      if (parts.length != 2) {
        throw new TypingTestException("Malformed passage at line " + (i + 1));
      }
      try {
        Difficulty diff = Difficulty.valueOf(parts[0].trim().toUpperCase(Locale.ROOT));
        parsed.add(new Passage(diff, parts[1]));
      } catch (IllegalArgumentException ex) {
        throw new TypingTestException("Invalid difficulty at line " + (i + 1) + ": " + parts[0]);
      }
    }
    if (parsed.isEmpty()) {
      throw new TypingTestException("Passages file contains zero valid entries");
    }
    return List.copyOf(parsed);
  }

  /** Returns all loaded passages. */
  public List<Passage> all() {
    return passages;
  }

  /** Returns all passages matching {@code difficulty}. */
  public List<Passage> byDifficulty(Difficulty difficulty) {
    Objects.requireNonNull(difficulty, "difficulty must not be null");
    List<Passage> filtered = new ArrayList<>();
    for (Passage p : passages) {
      if (p.difficulty() == difficulty) {
        filtered.add(p);
      }
    }
    return List.copyOf(filtered);
  }

  /** Selects a random passage from {@code difficulty}. */
  public Passage pickRandom(Difficulty difficulty, Random random) {
    Objects.requireNonNull(random, "random must not be null");
    List<Passage> pool = byDifficulty(difficulty);
    if (pool.isEmpty()) {
      throw new TypingTestException("No passages found for difficulty: " + difficulty);
    }
    return pool.get(random.nextInt(pool.size()));
  }
}
