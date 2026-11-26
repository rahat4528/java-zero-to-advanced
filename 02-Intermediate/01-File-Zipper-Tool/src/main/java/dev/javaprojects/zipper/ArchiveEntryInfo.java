package dev.javaprojects.zipper;

import java.time.Instant;
import java.util.Objects;

/** Metadata snapshot for a single entry inside a ZIP archive. */
public record ArchiveEntryInfo(
    String name,
    boolean directory,
    long size,
    long compressedSize,
    Instant lastModified,
    long crc) {
  /** Validates required metadata fields. */
  public ArchiveEntryInfo {
    Objects.requireNonNull(name, "name must not be null");
  }
}
