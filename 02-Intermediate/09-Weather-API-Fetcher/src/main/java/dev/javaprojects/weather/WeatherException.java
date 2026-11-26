package dev.javaprojects.weather;

/** Domain exception for HTTP, geocoding, JSON parsing, and cache failures. */
public final class WeatherException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with a descriptive message. */
  public WeatherException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public WeatherException(String message, Throwable cause) {
    super(message, cause);
  }
}
