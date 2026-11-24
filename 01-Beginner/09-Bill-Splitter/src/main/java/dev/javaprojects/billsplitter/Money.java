package dev.javaprojects.billsplitter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;

/**
 * Immutable money value stored strictly in minor units (cents) with deterministic decimal parsing
 * and formatting.
 */
public record Money(long cents) {
  /** Zero dollars/cents constant. */
  public static final Money ZERO = new Money(0L);

  /** Parses decimal currency text (up to 2 decimal places, non-negative) into cents. */
  public static Money parseNonNegative(String text) {
    Objects.requireNonNull(text, "amount text must not be null");
    String trimmed = text.trim();
    if (trimmed.isEmpty()) {
      throw new BillValidationException("Amount cannot be empty");
    }
    BigDecimal decimal;
    try {
      decimal = new BigDecimal(trimmed);
    } catch (NumberFormatException ex) {
      throw new BillValidationException("Invalid decimal money amount: '" + trimmed + "'");
    }
    if (decimal.compareTo(BigDecimal.ZERO) < 0) {
      throw new BillValidationException("Money amount cannot be negative: " + trimmed);
    }
    if (decimal.scale() > 2) {
      throw new BillValidationException("Amount may have at most 2 decimal places: " + trimmed);
    }
    BigDecimal minorUnits = decimal.movePointRight(2);
    try {
      return new Money(minorUnits.longValueExact());
    } catch (ArithmeticException ex) {
      throw new BillValidationException("Amount exceeds supported range: " + trimmed);
    }
  }

  /** Applies a percentage (for example 8.5%) to this amount rounded half-up to nearest cent. */
  public Money percentageOf(BigDecimal percent) {
    Objects.requireNonNull(percent, "percent must not be null");
    BigDecimal raw =
        BigDecimal.valueOf(cents)
            .multiply(percent)
            .divide(new BigDecimal("100"), 0, RoundingMode.HALF_UP);
    return new Money(raw.longValueExact());
  }

  /** Adds two money values safely. */
  public Money plus(Money other) {
    Objects.requireNonNull(other, "other must not be null");
    return new Money(Math.addExact(this.cents, other.cents));
  }

  /** Formats minor units as {@code D.CC} using {@link Locale#ROOT}. */
  public String format() {
    long abs = Math.abs(cents);
    long major = abs / 100L;
    long minor = abs % 100L;
    return String.format(Locale.ROOT, "%s%d.%02d", cents < 0 ? "-" : "", major, minor);
  }
}
