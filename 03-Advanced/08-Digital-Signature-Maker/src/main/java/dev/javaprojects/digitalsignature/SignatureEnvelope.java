package dev.javaprojects.digitalsignature;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Immutable JSON signature container written and read via Jackson. */
public record SignatureEnvelope(
    String algo,
    String digest,
    String timestamp,
    String keyFingerprint,
    String signature) {

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  /** Validates required fields cleanly. */
  public SignatureEnvelope {
    Objects.requireNonNull(algo, "algo");
    Objects.requireNonNull(digest, "digest");
    Objects.requireNonNull(timestamp, "timestamp");
    Objects.requireNonNull(keyFingerprint, "keyFingerprint");
    Objects.requireNonNull(signature, "signature");
  }

  /** Serializes envelope to formatted UTF-8 JSON file. */
  public void writeToFile(Path target) {
    Objects.requireNonNull(target, "target");
    try {
      if (target.getParent() != null) {
        Files.createDirectories(target.getParent());
      }
      Files.writeString(target, MAPPER.writeValueAsString(this) + "\n", StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new SigToolException(1, "Failed writing signature envelope: " + target, ex);
    }
  }

  /** Reads and parses a {@code .sig.json} envelope file strictly. */
  public static SignatureEnvelope readFromFile(Path source) {
    Objects.requireNonNull(source, "source");
    try {
      String json = Files.readString(source, StandardCharsets.UTF_8);
      return MAPPER.readValue(json, SignatureEnvelope.class);
    } catch (IOException ex) {
      throw new SigToolException(1, "Invalid signature JSON envelope: " + source, ex);
    }
  }
}
