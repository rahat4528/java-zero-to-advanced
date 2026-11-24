package dev.javaprojects.gradecalculator;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Single row in a configurable grade lookup table.
 *
 * @param minPercentage inclusive minimum percentage required for this grade
 * @param letter letter grade label (for example {@code A+})
 * @param gradePoint numeric grade point on the scale
 */
public record GradeRule(BigDecimal minPercentage, String letter, BigDecimal gradePoint) {
  /** Validates non-null values and non-negative thresholds. */
  public GradeRule {
    Objects.requireNonNull(minPercentage, "minPercentage must not be null");
    Objects.requireNonNull(letter, "letter must not be null");
    Objects.requireNonNull(gradePoint, "gradePoint must not be null");
    letter = letter.trim();
    if (letter.isEmpty()) {
      throw new InvalidGradeInputException("Grade letter must not be blank");
    }
    if (minPercentage.compareTo(BigDecimal.ZERO) < 0) {
      throw new InvalidGradeInputException("Minimum percentage must not be negative");
    }
    if (gradePoint.compareTo(BigDecimal.ZERO) < 0) {
      throw new InvalidGradeInputException("Grade point must not be negative");
    }
  }
}
