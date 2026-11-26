package dev.javaprojects.notessaver;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Immutable persisted note record including pin state, normalized tags, and soft-trash state. */
public record Note(
    long id,
    String title,
    String body,
    List<String> tags,
    boolean pinned,
    boolean trashed,
    Instant createdAtUtc,
    Instant updatedAtUtc) {
  /** Validates required invariants and copies tags defensively. */
  public Note {
    if (title == null || title.isBlank()) {
      throw new NotesException("Note title must not be blank");
    }
    body = body == null ? "" : body;
    tags = tags == null ? List.of() : List.copyOf(tags);
    Objects.requireNonNull(createdAtUtc, "createdAtUtc must not be null");
    Objects.requireNonNull(updatedAtUtc, "updatedAtUtc must not be null");
    title = title.trim();
  }
}
