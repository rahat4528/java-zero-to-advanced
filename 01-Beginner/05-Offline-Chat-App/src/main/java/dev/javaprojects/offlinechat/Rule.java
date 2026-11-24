package dev.javaprojects.offlinechat;

import java.util.List;
import java.util.Objects;

/** Pattern rule mapping a wildcard pattern to one or more candidate bot replies. */
public record Rule(String pattern, List<String> replies) {
  /** Validates non-empty pattern and replies. */
  public Rule {
    Objects.requireNonNull(pattern, "pattern must not be null");
    Objects.requireNonNull(replies, "replies must not be null");
    pattern = pattern.trim();
    if (pattern.isEmpty() || replies.isEmpty()) {
      throw new IllegalArgumentException("Rule pattern and replies must not be empty");
    }
    replies = List.copyOf(replies);
  }
}
