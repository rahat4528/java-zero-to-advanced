package dev.javaprojects.unitconverter;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Table entry defining a linear unit as an exact rational factor relative to its category base
 * unit ({@code numerator / denominator}).
 */
public record UnitDefinition(
    UnitCategory category,
    String canonicalCode,
    String displayName,
    BigDecimal factorNumerator,
    BigDecimal factorDenominator,
    List<String> aliases) {
  /** Validates unit definition invariants. */
  public UnitDefinition {
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(canonicalCode, "canonicalCode must not be null");
    Objects.requireNonNull(displayName, "displayName must not be null");
    Objects.requireNonNull(factorNumerator, "factorNumerator must not be null");
    Objects.requireNonNull(factorDenominator, "factorDenominator must not be null");
    Objects.requireNonNull(aliases, "aliases must not be null");
    if (factorNumerator.compareTo(BigDecimal.ZERO) <= 0
        || factorDenominator.compareTo(BigDecimal.ZERO) <= 0) {
      throw new UnitConversionException("Unit factor must be positive");
    }
    aliases = List.copyOf(aliases);
  }
}
