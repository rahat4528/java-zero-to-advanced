package dev.javaprojects.downloader;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;

/** JSON {@code .part.meta} checkpoint state enabling crash-safe resumable and segmented transfers. */
public record PartMetadata(
    String url,
    String etag,
    String lastModified,
    long totalBytes,
    boolean acceptRanges,
    String expectedSha256,
    List<SegmentState> segments) {

  /** Mutable-replacement descriptor of a single parallel download byte slice. */
  public record SegmentState(
      int index, long startInclusive, long endInclusive, long nextOffset, boolean done) {
    /** Bytes transferred cleanly inside this slice. */
    public long completedBytes() {
      return Math.max(0L, nextOffset - startInclusive);
    }
  }

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  /** Ensures immutable copy of segment state list. */
  public PartMetadata {
    segments = segments == null ? List.of() : List.copyOf(segments);
  }

  /** Total bytes persisted cleanly across all slices. */
  public long totalDownloadedBytes() {
    long sum = 0L;
    for (SegmentState seg : segments) {
      sum += seg.completedBytes();
    }
    return sum;
  }

  /** Atomically persists metadata to {@code metaPath} via sibling temp file swap. */
  public void save(Path metaPath) throws IOException {
    Objects.requireNonNull(metaPath, "metaPath");
    Path abs = metaPath.toAbsolutePath();
    Path parent = abs.getParent();
    if (parent != null) {
      Files.createDirectories(parent);
      Path tmp = Files.createTempFile(parent, ".meta-", ".tmp");
      try {
        Files.writeString(tmp, MAPPER.writeValueAsString(this), StandardCharsets.UTF_8);
        Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING);
      } finally {
        Files.deleteIfExists(tmp);
      }
    }
  }

  /** Loads existing {@code .part.meta} checkpoint strictly from disk. */
  public static PartMetadata load(Path metaPath) throws IOException {
    Objects.requireNonNull(metaPath, "metaPath");
    return MAPPER.readValue(Files.readString(metaPath, StandardCharsets.UTF_8), PartMetadata.class);
  }
}
