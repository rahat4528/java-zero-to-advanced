package dev.javaprojects.notifications;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure notification scheduler computing next recurrence instants, detecting missed notifications at
 * startup, evaluating DND suppression, and supporting global pause & 10-minute snooze rules.
 */
public final class NotificationScheduler {
  /** Result of a single scheduler poll at {@code now}. */
  public record EvaluationResult(
      List<NotificationRule> updatedRules,
      List<NotificationRule> toDisplay,
      List<NotificationRule> missedNotifications,
      List<NotificationRule> suppressedByDnd) {
    /** Copies result lists defensively. */
    public EvaluationResult {
      updatedRules = List.copyOf(updatedRules);
      toDisplay = List.copyOf(toDisplay);
      missedNotifications = List.copyOf(missedNotifications);
      suppressedByDnd = List.copyOf(suppressedByDnd);
    }
  }

  /** Computes the next {@link Instant} strictly after {@code afterInstant} for recurring rules. */
  public static Optional<Instant> computeNextOccurrence(
      NotificationRule rule, Instant afterInstant) {
    Objects.requireNonNull(rule, "rule must not be null");
    Objects.requireNonNull(afterInstant, "afterInstant must not be null");

    ZoneId zone = ZoneId.of(rule.zoneId());
    return switch (rule.scheduleType()) {
      case ONCE -> Optional.empty();
      case EVERY_N_MINUTES -> {
        Duration step = Duration.ofMinutes(rule.intervalMinutes());
        Instant candidate = rule.nextFireUtc();
        if (candidate == null || !candidate.isAfter(afterInstant)) {
          long baseMs = candidate == null ? afterInstant.toEpochMilli() : candidate.toEpochMilli();
          long stepMs = step.toMillis();
          long diffMs = afterInstant.toEpochMilli() - baseMs;
          long steps = (diffMs / stepMs) + 1L;
          candidate = Instant.ofEpochMilli(baseMs + steps * stepMs);
        }
        yield Optional.of(candidate);
      }
      case DAILY -> {
        ZonedDateTime zdt = afterInstant.atZone(zone);
        ZonedDateTime candidate = ZonedDateTime.of(zdt.toLocalDate(), rule.dailyTime(), zone);
        if (!candidate.toInstant().isAfter(afterInstant)) {
          candidate = ZonedDateTime.of(zdt.toLocalDate().plusDays(1), rule.dailyTime(), zone);
        }
        yield Optional.of(candidate.toInstant());
      }
      case WEEKLY -> {
        ZonedDateTime zdt = afterInstant.atZone(zone);
        LocalDate baseDate = zdt.toLocalDate();
        LocalTime targetTime = rule.dailyTime();
        for (int offset = 0; offset <= 7; offset++) {
          LocalDate d = baseDate.plusDays(offset);
          DayOfWeek dow = d.getDayOfWeek();
          if (rule.weekdays().contains(dow)) {
            ZonedDateTime candidate = ZonedDateTime.of(d, targetTime, zone);
            if (candidate.toInstant().isAfter(afterInstant)) {
              yield Optional.of(candidate.toInstant());
            }
          }
        }
        throw new NotificationException("Unable to compute weekly next occurrence");
      }
    };
  }

  /**
   * Checks startup state cleanly: collects all enabled unpaused rules whose {@code nextFireUtc}
   * occurred strictly before {@code now.minusSeconds(1)} (missed during downtime) and advances them
   * to their next valid future occurrence.
   */
  public EvaluationResult collectMissedAtStartup(
      List<NotificationRule> rules, Instant now, DndWindow dndWindow) {
    Objects.requireNonNull(rules, "rules must not be null");
    Objects.requireNonNull(now, "now must not be null");
    Objects.requireNonNull(dndWindow, "dndWindow must not be null");

    List<NotificationRule> updated = new ArrayList<>(rules.size());
    List<NotificationRule> missed = new ArrayList<>();
    Instant cutoff = now.minusSeconds(1);

    for (NotificationRule rule : rules) {
      if (!rule.enabled() || rule.paused() || rule.nextFireUtc() == null) {
        updated.add(rule);
        continue;
      }
      if (rule.nextFireUtc().isBefore(cutoff)) {
        missed.add(rule);
        Optional<Instant> next = computeNextOccurrence(rule, now);
        updated.add(
            next.map(t -> rule.withNextFire(t, true))
                .orElseGet(() -> rule.withNextFire(null, false)));
      } else {
        updated.add(rule);
      }
    }
    return new EvaluationResult(updated, List.of(), missed, List.of());
  }

  /**
   * Evaluates live timer poll at {@code now}: returns notifications due ({@code nextFireUtc <=
   * now}) unless globally paused or suppressed by {@code dndWindow}, and advances due schedules
   * cleanly.
   */
  public EvaluationResult pollDue(
      List<NotificationRule> rules,
      Instant now,
      boolean globalPaused,
      DndWindow dndWindow) {
    Objects.requireNonNull(rules, "rules must not be null");
    Objects.requireNonNull(now, "now must not be null");
    Objects.requireNonNull(dndWindow, "dndWindow must not be null");

    List<NotificationRule> updated = new ArrayList<>(rules.size());
    List<NotificationRule> toDisplay = new ArrayList<>();
    List<NotificationRule> suppressed = new ArrayList<>();

    for (NotificationRule rule : rules) {
      if (!rule.enabled() || rule.paused() || rule.nextFireUtc() == null) {
        updated.add(rule);
        continue;
      }
      if (!rule.nextFireUtc().isAfter(now)) {
        if (globalPaused) {
          // Leave scheduled instant intact while paused globally so resume fires pending alerts
          updated.add(rule);
          continue;
        }
        LocalTime localWall = now.atZone(ZoneId.of(rule.zoneId())).toLocalTime();
        if (dndWindow.suppresses(localWall)) {
          suppressed.add(rule);
        } else {
          toDisplay.add(rule);
        }
        Optional<Instant> next = computeNextOccurrence(rule, now);
        updated.add(
            next.map(t -> rule.withNextFire(t, true))
                .orElseGet(() -> rule.withNextFire(null, false)));
      } else {
        updated.add(rule);
      }
    }
    return new EvaluationResult(updated, toDisplay, List.of(), suppressed);
  }

  /** Creates a snooze rule firing 10 minutes after {@code now} based on {@code lastFired}. */
  public static NotificationRule createSnooze(NotificationRule lastFired, Instant now) {
    Objects.requireNonNull(lastFired, "lastFired must not be null");
    Objects.requireNonNull(now, "now must not be null");
    return new NotificationRule(
        lastFired.id() + "-snooze-" + now.getEpochSecond(),
        "[Snoozed] " + lastFired.title(),
        lastFired.message(),
        ScheduleType.ONCE,
        now.plus(Duration.ofMinutes(10)),
        0,
        null,
        java.util.Set.of(),
        lastFired.zoneId(),
        true,
        false);
  }
}
