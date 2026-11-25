package dev.javaprojects.palindrome;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Unicode code-point aware palindrome analyzer supporting relaxed/strict modes, longest
 * palindromic substring search, palindromic word counting, and file batch checking.
 */
public final class PalindromeChecker {
  private PalindromeChecker() {}

  /**
   * Normalizes input for palindrome comparison. In relaxed mode, retains only alphanumeric Unicode
   * code points ({@link Character#isLetterOrDigit(int)}) lowercased via {@link
   * Character#toLowerCase(int)}. In strict mode, preserves all code points verbatim.
   */
  public static String clean(String input, boolean strictMode) {
    Objects.requireNonNull(input, "input must not be null");
    if (strictMode) {
      return input;
    }
    StringBuilder sb = new StringBuilder(input.length());
    input
        .codePoints()
        .filter(Character::isLetterOrDigit)
        .map(Character::toLowerCase)
        .forEach(sb::appendCodePoint);
    return sb.toString();
  }

  /** Evaluates whether {@code input} is a palindrome under relaxed or strict rules. */
  public static PalindromeResult isPalindrome(String input, boolean strictMode) {
    Objects.requireNonNull(input, "input must not be null");
    String cleaned = clean(input, strictMode);
    if (cleaned.isEmpty()) {
      String reason =
          input.isEmpty()
              ? "Not a palindrome: empty input."
              : "Not a palindrome: input contains no alphanumeric characters.";
      return new PalindromeResult(false, "", reason);
    }

    int[] codePoints = cleaned.codePoints().toArray();
    int left = 0;
    int right = codePoints.length - 1;
    while (left < right) {
      if (codePoints[left] != codePoints[right]) {
        return new PalindromeResult(
            false, cleaned, "Not a palindrome (mismatch at code point index " + left + ").");
      }
      left++;
      right--;
    }
    return new PalindromeResult(true, cleaned, "Palindrome confirmed.");
  }

  /**
   * Finds the longest palindromic substring using expand-around-center over Unicode code points.
   * Ties are broken deterministically in favor of the first occurrence.
   */
  public static String longestPalindromicSubstring(String input) {
    Objects.requireNonNull(input, "input must not be null");
    if (input.isEmpty()) {
      return "";
    }
    int[] cp = input.codePoints().toArray();
    int bestStart = 0;
    int bestLen = 1;

    for (int center = 0; center < cp.length; center++) {
      int oddLen = expand(cp, center, center);
      if (oddLen > bestLen) {
        bestLen = oddLen;
        bestStart = center - (oddLen - 1) / 2;
      }
      int evenLen = expand(cp, center, center + 1);
      if (evenLen > bestLen) {
        bestLen = evenLen;
        bestStart = center - (evenLen / 2) + 1;
      }
    }

    StringBuilder sb = new StringBuilder();
    for (int i = bestStart; i < bestStart + bestLen; i++) {
      sb.appendCodePoint(cp[i]);
    }
    return sb.toString();
  }

  /** Counts whitespace-separated words whose cleaned alphanumeric forms are palindromes. */
  public static int countPalindromicWords(String text) {
    Objects.requireNonNull(text, "text must not be null");
    if (text.isBlank()) {
      return 0;
    }
    String[] tokens = text.trim().split("\\s+");
    int count = 0;
    for (String token : tokens) {
      if (isPalindrome(token, false).palindrome()) {
        count++;
      }
    }
    return count;
  }

  /** Checks every line of a UTF-8 file and returns aggregated summary statistics. */
  public static BatchSummary batchCheck(Path filePath, boolean strictMode) throws IOException {
    Objects.requireNonNull(filePath, "filePath must not be null");
    List<String> lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
    List<BatchSummary.LineOutcome> outcomes = new ArrayList<>(lines.size());
    int palCount = 0;
    int nonPalCount = 0;
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i);
      PalindromeResult res = isPalindrome(line, strictMode);
      if (res.palindrome()) {
        palCount++;
      } else {
        nonPalCount++;
      }
      outcomes.add(new BatchSummary.LineOutcome(i + 1, line, res));
    }
    return new BatchSummary(lines.size(), palCount, nonPalCount, outcomes);
  }

  private static int expand(int[] cp, int left, int right) {
    int l = left;
    int r = right;
    while (l >= 0 && r < cp.length && cp[l] == cp[r]) {
      l--;
      r++;
    }
    return r - l - 1;
  }
}
