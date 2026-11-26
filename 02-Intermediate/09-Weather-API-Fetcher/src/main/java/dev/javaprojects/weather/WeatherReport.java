package dev.javaprojects.weather;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Complete current conditions and 5-day forecast returned for a resolved {@link GeoLocation}. */
public record WeatherReport(
    GeoLocation location,
    Instant fetchedAtUtc,
    double tempC,
    double feelsLikeC,
    int humidityPct,
    double windKmh,
    int weatherCode,
    String condition,
    List<DailyForecast> daily,
    boolean fromCache,
    boolean staleFallback,
    String fallbackNotice) {
  /** Copies daily forecast list defensively. */
  public WeatherReport {
    Objects.requireNonNull(location, "location must not be null");
    Objects.requireNonNull(fetchedAtUtc, "fetchedAtUtc must not be null");
    daily = daily == null ? List.of() : List.copyOf(daily);
    fallbackNotice = fallbackNotice == null ? "" : fallbackNotice;
  }

  /** Returns a copy tagged as fresh cache or offline stale fallback. */
  public WeatherReport withCacheStatus(boolean cached, boolean stale, String notice) {
    return new WeatherReport(
        location,
        fetchedAtUtc,
        tempC,
        feelsLikeC,
        humidityPct,
        windKmh,
        weatherCode,
        condition,
        daily,
        cached,
        stale,
        notice);
  }
}
