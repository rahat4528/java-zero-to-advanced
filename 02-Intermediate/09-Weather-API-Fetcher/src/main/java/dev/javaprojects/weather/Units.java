package dev.javaprojects.weather;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Display unit system with deterministic conversions from canonical metric values. */
public enum Units {
  METRIC("°C", "km/h"),
  IMPERIAL("°F", "mph");

  private final String tempSymbol;
  private final String windSymbol;

  Units(String tempSymbol, String windSymbol) {
    this.tempSymbol = tempSymbol;
    this.windSymbol = windSymbol;
  }

  /** Parses CLI {@code --units} argument (`metric` or `imperial`). */
  public static Units parse(String raw) {
    if (raw == null) {
      throw new WeatherException("Units must not be null");
    }
    return switch (raw.trim().toLowerCase(Locale.ROOT)) {
      case "metric" -> METRIC;
      case "imperial" -> IMPERIAL;
      default ->
          throw new WeatherException("Unknown units (expected metric or imperial): " + raw);
    };
  }

  /** Converts Celsius into target display scale rounded to 1 decimal ({@code HALF_UP}). */
  public double convertTemp(double celsius) {
    double val = this == METRIC ? celsius : (celsius * 9.0 / 5.0 + 32.0);
    return BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP).doubleValue();
  }

  /** Converts km/h wind speed into target display scale rounded to 1 decimal. */
  public double convertWind(double kmh) {
    double val = this == METRIC ? kmh : (kmh * 0.621371);
    return BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP).doubleValue();
  }

  /** Returns {@code °C} or {@code °F}. */
  public String tempSymbol() {
    return tempSymbol;
  }

  /** Returns {@code km/h} or {@code mph}. */
  public String windSymbol() {
    return windSymbol;
  }
}
