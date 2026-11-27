package dev.javaprojects.splitexpense;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Immutable monetary value strictly tracked in minor units (cents). */
public record Money(long cents) {
  /** Zero monetary value. */
  public static final Money ZERO = new Money(0L);

  /** Parses decimal currency text (max 2 decimal places) into exact cents. */
  public static Money parsePositive(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new SplitExpenseException("Amount must not be blank");
    }
    String clean = raw.trim();
    if (clean.startsWith("$")) {
      clean = clean.substring(1).trim();
    }
    try {
      BigDecimal bd = new BigDecimal(clean);
      if (bd.signum() <= 0) {
        throw new SplitExpenseException("Amount must be positive: " + raw);
      }
      if (bd.scale() > 2) {
        throw new SplitExpenseException("Amount cannot exceed 2 decimal places: " + raw);
      }
      return new Money(
          bd.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact());
    } catch (NumberFormatException | ArithmeticException ex) {
      throw new SplitExpenseException("Invalid currency amount: " + raw, ex);
    }
  }

  /** Formats signed cents neatly (e.g., {@code $12.34} or {@code -$5.00}). */
  public String format() {
    long abs = Math.abs(cents);
    String prefix = cents < 0 ? "-$" : "$";
    return String.format(Locale.ROOT, "%s%d.%02d", prefix, abs / 100L, abs % 100L);
  }

  /** Formats unsigned decimal without symbol for CSV export ({@code 12.34}). */
  public String plainDecimal() {
    long abs = Math.abs(cents);
    String prefix = cents < 0 ? "-" : "";
    return String.format(Locale.ROOT, "%s%d.%02d", prefix, abs / 100L, abs % 100L);
  }
}
