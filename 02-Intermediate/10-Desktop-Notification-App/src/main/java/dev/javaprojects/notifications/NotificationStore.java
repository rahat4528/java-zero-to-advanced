package dev.javaprojects.notifications;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Jackson JSON persistence store for notification rules, global pause flag, and quiet hours (DND)
 * configuration with safe corrupt-file recovery.
 */
public final class NotificationStore {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** Complete persisted notification workspace state. */
  public record NotificationState(
      boolean globalPaused, DndWindow dndWindow, List<NotificationRule> rules) {
    /** Copies rules defensively. */
    public NotificationState {
      Objects.requireNonNull(dndWindow, "dndWindow must not be null");
      rules = rules == null ? List.of() : List.copyOf(rules);
    }

    /** Returns an empty unpaused default state. */
    public static NotificationState empty() {
      return new NotificationState(false, DndWindow.DISABLED, List.of());
    }
  }

  private record StateDto(
      boolean globalPaused, DndDto dndWindow, List<RuleDto> rules) {}

  private record DndDto(boolean enabled, String startTime, String endTime) {}

  private record RuleDto(
      String id,
      String title,
      String message,
      String scheduleType,
      String nextFireUtc,
      int intervalMinutes,
      String dailyTime,
      List<String> weekdays,
      String zoneId,
      boolean enabled,
      boolean paused) {}

  private final Path storePath;

  /** Creates a store targeting JSON file {@code storePath}. */
  public NotificationStore(Path storePath) {
    this.storePath = Objects.requireNonNull(storePath, "storePath must not be null");
  }

  /** Saves state strictly as formatted UTF-8 JSON. */
  public void save(NotificationState state) {
    Objects.requireNonNull(state, "state must not be null");
    List<RuleDto> dtos = new ArrayList<>(state.rules().size());
    for (NotificationRule r : state.rules()) {
      dtos.add(
          new RuleDto(
              r.id(),
              r.title(),
              r.message(),
              r.scheduleType().name(),
              r.nextFireUtc() == null ? null : r.nextFireUtc().toString(),
              r.intervalMinutes(),
              r.dailyTime() == null ? null : r.dailyTime().toString(),
              r.weekdays().stream().map(DayOfWeek::name).sorted().toList(),
              r.zoneId(),
              r.enabled(),
              r.paused()));
    }
    DndWindow dnd = state.dndWindow();
    StateDto root =
        new StateDto(
            state.globalPaused(),
            new DndDto(dnd.enabled(), dnd.start().toString(), dnd.end().toString()),
            dtos);
    try {
      Path parent = storePath.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      String json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root);
      Files.writeString(storePath, json, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new NotificationException("Failed saving notifications JSON: " + storePath, ex);
    }
  }

  /** Loads and validates JSON strictly; missing file returns default empty state. */
  public NotificationState load() {
    if (!Files.exists(storePath)) {
      return NotificationState.empty();
    }
    try {
      String raw = Files.readString(storePath, StandardCharsets.UTF_8);
      if (raw.isBlank()) {
        return NotificationState.empty();
      }
      StateDto dto = MAPPER.readValue(raw, StateDto.class);
      if (dto == null || dto.dndWindow() == null) {
        throw new NotificationException("Invalid notifications JSON structure");
      }
      DndWindow dnd =
          new DndWindow(
              dto.dndWindow().enabled(),
              LocalTime.parse(dto.dndWindow().startTime()),
              LocalTime.parse(dto.dndWindow().endTime()));
      List<NotificationRule> loaded = new ArrayList<>();
      if (dto.rules() != null) {
        for (RuleDto item : dto.rules()) {
          loaded.add(toDomain(item));
        }
      }
      return new NotificationState(dto.globalPaused(), dnd, loaded);
    } catch (JsonProcessingException | IllegalArgumentException ex) {
      throw new NotificationException("Corrupt notifications JSON in " + storePath, ex);
    } catch (IOException ex) {
      throw new NotificationException("Failed reading notifications file: " + storePath, ex);
    }
  }

  /** Loads JSON cleanly or recovers to an empty state on corruption without crashing startup. */
  public LoadRecovery loadOrRecover() {
    try {
      return new LoadRecovery(load(), null);
    } catch (NotificationException ex) {
      return new LoadRecovery(NotificationState.empty(), ex.getMessage());
    }
  }

  /** Result tuple pairing loaded state with an optional corruption recovery warning. */
  public record LoadRecovery(NotificationState state, String recoveryWarning) {}

  private static NotificationRule toDomain(RuleDto dto) {
    Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
    if (dto.weekdays() != null) {
      for (String w : dto.weekdays()) {
        days.add(DayOfWeek.valueOf(w));
      }
    }
    return new NotificationRule(
        dto.id(),
        dto.title(),
        dto.message(),
        ScheduleType.valueOf(dto.scheduleType()),
        dto.nextFireUtc() == null || dto.nextFireUtc().isBlank()
            ? null
            : Instant.parse(dto.nextFireUtc()),
        dto.intervalMinutes(),
        dto.dailyTime() == null || dto.dailyTime().isBlank()
            ? null
            : LocalTime.parse(dto.dailyTime()),
        days,
        dto.zoneId(),
        dto.enabled(),
        dto.paused());
  }
}
