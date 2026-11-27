package dev.javaprojects.musicplayer;

import java.nio.file.Path;
import java.util.Objects;

/** Immutable audio track descriptor holding normalized path, display title, duration, and status. */
public record Track(
    Path path, String title, long durationMs, Status status, String statusNote) {
  /** Operational state of a playlist item. */
  public enum Status {
    READY,
    MISSING_OR_CORRUPT
  }

  /** Validates non-null path and title and non-negative duration. */
  public Track {
    Objects.requireNonNull(path, "path");
    path = path.toAbsolutePath().normalize();
    title =
        title == null || title.isBlank()
            ? stripExtension(path.getFileName() == null ? "Track" : path.getFileName().toString())
            : title.trim();
    if (durationMs < 0) {
      durationMs = 0;
    }
    status = status == null ? Status.READY : status;
    statusNote = statusNote == null ? "" : statusNote;
  }

  /** Returns a copy marked corrupt/unreadable with diagnostic message. */
  public Track markedError(String reason) {
    return new Track(path, title, durationMs, Status.MISSING_OR_CORRUPT, reason);
  }

  /** Returns formatted {@code mm:ss} duration string cleanly. */
  public String formattedDuration() {
    long totalSeconds = durationMs / 1000L;
    return String.format("%d:%02d", totalSeconds / 60L, totalSeconds % 60L);
  }

  private static String stripExtension(String filename) {
    int dot = filename.lastIndexOf('.');
    return dot > 0 ? filename.substring(0, dot) : filename;
  }
}
