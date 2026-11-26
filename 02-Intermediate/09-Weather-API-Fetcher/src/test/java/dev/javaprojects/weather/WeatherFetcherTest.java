package dev.javaprojects.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WeatherFetcherTest {
  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void advanceSeconds(long seconds) {
      now = now.plusSeconds(seconds);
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

  private static String readFixture(String name) throws IOException {
    try (InputStream in = WeatherFetcherTest.class.getResourceAsStream("/fixtures/" + name)) {
      if (in == null) {
        throw new AssertionError("Missing fixture: " + name);
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void parsesCommittedFixturesConvertsUnitsAndRejectsUnknownCityOrMalformedJson()
      throws IOException {
    String geoJson = readFixture("geocode_london.json");
    String forecastJson = readFixture("forecast_london.json");

    List<GeoLocation> locations = GeocodingService.parseResponse(geoJson, "London");
    assertEquals(3, locations.size());
    GeoLocation ukLondon = locations.get(0);
    assertEquals("United Kingdom", ukLondon.country());

    WeatherReport report =
        ForecastService.parseForecastJson(
            forecastJson, ukLondon, Instant.parse("2026-11-25T19:05:00Z"));
    assertEquals(5.6, report.tempC(), 0.01);
    assertEquals(1.7, report.feelsLikeC(), 0.01);
    assertEquals(77, report.humidityPct());
    assertEquals(14.0, report.windKmh(), 0.01);
    assertEquals("Overcast", report.condition());
    assertEquals(5, report.daily().size());
    assertEquals("Light drizzle", report.daily().get(3).condition());

    // Unit conversion checks: 5.6 C -> 42.1 F; 14.0 km/h -> 8.7 mph
    assertEquals(42.1, Units.IMPERIAL.convertTemp(report.tempC()), 0.01);
    assertEquals(8.7, Units.IMPERIAL.convertWind(report.windKmh()), 0.01);
    String rendered = ReportFormatter.format(report, Units.IMPERIAL);
    assertTrue(rendered.contains("42.1 °F"));
    assertTrue(rendered.contains("8.7 mph"));

    // Unknown city and malformed JSON rejected cleanly
    assertThrows(
        WeatherException.class,
        () -> GeocodingService.parseResponse("{\"generationtime_ms\":0.1}", "Nowhere"));
    assertThrows(
        WeatherException.class, () -> GeocodingService.parseResponse("{not json!", "Bad"));
    assertThrows(
        WeatherException.class,
        () -> ForecastService.parseForecastJson("{\"broken\":true}", ukLondon, Instant.now()));
  }

  @Test
  void retries429Then500Then200WithExponentialBackoffAndNoRealSleep() throws IOException {
    String okBody = readFixture("forecast_london.json");
    Deque<HttpGateway.Response> responses =
        new ArrayDeque<>(
            List.of(
                new HttpGateway.Response(429, "rate limit"),
                new HttpGateway.Response(500, "server error"),
                new HttpGateway.Response(200, okBody)));
    List<Long> sleepDelays = new ArrayList<>();
    RetryHttpExecutor exec =
        new RetryHttpExecutor(
            url -> responses.removeFirst(), sleepDelays::add, 3, 500L);

    String result = exec.getWithRetry("https://api.open-meteo.com/v1/forecast");
    assertEquals(okBody, result);
    assertEquals(List.of(500L, 1000L), sleepDelays);
  }

  @Test
  void enforcesTenMinuteCacheTtlAndServesStaleCacheWithNoticeWhenOffline(@TempDir Path cacheDir)
      throws IOException {
    String geoJson = readFixture("geocode_london.json");
    String forecastJson = readFixture("forecast_london.json");

    MutableClock clock = new MutableClock(Instant.parse("2026-11-25T19:00:00Z"));
    AtomicInteger networkCalls = new AtomicInteger(0);
    boolean[] offline = {false};

    HttpGateway fakeGateway =
        url -> {
          networkCalls.incrementAndGet();
          if (offline[0]) {
            throw new IOException("Connection timed out");
          }
          if (url.contains("geocoding-api")) {
            return new HttpGateway.Response(200, geoJson);
          }
          return new HttpGateway.Response(200, forecastJson);
        };

    RetryHttpExecutor exec = new RetryHttpExecutor(fakeGateway, ms -> {}, 1, 100L);
    ForecastService service =
        new ForecastService(
            new GeocodingService(exec), exec, new WeatherCache(cacheDir, clock), clock);

    // First call hits network (2 calls: geocode + forecast)
    WeatherReport live = service.getForecastForCity("London", 1, list -> list.get(0));
    assertFalse(live.fromCache());
    assertEquals(2, networkCalls.get());

    // 5 minutes later -> fresh cache hit, zero extra HTTP calls
    clock.advanceSeconds(300);
    WeatherReport cached = service.getForecastForCity("London", 1, list -> list.get(0));
    assertTrue(cached.fromCache());
    assertFalse(cached.staleFallback());
    assertEquals(2, networkCalls.get());

    // 6 more minutes (total 11 minutes > 10m TTL) while offline -> falls back to stale cache
    clock.advanceSeconds(360);
    offline[0] = true;
    WeatherReport stale = service.getForecastForCity("London", 1, list -> list.get(0));
    assertTrue(stale.fromCache());
    assertTrue(stale.staleFallback());
    assertTrue(stale.fallbackNotice().contains("stale cached forecast"));
  }
}
