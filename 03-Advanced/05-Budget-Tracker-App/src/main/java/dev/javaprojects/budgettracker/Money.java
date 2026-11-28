package dev.javaprojects.budgettracker;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Exact minor-unit monetary value (signed cents) eliminating floating-point rounding drift. */
public record Money(long cents) {
  /** Formats signed cents as {@code $12.34} or {@code -$12.34}. */
  public String format() {
    boolean neg = cents < 0;
    long abs = Math.abs(cents);
    return String.format(
        Locale.ROOT, "%s$%d.%02d", neg ? "-" : "", abs / 100L, abs % 100L);
  }

  /** Parses decimal currency text cleanly into signed minor units (`HALF_UP`). */
  public static Money parseDollars(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new BudgetException("Money value must not be blank");
    }
    String clean = raw.trim().replace("$", "").replace(",", "");
    try {
      BigDecimal bd = new BigDecimal(clean);
      long minor = bd.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
      return new Money(minor);
    } catch (RuntimeException ex) {
      throw new BudgetException("Invalid monetary amount: " + raw, ex);
    }
  }
}
