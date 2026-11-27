package dev.javaprojects.alarmapp;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure next-fire and missed-occurrence calculator using explicit {@link ZoneId} and UTC instants.
 */
public final class NextFire {
  private NextFire() {}

  /**
   * Computes the earliest next fire {@link Instant} strictly after or equal to {@code now} (with
   * active {@code snoozedUntil} taking precedence), or {@link Optional#empty()} when disabled.
   */
  public static Optional<Instant> computeNextFire(
      AlarmRule rule, Instant now, ZoneId zone) {
    Objects.requireNonNull(rule, "rule");
    Objects.requireNonNull(now, "now");
    Objects.requireNonNull(zone, "zone");
    if (!rule.enabled()) {
      return Optional.empty();
    }
    if (rule.snoozedUntil() != null) {
      return Optional.of(rule.snoozedUntil());
    }
    ZonedDateTime zonedNow = now.atZone(zone);
    LocalDate date = zonedNow.toLocalDate();

    if (rule.repeatDays().isEmpty()) {
      ZonedDateTime candidate = ZonedDateTime.of(date, rule.time(), zone);
      if (!candidate.toInstant().isAfter(now)) {
        candidate = ZonedDateTime.of(date.plusDays(1), rule.time(), zone);
      }
      return Optional.of(candidate.toInstant());
    }

    for (int offsetDays = 0; offsetDays <= 7; offsetDays++) {
      LocalDate candidateDate = date.plusDays(offsetDays);
      DayOfWeek dow = candidateDate.getDayOfWeek();
      if (rule.repeatDays().contains(dow)) {
        ZonedDateTime candidate = ZonedDateTime.of(candidateDate, rule.time(), zone);
        if (candidate.toInstant().isAfter(now)) {
          return Optional.of(candidate.toInstant());
        }
      }
    }
    return Optional.empty();
  }

  /** Computes enabled alarms that should have fired between {@code lastActive} and {@code now}. */
  public static List<AlarmRule> findMissedAlarms(
      List<AlarmRule> rules, Instant lastActive, Instant now, ZoneId zone) {
    if (lastActive == null || !now.isAfter(lastActive)) {
      return List.of();
    }
    final List<AlarmRule> missed = new ArrayList<>();
    for (AlarmRule rule : rules) {
      if (!rule.enabled()) {
        continue;
      }
      Optional<Instant> nextAfterLast = computeNextFire(rule, lastActive, zone);
      if (nextAfterLast.isPresent() && !nextAfterLast.get().isAfter(now)) {
        missed.add(rule);
      }
    }
    return List.copyOf(missed);
  }
}
