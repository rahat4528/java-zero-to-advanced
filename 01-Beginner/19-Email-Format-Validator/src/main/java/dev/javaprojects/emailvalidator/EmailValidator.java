package dev.javaprojects.emailvalidator;

import java.util.regex.Pattern;

/**
 * Hand-written RFC-like email format parser paired with a {@link Pattern}-based regex validator
 * for comparison and batch auditing.
 */
public final class EmailValidator {
  /** Maximum permitted email length per RFC 5321/5322 address limits. */
  public static final int MAX_TOTAL_LENGTH = 254;

  /** Maximum permitted local-part length. */
  public static final int MAX_LOCAL_LENGTH = 64;

  /** Maximum permitted single domain label length. */
  public static final int MAX_LABEL_LENGTH = 63;

  private static final String ALLOWED_LOCAL_SYMBOLS = "!#$%&'*+-/=?^_`{|}~.";
  private static final Pattern REGEX_PATTERN =
      Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

  private EmailValidator() {}

  /**
   * Validates an email address using a strict hand-written parser (unquoted local parts, domain
   * label bounds, no IP literals).
   */
  public static ValidationResult validateHandWritten(String input) {
    if (input == null || input.isEmpty()) {
      return fail(ReasonCode.EMPTY_INPUT, "Email address cannot be empty.");
    }
    for (int i = 0; i < input.length(); i++) {
      if (Character.isWhitespace(input.charAt(i)) || input.charAt(i) < 32) {
        return fail(
            ReasonCode.WHITESPACE_NOT_ALLOWED, "Whitespace or control characters are not allowed.");
      }
    }
    if (input.length() > MAX_TOTAL_LENGTH) {
      return fail(
          ReasonCode.TOO_LONG_TOTAL,
          "Total length exceeds " + MAX_TOTAL_LENGTH + " characters (" + input.length() + ").");
    }

    int atIdx = input.indexOf('@');
    if (atIdx < 0) {
      return fail(ReasonCode.MISSING_AT, "Missing '@' separator.");
    }
    if (input.indexOf('@', atIdx + 1) >= 0) {
      return fail(ReasonCode.MULTIPLE_AT, "Multiple '@' characters are not allowed unquoted.");
    }

    String local = input.substring(0, atIdx);
    String domain = input.substring(atIdx + 1);

    ValidationResult localCheck = validateLocalPart(local);
    if (!localCheck.valid()) {
      return localCheck;
    }
    return validateDomainPart(domain);
  }

  /** Validates an email address using a standard {@link java.util.regex.Pattern}. */
  public static ValidationResult validateRegex(String input) {
    if (input == null || input.isEmpty()) {
      return fail(ReasonCode.EMPTY_INPUT, "Email address cannot be empty.");
    }
    if (REGEX_PATTERN.matcher(input).matches()) {
      return new ValidationResult(true, ReasonCode.VALID, "Matched regular expression pattern.");
    }
    return fail(ReasonCode.REGEX_MISMATCH, "Did not match regular expression pattern.");
  }

  private static ValidationResult validateLocalPart(String local) {
    if (local.isEmpty()) {
      return fail(ReasonCode.EMPTY_LOCAL, "Local part before '@' cannot be empty.");
    }
    if (local.length() > MAX_LOCAL_LENGTH) {
      return fail(
          ReasonCode.LOCAL_TOO_LONG,
          "Local part exceeds " + MAX_LOCAL_LENGTH + " characters (" + local.length() + ").");
    }
    if (local.startsWith("\"") || local.endsWith("\"")) {
      return fail(
          ReasonCode.UNSUPPORTED_QUOTED_LOCAL,
          "Quoted local parts are unsupported by this parser.");
    }
    if (local.charAt(0) == '.') {
      return fail(ReasonCode.LEADING_DOT_LOCAL, "Local part cannot start with '.'.");
    }
    if (local.charAt(local.length() - 1) == '.') {
      return fail(ReasonCode.TRAILING_DOT_LOCAL, "Local part cannot end with '.'.");
    }
    boolean prevDot = false;
    for (int i = 0; i < local.length(); i++) {
      char ch = local.charAt(i);
      if (ch == '.') {
        if (prevDot) {
          return fail(
              ReasonCode.CONSECUTIVE_DOTS_LOCAL,
              "Local part cannot contain consecutive dots ('..').");
        }
        prevDot = true;
      } else {
        prevDot = false;
        if (!isAllowedLocalChar(ch)) {
          return fail(
              ReasonCode.INVALID_LOCAL_CHAR, "Disallowed character '" + ch + "' in local part.");
        }
      }
    }
    return new ValidationResult(true, ReasonCode.VALID, "Valid local part.");
  }

  private static ValidationResult validateDomainPart(String domain) {
    if (domain.isEmpty()) {
      return fail(ReasonCode.EMPTY_DOMAIN, "Domain part after '@' cannot be empty.");
    }
    if (domain.startsWith("[") || domain.endsWith("]")) {
      return fail(
          ReasonCode.UNSUPPORTED_IP_LITERAL,
          "IP-literal domains ([...]) are unsupported by this validator.");
    }
    if (domain.charAt(0) == '.' || domain.charAt(domain.length() - 1) == '.') {
      return fail(
          ReasonCode.EMPTY_DOMAIN_LABEL, "Domain cannot start or end with a dot (empty label).");
    }
    String[] labels = domain.split("\\.", -1);
    if (labels.length < 2) {
      return fail(ReasonCode.MISSING_TLD, "Domain must include at least one '.' and a TLD.");
    }
    for (int i = 0; i < labels.length; i++) {
      String label = labels[i];
      if (label.isEmpty()) {
        return fail(ReasonCode.EMPTY_DOMAIN_LABEL, "Domain contains an empty label ('..').");
      }
      if (label.length() > MAX_LABEL_LENGTH) {
        return fail(
            ReasonCode.DOMAIN_LABEL_TOO_LONG,
            "Domain label '" + label + "' exceeds " + MAX_LABEL_LENGTH + " characters.");
      }
      if (label.charAt(0) == '-') {
        return fail(
            ReasonCode.LEADING_HYPHEN_LABEL,
            "Domain label '" + label + "' cannot start with '-'.");
      }
      if (label.charAt(label.length() - 1) == '-') {
        return fail(
            ReasonCode.TRAILING_HYPHEN_LABEL,
            "Domain label '" + label + "' cannot end with '-'.");
      }
      for (int j = 0; j < label.length(); j++) {
        char ch = label.charAt(j);
        if (!isAsciiAlnum(ch) && ch != '-') {
          return fail(
              ReasonCode.INVALID_DOMAIN_CHAR,
              "Disallowed character '" + ch + "' in domain label '" + label + "'.");
        }
      }
    }
    String tld = labels[labels.length - 1];
    if (tld.length() < 2 || !isAllAsciiLetters(tld)) {
      return fail(
          ReasonCode.INVALID_TLD,
          "Top-level domain '" + tld + "' must contain at least 2 ASCII letters.");
    }
    return new ValidationResult(true, ReasonCode.VALID, "Valid email format.");
  }

  private static boolean isAllowedLocalChar(char ch) {
    return isAsciiAlnum(ch) || ALLOWED_LOCAL_SYMBOLS.indexOf(ch) >= 0;
  }

  private static boolean isAsciiAlnum(char ch) {
    return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9');
  }

  private static boolean isAllAsciiLetters(String s) {
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (!((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z'))) {
        return false;
      }
    }
    return true;
  }

  private static ValidationResult fail(ReasonCode code, String msg) {
    return new ValidationResult(false, code, msg);
  }
}
