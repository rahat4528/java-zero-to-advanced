package dev.javaprojects.resumebuilder;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Validates {@link ResumeProfile} quality checks: missing core sections, reversed start/end dates,
 * bullet lengths exceeding 200 characters, and missing or invalid email addresses.
 */
public final class Validator {
  /** Maximum recommended bullet character count before emitting a conciseness warning. */
  public static final int MAX_BULLET_LENGTH = 200;

  private Validator() {}

  /** Evaluates all validation checks and returns ordered human-readable issues/warnings. */
  public static List<String> validate(ResumeProfile profile) {
    Objects.requireNonNull(profile, "profile must not be null");
    List<String> warnings = new ArrayList<>();

    if (profile.personal().fullName().isBlank()) {
      warnings.add("Missing full name in personal info.");
    }
    if (profile.personal().email().isBlank()) {
      warnings.add("Missing email address in personal info.");
    } else if (!looksLikeEmail(profile.personal().email())) {
      warnings.add("Email format appears invalid: " + profile.personal().email());
    }
    if (profile.summary().isBlank()) {
      warnings.add("Missing professional summary section.");
    }
    if (profile.experience().isEmpty()) {
      warnings.add("Missing experience entries.");
    }
    if (profile.education().isEmpty()) {
      warnings.add("Missing education entries.");
    }
    if (profile.skills().isEmpty()) {
      warnings.add("Missing skills list.");
    }

    for (int i = 0; i < profile.experience().size(); i++) {
      ResumeProfile.ExperienceItem exp = profile.experience().get(i);
      if (isEndBeforeStart(exp.start(), exp.end())) {
        warnings.add(
            "Experience #"
                + (i + 1)
                + " ("
                + exp.company()
                + ") has end date '"
                + exp.end()
                + "' before start date '"
                + exp.start()
                + "'.");
      }
      for (int b = 0; b < exp.bullets().size(); b++) {
        String bullet = exp.bullets().get(b);
        if (bullet.length() > MAX_BULLET_LENGTH) {
          warnings.add(
              "Experience #"
                  + (i + 1)
                  + " bullet #"
                  + (b + 1)
                  + " exceeds "
                  + MAX_BULLET_LENGTH
                  + " chars ("
                  + bullet.length()
                  + ").");
        }
      }
    }

    for (int i = 0; i < profile.education().size(); i++) {
      ResumeProfile.EducationItem edu = profile.education().get(i);
      if (isEndBeforeStart(edu.start(), edu.end())) {
        warnings.add(
            "Education #"
                + (i + 1)
                + " ("
                + edu.institution()
                + ") has end date '"
                + edu.end()
                + "' before start date '"
                + edu.start()
                + "'.");
      }
    }
    return List.copyOf(warnings);
  }

  /**
   * Checks whether {@code end} represents a calendar period strictly earlier than {@code start}.
   */
  public static boolean isEndBeforeStart(String start, String end) {
    if (start == null || start.isBlank() || end == null || end.isBlank()) {
      return false;
    }
    if ("present".equalsIgnoreCase(end.trim())) {
      return false;
    }
    YearMonth startYm = parseFlexibleYearMonth(start.trim());
    YearMonth endYm = parseFlexibleYearMonth(end.trim());
    if (startYm == null || endYm == null) {
      return false;
    }
    return endYm.isBefore(startYm);
  }

  private static YearMonth parseFlexibleYearMonth(String raw) {
    try {
      if (raw.matches("\\d{4}-\\d{2}")) {
        return YearMonth.parse(raw);
      }
      if (raw.matches("\\d{4}-\\d{2}-\\d{2}")) {
        return YearMonth.parse(raw.substring(0, 7));
      }
      if (raw.matches("\\d{4}")) {
        return YearMonth.of(Integer.parseInt(raw), 1);
      }
      String[] parts = raw.split("\\s+");
      if (parts.length == 2 && parts[1].matches("\\d{4}")) {
        int month = parseMonthName(parts[0]);
        if (month > 0) {
          return YearMonth.of(Integer.parseInt(parts[1]), month);
        }
      }
    } catch (DateTimeParseException | NumberFormatException ignored) {
      return null;
    }
    return null;
  }

  private static int parseMonthName(String tok) {
    return switch (tok.toLowerCase(Locale.ROOT)) {
      case "jan", "january" -> 1;
      case "feb", "february" -> 2;
      case "mar", "march" -> 3;
      case "apr", "april" -> 4;
      case "may" -> 5;
      case "jun", "june" -> 6;
      case "jul", "july" -> 7;
      case "aug", "august" -> 8;
      case "sep", "sept", "september" -> 9;
      case "oct", "october" -> 10;
      case "nov", "november" -> 11;
      case "dec", "december" -> 12;
      default -> -1;
    };
  }

  private static boolean looksLikeEmail(String email) {
    int at = email.indexOf('@');
    int dot = email.lastIndexOf('.');
    return at > 0 && dot > at + 1 && dot < email.length() - 1 && !email.contains(" ");
  }
}
