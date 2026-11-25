package dev.javaprojects.emailvalidator;

import java.util.Objects;

/** Result of validating an email format string with reason code and explanation. */
public record ValidationResult(boolean valid, ReasonCode reasonCode, String message) {
  /** Validates non-null components. */
  public ValidationResult {
    Objects.requireNonNull(reasonCode, "reasonCode must not be null");
    Objects.requireNonNull(message, "message must not be null");
  }
}
