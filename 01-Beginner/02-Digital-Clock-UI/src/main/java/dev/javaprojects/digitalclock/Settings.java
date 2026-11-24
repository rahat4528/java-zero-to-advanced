package dev.javaprojects.digitalclock;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Properties;

/** Persists digital clock preferences to a UTF-8 properties file at an injectable path. */
public final class Settings {
  private static final System.Logger LOGGER = System.getLogger(Settings.class.getName());
  private static final String KEY_24H = "clock.use24Hour";
  private static final String KEY_ZONE = "clock.zoneKey";
  private static final String KEY_DARK = "clock.darkTheme";
  private static final String KEY_TOP = "clock.alwaysOnTop";

  private final Path filePath;

  /** Creates a settings store backed by {@code filePath}. */
  public Settings(Path filePath) {
    this.filePath = Objects.requireNonNull(filePath, "filePath must not be null");
  }

  /** Returns the configured settings file path. */
  public Path filePath() {
    return filePath;
  }

  /** Loads saved options, falling back to defaults if missing or invalid. */
  public ClockOptions load() {
    if (!Files.exists(filePath)) {
      return ClockOptions.defaults();
    }
    Properties props = new Properties();
    try (Reader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
      props.load(reader);
    } catch (IOException | IllegalArgumentException ex) {
      LOGGER.log(System.Logger.Level.WARNING, "Failed to read settings, using defaults", ex);
      return ClockOptions.defaults();
    }
    boolean use24h = Boolean.parseBoolean(props.getProperty(KEY_24H, "true"));
    String zoneKey = props.getProperty(KEY_ZONE, "Local");
    try {
      ClockFormatter.resolveZone(zoneKey, ZoneId.systemDefault());
    } catch (RuntimeException ex) {
      zoneKey = "Local";
    }
    boolean dark = Boolean.parseBoolean(props.getProperty(KEY_DARK, "false"));
    boolean onTop = Boolean.parseBoolean(props.getProperty(KEY_TOP, "false"));
    return new ClockOptions(use24h, zoneKey, dark, onTop);
  }

  /** Persists options to disk in UTF-8 format. */
  public void save(ClockOptions options) throws IOException {
    Objects.requireNonNull(options, "options must not be null");
    Path parent = filePath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    Properties props = new Properties();
    props.setProperty(KEY_24H, Boolean.toString(options.use24Hour()));
    props.setProperty(KEY_ZONE, options.zoneKey());
    props.setProperty(KEY_DARK, Boolean.toString(options.darkTheme()));
    props.setProperty(KEY_TOP, Boolean.toString(options.alwaysOnTop()));
    try (Writer writer = Files.newBufferedWriter(filePath, StandardCharsets.UTF_8)) {
      props.store(writer, "Digital Clock UI Settings");
    }
  }
}
