package dev.javaprojects.notifications;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Objects;
import java.util.Set;

/** Immutable scheduled notification definition with recurrence rule and state. */
public record NotificationRule(
    String id,
    String title,
    String message,
    ScheduleType scheduleType,
    Instant nextFireUtc,
    int intervalMinutes,
    LocalTime dailyTime,
    Set<DayOfWeek> weekdays,
    String zoneId,
    boolean enabled,
    boolean paused) {
  /** Validates required fields and defensive-copies {@code weekdays}. */
  public NotificationRule {
    if (id == null || id.isBlank()) {
      throw new NotificationException("Notification id must not be blank");
    }
    if (title == null || title.isBlank()) {
      throw new NotificationException("Notification title must not be blank");
    }
    message = message == null ? "" : message.trim();
    Objects.requireNonNull(scheduleType, "scheduleType must not be null");
    if (scheduleType == ScheduleType.EVERY_N_MINUTES && intervalMinutes <= 0) {
      throw new NotificationException("Repeat interval minutes must be positive");
    }
    if ((scheduleType == ScheduleType.DAILY || scheduleType == ScheduleType.WEEKLY)
        && dailyTime == null) {
      throw new NotificationException("Time of day is required for daily/weekly rules");
    }
    weekdays = weekdays == null ? Set.of() : Set.copyOf(weekdays);
    if (scheduleType == ScheduleType.WEEKLY && weekdays.isEmpty()) {
      throw new NotificationException("Weekly notification requires at least one weekday");
    }
    if (zoneId == null || zoneId.isBlank()) {
      zoneId = "UTC";
    }
    title = title.trim();
  }

  /** Returns a copy with updated {@code nextFireUtc} and {@code enabled} state. */
  public NotificationRule withNextFire(Instant next, boolean nextEnabled) {
    return new NotificationRule(
        id,
        title,
        message,
        scheduleType,
        next,
        intervalMinutes,
        dailyTime,
        weekdays,
        zoneId,
        nextEnabled,
        paused);
  }

  /** Returns a copy updating paused status. */
  public NotificationRule withPaused(boolean nextPaused) {
    return new NotificationRule(
        id,
        title,
        message,
        scheduleType,
        nextFireUtc,
        intervalMinutes,
        dailyTime,
        weekdays,
        zoneId,
        enabled,
        nextPaused);
  }
}
