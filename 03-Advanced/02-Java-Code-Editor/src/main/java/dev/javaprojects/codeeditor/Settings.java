package dev.javaprojects.codeeditor;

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

/**
 * JSON editor configuration & session persistence storing active theme, font size, recent files
 * (capped at 10), and previously open tab paths cleanly.
 */
public final class Settings {
  /** Immutable editor session and user preferences model. */
  public record State(
      String themeName,
      int fontSize,
      int activeTabIndex,
      List<String> openTabs,
      List<String> recentFiles) {
    /** Validates bounds and preserves immutable path lists. */
    public State {
      themeName = themeName == null || themeName.isBlank() ? "light" : themeName;
      fontSize = Math.max(9, Math.min(36, fontSize == 0 ? 14 : fontSize));
      openTabs = openTabs == null ? List.of() : List.copyOf(openTabs);
      recentFiles = recentFiles == null ? List.of() : List.copyOf(recentFiles);
    }

    /** Returns updated copy recording {@code path} at top of MRU recent-files list (max 10). */
    public State withRecentFile(Path path) {
      String normalized = path.toAbsolutePath().normalize().toString();
      List<String> next = new ArrayList<>();
      next.add(normalized);
      for (String item : recentFiles) {
        if (!item.equals(normalized) && next.size() < 10) {
          next.add(item);
        }
      }
      return new State(themeName, fontSize, activeTabIndex, openTabs, next);
    }
  }

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  private final Path settingsFile;

  /** Constructs a settings repository backed by {@code settingsFile}. */
  public Settings(Path settingsFile) {
    this.settingsFile =
        Objects.requireNonNull(settingsFile, "settingsFile").toAbsolutePath().normalize();
  }

  /** Loads stored settings or defaults cleanly when missing or corrupt. */
  public synchronized State loadOrDefault() {
    if (!Files.exists(settingsFile)) {
      return new State("light", 14, 0, List.of(), List.of());
    }
    try {
      String raw = Files.readString(settingsFile, StandardCharsets.UTF_8);
      if (raw.isBlank()) {
        return new State("light", 14, 0, List.of(), List.of());
      }
      return MAPPER.readValue(raw, State.class);
    } catch (IOException ex) {
      return new State("light", 14, 0, List.of(), List.of());
    }
  }

  /** Atomically persists editor preferences and open session state to JSON. */
  public synchronized void save(State state) {
    Objects.requireNonNull(state, "state");
    try {
      Path parent = settingsFile.getParent();
      Path dir = parent != null ? parent : Path.of(".").toAbsolutePath().normalize();
      Files.createDirectories(dir);
      String json = MAPPER.writeValueAsString(state);
      Path tmp = Files.createTempFile(dir, "editor-settings-", ".tmp");
      try {
        Files.writeString(tmp, json, StandardCharsets.UTF_8);
        Files.move(tmp, settingsFile, StandardCopyOption.REPLACE_EXISTING);
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException ex) {
      throw new EditorException("Failed writing editor settings: " + settingsFile, ex);
    }
  }
}
