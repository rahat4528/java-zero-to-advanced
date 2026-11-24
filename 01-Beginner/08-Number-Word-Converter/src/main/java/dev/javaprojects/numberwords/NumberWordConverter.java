package dev.javaprojects.numberwords;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Bidirectional converter between 64-bit integers in {@code [-999_999_999_999, 999_999_999_999]}
 * and English cardinal/ordinal word phrases.
 */
public final class NumberWordConverter {
  /** Minimum supported integer ({@code -999,999,999,999}). */
  public static final long MIN_VALUE = -999_999_999_999L;

  /** Maximum supported integer ({@code 999,999,999,999}). */
  public static final long MAX_VALUE = 999_999_999_999L;

  private static final String[] ONES = {
    "", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"
  };

  private static final String[] TEENS = {
    "ten",
    "eleven",
    "twelve",
    "thirteen",
    "fourteen",
    "fifteen",
    "sixteen",
    "seventeen",
    "eighteen",
    "nineteen"
  };

  private static final String[] TENS = {
    "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"
  };

  private static final String[] SCALES = {"", "thousand", "million", "billion"};
  private static final long[] SCALE_DIVISORS = {
    1L, 1_000L, 1_000_000L, 1_000_000_000L
  };

  private static final Map<String, Integer> ONES_MAP =
      Map.of(
          "one", 1,
          "two", 2,
          "three", 3,
          "four", 4,
          "five", 5,
          "six", 6,
          "seven", 7,
          "eight", 8,
          "nine", 9);

  private static final Map<String, Integer> TEENS_MAP =
      Map.of(
          "ten", 10,
          "eleven", 11,
          "twelve", 12,
          "thirteen", 13,
          "fourteen", 14,
          "fifteen", 15,
          "sixteen", 16,
          "seventeen", 17,
          "eighteen", 18,
          "nineteen", 19);

  private static final Map<String, Integer> TENS_MAP =
      Map.of(
          "twenty", 20,
          "thirty", 30,
          "forty", 40,
          "fifty", 50,
          "sixty", 60,
          "seventy", 70,
          "eighty", 80,
          "ninety", 90);

  private static final Map<String, Long> SCALE_MAP =
      Map.of(
          "thousand", 1_000L,
          "million", 1_000_000L,
          "billion", 1_000_000_000L);

  private static final Map<String, String> ORDINAL_OVERRIDES =
      Map.ofEntries(
          Map.entry("zero", "zeroth"),
          Map.entry("one", "first"),
          Map.entry("two", "second"),
          Map.entry("three", "third"),
          Map.entry("five", "fifth"),
          Map.entry("eight", "eighth"),
          Map.entry("nine", "ninth"),
          Map.entry("twelve", "twelfth"),
          Map.entry("twenty", "twentieth"),
          Map.entry("thirty", "thirtieth"),
          Map.entry("forty", "fortieth"),
          Map.entry("fifty", "fiftieth"),
          Map.entry("sixty", "sixtieth"),
          Map.entry("seventy", "seventieth"),
          Map.entry("eighty", "eightieth"),
          Map.entry("ninety", "ninetieth"));

  private NumberWordConverter() {}

  /** Converts an integer into US-style English cardinal words. */
  public static String toWords(long number) {
    return toWords(number, false);
  }

  /** Converts an integer into English cardinal words, optionally using British {@code and}. */
  public static String toWords(long number, boolean britishAnd) {
    checkRange(number);
    if (number == 0L) {
      return "zero";
    }
    StringBuilder out = new StringBuilder();
    long abs = number;
    if (number < 0L) {
      out.append("minus ");
      abs = -number;
    }

    int[] chunks = new int[4];
    long rem = abs;
    for (int i = 0; i < 4; i++) {
      chunks[i] = (int) (rem % 1000L);
      rem /= 1000L;
    }

    boolean hasHigherChunk = false;
    List<String> parts = new ArrayList<>();
    for (int scaleIdx = 3; scaleIdx >= 0; scaleIdx--) {
      int chunk = chunks[scaleIdx];
      if (chunk == 0) {
        continue;
      }
      if (britishAnd && scaleIdx == 0 && hasHigherChunk && chunk < 100) {
        parts.add("and");
      }
      String chunkWords = formatChunk(chunk, britishAnd);
      if (scaleIdx > 0) {
        parts.add(chunkWords + " " + SCALES[scaleIdx]);
      } else {
        parts.add(chunkWords);
      }
      hasHigherChunk = true;
    }
    out.append(String.join(" ", parts));
    return out.toString();
  }

