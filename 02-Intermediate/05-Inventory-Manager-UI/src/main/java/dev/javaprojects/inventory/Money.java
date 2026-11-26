package dev.javaprojects.inventory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;

/** Immutable monetary amount stored strictly as minor units (cents). */
public record Money(long cents) {
  /** Zero monetary value. */
  public static final Money ZERO = new Money(0L);

  /** Parses decimal currency text (max 2 decimals, non-negative) into exact cents. */
  public static Money parseNonNegative(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new InventoryException("Price must not be blank");
    }
    String clean = raw.trim();
    if (clean.startsWith("$")) {
      clean = clean.substring(1).trim();
    }
    try {
      BigDecimal bd = new BigDecimal(clean);
      if (bd.signum() < 0) {
        throw new InventoryException("Price cannot be negative: " + raw);
      }
      if (bd.scale() > 2) {
        throw new InventoryException("Price may have at most 2 decimal places: " + raw);
      }
      long minorUnits = bd.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
      return new Money(minorUnits);
    } catch (NumberFormatException | ArithmeticException ex) {
      throw new InventoryException("Invalid price value: " + raw, ex);
    }
  }

  /** Returns the product {@code unitPrice * quantity} in cents with overflow protection. */
  public Money times(int quantity) {
    return new Money(Math.multiplyExact(cents, (long) quantity));
  }

  /** Returns the sum {@code this + other} with overflow protection. */
  public Money plus(Money other) {
    Objects.requireNonNull(other, "other must not be null");
    return new Money(Math.addExact(cents, other.cents));
  }

  /** Formats minor units cleanly as decimal currency string (e.g., {@code $12.50}). */
  public String format() {
    long abs = Math.abs(cents);
    String prefix = cents < 0 ? "-$" : "$";
    return String.format(Locale.ROOT, "%s%d.%02d", prefix, abs / 100L, abs % 100L);
  }

  /** Formats plain decimal without currency symbol for CSV export ({@code 12.50}). */
  public String toPlainDecimal() {
    long abs = Math.abs(cents);
    String prefix = cents < 0 ? "-" : "";
    return String.format(Locale.ROOT, "%s%d.%02d", prefix, abs / 100L, abs % 100L);
  }
}
