package dev.javaprojects.weather;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * File-backed JSON cache storing fetched weather reports with a 10-minute freshness TTL and stale
 * offline fallback recovery.
 */
public final class WeatherCache {
  /** Fresh cache TTL duration before querying the live API again. */
  public static final Duration DEFAULT_TTL = Duration.ofMinutes(10);

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final Path cacheDir;
  private final Clock clock;
  private final Duration ttl;

  /** Serialized DTO for disk JSON storage free of external Java-time Jackson modules. */
  private record CachedEntry(
      String cachedAtUtc,
      GeoLocation location,
      double tempC,
      double feelsLikeC,
      int humidityPct,
      double windKmh,
      int weatherCode,
      String condition,
      List<CachedDay> daily) {}

  private record CachedDay(
      String date,
      int weatherCode,
      String condition,
      double minTempC,
      double maxTempC,
      int precipProbabilityPct) {}

  /** Creates a cache rooted at {@code cacheDir} using default 10-minute TTL. */
  public WeatherCache(Path cacheDir, Clock clock) {
    this(cacheDir, clock, DEFAULT_TTL);
  }

  /** Creates a cache with configurable TTL duration. */
  public WeatherCache(Path cacheDir, Clock clock, Duration ttl) {
    this.cacheDir = Objects.requireNonNull(cacheDir, "cacheDir must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.ttl = Objects.requireNonNull(ttl, "ttl must not be null");
  }

  /** Stores {@code report} under normalized {@code cacheKey} stamped at {@code clock.instant()}. */
  public void put(String cacheKey, WeatherReport report) {
    Objects.requireNonNull(cacheKey, "cacheKey must not be null");
    Objects.requireNonNull(report, "report must not be null");
    try {
      Files.createDirectories(cacheDir);
      List<CachedDay> days =
          report.daily().stream()
              .map(
                  d ->
                      new CachedDay(
                          d.date().toString(),
                          d.weatherCode(),
                          d.condition(),
                          d.minTempC(),
                          d.maxTempC(),
                          d.precipProbabilityPct()))
              .toList();
      CachedEntry entry =
          new CachedEntry(
              clock.instant().toString(),
              report.location(),
              report.tempC(),
              report.feelsLikeC(),
              report.humidityPct(),
              report.windKmh(),
              report.weatherCode(),
              report.condition(),
              days);
      String json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(entry);
      Files.writeString(fileForKey(cacheKey), json, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new WeatherException("Failed writing weather cache entry", ex);
    }
  }

  /** Returns cached report only if younger than or equal to {@link #ttl}. */
  public Optional<WeatherReport> findFresh(String cacheKey) {
    Optional<CachedEntry> loaded = readRawEntry(cacheKey);
    if (loaded.isEmpty()) {
      return Optional.empty();
    }
    CachedEntry entry = loaded.get();
    Instant cachedAt = Instant.parse(entry.cachedAtUtc());
    Duration age = Duration.between(cachedAt, clock.instant());
    if (age.isNegative() || age.compareTo(ttl) > 0) {
      return Optional.empty();
    }
    return Optional.of(
        toReport(entry, cachedAt)
            .withCacheStatus(true, false, "Serving cached forecast from " + cachedAt));
  }

  /** Returns cached report regardless of age for degraded offline fallback. */
  public Optional<WeatherReport> findStale(String cacheKey, String offlineError) {
    Optional<CachedEntry> loaded = readRawEntry(cacheKey);
    if (loaded.isEmpty()) {
      return Optional.empty();
    }
    CachedEntry entry = loaded.get();
    Instant cachedAt = Instant.parse(entry.cachedAtUtc());
    String notice =
        "Notice: Network unavailable ("
            + offlineError
            + "). Showing stale cached forecast from "
            + cachedAt
            + ".";
    return Optional.of(toReport(entry, cachedAt).withCacheStatus(true, true, notice));
  }

  private Optional<CachedEntry> readRawEntry(String cacheKey) {
    Path file = fileForKey(cacheKey);
    if (!Files.isRegularFile(file)) {
      return Optional.empty();
    }
    try {
      String json = Files.readString(file, StandardCharsets.UTF_8);
      CachedEntry entry = MAPPER.readValue(json, CachedEntry.class);
      if (entry == null || entry.cachedAtUtc() == null || entry.location() == null) {
        return Optional.empty();
      }
      Instant.parse(entry.cachedAtUtc());
      return Optional.of(entry);
    } catch (IOException | RuntimeException ex) {
      return Optional.empty();
    }
  }

  private static WeatherReport toReport(CachedEntry entry, Instant cachedAt) {
    List<DailyForecast> days =
        entry.daily() == null
            ? List.of()
            : entry.daily().stream()
                .map(
                    d ->
                        new DailyForecast(
                            LocalDate.parse(d.date()),
                            d.weatherCode(),
                            d.condition(),
                            d.minTempC(),
                            d.maxTempC(),
                            d.precipProbabilityPct()))
                .toList();
    return new WeatherReport(
        entry.location(),
        cachedAt,
        entry.tempC(),
        entry.feelsLikeC(),
        entry.humidityPct(),
        entry.windKmh(),
        entry.weatherCode(),
        entry.condition(),
        days,
        true,
        false,
        "");
  }

  private Path fileForKey(String rawKey) {
    String clean = rawKey.trim().toLowerCase(Locale.ROOT);
    try {
      byte[] rawBytes = clean.getBytes(StandardCharsets.UTF_8);
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawBytes);
      String hexPrefix = HexFormat.of().formatHex(digest).substring(0, 16);
      return cacheDir.resolve("weather_" + hexPrefix + ".json");
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }
}
