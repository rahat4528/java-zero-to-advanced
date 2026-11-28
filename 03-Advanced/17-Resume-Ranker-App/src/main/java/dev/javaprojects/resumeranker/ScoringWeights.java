package dev.javaprojects.resumeranker;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Validated ranking formula coefficients from {@code weights.json} (sum must equal {@code 1.0}). */
public record ScoringWeights(
    double skillCoverageWeight,
    double tfidfCosineWeight,
    double experienceWeight,
    double bigramBonusWeight) {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final double SUM_TOLERANCE = 1e-6;

  /** Validates every weight is finite, non-negative, and sums cleanly to 1.0. */
  public ScoringWeights {
    double[] all = {skillCoverageWeight, tfidfCosineWeight, experienceWeight, bigramBonusWeight};
    double sum = 0.0;
    for (double w : all) {
      if (Double.isNaN(w) || Double.isInfinite(w) || w < 0.0) {
        throw new RankerException(2, "Scoring weights must be finite non-negative numbers.");
      }
      sum += w;
    }
    if (Math.abs(sum - 1.0) > SUM_TOLERANCE) {
      throw new RankerException(
          2, "Scoring weights in weights.json must sum to 1.0 (actual sum=" + sum + ").");
    }
  }

  /** Loads weights cleanly from filesystem path. */
  public static ScoringWeights load(Path path) {
    Objects.requireNonNull(path, "path");
    try {
      return MAPPER.readValue(Files.readString(path, StandardCharsets.UTF_8), ScoringWeights.class);
    } catch (IOException ex) {
      throw new RankerException(2, "Invalid weights JSON file: " + path, ex);
    }
  }

  /** Loads bundled default {@code weights.json} resource cleanly. */
  public static ScoringWeights loadBundled() {
    try (InputStream in = ScoringWeights.class.getResourceAsStream("/weights.json")) {
      if (in == null) {
        throw new RankerException(1, "Bundled /weights.json missing.");
      }
      return MAPPER.readValue(in, ScoringWeights.class);
    } catch (IOException ex) {
      throw new RankerException(1, "Failed parsing bundled /weights.json", ex);
    }
  }
}
