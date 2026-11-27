package dev.javaprojects.alarmapp;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable alarm schedule definition supporting optional weekly repeat days, enable toggling,
 * and active snooze state (max 3 snoozes of 5 minutes).
 */
public record AlarmRule(
    String id,
    String label,
    LocalTime time,
    Set<DayOfWeek> repeatDays,
    boolean enabled,
    int snoozeCount,
    Instant snoozedUntil) {
  /** Maximum consecutive 5-minute snoozes permitted before dismissal is forced. */
  public static final int MAX_SNOOZES = 3;

  /** Default snooze extension duration in minutes. */
  public static final int SNOOZE_MINUTES = 5;

  /** Validates fields and creates defensive copies of {@code repeatDays}. */
  public AlarmRule {
    if (id == null || id.isBlank()) {
      throw new AlarmException("Alarm id must not be blank");
    }
    if (label == null || label.isBlank()) {
      throw new AlarmException("Alarm label must not be blank");
    }
    Objects.requireNonNull(time, "time");
    if (snoozeCount < 0 || snoozeCount > MAX_SNOOZES) {
      throw new AlarmException("snoozeCount must be in 0.." + MAX_SNOOZES + ": " + snoozeCount);
    }
    id = id.trim();
    label = label.trim();
    repeatDays =
        repeatDays == null || repeatDays.isEmpty()
            ? Set.of()
            : Set.copyOf(EnumSet.copyOf(repeatDays));
  }

  /** Returns a copy updated after a 5-minute snooze, failing if {@link #MAX_SNOOZES} reached. */
  public AlarmRule snoozeFrom(Instant now) {
    Objects.requireNonNull(now, "now");
    if (snoozeCount >= MAX_SNOOZES) {
      throw new AlarmException("Maximum snooze limit (" + MAX_SNOOZES + ") reached for " + label);
    }
    return new AlarmRule(
        id,
        label,
        time,
        repeatDays,
        enabled,
        snoozeCount + 1,
        now.plusSeconds(SNOOZE_MINUTES * 60L));
  }

  /** Returns a copy cleared of snooze state (and disabled if non-repeating one-shot). */
  public AlarmRule dismissed() {
    boolean keepEnabled = !repeatDays.isEmpty() && enabled;
    return new AlarmRule(id, label, time, repeatDays, keepEnabled, 0, null);
  }

  /** Returns a copy with toggled enabled state and cleared snooze tracking. */
  public AlarmRule withEnabled(boolean nextEnabled) {
    return new AlarmRule(id, label, time, repeatDays, nextEnabled, 0, null);
  }
}
