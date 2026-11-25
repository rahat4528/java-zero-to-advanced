package dev.javaprojects.palindrome;

import java.util.Objects;

/** Result of evaluating whether an input phrase is a palindrome. */
public record PalindromeResult(boolean palindrome, String cleaned, String message) {
  /** Ensures non-null cleaned string and message. */
  public PalindromeResult {
    Objects.requireNonNull(cleaned, "cleaned must not be null");
    Objects.requireNonNull(message, "message must not be null");
  }
}
