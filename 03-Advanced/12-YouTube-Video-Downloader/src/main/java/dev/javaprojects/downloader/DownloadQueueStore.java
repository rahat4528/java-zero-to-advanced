package dev.javaprojects.downloader;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Persists download queue entries cleanly as JSON on disk across restarts. */
public final class DownloadQueueStore {

  /** Lifecycle status of a persisted download job. */
  public enum QueueStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED
  }

  /** Serializable queue entry item. */
  public record QueueItem(
      String id,
      String url,
      String outputDir,
      String filename,
      int segments,
      String expectedSha256,
      QueueStatus status,
      long bytesDownloaded,
      long totalBytes,
      String message) {}

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  private final Path storePath;

  /** Creates a queue store backed by {@code storePath}. */
  public DownloadQueueStore(Path storePath) {
    this.storePath = Objects.requireNonNull(storePath, "storePath");
  }

  /** Loads persisted queue entries cleanly, returning empty list if store does not yet exist. */
  public synchronized List<QueueItem> loadAll() {
    if (!Files.isRegularFile(storePath)) {
      return List.of();
    }
    try {
      String json = Files.readString(storePath, StandardCharsets.UTF_8);
      return List.copyOf(MAPPER.readValue(json, new TypeReference<List<QueueItem>>() {}));
    } catch (IOException ex) {
      throw new DownloadException(1, "Cannot read queue file: " + storePath, ex);
    }
  }

  /** Atomically persists updated queue entries via sibling temp swap. */
  public synchronized void saveAll(List<QueueItem> items) {
    Objects.requireNonNull(items, "items");
    try {
      Path abs = storePath.toAbsolutePath();
      Path parent = abs.getParent();
      if (parent == null) {
        throw new DownloadException(1, "Invalid queue file path: " + storePath);
      }
      Files.createDirectories(parent);
      Path tmp = Files.createTempFile(parent, ".queue-", ".tmp");
      try {
        Files.writeString(tmp, MAPPER.writeValueAsString(items), StandardCharsets.UTF_8);
        Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING);
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException ex) {
      throw new DownloadException(1, "Failed saving download queue", ex);
    }
  }

  /** Appends or replaces an entry matching {@code item.id()} cleanly. */
  public synchronized List<QueueItem> upsert(QueueItem item) {
    Objects.requireNonNull(item, "item");
    List<QueueItem> current = new ArrayList<>(loadAll());
    boolean replaced = false;
    for (int i = 0; i < current.size(); i++) {
      if (current.get(i).id().equals(item.id())) {
        current.set(i, item);
        replaced = true;
        break;
      }
    }
    if (!replaced) {
      current.add(item);
    }
    saveAll(current);
    return List.copyOf(current);
  }
}
