package dev.javaprojects.palindrome;

import java.util.List;
import java.util.Objects;

/** Aggregated batch check results over lines from a text file. */
public record BatchSummary(
    int totalLines, int palindromeCount, int nonPalindromeCount, List<LineOutcome> outcomes) {
  /** Defensive copy of line outcomes. */
  public BatchSummary {
    Objects.requireNonNull(outcomes, "outcomes must not be null");
    outcomes = List.copyOf(outcomes);
  }

  /** Outcome for a single line in batch file checking. */
  public record LineOutcome(int lineNumber, String original, PalindromeResult result) {}
}
