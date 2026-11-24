package dev.javaprojects.digitalclock;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

/** Pure formatting and timing helper for instants, time zones, and clock display modes. */
public final class ClockFormatter {
  private static final DateTimeFormatter TIME_24H =
      DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH);
  private static final DateTimeFormatter TIME_12H =
      DateTimeFormatter.ofPattern("hh:mm:ss a", Locale.ENGLISH);
  private static final DateTimeFormatter DATE_LINE =
      DateTimeFormatter.ofPattern("EEEE, dd MMMM yyyy", Locale.ENGLISH);

  private ClockFormatter() {}

  /** Resolves a selector key such as {@code "Local"}, {@code "UTC"}, or {@code "UTC+06:00"}. */
  public static ZoneId resolveZone(String zoneKey, ZoneId localFallback) {
    Objects.requireNonNull(zoneKey, "zoneKey must not be null");
    Objects.requireNonNull(localFallback, "localFallback must not be null");
    return switch (zoneKey.trim()) {
      case "Local", "" -> localFallback;
      case "UTC" -> ZoneOffset.UTC;
      case "UTC-05:00" -> ZoneOffset.ofHours(-5);
      case "UTC+01:00" -> ZoneOffset.ofHours(1);
      case "UTC+06:00" -> ZoneOffset.ofHours(6);
      case "UTC+09:00" -> ZoneOffset.ofHours(9);
      default -> ZoneId.of(zoneKey.trim());
    };
  }

  /** Formats an instant into {@code HH:mm:ss} or {@code hh:mm:ss AM/PM}. */
  public static String formatTime(Instant instant, ZoneId zone, boolean use24Hour) {
    Objects.requireNonNull(instant, "instant must not be null");
    Objects.requireNonNull(zone, "zone must not be null");
    DateTimeFormatter formatter = use24Hour ? TIME_24H : TIME_12H;
    return formatter.format(instant.atZone(zone));
  }

  /** Formats an instant into a full date line (weekday, day month year). */
  public static String formatDate(Instant instant, ZoneId zone) {
    Objects.requireNonNull(instant, "instant must not be null");
    Objects.requireNonNull(zone, "zone must not be null");
    return DATE_LINE.format(instant.atZone(zone));
  }

  /** Formats both time and date from {@link ClockOptions}. */
  public static String formatSummary(
      Instant instant, ClockOptions options, ZoneId localFallback) {
    Objects.requireNonNull(options, "options must not be null");
    ZoneId zone = resolveZone(options.zoneKey(), localFallback);
    return formatTime(instant, zone, options.use24Hour())
        + " | "
        + formatDate(instant, zone);
  }

  /** Computes milliseconds remaining until the next whole-second boundary (range 1..1000). */
  public static int millisUntilNextSecond(Instant instant) {
    Objects.requireNonNull(instant, "instant must not be null");
    int currentMillis = instant.getNano() / 1_000_000;
    int remaining = 1_000 - currentMillis;
    return remaining <= 0 ? 1_000 : remaining;
  }
}
