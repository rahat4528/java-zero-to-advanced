package dev.javaprojects.voicecommand;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persists assistant voice/text notes as UTF-8 JSON with atomic temp-file writes and injected
 * {@link Clock} timestamps.
 */
public final class NoteStore {
  /** Immutable note entry stored on disk. */
  public record NoteEntry(long id, String createdAt, String text) {}

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  private final Path storageFile;
  private final Clock clock;

  /** Creates a note store backed by {@code storageFile} using {@code clock} for timestamps. */
  public NoteStore(Path storageFile, Clock clock) {
    this.storageFile = Objects.requireNonNull(storageFile, "storageFile").toAbsolutePath()
        .normalize();
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /** Appends a trimmed non-blank note and writes the updated list atomically to disk. */
  public synchronized NoteEntry addNote(String text) {
    if (text == null || text.isBlank()) {
      throw new VoiceException("Note text must not be blank");
    }
    List<NoteEntry> existing = new ArrayList<>(loadAll());
    long nextId = existing.isEmpty() ? 1L : existing.get(existing.size() - 1).id() + 1L;
    NoteEntry entry = new NoteEntry(nextId, Instant.now(clock).toString(), text.trim());
    existing.add(entry);
    writeAll(existing);
    return entry;
  }

  /** Reads all saved notes from disk (empty list when the notes file does not exist yet). */
  public synchronized List<NoteEntry> listNotes() {
    return List.copyOf(loadAll());
  }

  /** Returns the backing JSON file path used by {@code open notes}. */
  public Path storageFile() {
    return storageFile;
  }

  private List<NoteEntry> loadAll() {
    if (!Files.exists(storageFile)) {
      return List.of();
    }
    try {
      String raw = Files.readString(storageFile, StandardCharsets.UTF_8);
      if (raw.isBlank()) {
        return List.of();
      }
      List<NoteEntry> parsed = MAPPER.readValue(raw, new TypeReference<>() {});
      return parsed == null ? List.of() : List.copyOf(parsed);
    } catch (IOException ex) {
      throw new VoiceException("Failed reading notes file: " + storageFile, ex);
    }
  }

  private void writeAll(List<NoteEntry> entries) {
    try {
      Path parent = storageFile.getParent();
      Path dir = parent != null ? parent : Path.of(".").toAbsolutePath().normalize();
      Files.createDirectories(dir);
      String json = MAPPER.writeValueAsString(entries);
      Path tmp = Files.createTempFile(dir, "notes-", ".tmp");
      try {
        Files.writeString(tmp, json, StandardCharsets.UTF_8);
        Files.move(tmp, storageFile, StandardCopyOption.REPLACE_EXISTING);
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException ex) {
      throw new VoiceException("Failed writing notes file: " + storageFile, ex);
    }
  }
}
