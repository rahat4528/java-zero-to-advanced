package dev.javaprojects.notifications;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NotificationAppTest {
  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void set(Instant next) {
      this.now = next;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  void computesNextOccurrenceForEveryScheduleTypeAndHandlesDndAcrossMidnight() {
    Instant now = Instant.parse("2026-06-05T10:00:00Z"); // Friday

    // ONCE -> empty next
    NotificationRule once =
        new NotificationRule(
            "r1", "Once", "msg", ScheduleType.ONCE, now, 0, null, Set.of(), "UTC", true, false);
    assertTrue(NotificationScheduler.computeNextOccurrence(once, now).isEmpty());

    // EVERY_N_MINUTES (15 min)
    NotificationRule every15 =
        new NotificationRule(
            "r2",
            "Break",
            "Stand up",
            ScheduleType.EVERY_N_MINUTES,
            now,
            15,
            null,
            Set.of(),
            "UTC",
            true,
            false);
    assertEquals(
        Instant.parse("2026-06-05T10:15:00Z"),
        NotificationScheduler.computeNextOccurrence(every15, now).orElseThrow());

    // DAILY (09:00 UTC -> next day at 09:00 UTC since 10:00 already passed)
    NotificationRule daily =
        new NotificationRule(
            "r3",
            "Daily",
            "Report",
            ScheduleType.DAILY,
            now,
            0,
            LocalTime.of(9, 0),
            Set.of(),
            "UTC",
            true,
            false);
    assertEquals(
        Instant.parse("2026-06-06T09:00:00Z"),
        NotificationScheduler.computeNextOccurrence(daily, now).orElseThrow());

    // WEEKLY on MON & WED from Friday 2026-06-05 10:00Z -> next is Monday 2026-06-08 08:30Z
    NotificationRule weekly =
        new NotificationRule(
            "r4",
            "Weekly",
            "Sync",
            ScheduleType.WEEKLY,
            now,
            0,
            LocalTime.of(8, 30),
            Set.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
            "UTC",
            true,
            false);
    assertEquals(
        Instant.parse("2026-06-08T08:30:00Z"),
        NotificationScheduler.computeNextOccurrence(weekly, now).orElseThrow());

    // DND crossing midnight: 22:00 .. 07:00
    DndWindow night = new DndWindow(true, LocalTime.of(22, 0), LocalTime.of(7, 0));
    assertFalse(night.suppresses(LocalTime.of(21, 59)));
    assertTrue(night.suppresses(LocalTime.of(22, 0)));
    assertTrue(night.suppresses(LocalTime.of(23, 30)));
    assertTrue(night.suppresses(LocalTime.of(0, 15)));
    assertTrue(night.suppresses(LocalTime.of(6, 59)));
    assertFalse(night.suppresses(LocalTime.of(7, 0)));
  }

  @Test
  void verifiesMissedStartupDetectionFakeClockFiringPauseResumeSnoozeAndCorruptJson(
      @TempDir Path dir) throws Exception {
    MutableClock clock = new MutableClock(Instant.parse("2026-06-05T12:00:00Z"));
    NotificationScheduler scheduler = new NotificationScheduler();

    // Rule due 30 min ago -> missed at startup; weekly rescheduled forward
    NotificationRule missedOnce =
        new NotificationRule(
            "m1",
            "Dentist",
            "11:30 appt",
            ScheduleType.ONCE,
            Instant.parse("2026-06-05T11:30:00Z"),
            0,
            null,
            Set.of(),
            "UTC",
            true,
            false);
    NotificationRule futureEvery10 =
        new NotificationRule(
            "m2",
            "Hydrate",
            "Drink water",
            ScheduleType.EVERY_N_MINUTES,
            Instant.parse("2026-06-05T12:10:00Z"),
            10,
            null,
            Set.of(),
            "UTC",
            true,
            false);

    NotificationScheduler.EvaluationResult startup =
        scheduler.collectMissedAtStartup(
            List.of(missedOnce, futureEvery10), clock.instant(), DndWindow.DISABLED);
    assertEquals(1, startup.missedNotifications().size());
    assertEquals("Dentist", startup.missedNotifications().get(0).title());
    assertFalse(startup.updatedRules().get(0).enabled());

    // Advance fake clock to 12:10 while paused -> suppressed until resumed
    clock.set(Instant.parse("2026-06-05T12:10:00Z"));
    NotificationScheduler.EvaluationResult pausedPoll =
        scheduler.pollDue(startup.updatedRules(), clock.instant(), true, DndWindow.DISABLED);
    assertTrue(pausedPoll.toDisplay().isEmpty());

    // Resume -> fires immediately and advances nextFire to 12:20
    NotificationScheduler.EvaluationResult resumedPoll =
        scheduler.pollDue(pausedPoll.updatedRules(), clock.instant(), false, DndWindow.DISABLED);
    assertEquals(1, resumedPoll.toDisplay().size());
    assertEquals(
        Instant.parse("2026-06-05T12:20:00Z"),
        resumedPoll.updatedRules().get(1).nextFireUtc());

    // Snooze 10 minutes
    NotificationRule snoozed =
        NotificationScheduler.createSnooze(resumedPoll.toDisplay().get(0), clock.instant());
    assertEquals(Instant.parse("2026-06-05T12:20:00Z"), snoozed.nextFireUtc());

    // JSON persistence round trip + corrupt JSON handling
    Path storePath = dir.resolve("notifications.json");
    NotificationStore store = new NotificationStore(storePath);
    DndWindow dnd = new DndWindow(true, LocalTime.of(22, 0), LocalTime.of(6, 30));
    store.save(new NotificationStore.NotificationState(false, dnd, resumedPoll.updatedRules()));
    NotificationStore.NotificationState reloaded = store.load();
    assertEquals(2, reloaded.rules().size());
    assertTrue(reloaded.dndWindow().enabled());

    Path corruptPath = dir.resolve("corrupt.json");
    Files.writeString(corruptPath, "{not valid json!!", StandardCharsets.UTF_8);
    NotificationStore corruptStore = new NotificationStore(corruptPath);
    assertThrows(NotificationException.class, corruptStore::load);
    NotificationStore.LoadRecovery recovered = corruptStore.loadOrRecover();
    assertTrue(recovered.state().rules().isEmpty());
    assertNull(recovered.state().rules().isEmpty() ? null : ""); // recovery succeeded cleanly
    assertTrue(recovered.recoveryWarning().contains("Corrupt notifications JSON"));
  }

  @Test
  void uiSmokeTestDeliversDueAlertWithoutBlockingModals(@TempDir Path dir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");
    MutableClock clock = new MutableClock(Instant.parse("2026-06-05T10:00:00Z"));
    Path jsonFile = dir.resolve("ui_alerts.json");
    NotificationStore store = new NotificationStore(jsonFile);
    NotificationRule rule =
        new NotificationRule(
            "ui1",
            "Build Ready",
            "Check Maven output",
            ScheduleType.ONCE,
            Instant.parse("2026-06-05T10:05:00Z"),
            0,
            null,
            Set.of(),
            "UTC",
            true,
            false);
    store.save(new NotificationStore.NotificationState(false, DndWindow.DISABLED, List.of(rule)));

    List<String> delivered = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          NotificationFrame frame =
              new NotificationFrame(
                  store, clock, false, (title, msg) -> delivered.add(title + ": " + msg));
          assertEquals(1, frame.ruleCount());
          assertTrue(delivered.isEmpty());

          clock.set(Instant.parse("2026-06-05T10:05:00Z"));
          frame.tickScheduler();
          assertEquals(List.of("Build Ready: Check Maven output"), delivered);
          frame.dispose();
        });
  }
}
