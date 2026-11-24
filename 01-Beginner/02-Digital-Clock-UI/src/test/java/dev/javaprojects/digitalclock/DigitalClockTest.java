package dev.javaprojects.digitalclock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DigitalClockTest {
  @Test
  void formatsMidnightNoonAndEndOfDayIn12And24HourModes() {
    Instant midnight = Instant.parse("2024-05-10T00:00:00Z");
    Instant noon = Instant.parse("2024-05-10T12:00:00Z");
    Instant endOfDay = Instant.parse("2024-05-10T23:59:59Z");

    assertEquals("12:00:00 AM", ClockFormatter.formatTime(midnight, ZoneOffset.UTC, false));
    assertEquals("00:00:00", ClockFormatter.formatTime(midnight, ZoneOffset.UTC, true));
    assertEquals("12:00:00 PM", ClockFormatter.formatTime(noon, ZoneOffset.UTC, false));
    assertEquals("12:00:00", ClockFormatter.formatTime(noon, ZoneOffset.UTC, true));
    assertEquals("11:59:59 PM", ClockFormatter.formatTime(endOfDay, ZoneOffset.UTC, false));
    assertEquals("23:59:59", ClockFormatter.formatTime(endOfDay, ZoneOffset.UTC, true));
  }

  @Test
  void formatsLeapDayAndUtcVsOffsetZones() {
    Instant leapInstant = Instant.parse("2024-02-29T22:30:00Z");
    assertEquals("Thursday, 29 February 2024", ClockFormatter.formatDate(leapInstant, ZoneOffset.UTC));
    assertEquals("22:30:00", ClockFormatter.formatTime(leapInstant, ZoneOffset.UTC, true));

    ZoneId plusSix = ClockFormatter.resolveZone("UTC+06:00", ZoneOffset.UTC);
    assertEquals("04:30:00", ClockFormatter.formatTime(leapInstant, plusSix, true));
    assertEquals("Friday, 01 March 2024", ClockFormatter.formatDate(leapInstant, plusSix));

    ZoneId minusFive = ClockFormatter.resolveZone("UTC-05:00", ZoneOffset.UTC);
    assertEquals("17:30:00", ClockFormatter.formatTime(leapInstant, minusFive, true));
  }

  @Test
  void computesMillisecondsUntilNextFullSecond() {
    assertEquals(1_000, ClockFormatter.millisUntilNextSecond(Instant.parse("2024-02-29T10:00:00Z")));
    assertEquals(
        250, ClockFormatter.millisUntilNextSecond(Instant.parse("2024-02-29T10:00:00.750Z")));
    assertEquals(
        1, ClockFormatter.millisUntilNextSecond(Instant.parse("2024-02-29T10:00:00.999Z")));
  }

  @Test
  void settingsRoundTripAndCorruptFallback(@TempDir Path tempDir) throws IOException {
    Path file = tempDir.resolve("clock.properties");
    Settings settings = new Settings(file);
    assertEquals(ClockOptions.defaults(), settings.load());

    ClockOptions custom = new ClockOptions(false, "UTC+06:00", true, true);
    settings.save(custom);
    assertEquals(custom, settings.load());

    Files.writeString(file, "clock.zoneKey=Invalid/Zone_XYZ\nclock.darkTheme=true\n",
        StandardCharsets.UTF_8);
    ClockOptions recovered = settings.load();
    assertEquals("Local", recovered.zoneKey());
    assertTrue(recovered.darkTheme());
    assertTrue(recovered.use24Hour());
  }

  @Test
  void uiSmokeTestFrameBuildsAndUpdatesOnTick(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");

    AtomicReference<Instant> current =
        new AtomicReference<>(Instant.parse("2024-02-29T10:15:30.250Z"));
    Clock mutableClock =
        new Clock() {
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
            return current.get();
          }
        };

    Path settingsFile = tempDir.resolve("ui-clock.properties");
    AtomicReference<ClockFrame> frameRef = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          ClockFrame frame = new ClockFrame(mutableClock, settingsFile);
          frameRef.set(frame);
          assertEquals("10:15:30", frame.displayedTime());
          assertEquals("Thursday, 29 February 2024", frame.displayedDate());
          assertEquals(750, frame.initialTimerDelayMillis());
          current.set(Instant.parse("2024-02-29T10:15:31Z"));
          frame.refreshTick();
          assertEquals("10:15:31", frame.displayedTime());
          frame.dispose();
        });
  }
}
