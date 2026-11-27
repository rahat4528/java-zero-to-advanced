package dev.javaprojects.alarmapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AlarmAppTest {
  private static final class TestClock extends Clock {
    private volatile Instant now;

    TestClock(Instant initial) {
      this.now = initial;
    }

    void advanceSeconds(long seconds) {
      this.now = this.now.plusSeconds(seconds);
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
  void nextFireHandlesLaterTodayTomorrowAndSpecificWeekday() {
    // 2026-11-26 is Thursday
    Instant thursdayMorning = Instant.parse("2026-11-26T08:00:00Z");

    AlarmRule laterToday =
        new AlarmRule("1", "Standup", LocalTime.of(9, 30), Set.of(), true, 0, null);
    assertEquals(
        Optional.of(Instant.parse("2026-11-26T09:30:00Z")),
        NextFire.computeNextFire(laterToday, thursdayMorning, ZoneOffset.UTC));

    AlarmRule tomorrow =
        new AlarmRule("2", "Early", LocalTime.of(7, 0), Set.of(), true, 0, null);
    assertEquals(
        Optional.of(Instant.parse("2026-11-27T07:00:00Z")),
        NextFire.computeNextFire(tomorrow, thursdayMorning, ZoneOffset.UTC));

    AlarmRule mondayOnly =
        new AlarmRule(
            "3",
            "Weekly",
            LocalTime.of(10, 0),
            EnumSet.of(DayOfWeek.MONDAY),
            true,
            0,
            null);
    assertEquals(
        Optional.of(Instant.parse("2026-11-30T10:00:00Z")),
        NextFire.computeNextFire(mondayOnly, thursdayMorning, ZoneOffset.UTC));

    AlarmRule disabled =
        new AlarmRule("4", "Off", LocalTime.of(8, 1), Set.of(), false, 0, null);
    assertEquals(
        Optional.empty(), NextFire.computeNextFire(disabled, thursdayMorning, ZoneOffset.UTC));
  }

  @Test
  void snoozeRespectsMaxThreeLimitAndDisabledNeverFires() throws Exception {
    Instant base = Instant.parse("2026-11-26T09:00:00Z");
    AlarmRule rule = new AlarmRule("s1", "Coffee", LocalTime.of(9, 0), Set.of(), true, 0, null);
    AlarmRule one = rule.snoozeFrom(base);
    AlarmRule two = one.snoozeFrom(one.snoozedUntil());
    AlarmRule three = two.snoozeFrom(two.snoozedUntil());
    assertEquals(3, three.snoozeCount());
    assertThrows(AlarmException.class, () -> three.snoozeFrom(three.snoozedUntil()));

    TestClock clock = new TestClock(Instant.parse("2026-11-26T08:59:00Z"));
    AtomicInteger fired = new AtomicInteger();
    try (AlarmScheduler scheduler =
        new AlarmScheduler(
            clock,
            ZoneOffset.UTC,
            new AudioPlayer.NullAudioPlayer(),
            r -> fired.incrementAndGet())) {
      scheduler.addOrUpdate(rule.withEnabled(false));
      scheduler.start();
      assertTrue(scheduler.awaitParkedState(Duration.ofSeconds(1)));
      clock.advanceSeconds(120);
      scheduler.signalClockAdvanced();
      Thread.sleep(40L);
      assertEquals(0, fired.get());
    }
  }

  @Test
  void schedulerWithFakeClockAndManualAdvanceFiresImmediatelyWithoutPolling() throws Exception {
    TestClock clock = new TestClock(Instant.parse("2026-11-26T10:00:00Z"));
    CountDownLatch ringLatch = new CountDownLatch(1);
    AtomicReference<AlarmRule> ringed = new AtomicReference<>();

    try (AlarmScheduler scheduler =
        new AlarmScheduler(
            clock,
            ZoneOffset.UTC,
            new AudioPlayer.NullAudioPlayer(),
            rule -> {
              ringed.set(rule);
              ringLatch.countDown();
            })) {
      scheduler.addOrUpdate(
          new AlarmRule("f1", "Medication", LocalTime.of(10, 15), Set.of(), true, 0, null));
      scheduler.start();
      assertTrue(scheduler.awaitParkedState(Duration.ofSeconds(1)));
      assertEquals(1L, ringLatch.getCount());
      long wakesBeforeAdvance = scheduler.wakeupCount();

      clock.advanceSeconds(900L);
      scheduler.signalClockAdvanced();
      assertTrue(ringLatch.await(1, TimeUnit.SECONDS));
      assertEquals("Medication", ringed.get().label());
      assertTrue(scheduler.wakeupCount() > wakesBeforeAdvance);
      assertTrue(scheduler.activeRinging().isPresent());

      scheduler.snooze("f1");
      assertTrue(scheduler.activeRinging().isEmpty());
      clock.advanceSeconds(300L);
      scheduler.signalClockAdvanced();
    }
  }

  @Test
  void addingAlarmWhileWaitingWakesSchedulerAndStopJoinsUnderOneSecond() throws Exception {
    TestClock clock = new TestClock(Instant.parse("2026-11-26T12:00:00Z"));
    CountDownLatch soonerFired = new CountDownLatch(1);
    AlarmScheduler scheduler =
        new AlarmScheduler(
            clock,
            ZoneOffset.UTC,
            new AudioPlayer.NullAudioPlayer(),
            rule -> {
              if ("sooner".equals(rule.id())) {
                soonerFired.countDown();
              }
            });

    scheduler.addOrUpdate(
        new AlarmRule("far", "Evening", LocalTime.of(22, 0), Set.of(), true, 0, null));
    scheduler.start();
    assertTrue(scheduler.awaitParkedState(Duration.ofSeconds(1)));
    long wakeupsBefore = scheduler.wakeupCount();

    clock.advanceSeconds(30L);
    scheduler.addOrUpdate(
        new AlarmRule("sooner", "Immediate", LocalTime.of(12, 0, 30), Set.of(), true, 0, null));

    assertTrue(soonerFired.await(1, TimeUnit.SECONDS));
    assertTrue(scheduler.wakeupCount() > wakeupsBefore);

    long stopStart = System.nanoTime();
    scheduler.stop();
    long stopMs = (System.nanoTime() - stopStart) / 1_000_000L;
    assertFalse(scheduler.isAlive());
    assertTrue(stopMs < 1000L, "stop() took " + stopMs + " ms");
  }

  @Test
  void concurrentAddRemoveStressTestLeavesConsistentThreadSafeState() throws Exception {
    TestClock clock = new TestClock(Instant.parse("2026-11-26T15:00:00Z"));
    try (AlarmScheduler scheduler =
        new AlarmScheduler(
            clock,
            ZoneOffset.UTC,
            new AudioPlayer.NullAudioPlayer(),
            ignored -> {})) {
      scheduler.start();
      int threads = 8;
      int iterations = 150;
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      CountDownLatch startGate = new CountDownLatch(1);
      List<Throwable> errors = new ArrayList<>();

      for (int threadIdx = 0; threadIdx < threads; threadIdx++) {
        final int workerId = threadIdx;
        pool.submit(
            () -> {
              try {
                startGate.await();
                for (int step = 0; step < iterations; step++) {
                  String id = "w" + workerId + "-" + (step % 20);
                  scheduler.addOrUpdate(
                      new AlarmRule(
                          id,
                          "Worker " + id,
                          LocalTime.of(23, step % 60),
                          EnumSet.of(DayOfWeek.FRIDAY),
                          true,
                          0,
                          null));
                  if (step % 3 == 0) {
                    scheduler.remove(id);
                  }
                }
              } catch (Throwable ex) {
                synchronized (errors) {
                  errors.add(ex);
                }
              }
            });
      }
      startGate.countDown();
      pool.shutdown();
      assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
      assertTrue(errors.isEmpty(), "Unexpected concurrent errors: " + errors);
      assertTrue(scheduler.snapshot().size() <= threads * 20);
    }
  }

  @Test
  void jsonPersistenceAndMissedStartupAlarmsWorkTogether(@TempDir Path tempDir) {
    Path file = tempDir.resolve("nested").resolve("alarms.json");
    AlarmStore store = new AlarmStore(file);
    AlarmRule morning =
        new AlarmRule(
            "m1",
            "Morning Pill",
            LocalTime.of(8, 30),
            EnumSet.of(DayOfWeek.THURSDAY),
            true,
            0,
            null);
    Instant lastOnline = Instant.parse("2026-11-26T08:00:00Z");
    store.save(lastOnline, List.of(morning));

    AlarmStore reloadedStore = new AlarmStore(file);
    AlarmStore.LoadedState loaded = reloadedStore.load();
    assertEquals(1, loaded.alarms().size());
    assertEquals(lastOnline, loaded.lastActiveAt());

    Instant startupNow = Instant.parse("2026-11-26T10:00:00Z");
    List<AlarmRule> missed =
        NextFire.findMissedAlarms(loaded.alarms(), loaded.lastActiveAt(), startupNow, ZoneOffset.UTC);
    assertEquals(1, missed.size());
    assertEquals("Morning Pill", missed.get(0).label());

    byte[] pcm = AudioPlayer.SoundAudioPlayer.generateSinePcm(440, 100);
    assertTrue(pcm.length > 0);
  }
}
