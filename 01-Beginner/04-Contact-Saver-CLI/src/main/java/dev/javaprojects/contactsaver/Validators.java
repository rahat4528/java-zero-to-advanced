package dev.javaprojects.contactsaver;

import java.util.Objects;
import java.util.regex.Pattern;

/** Input validation helpers for contact names, phone numbers, and optional emails. */
public final class Validators {
  private static final Pattern PHONE_CHARS = Pattern.compile("^[0-9 +\\-()]+$");
  private static final Pattern EMAIL_PATTERN =
      Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

  private Validators() {}

  /** Ensures a contact name is non-null and non-blank. */
  public static String requireValidName(String name) {
    Objects.requireNonNull(name, "name must not be null");
    String trimmed = name.trim();
    if (trimmed.isEmpty()) {
      throw new ContactValidationException("Contact name is required");
    }
    return trimmed;
  }

  /**
   * Validates that a phone string uses only digits, spaces, {@code +}, {@code -}, or parentheses
   * and contains 7 to 15 digits.
   */
  public static String requireValidPhone(String phone) {
    Objects.requireNonNull(phone, "phone must not be null");
    String trimmed = phone.trim();
    if (trimmed.isEmpty() || !PHONE_CHARS.matcher(trimmed).matches()) {
      throw new ContactValidationException(
          "Phone may contain only digits, spaces, '+', '-', and parentheses");
    }
    String digits = normalizeDigits(trimmed);
    if (digits.length() < 7 || digits.length() > 15) {
      throw new ContactValidationException("Phone must contain between 7 and 15 digits");
    }
    return trimmed;
  }

  /** Extracts digits only for duplicate phone comparison. */
  public static String normalizeDigits(String phone) {
    if (phone == null) {
      return "";
    }
    StringBuilder digits = new StringBuilder();
    for (int i = 0; i < phone.length(); i++) {
      char ch = phone.charAt(i);
      if (ch >= '0' && ch <= '9') {
        digits.append(ch);
      }
    }
    return digits.toString();
  }

  /** Validates an optional email address (blank is allowed). */
  public static String validateOptionalEmail(String email) {
    if (email == null) {
      return "";
    }
    String trimmed = email.trim();
    if (trimmed.isEmpty()) {
      return "";
    }
    if (!EMAIL_PATTERN.matcher(trimmed).matches()) {
      throw new ContactValidationException("Invalid email format: '" + trimmed + "'");
    }
    return trimmed;
  }
}
