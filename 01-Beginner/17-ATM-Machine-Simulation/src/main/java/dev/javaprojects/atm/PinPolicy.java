package dev.javaprojects.atm;

import java.util.Objects;

/** Enforces 4-digit PIN rules for simulated ATM accounts. */
public final class PinPolicy {
  private PinPolicy() {}

  /** Validates that {@code pin} consists of exactly 4 ASCII digits. */
  public static String requireValidFormat(String pin) {
    Objects.requireNonNull(pin, "PIN must not be null");
    String trimmed = pin.trim();
    if (trimmed.length() != 4) {
      throw new AtmException("PIN must be exactly 4 digits");
    }
    for (int i = 0; i < 4; i++) {
      char ch = trimmed.charAt(i);
      if (ch < '0' || ch > '9') {
        throw new AtmException("PIN must contain only digits 0-9");
      }
    }
    return trimmed;
  }

  /**
   * Validates a new PIN: must be 4 digits, differ from {@code currentPin}, and not consist of four
   * identical digits.
   */
  public static String validateNewPin(String newPin, String currentPin) {
    String formatted = requireValidFormat(newPin);
    Objects.requireNonNull(currentPin, "currentPin must not be null");
    if (formatted.equals(currentPin.trim())) {
      throw new AtmException("New PIN must differ from the current PIN");
    }
    boolean allEqual =
        formatted.charAt(0) == formatted.charAt(1)
            && formatted.charAt(1) == formatted.charAt(2)
            && formatted.charAt(2) == formatted.charAt(3);
    if (allEqual) {
      throw new AtmException("New PIN cannot have all identical digits (e.g. 1111)");
    }
    return formatted;
  }
}
