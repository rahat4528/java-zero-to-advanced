package dev.javaprojects.weather;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Coordinates geocoding, candidate selection, Open-Meteo forecast retrieval, 10-minute JSON
 * caching, retry handling, and offline stale-cache fallback.
 */
public final class ForecastService {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String FORECAST_URL_FMT =
      "https://api.open-meteo.com/v1/forecast"
          + "?latitude=%.5f&longitude=%.5f"
          + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,"
          + "weather_code,wind_speed_10m"
          + "&daily=weather_code,temperature_2m_max,temperature_2m_min,"
          + "precipitation_probability_max"
          + "&forecast_days=5&timezone=auto";

  private final GeocodingService geocodingService;
  private final RetryHttpExecutor httpExecutor;
  private final WeatherCache cache;
  private final Clock clock;

  /** Constructs forecast orchestrator with injectable gateway dependencies, cache, and clock. */
  public ForecastService(
      GeocodingService geocodingService,
      RetryHttpExecutor httpExecutor,
      WeatherCache cache,
      Clock clock) {
    this.geocodingService =
        Objects.requireNonNull(geocodingService, "geocodingService must not be null");
    this.httpExecutor = Objects.requireNonNull(httpExecutor, "httpExecutor must not be null");
    this.cache = Objects.requireNonNull(cache, "cache must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /**
   * Resolves {@code city} and fetches current conditions + 5-day forecast. Serves fresh cache
   * within TTL, otherwise queries live endpoints and falls back to stale cache if offline.
   */
  public WeatherReport getForecastForCity(
      String city,
      Integer pickOneBased,
      Function<List<GeoLocation>, GeoLocation> selector) {
    if (city == null || city.isBlank()) {
      throw new WeatherException("City query must not be blank");
    }
    String cleanCity = city.trim();
    String cityCacheKey = buildCityCacheKey(cleanCity, pickOneBased);

    Optional<WeatherReport> fresh = cache.findFresh(cityCacheKey);
    if (fresh.isPresent()) {
      return fresh.get();
    }

    try {
      List<GeoLocation> candidates = geocodingService.searchCity(cleanCity);
      GeoLocation chosen = pickCandidate(candidates, pickOneBased, selector);
      WeatherReport live = fetchByCoordinates(chosen);
      cache.put(cityCacheKey, live);
      return live;
    } catch (WeatherException ex) {
      if (isCandidateOrValidationError(ex)) {
        throw ex;
      }
      Optional<WeatherReport> stale = cache.findStale(cityCacheKey, ex.getMessage());
      if (stale.isPresent()) {
        return stale.get();
      }
      throw ex;
    }
  }

  /** Fetches and parses forecast JSON directly for an already resolved {@link GeoLocation}. */
  public WeatherReport fetchByCoordinates(GeoLocation location) {
    Objects.requireNonNull(location, "location must not be null");
    String url =
        String.format(
            Locale.ROOT, FORECAST_URL_FMT, location.latitude(), location.longitude());
    String json = httpExecutor.getWithRetry(url);
    return parseForecastJson(json, location, clock.instant());
  }

  /** Parses Open-Meteo `/v1/forecast` JSON payload against validated current & daily fields. */
  public static WeatherReport parseForecastJson(
      String json, GeoLocation location, java.time.Instant fetchedAtUtc) {
    if (json == null || json.isBlank()) {
      throw new WeatherException("Empty forecast JSON response");
    }
    try {
      JsonNode root = MAPPER.readTree(json);
      JsonNode current = root.get("current");
      JsonNode daily = root.get("daily");
      if (current == null || !current.isObject() || daily == null || !daily.isObject()) {
        throw new WeatherException("Forecast JSON missing required 'current' or 'daily' objects");
      }
      double tempC = requireNumber(current, "temperature_2m");
      double feelsLikeC = requireNumber(current, "apparent_temperature");
      int humidityPct = (int) Math.round(requireNumber(current, "relative_humidity_2m"));
      double windKmh = requireNumber(current, "wind_speed_10m");
      int code = (int) requireNumber(current, "weather_code");

      JsonNode times = daily.get("time");
      JsonNode codes = daily.get("weather_code");
      JsonNode maxes = daily.get("temperature_2m_max");
      JsonNode mins = daily.get("temperature_2m_min");
      JsonNode precips = daily.get("precipitation_probability_max");
      if (times == null
          || !times.isArray()
          || codes == null
          || maxes == null
          || mins == null
          || times.isEmpty()) {
        throw new WeatherException("Forecast JSON missing 'daily' forecast arrays");
      }

      int count =
          Math.min(
              times.size(), Math.min(codes.size(), Math.min(maxes.size(), mins.size())));
      List<DailyForecast> days = new ArrayList<>(count);
      for (int i = 0; i < count; i++) {
        LocalDate date = LocalDate.parse(times.get(i).asText());
        int dayCode = codes.get(i).asInt();
        double minT = mins.get(i).asDouble();
        double maxT = maxes.get(i).asDouble();
        int precip = precips != null && i < precips.size() ? precips.get(i).asInt(0) : 0;
        days.add(
            new DailyForecast(
                date, dayCode, WeatherCodeMap.describe(dayCode), minT, maxT, precip));
      }
      return new WeatherReport(
          location,
          fetchedAtUtc,
          tempC,
          feelsLikeC,
          humidityPct,
          windKmh,
          code,
          WeatherCodeMap.describe(code),
          days,
          false,
          false,
          "");
    } catch (JsonProcessingException | IllegalArgumentException ex) {
      throw new WeatherException("Malformed forecast JSON: " + ex.getMessage(), ex);
    }
  }

  private static GeoLocation pickCandidate(
      List<GeoLocation> candidates,
      Integer pickOneBased,
      Function<List<GeoLocation>, GeoLocation> selector) {
    if (candidates.size() == 1) {
      return candidates.get(0);
    }
    if (pickOneBased != null) {
      int idx = pickOneBased - 1;
      if (idx < 0 || idx >= candidates.size()) {
        throw new WeatherException(
            "City selection index --pick "
                + pickOneBased
                + " out of range (1.."
                + candidates.size()
                + ")");
      }
      return candidates.get(idx);
    }
    Objects.requireNonNull(selector, "selector required when multiple locations match");
    return selector.apply(candidates);
  }

  private static String buildCityCacheKey(String city, Integer pickOneBased) {
    return city.toLowerCase(Locale.ROOT) + "|pick=" + (pickOneBased == null ? 1 : pickOneBased);
  }

  private static boolean isCandidateOrValidationError(WeatherException ex) {
    String msg = ex.getMessage();
    if (msg == null) {
      return false;
    }
    return msg.startsWith("No matching city found")
        || msg.startsWith("City selection index")
        || msg.startsWith("Malformed");
  }

  private static double requireNumber(JsonNode obj, String field) {
    JsonNode node = obj.get(field);
    if (node == null || !node.isNumber()) {
      throw new WeatherException("Missing or non-numeric field '" + field + "' in forecast JSON");
    }
    return node.asDouble();
  }
}
