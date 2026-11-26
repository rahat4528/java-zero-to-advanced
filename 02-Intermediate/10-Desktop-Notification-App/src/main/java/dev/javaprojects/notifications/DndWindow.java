package dev.javaprojects.notifications;

import java.time.LocalTime;
import java.util.Objects;

/**
 * Quiet hours window {@code [start, end)} in wall-clock local time supporting ranges that cross
 * midnight (for example {@code 22:00} to {@code 07:00}).
 */
public record DndWindow(boolean enabled, LocalTime start, LocalTime end) {
  /** Disabled quiet hours configuration. */
  public static final DndWindow DISABLED =
      new DndWindow(false, LocalTime.of(22, 0), LocalTime.of(7, 0));

  /** Validates start and end times. */
  public DndWindow {
    Objects.requireNonNull(start, "DND start time must not be null");
    Objects.requireNonNull(end, "DND end time must not be null");
  }

  /** Returns {@code true} when DND is active at {@code time} (handles midnight wrap). */
  public boolean suppresses(LocalTime time) {
    Objects.requireNonNull(time, "time must not be null");
    if (!enabled || start.equals(end)) {
      return false;
    }
    if (start.isBefore(end)) {
      return !time.isBefore(start) && time.isBefore(end);
    }
    // Midnight-crossing interval: [start, 24:00) U [00:00, end)
    return !time.isBefore(start) || time.isBefore(end);
  }
}
