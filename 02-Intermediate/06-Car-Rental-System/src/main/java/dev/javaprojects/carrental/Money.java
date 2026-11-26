package dev.javaprojects.carrental;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Immutable currency helper storing minor units (cents) strictly as {@code long}. */
public record Money(long cents) {
  /** Formats minor units cleanly as USD decimal string (e.g., {@code $120.00}). */
  public String format() {
    long abs = Math.abs(cents);
    String prefix = cents < 0 ? "-$" : "$";
    return String.format(Locale.ROOT, "%s%d.%02d", prefix, abs / 100L, abs % 100L);
  }

  /** Multiplies cents by a percentage factor using {@link RoundingMode#HALF_UP}. */
  public Money scalePercent(int percent) {
    BigDecimal result =
        BigDecimal.valueOf(cents)
            .multiply(BigDecimal.valueOf(percent))
            .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
    return new Money(result.longValueExact());
  }
}