  /**
   * Converts an integer into US-style English ordinal words (for example {@code twenty-second}).
   */
  public static String toOrdinal(long number) {
    return toOrdinal(number, false);
  }

  /** Converts an integer into English ordinal words, optionally using British {@code and}. */
  public static String toOrdinal(long number, boolean britishAnd) {
    String cardinal = toWords(number, britishAnd);
    int lastSpace = cardinal.lastIndexOf(' ');
    String prefix = lastSpace >= 0 ? cardinal.substring(0, lastSpace + 1) : "";
    String lastWord = lastSpace >= 0 ? cardinal.substring(lastSpace + 1) : cardinal;

    int lastHyphen = lastWord.lastIndexOf('-');
    if (lastHyphen >= 0) {
      String tensPart = lastWord.substring(0, lastHyphen + 1);
      String unitPart = lastWord.substring(lastHyphen + 1);
      return prefix + tensPart + toOrdinalSingleWord(unitPart);
    }
    return prefix + toOrdinalSingleWord(lastWord);
  }

  /** Parses English number words allowing British {@code and}. */
  public static ParseResult fromWords(String phrase) {
    return fromWords(phrase, true);
  }

  /**
   * Parses an English cardinal number phrase into a {@code long}, enforcing grammar and optional
   * {@code and} flag behavior.
   */
  public static ParseResult fromWords(String phrase, boolean allowAnd) {
    if (phrase == null || phrase.isBlank()) {
      return new ParseResult(false, 0L, "Input phrase cannot be blank");
    }
    String normalized =
        phrase.trim().toLowerCase(Locale.ROOT).replace(',', ' ').replace('-', ' ');
    String[] rawTokens = normalized.split("\\s+");
    if (rawTokens.length == 0 || (rawTokens.length == 1 && rawTokens[0].isEmpty())) {
      return new ParseResult(false, 0L, "Input phrase cannot be blank");
    }

    int index = 0;
    boolean negative = false;
    if ("minus".equals(rawTokens[0]) || "negative".equals(rawTokens[0])) {
      negative = true;
      index = 1;
      if (index >= rawTokens.length) {
        return new ParseResult(false, 0L, "Expected number words after '" + rawTokens[0] + "'");
      }
    }

    if (index == rawTokens.length - 1 && "zero".equals(rawTokens[index])) {
      if (negative) {
        return new ParseResult(false, 0L, "'minus zero' is not a valid cardinal form");
      }
      return new ParseResult(true, 0L, "OK");
    }

    final ParseState state = new ParseState();
    while (index < rawTokens.length) {
      String tok = rawTokens[index++];
      if ("zero".equals(tok)) {
        return new ParseResult(false, 0L, "Unexpected 'zero' inside compound number");
      }
      if ("and".equals(tok)) {
        if (!allowAnd) {
          return new ParseResult(false, 0L, "'and' is only allowed with --and British mode");
        }
        if (state.pendingAnd || state.sawTeenOrUnit || state.sawTens) {
          return new ParseResult(false, 0L, "Invalid placement of 'and'");
        }
        boolean afterHundred = state.sawHundred && state.groupValue >= 100;
        boolean afterHigherScale = !state.groupStarted && state.total > 0L;
        if (!afterHundred && !afterHigherScale) {
          return new ParseResult(false, 0L, "Invalid placement of 'and'");
        }
        state.pendingAnd = true;
        continue;
      }

      if ("hundred".equals(tok)) {
        if (state.sawHundred
            || !state.groupStarted
            || state.sawTens
            || state.pendingAnd
            || state.groupValue < 1
            || state.groupValue > 9) {
          return new ParseResult(false, 0L, "Invalid use of 'hundred'");
        }
        state.groupValue *= 100;
        state.sawHundred = true;
        state.sawTeenOrUnit = false;
        continue;
      }

      Long scale = SCALE_MAP.get(tok);
      if (scale != null) {
        if (!state.groupStarted || state.pendingAnd || scale >= state.maxScaleSeen) {
          return new ParseResult(
              false, 0L, "Invalid scale order or empty group near '" + tok + "'");
        }
        state.total += state.groupValue * scale;
        state.maxScaleSeen = scale;
        state.resetGroup();
        continue;
      }

      Integer ones = ONES_MAP.get(tok);
      if (ones != null) {
        if (state.sawTeenOrUnit) {
          return new ParseResult(false, 0L, "Unexpected digit word '" + tok + "'");
        }
        state.groupValue += ones;
        state.groupStarted = true;
        state.sawTeenOrUnit = true;
        state.pendingAnd = false;
        continue;
      }

      Integer teens = TEENS_MAP.get(tok);
      if (teens != null) {
        if (state.sawTeenOrUnit || state.sawTens) {
          return new ParseResult(false, 0L, "Unexpected teen word '" + tok + "'");
        }
        state.groupValue += teens;
        state.groupStarted = true;
        state.sawTeenOrUnit = true;
        state.sawTens = true;
        state.pendingAnd = false;
        continue;
      }

      Integer tens = TENS_MAP.get(tok);
      if (tens != null) {
        if (state.sawTens || state.sawTeenOrUnit) {
          return new ParseResult(false, 0L, "Unexpected tens word '" + tok + "'");
        }
        state.groupValue += tens;
        state.groupStarted = true;
        state.sawTens = true;
        state.pendingAnd = false;
        continue;
      }

      return new ParseResult(false, 0L, "Unknown word token: '" + tok + "'");
    }

    if (state.pendingAnd) {
      return new ParseResult(false, 0L, "Trailing 'and' without trailing units");
    }
    state.total += state.groupValue;
    if (state.total == 0L) {
      return new ParseResult(false, 0L, "Invalid empty number phrase");
    }
    long signed = negative ? -state.total : state.total;
    if (signed < MIN_VALUE || signed > MAX_VALUE) {
      return new ParseResult(false, 0L, "Value out of supported range");
    }
    return new ParseResult(true, signed, "OK");
  }

