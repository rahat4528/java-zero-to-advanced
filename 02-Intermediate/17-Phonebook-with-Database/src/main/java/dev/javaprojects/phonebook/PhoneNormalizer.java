package dev.javaprojects.phonebook;

/**
 * Normalizes international and local telephone strings into canonical comparable keys for duplicate
 * detection and digit-based search.
 */
public final class PhoneNormalizer {
  private PhoneNormalizer() {}

  /**
   * Normalizes international prefixes ({@code +} or {@code 00}) and strips formatting characters
   * while optionally converting bare local numbers via a configured default country code (digits).
   */
  public static String normalize(String rawPhone, String defaultCountryCode) {
    if (rawPhone == null || rawPhone.isBlank()) {
      throw new PhonebookException("Phone number must not be blank");
    }
    String trimmed = rawPhone.trim();
    boolean hasPlus = trimmed.startsWith("+");
    final StringBuilder digits = new StringBuilder();
    for (int index = 0; index < trimmed.length(); index++) {
      char ch = trimmed.charAt(index);
      if (ch >= '0' && ch <= '9') {
        digits.append(ch);
      } else if (Character.isLetter(ch)) {
        throw new PhonebookException("Phone number contains non-digit characters: " + rawPhone);
      }
    }
    String rawDigits = digits.toString();
    if (rawDigits.length() < 3) {
      throw new PhonebookException("Phone number has too few digits: " + rawPhone);
    }
    if (hasPlus) {
      return "+" + rawDigits;
    }
    if (trimmed.startsWith("00") && rawDigits.length() > 4) {
      return "+" + rawDigits.substring(2);
    }
    if (defaultCountryCode != null && !defaultCountryCode.isBlank()) {
      String countryDigits = defaultCountryCode.replaceAll("\\D", "");
      String localDigits = rawDigits.startsWith("0") ? rawDigits.substring(1) : rawDigits;
      if (!countryDigits.isEmpty() && !localDigits.isEmpty()) {
        return "+" + countryDigits + localDigits;
      }
    }
    return rawDigits;
  }

  /** Extracts digits only for substring number search queries (returns empty string if none). */
  public static String digitsOnly(String query) {
    if (query == null) {
      return "";
    }
    final StringBuilder sb = new StringBuilder();
    for (int index = 0; index < query.length(); index++) {
      char ch = query.charAt(index);
      if (ch >= '0' && ch <= '9') {
        sb.append(ch);
      }
    }
    return sb.toString();
  }
}
