package dev.javaprojects.gradecalculator;

import java.math.BigDecimal;
import java.util.Objects;

/** Computed evaluation result for a single subject. */
public record SubjectResult(
    Subject subject, BigDecimal percentage, String letter, BigDecimal gradePoint) {
  /** Ensures all fields are non-null. */
  public SubjectResult {
    Objects.requireNonNull(subject, "subject must not be null");
    Objects.requireNonNull(percentage, "percentage must not be null");
    Objects.requireNonNull(letter, "letter must not be null");
    Objects.requireNonNull(gradePoint, "gradePoint must not be null");
  }
}