  private static final class ParseState {
    long total;
    long maxScaleSeen = Long.MAX_VALUE;
    int groupValue;
    boolean groupStarted;
    boolean sawHundred;
    boolean sawTeenOrUnit;
    boolean sawTens;
    boolean pendingAnd;

    void resetGroup() {
      groupValue = 0;
      groupStarted = false;
      sawHundred = false;
      sawTeenOrUnit = false;
      sawTens = false;
    }
  }

  private static String formatChunk(int chunk, boolean britishAnd) {
    int hundreds = chunk / 100;
    int remainder = chunk % 100;
    StringBuilder sb = new StringBuilder();
    if (hundreds > 0) {
      sb.append(ONES[hundreds]).append(" hundred");
      if (remainder > 0) {
        sb.append(britishAnd ? " and " : " ");
      }
    }
    if (remainder > 0) {
      if (remainder < 10) {
        sb.append(ONES[remainder]);
      } else if (remainder < 20) {
        sb.append(TEENS[remainder - 10]);
      } else {
        int tens = remainder / 10;
        int ones = remainder % 10;
        sb.append(TENS[tens]);
        if (ones > 0) {
          sb.append('-').append(ONES[ones]);
        }
      }
    }
    return sb.toString();
  }

  private static String toOrdinalSingleWord(String word) {
    Objects.requireNonNull(word, "word must not be null");
    String override = ORDINAL_OVERRIDES.get(word);
    if (override != null) {
      return override;
    }
    return word + "th";
  }

  private static void checkRange(long number) {
    if (number < MIN_VALUE || number > MAX_VALUE) {
      throw new IllegalArgumentException(
          "Number must be between " + MIN_VALUE + " and " + MAX_VALUE + ": " + number);
    }
  }
}
