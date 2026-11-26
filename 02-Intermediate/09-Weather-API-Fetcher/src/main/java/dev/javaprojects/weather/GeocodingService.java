package dev.javaprojects.weather;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Queries and parses Open-Meteo geocoding search responses into candidate {@link GeoLocation}s. */
public final class GeocodingService {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String BASE_URL = "https://geocoding-api.open-meteo.com/v1/search";

  private final RetryHttpExecutor httpExecutor;

  /** Constructs geocoding service using {@code httpExecutor}. */
  public GeocodingService(RetryHttpExecutor httpExecutor) {
    this.httpExecutor = Objects.requireNonNull(httpExecutor, "httpExecutor must not be null");
  }

  /** Looks up candidate locations for city query {@code cityName}. */
  public List<GeoLocation> searchCity(String cityName) {
    if (cityName == null || cityName.isBlank()) {
      throw new WeatherException("City name must not be blank");
    }
    String encoded = URLEncoder.encode(cityName.trim(), StandardCharsets.UTF_8);
    String url = BASE_URL + "?name=" + encoded + "&count=5&language=en&format=json";
    String json = httpExecutor.getWithRetry(url);
    return parseResponse(json, cityName.trim());
  }

  /** Parses committed or live geocoding JSON payloads into validated {@link GeoLocation}s. */
  public static List<GeoLocation> parseResponse(String json, String query) {
    if (json == null || json.isBlank()) {
      throw new WeatherException("Empty geocoding JSON response");
    }
    try {
      JsonNode root = MAPPER.readTree(json);
      if (root == null || !root.isObject()) {
        throw new WeatherException("Malformed geocoding JSON root");
      }
      JsonNode results = root.get("results");
      if (results == null || !results.isArray() || results.isEmpty()) {
        throw new WeatherException("No matching city found for: " + query);
      }
      List<GeoLocation> list = new ArrayList<>(results.size());
      for (JsonNode node : results) {
        if (!node.hasNonNull("name")
            || !node.hasNonNull("latitude")
            || !node.hasNonNull("longitude")) {
          throw new WeatherException("Incomplete location record in geocoding JSON");
        }
        long id = node.path("id").asLong(0L);
        String name = node.get("name").asText();
        String admin1 = node.path("admin1").asText("");
        String country = node.path("country").asText("");
        double lat = node.get("latitude").asDouble();
        double lon = node.get("longitude").asDouble();
        String tz = node.path("timezone").asText("UTC");
        list.add(new GeoLocation(id, name, admin1, country, lat, lon, tz));
      }
      return List.copyOf(list);
    } catch (JsonProcessingException ex) {
      throw new WeatherException("Malformed geocoding JSON: " + ex.getMessage(), ex);
    }
  }
}
