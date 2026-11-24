package dev.javaprojects.library;

import java.util.Locale;
import java.util.Objects;

/** Validates and normalizes ISBN-10 and ISBN-13 identifiers with checksum verification. */
public final class IsbnValidator {
  private IsbnValidator() {}

  /** Normalizes hyphens/spaces and validates ISBN-10 or ISBN-13 checksums. */
  public static String normalizeAndValidate(String rawIsbn) {
    Objects.requireNonNull(rawIsbn, "ISBN must not be null");
    String cleaned = rawIsbn.replace("-", "").replace(" ", "").trim().toUpperCase(Locale.ROOT);
    if (cleaned.length() == 10 && isValidIsbn10(cleaned)) {
      return cleaned;
    }
    if (cleaned.length() == 13 && isValidIsbn13(cleaned)) {
      return cleaned;
    }
    throw new LibraryException("Invalid ISBN-10 or ISBN-13 checksum: '" + rawIsbn + "'");
  }

  /** Checks whether {@code isbn10} is a valid 10-character ISBN-10. */
  public static boolean isValidIsbn10(String isbn10) {
    if (isbn10 == null || isbn10.length() != 10) {
      return false;
    }
    int sum = 0;
    for (int i = 0; i < 10; i++) {
      char ch = isbn10.charAt(i);
      int digit;
      if (i == 9 && (ch == 'X' || ch == 'x')) {
        digit = 10;
      } else if (ch >= '0' && ch <= '9') {
        digit = ch - '0';
      } else {
        return false;
      }
      sum += digit * (10 - i);
    }
    return sum % 11 == 0;
  }

  /** Checks whether {@code isbn13} is a valid 13-digit ISBN-13. */
  public static boolean isValidIsbn13(String isbn13) {
    if (isbn13 == null || isbn13.length() != 13) {
      return false;
    }
    int sum = 0;
    for (int i = 0; i < 13; i++) {
      char ch = isbn13.charAt(i);
      if (ch < '0' || ch > '9') {
        return false;
      }
      int digit = ch - '0';
      sum += (i % 2 == 0) ? digit : digit * 3;
    }
    return sum % 10 == 0;
  }
}
