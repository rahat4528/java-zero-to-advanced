package dev.javaprojects.weather;

/** Candidate geographic location returned by the Open-Meteo geocoding API. */
public record GeoLocation(
    long id,
    String name,
    String admin1,
    String country,
    double latitude,
    double longitude,
    String timezone) {
  /** Formats a clean single-line location label for user selection prompts and banners. */
  public String displayLabel() {
    StringBuilder sb = new StringBuilder(name);
    if (admin1 != null && !admin1.isBlank()) {
      sb.append(", ").append(admin1);
    }
    if (country != null && !country.isBlank()) {
      sb.append(", ").append(country);
    }
    return sb.toString();
  }
}
