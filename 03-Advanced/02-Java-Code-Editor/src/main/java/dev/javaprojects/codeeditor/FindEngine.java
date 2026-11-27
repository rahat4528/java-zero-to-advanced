package dev.javaprojects.codeeditor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Pure text and regex Find/Replace engine supporting case sensitivity and whole-word matching. */
public final class FindEngine {
  /** Matched span inside buffer text. */
  public record Match(int start, int end, String text) {}

  /** Outcome of a Replace All pass returning updated buffer content and count. */
  public record ReplaceResult(String text, int replacementCount) {}

  private FindEngine() {}

  /** Finds all non-overlapping matches of {@code query} inside {@code text}. */
  public static List<Match> findAll(
      String text, String query, boolean regex, boolean caseSensitive, boolean wholeWord) {
    Objects.requireNonNull(text, "text");
    if (query == null || query.isEmpty()) {
      return List.of();
    }
    Pattern pattern = compile(query, regex, caseSensitive, wholeWord);
    Matcher matcher = pattern.matcher(text);
    final List<Match> matches = new ArrayList<>();
    while (matcher.find()) {
      if (matcher.end() == matcher.start()) {
        // Avoid infinite zero-width loop on optional patterns
        continue;
      }
      matches.add(new Match(matcher.start(), matcher.end(), matcher.group()));
    }
    return List.copyOf(matches);
  }

  /** Replaces all matches cleanly and returns the exact replacement count. */
  public static ReplaceResult replaceAll(
      String text,
      String query,
      String replacement,
      boolean regex,
      boolean caseSensitive,
      boolean wholeWord) {
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(replacement, "replacement");
    if (query == null || query.isEmpty()) {
      return new ReplaceResult(text, 0);
    }
    Pattern pattern = compile(query, regex, caseSensitive, wholeWord);
    Matcher matcher = pattern.matcher(text);
    final StringBuilder sb = new StringBuilder();
    int count = 0;
    String effectiveReplacement = regex ? replacement : Matcher.quoteReplacement(replacement);
    while (matcher.find()) {
      if (matcher.end() == matcher.start()) {
        continue;
      }
      try {
        matcher.appendReplacement(sb, effectiveReplacement);
      } catch (IllegalArgumentException | IndexOutOfBoundsException ex) {
        throw new EditorException("Invalid regex replacement string: " + ex.getMessage(), ex);
      }
      count++;
    }
    matcher.appendTail(sb);
    return new ReplaceResult(sb.toString(), count);
  }

  private static Pattern compile(
      String query, boolean regex, boolean caseSensitive, boolean wholeWord) {
    String base = regex ? query : Pattern.quote(query);
    String wrapped = wholeWord ? "\\b(?:" + base + ")\\b" : base;
    int flags = caseSensitive ? 0 : (Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    try {
      return Pattern.compile(wrapped, flags);
    } catch (PatternSyntaxException ex) {
      throw new EditorException("Invalid regex pattern '" + query + "': " + ex.getMessage(), ex);
    }
  }
}
