package dev.javaprojects.alarmapp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * JSON file store persisting alarm schedules and last active UTC timestamp atomically for startup
 * missed-alarm detection cleanly.
 */
public final class AlarmStore {
  /** Persisted snapshot loaded at startup. */
  public record LoadedState(Instant lastActiveAt, List<AlarmRule> alarms) {}

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  private final Path storagePath;

  /** Constructs a JSON alarm store backed by {@code storagePath}. */
  public AlarmStore(Path storagePath) {
    this.storagePath =
        Objects.requireNonNull(storagePath, "storagePath").toAbsolutePath().normalize();
  }

  /** Reads stored alarms and last-active timestamp (empty snapshot when file absent). */
  public synchronized LoadedState load() {
    if (!Files.exists(storagePath)) {
      return new LoadedState(null, List.of());
    }
    try {
      String raw = Files.readString(storagePath, StandardCharsets.UTF_8);
      if (raw.isBlank()) {
        return new LoadedState(null, List.of());
      }
      JsonNode root = MAPPER.readTree(raw);
      if (root == null || !root.isObject()) {
        throw new AlarmException("Invalid alarms JSON structure: " + storagePath);
      }
      String lastText = root.path("lastActiveAt").asText("");
      Instant lastActive = lastText.isBlank() ? null : Instant.parse(lastText);
      final List<AlarmRule> rules = new ArrayList<>();
      JsonNode arr = root.get("alarms");
      if (arr != null && arr.isArray()) {
        for (JsonNode item : arr) {
          String id = item.path("id").asText();
          String label = item.path("label").asText();
          LocalTime time = LocalTime.parse(item.path("time").asText());
          boolean enabled = item.path("enabled").asBoolean(true);
          int snoozeCount = item.path("snoozeCount").asInt(0);
          String snoozeText = item.path("snoozedUntil").asText("");
          Instant snoozedUntil = snoozeText.isBlank() ? null : Instant.parse(snoozeText);
          Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
          JsonNode daysNode = item.get("repeatDays");
          if (daysNode != null && daysNode.isArray()) {
            for (JsonNode day : daysNode) {
              days.add(DayOfWeek.valueOf(day.asText()));
            }
          }
          rules.add(
              new AlarmRule(id, label, time, days, enabled, snoozeCount, snoozedUntil));
        }
      }
      return new LoadedState(lastActive, List.copyOf(rules));
    } catch (Exception ex) {
      if (ex instanceof AlarmException ae) {
        throw ae;
      }
      throw new AlarmException("Failed loading alarms file: " + storagePath, ex);
    }
  }

  /** Atomically writes the current alarm rules and heartbeat instant in UTF-8 JSON. */
  public synchronized void save(Instant lastActiveAt, List<AlarmRule> alarms) {
    Objects.requireNonNull(alarms, "alarms");
    try {
      Path parent = storagePath.getParent();
      Path dir = parent != null ? parent : Path.of(".").toAbsolutePath().normalize();
      Files.createDirectories(dir);

      ObjectNode root = MAPPER.createObjectNode();
      if (lastActiveAt != null) {
        root.put("lastActiveAt", lastActiveAt.toString());
      } else {
        root.putNull("lastActiveAt");
      }
      ArrayNode arr = root.putArray("alarms");
      for (AlarmRule rule : alarms) {
        ObjectNode node = arr.addObject();
        node.put("id", rule.id());
        node.put("label", rule.label());
        node.put("time", rule.time().toString());
        node.put("enabled", rule.enabled());
        node.put("snoozeCount", rule.snoozeCount());
        if (rule.snoozedUntil() != null) {
          node.put("snoozedUntil", rule.snoozedUntil().toString());
        } else {
          node.putNull("snoozedUntil");
        }
        ArrayNode days = node.putArray("repeatDays");
        for (DayOfWeek day : rule.repeatDays()) {
          days.add(day.name());
        }
      }
      String json = MAPPER.writeValueAsString(root);
      Path tmp = Files.createTempFile(dir, "alarms-", ".tmp");
      try {
        Files.writeString(tmp, json, StandardCharsets.UTF_8);
        Files.move(tmp, storagePath, StandardCopyOption.REPLACE_EXISTING);
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException ex) {
      throw new AlarmException("Failed writing alarms file: " + storagePath, ex);
    }
  }
}
