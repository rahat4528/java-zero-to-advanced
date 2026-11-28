package dev.javaprojects.resumeranker;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts and merges candidate work-history duration anchored cleanly on an injected {@link Clock}. */
public final class ExperienceExtractor {
  private static final Map<String, Integer> MONTHS =
      Map.ofEntries(
          Map.entry("jan", 1), Map.entry("january", 1),
          Map.entry("feb", 2), Map.entry("february", 2),
          Map.entry("mar", 3), Map.entry("march", 3),
          Map.entry("apr", 4), Map.entry("april", 4),
          Map.entry("may", 5),
          Map.entry("jun", 6), Map.entry("june", 6),
          Map.entry("jul", 7), Map.entry("july", 7),
          Map.entry("aug", 8), Map.entry("august", 8),
          Map.entry("sep", 9), Map.entry("sept", 9), Map.entry("september", 9),
          Map.entry("oct", 10), Map.entry("october", 10),
          Map.entry("nov", 11), Map.entry("november", 11),
          Map.entry("dec", 12), Map.entry("december", 12));

  private static final Pattern MONTH_YEAR_RANGE =
      Pattern.compile(
          "(?i)([a-z]{3,9})\\s+(20\\d{2}|19\\d{2})\\s*[-–to]+\\s*"
              + "(?:(present|current|now)|([a-z]{3,9})\\s+(20\\d{2}|19\\d{2}))");
  private static final Pattern YEAR_RANGE =
      Pattern.compile("(?i)\\b(20\\d{2}|19\\d{2})\\s*[-–to]+\\s*(present|current|now|20\\d{2}|19\\d{2})\\b");
  private static final Pattern EXPLICIT_YEARS =
      Pattern.compile("(?i)(\\d{1,2}(?:\\.\\d)?)\\+?\\s+years?\\s+(?:of\\s+)?experience");

  private final Clock clock;

  /** Creates an extractor evaluating {@code Present}/{@code Current} against {@code clock}. */
  public ExperienceExtractor(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /** Returns deduplicated non-overlapping years of work experience inferred from resume text. */
  public double extractYears(String resumeText) {
    Objects.requireNonNull(resumeText, "resumeText");
    YearMonth nowYm = YearMonth.from(clock.instant().atZone(ZoneOffset.UTC));
    List<long[]> intervals = new ArrayList<>();

    Matcher m1 = MONTH_YEAR_RANGE.matcher(resumeText);
    while (m1.find()) {
      Integer sm = MONTHS.get(m1.group(1).toLowerCase(Locale.ROOT));
      int sy = Integer.parseInt(m1.group(2));
      if (sm == null) {
        continue;
      }
      long startIdx = (long) sy * 12L + sm;
      long endIdx;
      if (m1.group(3) != null) {
        endIdx = (long) nowYm.getYear() * 12L + nowYm.getMonthValue();
      } else {
        Integer em = MONTHS.get(m1.group(4).toLowerCase(Locale.ROOT));
        int ey = Integer.parseInt(m1.group(5));
        if (em == null) {
          continue;
        }
        endIdx = (long) ey * 12L + em;
      }
      if (endIdx >= startIdx) {
        intervals.add(new long[] {startIdx, endIdx + 1});
      }
    }

    Matcher m2 = YEAR_RANGE.matcher(resumeText);
    while (m2.find()) {
      int sy = Integer.parseInt(m2.group(1));
      long startIdx = (long) sy * 12L + 1L;
      String endToken = m2.group(2).toLowerCase(Locale.ROOT);
      long endIdx =
          ("present".equals(endToken) || "current".equals(endToken) || "now".equals(endToken))
              ? (long) nowYm.getYear() * 12L + nowYm.getMonthValue()
              : (long) Integer.parseInt(endToken) * 12L + 12L;
      if (endIdx >= startIdx) {
        intervals.add(new long[] {startIdx, endIdx + 1});
      }
    }

    double mergedYears = mergeMonthIntervals(intervals) / 12.0;
    double explicitYears = 0.0;
    Matcher m3 = EXPLICIT_YEARS.matcher(resumeText);
    while (m3.find()) {
      explicitYears = Math.max(explicitYears, Double.parseDouble(m3.group(1)));
    }
    return Math.max(mergedYears, explicitYears);
  }

  private static long mergeMonthIntervals(List<long[]> intervals) {
    if (intervals.isEmpty()) {
      return 0L;
    }
    intervals.sort(Comparator.comparingLong((long[] a) -> a[0]).thenComparingLong(a -> a[1]));
    long totalMonths = 0L;
    long curStart = intervals.get(0)[0];
    long curEnd = intervals.get(0)[1];
    for (int i = 1; i < intervals.size(); i++) {
      long[] next = intervals.get(i);
      if (next[0] <= curEnd) {
        curEnd = Math.max(curEnd, next[1]);
      } else {
        totalMonths += (curEnd - curStart);
        curStart = next[0];
        curEnd = next[1];
      }
    }
    totalMonths += (curEnd - curStart);
    return totalMonths;
  }
}
