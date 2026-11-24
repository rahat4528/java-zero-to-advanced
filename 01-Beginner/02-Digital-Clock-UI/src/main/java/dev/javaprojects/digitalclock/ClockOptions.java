package dev.javaprojects.digitalclock;

import java.util.List;
import java.util.Objects;

/**
 * Immutable user configuration for the digital clock UI.
 */
public record ClockOptions(
    boolean use24Hour, String zoneKey, boolean darkTheme, boolean alwaysOnTop) {
  /** Supported timezone selector keys (Local, UTC, and four fixed-offset zones). */
  public static final List<String> SUPPORTED_ZONES =
      List.of("Local", "UTC", "UTC-05:00", "UTC+01:00", "UTC+06:00", "UTC+09:00");

  /** Validates option invariants. */
  public ClockOptions {
    Objects.requireNonNull(zoneKey, "zoneKey must not be null");
    zoneKey = zoneKey.trim();
    if (zoneKey.isEmpty()) {
      zoneKey = "Local";
    }
  }

  /** Returns default options (24-hour clock, local zone, light theme, normal window). */
  public static ClockOptions defaults() {
    return new ClockOptions(true, "Local", false, false);
  }
}
