package dev.javaprojects.library;

import java.util.Objects;

/** Immutable registered library member record. */
public record Member(long id, String name) {
  /** Validates member id and non-blank name. */
  public Member {
    if (id <= 0) {
      throw new LibraryException("Member id must be positive");
    }
    Objects.requireNonNull(name, "Member name must not be null");
    name = name.trim();
    if (name.isEmpty()) {
      throw new LibraryException("Member name must not be blank");
    }
  }
}
