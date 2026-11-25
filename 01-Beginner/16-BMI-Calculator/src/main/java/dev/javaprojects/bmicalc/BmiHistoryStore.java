package dev.javaprojects.bmicalc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Persists BMI calculation entries to a CSV history file. */
public final class BmiHistoryStore {
  private static final String HEADER = "timestamp,age,weight_kg,height_cm,bmi,category";
  private final Path csvPath;
  private final Clock clock;

  /** Creates a CSV history store bound to {@code csvPath} and {@code clock}. */
  public BmiHistoryStore(Path csvPath, Clock clock) {
    this.csvPath = Objects.requireNonNull(csvPath, "csvPath must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Appends one calculation result to {@code csvPath}. */
  public void append(BmiCalculator.BmiResult result) throws IOException {
    Objects.requireNonNull(result, "result must not be null");
    Path parent = csvPath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    boolean writeHeader = !Files.exists(csvPath) || Files.size(csvPath) == 0L;
    StringBuilder sb = new StringBuilder();
    if (writeHeader) {
      sb.append(HEADER).append('\n');
    }
    String cat = result.adult() ? result.category() : "Under-18 (adult tables inapplicable)";
    sb.append(
        String.format(
            Locale.ROOT,
            "%s,%d,%.1f,%.1f,%.1f,%s%n",
            clock.instant(),
            result.ageYears(),
            result.weightKg(),
            result.heightCm(),
            result.bmi(),
            cat));
    Files.writeString(
        csvPath,
        sb.toString(),
        StandardCharsets.UTF_8,
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND);
  }

  /** Reads all persisted CSV lines. */
  public List<String> readLines() throws IOException {
    if (!Files.exists(csvPath)) {
      return List.of();
    }
    return Files.readAllLines(csvPath, StandardCharsets.UTF_8);
  }
}
