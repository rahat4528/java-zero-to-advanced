package dev.javaprojects.unitconverter;

import java.math.BigDecimal;
import java.util.Objects;

/** Immutable record representing one executed conversion for display and history tracking. */
public record ConversionRecord(
    UnitCategory category,
    String fromCode,
    String toCode,
    BigDecimal inputValue,
    BigDecimal resultValue,
    String formattedResult) {
  /** Validates non-null record components. */
  public ConversionRecord {
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(fromCode, "fromCode must not be null");
    Objects.requireNonNull(toCode, "toCode must not be null");
    Objects.requireNonNull(inputValue, "inputValue must not be null");
    Objects.requireNonNull(resultValue, "resultValue must not be null");
    Objects.requireNonNull(formattedResult, "formattedResult must not be null");
  }

  /** Formats the conversion as a readable single line. */
  public String summaryLine() {
    return "["
        + category.displayName()
        + "] "
        + inputValue.stripTrailingZeros().toPlainString()
        + " "
        + fromCode
        + " = "
        + formattedResult
        + " "
        + toCode;
  }
}
