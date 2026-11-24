package dev.javaprojects.gradecalculator;

import java.util.Objects;

/**
 * Represents a single evaluated subject with marks obtained, maximum marks, and credit weight.
 */
public record Subject(String name, double marksObtained, double maxMarks, double credit) {
  /** Validates subject invariants on construction. */
  public Subject {
    Objects.requireNonNull(name, "Subject name must not be null");
    name = name.trim();
    if (name.isEmpty()) {
      throw new InvalidGradeInputException("Subject name must not be blank");
    }
    if (!Double.isFinite(maxMarks) || maxMarks <= 0.0) {
      throw new InvalidGradeInputException("Maximum marks must be greater than zero");
    }
    if (!Double.isFinite(marksObtained) || marksObtained < 0.0 || marksObtained > maxMarks) {
      throw new InvalidGradeInputException(
          "Marks obtained must be between 0 and maximum marks (" + maxMarks + ")");
    }
    if (!Double.isFinite(credit) || credit <= 0.0) {
      throw new InvalidGradeInputException("Subject credit must be greater than zero");
    }
  }
}
