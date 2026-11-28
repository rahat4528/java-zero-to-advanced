package dev.javaprojects.hotelbooking;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Exact integer minor-unit currency value ({@code long} cents) with banker's rounding helpers. */
public record Money(long cents) {

  /** Applies multiplier cleanly rounded to nearest minor unit via {@code HALF_EVEN}. */
  public static long multiplyRounded(long baseCents, BigDecimal multiplier) {
    return BigDecimal.valueOf(baseCents)
        .multiply(multiplier)
        .setScale(0, RoundingMode.HALF_EVEN)
        .longValueExact();
  }

  /** Applies integer percentage cleanly rounded to nearest minor unit via {@code HALF_EVEN}. */
  public static long percentOf(long baseCents, int percent) {
    if (percent == 0 || baseCents == 0) {
      return 0L;
    }
    return BigDecimal.valueOf(baseCents)
        .multiply(BigDecimal.valueOf(percent))
        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_EVEN)
        .longValueExact();
  }

  /** Formats cents as standard USD decimal string. */
  public String formatUsd() {
    return "$" + BigDecimal.valueOf(cents, 2).toPlainString();
  }
}
