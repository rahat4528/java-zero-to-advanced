package dev.javaprojects.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Pure month-grid formatter supporting Monday/Sunday starts and optional ANSI highlights. */
public final class CalendarRenderer {
  private static final String ANSI_TODAY = "\u001B[1;36m";
  private static final String ANSI_EVENT = "\u001B[33m";
  private static final String ANSI_RESET = "\u001B[0m";

  private CalendarRenderer() {}

  /**
   * Renders a formatted month calendar grid with optional today ANSI highlighting and event marks.
   */
  public static String renderMonth(
      YearMonth month,
      LocalDate today,
      boolean mondayStart,
      boolean useAnsiColor,
      Set<LocalDate> eventDates) {
    Objects.requireNonNull(month, "month must not be null");
    Objects.requireNonNull(today, "today must not be null");
    Objects.requireNonNull(eventDates, "eventDates must not be null");

    StringBuilder sb = new StringBuilder();
    String title =
        month.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + month.getYear();
    int padLeft = Math.max(0, (27 - title.length()) / 2);
    sb.append(" ".repeat(padLeft)).append(title).append('\n');

    sb.append(mondayStart ? "Mo  Tu  We  Th  Fr  Sa  Su" : "Su  Mo  Tu  We  Th  Fr  Sa")
        .append('\n');

    LocalDate first = month.atDay(1);
    int leadingSlots = leadingOffset(first.getDayOfWeek(), mondayStart);
    int col = 0;
    for (int i = 0; i < leadingSlots; i++) {
      sb.append("    ");
      col++;
    }

    int length = month.lengthOfMonth();
    for (int day = 1; day <= length; day++) {
      LocalDate date = month.atDay(day);
      boolean isToday = date.equals(today);
      boolean hasEvent = eventDates.contains(date);
      String cell = formatDayCell(day, isToday, hasEvent, useAnsiColor);
      sb.append(cell);
      col++;
      if (col == 7 || day == length) {
        sb.append('\n');
        col = 0;
      } else {
        sb.append(' ');
      }
    }
    return sb.toString();
  }

  /** Returns the next calendar month (handles December -> January year rollover). */
  public static YearMonth nextMonth(YearMonth month) {
    return Objects.requireNonNull(month, "month must not be null").plusMonths(1);
  }

  /** Returns the previous calendar month (handles January -> December year rollover). */
  public static YearMonth previousMonth(YearMonth month) {
    return Objects.requireNonNull(month, "month must not be null").minusMonths(1);
  }

  private static int leadingOffset(DayOfWeek firstDow, boolean mondayStart) {
    int dow = firstDow.getValue(); // 1=Mon .. 7=Sun
    if (mondayStart) {
      return dow - 1;
    }
    return dow % 7; // Sun(7)->0, Mon(1)->1 .. Sat(6)->6
  }

  private static String formatDayCell(
      int day, boolean isToday, boolean hasEvent, boolean useAnsiColor) {
    String marker = hasEvent ? "*" : " ";
    String base = String.format(Locale.ROOT, "%2d%s", day, marker);
    if (useAnsiColor && isToday) {
      return ANSI_TODAY + base + ANSI_RESET;
    }
    if (!useAnsiColor && isToday) {
      return String.format(Locale.ROOT, "[%d]", day);
    }
    if (useAnsiColor && hasEvent) {
      return ANSI_EVENT + base + ANSI_RESET;
    }
    return base;
  }
}
