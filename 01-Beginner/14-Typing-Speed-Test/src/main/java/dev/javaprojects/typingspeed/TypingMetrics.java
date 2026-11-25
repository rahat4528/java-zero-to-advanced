package dev.javaprojects.typingspeed;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Pure WPM and character-position accuracy calculations. */
public final class TypingMetrics {
  private TypingMetrics() {}

  /**
   * Computes words per minute as {@code (chars / 5.0) / minutes}, returning {@code 0.0} if
   * {@code typedChars <= 0} or {@code elapsedNanos <= 0}.
   */
  public static double computeWpm(int typedChars, long elapsedNanos) {
    if (typedChars <= 0 || elapsedNanos <= 0L) {
      return 0.0;
    }
    double minutes = elapsedNanos / 60_000_000_000.0;
    return (typedChars / 5.0) / minutes;
  }

  /**
   * Compares {@code typed} against {@code target} character by character, computing {@code
   * accuracy = correctChars / typedChars * 100.0} and collecting position-level mistakes (including
   * extra or missing characters). Empty {@code typed} safely yields {@code 0.0%}.
   */
  public static AccuracyResult computeAccuracy(String target, String typed) {
    Objects.requireNonNull(target, "target must not be null");
    Objects.requireNonNull(typed, "typed must not be null");
    if (typed.isEmpty()) {
      List<Mistake> missed = new ArrayList<>();
      for (int i = 0; i < target.length(); i++) {
        missed.add(new Mistake(i, target.charAt(i), '\0', "Missing character"));
      }
      return new AccuracyResult(0.0, 0, 0, List.copyOf(missed));
    }

    int correct = 0;
    List<Mistake> mistakes = new ArrayList<>();
    int overlap = Math.min(target.length(), typed.length());
    for (int i = 0; i < overlap; i++) {
      char expected = target.charAt(i);
      char actual = typed.charAt(i);
      if (expected == actual) {
        correct++;
      } else {
        mistakes.add(new Mistake(i, expected, actual, "Mismatch"));
      }
    }
    for (int i = target.length(); i < typed.length(); i++) {
      mistakes.add(new Mistake(i, '\0', typed.charAt(i), "Extra character"));
    }
    for (int i = typed.length(); i < target.length(); i++) {
      mistakes.add(new Mistake(i, target.charAt(i), '\0', "Missing character"));
    }
    double accuracyPct = (correct * 100.0) / typed.length();
    return new AccuracyResult(accuracyPct, correct, typed.length(), List.copyOf(mistakes));
  }

  /** Evaluates a completed typing attempt using start/end timestamps from {@link TimeSource}. */
  public static TypingOutcome evaluate(
      String target, String typed, long startNanos, long endNanos) {
    long elapsed = Math.max(0L, endNanos - startNanos);
    double wpm = computeWpm(typed.length(), elapsed);
    AccuracyResult acc = computeAccuracy(target, typed);
    return new TypingOutcome(wpm, acc, elapsed / 1_000_000_000.0);
  }

  /** Single position-level typing error. */
  public record Mistake(int position, char expected, char actual, String kind) {
    /** Formats a concise human-readable mistake summary. */
    public String format() {
      String expStr = expected == '\0' ? "<none>" : "'" + expected + "'";
      String actStr = actual == '\0' ? "<missing>" : "'" + actual + "'";
      return "pos " + (position + 1) + " (" + kind + "): expected " + expStr + ", got " + actStr;
    }
  }

  /** Accuracy summary and detailed mistake list. */
  public record AccuracyResult(
      double accuracyPercent, int correctChars, int typedChars, List<Mistake> mistakes) {}

  /** Combined typing test performance outcome. */
  public record TypingOutcome(double wpm, AccuracyResult accuracy, double elapsedSeconds) {}
}
