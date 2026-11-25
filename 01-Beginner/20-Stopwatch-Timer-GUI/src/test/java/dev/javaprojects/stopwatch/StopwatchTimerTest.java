package dev.javaprojects.stopwatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class StopwatchTimerTest {
  @Test
  void stopwatchAdvancesPausesResumesAndTracksBestWorstLaps() {
    AtomicLong fakeNanos = new AtomicLong(1_000_000_000L);
    StopwatchModel sw = new StopwatchModel(fakeNanos::get);

    sw.start();
    fakeNanos.addAndGet(1_234_000_000L); // 1.234 s -> 00:00:01.23
    assertEquals("00:00:01.23", sw.formatElapsedCentiseconds());

    sw.stop();
    fakeNanos.addAndGet(5_000_000_000L); // paused: does not accumulate
    assertEquals("00:00:01.23", sw.formatElapsedCentiseconds());

    sw.start();
    fakeNanos.addAndGet(1_000_000_000L); // +1.000 s -> 2.234 s -> Lap 1 = 2.234s
    sw.lap();
    fakeNanos.addAndGet(500_000_000L); // Lap 2 = 0.500s (best)
    sw.lap();
    fakeNanos.addAndGet(3_000_000_000L); // Lap 3 = 3.000s (worst)
    sw.lap();

    assertEquals(2, sw.bestLapNumber());
    assertEquals(3, sw.worstLapNumber());

    sw.reset();
    assertFalse(sw.isRunning());
    assertEquals("00:00:00.00", sw.formatElapsedCentiseconds());
    assertTrue(sw.laps().isEmpty());
  }

  @Test
  void countdownFiresExactlyOnceRejectsZeroAndResetsWhileRunning() {
    AtomicLong fakeNanos = new AtomicLong(10_000_000_000L);
    CountdownModel cd = new CountdownModel(fakeNanos::get);

    assertThrows(IllegalArgumentException.class, () -> cd.setDuration(0, 0, 0));

    cd.setDuration(0, 0, 5);
    cd.start();
    fakeNanos.addAndGet(2_000_000_000L);
    assertEquals("00:00:03", cd.formatRemainingSeconds());
    assertFalse(cd.checkAndConsumeZeroAlert());

    // Reset while running returns to full 5s and stops
    cd.reset();
    assertFalse(cd.isRunning());
    assertEquals("00:00:05", cd.formatRemainingSeconds());

    // Run past zero -> alert fires once and only once
    cd.start();
    fakeNanos.addAndGet(6_000_000_000L);
    assertEquals("00:00:00", cd.formatRemainingSeconds());
    assertTrue(cd.checkAndConsumeZeroAlert());
    assertFalse(cd.checkAndConsumeZeroAlert());
  }

  @Test
  void uiSmokeTestRefreshesStopwatchAndCountdownOnEdt() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");
    AtomicLong fakeNanos = new AtomicLong(0L);
    AtomicInteger alerts = new AtomicInteger(0);

    SwingUtilities.invokeAndWait(
        () -> {
          StopwatchFrame frame = new StopwatchFrame(fakeNanos::get, alerts::incrementAndGet);
          frame.stopwatchModel().start();
          frame.countdownModel().setDuration(0, 0, 2);
          frame.countdownModel().start();
          fakeNanos.addAndGet(2_500_000_000L);
          frame.refreshDisplay();
          assertEquals("00:00:02.50", frame.stopwatchText());
          assertEquals("00:00:00", frame.countdownText());
          assertEquals(1, alerts.get());
          frame.refreshDisplay();
          assertEquals(1, alerts.get());
          frame.dispose();
        });
  }
}
