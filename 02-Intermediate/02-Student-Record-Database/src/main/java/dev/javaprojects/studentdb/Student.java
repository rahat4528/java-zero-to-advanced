package dev.javaprojects.studentdb;

import java.util.Objects;

/** Immutable student entity persisted in {@code students}. */
public record Student(
    long id, String roll, String name, String email, String dept, int enrolledYear) {
  /** Validates required student fields. */
  public Student {
    Objects.requireNonNull(roll, "roll must not be null");
    Objects.requireNonNull(name, "name must not be null");
    Objects.requireNonNull(email, "email must not be null");
    Objects.requireNonNull(dept, "dept must not be null");
  }
}
