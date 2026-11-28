package dev.javaprojects.banking;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Exact integer minor-unit currency value ({@code long} cents) with banker's rounding interest math. */
public record Money(long cents) {

  /** Formats minor units cleanly as signed decimal string (e.g. {@code 12.34}). */
  public String formatDecimal() {
    return BigDecimal.valueOf(cents, 2).toPlainString();
  }

  /** Returns monthly compound-free simple interest in cents using explicit {@code HALF_EVEN}. */
  public static long computeMonthlyInterestCents(long principalCents, int apyBasisPoints) {
    if (principalCents <= 0 || apyBasisPoints <= 0) {
      return 0L;
    }
    BigDecimal principal = BigDecimal.valueOf(principalCents);
    BigDecimal annualRate = BigDecimal.valueOf(apyBasisPoints).divide(BigDecimal.valueOf(10_000));
    BigDecimal monthly =
        principal
            .multiply(annualRate)
            .divide(BigDecimal.valueOf(12), 0, RoundingMode.HALF_EVEN);
    return monthly.longValueExact();
  }
}
