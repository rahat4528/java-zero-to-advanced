package dev.javaprojects.autoscheduler;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.BitSet;
import java.util.Objects;

/** 5-field cron-lite parser supporting {@code min hour dom month dow} and Feb 29 leap rollovers. */
public final class CronSchedule {
  private final String expression;
  private final BitSet minutes;
  private final BitSet hours;
  private final BitSet daysOfMonth;
  private final BitSet months;
  private final BitSet daysOfWeek;

  private CronSchedule(
      String expression,
      BitSet minutes,
      BitSet hours,
      BitSet daysOfMonth,
      BitSet months,
      BitSet daysOfWeek) {
    this.expression = expression;
    this.minutes = minutes;
    this.hours = hours;
    this.daysOfMonth = daysOfMonth;
    this.months = months;
    this.daysOfWeek = daysOfWeek;
  }

  /** Parses standard 5-field cron ({@code min hour dom month dow}) cleanly. */
  public static CronSchedule parse(String expr) {
    Objects.requireNonNull(expr, "cron expression");
    String trimmed = expr.trim();
    String[] parts = trimmed.split("\\s+");
    if (parts.length != 5) {
      throw new SchedulerException(2, "Cron expression must have 5 fields: " + expr);
    }
    return new CronSchedule(
        trimmed,
        parseField(parts[0], 0, 59, false),
        parseField(parts[1], 0, 23, false),
        parseField(parts[2], 1, 31, false),
        parseField(parts[3], 1, 12, false),
        parseField(parts[4], 0, 7, true));
  }

  /** Returns original trimmed cron string. */
  public String expression() {
    return expression;
  }

  /** Computes strictly next UTC firing instant after {@code after} (scans up to 8 leap years). */
  public ZonedDateTime nextAfter(ZonedDateTime after) {
    Objects.requireNonNull(after, "after");
    ZonedDateTime candidate =
        after.withZoneSameInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.MINUTES).plusMinutes(1);
    ZonedDateTime limit = candidate.plusYears(8);

    while (!candidate.isAfter(limit)) {
      if (!months.get(candidate.getMonthValue())) {
        candidate = candidate.plusMonths(1).withDayOfMonth(1).withHour(0).withMinute(0);
        continue;
      }
      int dowZeroSun = candidate.getDayOfWeek().getValue() % 7;
      if (!daysOfMonth.get(candidate.getDayOfMonth()) || !daysOfWeek.get(dowZeroSun)) {
        candidate = candidate.plusDays(1).withHour(0).withMinute(0);
        continue;
      }
      if (!hours.get(candidate.getHour())) {
        candidate = candidate.plusHours(1).withMinute(0);
        continue;
      }
      if (!minutes.get(candidate.getMinute())) {
        candidate = candidate.plusMinutes(1);
        continue;
      }
      return candidate;
    }
    throw new SchedulerException(1, "No cron occurrence found within 8 years for: " + expression);
  }

  private static BitSet parseField(String token, int min, int max, boolean wrapSunday) {
    BitSet set = new BitSet(max + 1);
    for (String part : token.split(",")) {
      String[] stepSplit = part.split("/");
      if (stepSplit.length > 2) {
        throw new SchedulerException(2, "Invalid cron step syntax: " + part);
      }
      int step = stepSplit.length == 2 ? Integer.parseInt(stepSplit[1]) : 1;
      if (step <= 0) {
        throw new SchedulerException(2, "Cron step must be positive: " + part);
      }
      String rangeStr = stepSplit[0];
      int start;
      int end;
      if ("*".equals(rangeStr)) {
        start = min;
        end = max;
      } else if (rangeStr.contains("-")) {
        String[] bounds = rangeStr.split("-");
        if (bounds.length != 2) {
          throw new SchedulerException(2, "Invalid cron range: " + part);
        }
        start = Integer.parseInt(bounds[0]);
        end = Integer.parseInt(bounds[1]);
      } else {
        start = Integer.parseInt(rangeStr);
        end = stepSplit.length == 2 ? max : start;
      }
      if (start < min || end > max || start > end) {
        throw new SchedulerException(2, "Cron value out of range [" + min + "," + max + "]: " + part);
      }
      for (int v = start; v <= end; v += step) {
        int norm = (wrapSunday && v == 7) ? 0 : v;
        set.set(norm);
      }
    }
    return set;
  }
}
