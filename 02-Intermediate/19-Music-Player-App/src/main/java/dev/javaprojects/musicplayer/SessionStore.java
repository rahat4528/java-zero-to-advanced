package dev.javaprojects.musicplayer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;

/**
 * Persists and restores player session state (playlist file paths, active index, seek position,
 * volume, mute, shuffle, and repeat mode) in UTF-8 JSON.
 */
public final class SessionStore {
  /** Immutable saved session snapshot loaded on startup. */
  public record SessionSnapshot(
      List<String> trackPaths,
      int currentIndex,
      long positionMs,
      double volume,
      boolean muted,
      boolean shuffle,
      PlaybackQueue.RepeatMode repeatMode) {
    /** Ensures immutable list of path strings. */
    public SessionSnapshot {
      trackPaths = trackPaths == null ? List.of() : List.copyOf(trackPaths);
      repeatMode = repeatMode == null ? PlaybackQueue.RepeatMode.OFF : repeatMode;
    }
  }

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  private final Path sessionFile;

  /** Creates a session store persisted at {@code sessionFile}. */
  public SessionStore(Path sessionFile) {
    this.sessionFile =
        Objects.requireNonNull(sessionFile, "sessionFile").toAbsolutePath().normalize();
  }

  /** Atomically writes session snapshot to JSON. */
  public synchronized void save(SessionSnapshot snapshot) {
    Objects.requireNonNull(snapshot, "snapshot");
    try {
      Path parent = sessionFile.getParent();
      Path dir = parent != null ? parent : Path.of(".").toAbsolutePath().normalize();
      Files.createDirectories(dir);
      String json = MAPPER.writeValueAsString(snapshot);
      Path tmp = Files.createTempFile(dir, "session-", ".tmp");
      try {
        Files.writeString(tmp, json, StandardCharsets.UTF_8);
        Files.move(tmp, sessionFile, StandardCopyOption.REPLACE_EXISTING);
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException ex) {
      throw new MusicException("Failed saving session file: " + sessionFile, ex);
    }
  }

  /** Loads session snapshot or returns default empty state when file does not exist or is invalid. */
  public synchronized SessionSnapshot loadOrDefault() {
    if (!Files.exists(sessionFile)) {
      return new SessionSnapshot(
          List.of(), -1, 0L, 0.8, false, false, PlaybackQueue.RepeatMode.OFF);
    }
    try {
      String json = Files.readString(sessionFile, StandardCharsets.UTF_8);
      if (json.isBlank()) {
        return new SessionSnapshot(
            List.of(), -1, 0L, 0.8, false, false, PlaybackQueue.RepeatMode.OFF);
      }
      return MAPPER.readValue(json, SessionSnapshot.class);
    } catch (IOException ex) {
      return new SessionSnapshot(
          List.of(), -1, 0L, 0.8, false, false, PlaybackQueue.RepeatMode.OFF);
    }
  }
}
