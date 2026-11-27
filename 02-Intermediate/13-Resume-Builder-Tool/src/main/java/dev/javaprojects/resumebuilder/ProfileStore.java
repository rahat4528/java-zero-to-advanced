package dev.javaprojects.resumebuilder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Persists and reloads {@link ResumeProfile} documents cleanly as UTF-8 JSON via Jackson. */
public final class ProfileStore {
  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  private ProfileStore() {}

  /** Saves {@code profile} as formatted UTF-8 JSON to {@code jsonPath}. */
  public static void saveJson(ResumeProfile profile, Path jsonPath) {
    Objects.requireNonNull(profile, "profile must not be null");
    Objects.requireNonNull(jsonPath, "jsonPath must not be null");
    try {
      Path parent = jsonPath.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      String json = MAPPER.writeValueAsString(profile);
      Files.writeString(jsonPath, json, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new ResumeException("Failed writing profile JSON to " + jsonPath, ex);
    }
  }

  /** Reads and deserializes a {@link ResumeProfile} from {@code jsonPath}. */
  public static ResumeProfile loadJson(Path jsonPath) {
    Objects.requireNonNull(jsonPath, "jsonPath must not be null");
    if (!Files.isRegularFile(jsonPath)) {
      throw new ResumeException("Profile JSON file does not exist: " + jsonPath);
    }
    try {
      String raw = Files.readString(jsonPath, StandardCharsets.UTF_8);
      if (raw.isBlank()) {
        throw new ResumeException("Profile JSON file is empty: " + jsonPath);
      }
      return MAPPER.readValue(raw, ResumeProfile.class);
    } catch (IOException ex) {
      throw new ResumeException("Invalid or unreadable profile JSON: " + jsonPath, ex);
    }
  }
}
