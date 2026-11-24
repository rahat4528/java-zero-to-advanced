package dev.javaprojects.gradecalculator;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Aggregated report data for a student's evaluated subjects. */
public record ReportSummary(
    String studentName,
    List<SubjectResult> subjectResults,
    BigDecimal totalMarks,
    BigDecimal totalMaxMarks,
    BigDecimal overallPercentage,
    BigDecimal weightedGpa,
    String overallResult) {
  /** Defensive copy and validation of summary fields. */
  public ReportSummary {
    Objects.requireNonNull(studentName, "studentName must not be null");
    Objects.requireNonNull(subjectResults, "subjectResults must not be null");
    Objects.requireNonNull(totalMarks, "totalMarks must not be null");
    Objects.requireNonNull(totalMaxMarks, "totalMaxMarks must not be null");
    Objects.requireNonNull(overallPercentage, "overallPercentage must not be null");
    Objects.requireNonNull(weightedGpa, "weightedGpa must not be null");
    Objects.requireNonNull(overallResult, "overallResult must not be null");
    subjectResults = List.copyOf(subjectResults);
  }
}
