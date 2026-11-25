package dev.javaprojects.tempconverter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure thermodynamic temperature conversions across Celsius, Fahrenheit, Kelvin, and Rankine with
 * absolute-zero validation.
 */
public final class TemperatureConverter {
  private static final double KELVIN_OFFSET = 273.15;
  private static final double RANKINE_OFFSET = 459.67;

  private TemperatureConverter() {}

  /** Supported temperature scales. */
  public enum Scale {
    CELSIUS("°C"),
    FAHRENHEIT("°F"),
    KELVIN("K"),
    RANKINE("°R");

    private final String symbol;

    Scale(String symbol) {
      this.symbol = symbol;
    }

    /** Returns the short unit symbol. */
    public String symbol() {
      return symbol;
    }
  }

  /** Converts a temperature in {@code scale} to all four scales after validating absolute zero. */
  public static TemperatureReading convertFrom(Scale scale, double value) {
    Objects.requireNonNull(scale, "scale must not be null");
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException("Temperature must be a finite number");
    }
    double kelvin = toKelvin(scale, value);
    if (kelvin < -1e-9) {
      throw new IllegalArgumentException(
          "Below absolute zero (0 K / -273.15 °C / -459.67 °F / 0 °R)");
    }
    double safeKelvin = Math.max(0.0, kelvin);
    double celsius = safeKelvin - KELVIN_OFFSET;
    double fahrenheit = (celsius * 9.0 / 5.0) + 32.0;
    double rankine = safeKelvin * 9.0 / 5.0;
    return new TemperatureReading(celsius, fahrenheit, safeKelvin, rankine);
  }

  /** Formats a numeric temperature with {@code precision} (0–6) decimal places. */
  public static String format(double value, int precision) {
    if (precision < 0 || precision > 6) {
      throw new IllegalArgumentException("Precision must be between 0 and 6");
    }
    double clean = Math.abs(value) < 1e-12 ? 0.0 : value;
    BigDecimal bd = BigDecimal.valueOf(clean).setScale(precision, RoundingMode.HALF_UP);
    return String.format(Locale.ROOT, "%." + precision + "f", bd.doubleValue());
  }

  private static double toKelvin(Scale scale, double value) {
    return switch (scale) {
      case CELSIUS -> value + KELVIN_OFFSET;
      case FAHRENHEIT -> (value + RANKINE_OFFSET) * 5.0 / 9.0;
      case KELVIN -> value;
      case RANKINE -> value * 5.0 / 9.0;
    };
  }

  /** Immutable snapshot of equivalent readings across all four temperature scales. */
  public record TemperatureReading(
      double celsius, double fahrenheit, double kelvin, double rankine) {
    /** Returns the numeric value for the requested {@code scale}. */
    public double valueFor(Scale scale) {
      return switch (scale) {
        case CELSIUS -> celsius;
        case FAHRENHEIT -> fahrenheit;
        case KELVIN -> kelvin;
        case RANKINE -> rankine;
      };
    }

    /** Formats a summary line across all four scales at {@code precision}. */
    public String formatSummary(int precision) {
      return format(celsius, precision)
          + " °C = "
          + format(fahrenheit, precision)
          + " °F = "
          + format(kelvin, precision)
          + " K = "
          + format(rankine, precision)
          + " °R";
    }
  }
}
