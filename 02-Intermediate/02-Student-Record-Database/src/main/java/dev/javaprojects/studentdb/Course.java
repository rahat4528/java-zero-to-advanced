package dev.javaprojects.studentdb;

import java.util.Objects;

/** Immutable course entity persisted in {@code courses}. */
public record Course(long id, String code, String title, double credits) {
  /** Validates required course fields. */
  public Course {
    Objects.requireNonNull(code, "code must not be null");
    Objects.requireNonNull(title, "title must not be null");
    if (!Double.isFinite(credits) || credits <= 0.0) {
      throw new StudentDbException("Course credits must be positive");
    }
  }
}
