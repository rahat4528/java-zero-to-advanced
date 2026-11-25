package dev.javaprojects.calendar;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Objects;

/** Strict date/time parsing and calendar math utilities. */
public final class EventParser {
  private static final DateTimeFormatter STRICT_DATE =
      DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
  private static final DateTimeFormatter STRICT_TIME =
      DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(ResolverStyle.STRICT);

  private EventParser() {}

  /** Parses an ISO {@code yyyy-MM-dd} date strictly (rejecting invalid leap days). */
  public static LocalDate parseDate(String raw) {
    Objects.requireNonNull(raw, "date text must not be null");
    String trimmed = raw.trim();
    try {
      return LocalDate.parse(trimmed, STRICT_DATE);
    } catch (DateTimeParseException ex) {
      throw new CalendarEventException("Invalid date (expected yyyy-MM-dd): '" + trimmed + "'");
    }
  }

  /** Parses an optional {@code HH:mm} time string, returning {@code null} when blank. */
  public static LocalTime parseOptionalTime(String raw) {
    if (raw == null || raw.trim().isEmpty()) {
      return null;
    }
    String trimmed = raw.trim();
    try {
      return LocalTime.parse(trimmed, STRICT_TIME);
    } catch (DateTimeParseException ex) {
      throw new CalendarEventException("Invalid time (expected HH:mm): '" + trimmed + "'");
    }
  }

  /** Parses {@code yyyy-MM} into a {@link YearMonth}. */
  public static YearMonth parseYearMonth(String raw) {
    Objects.requireNonNull(raw, "year-month must not be null");
    String trimmed = raw.trim();
    try {
      return YearMonth.parse(trimmed);
    } catch (DateTimeParseException ex) {
      throw new CalendarEventException("Invalid month (expected yyyy-MM): '" + trimmed + "'");
    }
  }

  /** Returns {@code true} if {@code year} is a Gregorian leap year. */
  public static boolean isLeapYear(int year) {
    return Year.isLeap(year);
  }
}
