package dev.javaprojects.studentdb;

import java.util.Objects;

/** Immutable enrollment record linking a student, course, semester, and obtained marks. */
public record Enrollment(
    long id, long studentId, long courseId, String semester, double marks) {
  /** Validates required enrollment fields and mark range {@code 0..100}. */
  public Enrollment {
    Objects.requireNonNull(semester, "semester must not be null");
    if (!Double.isFinite(marks) || marks < 0.0 || marks > 100.0) {
      throw new StudentDbException("Marks must be between 0 and 100");
    }
  }
}
