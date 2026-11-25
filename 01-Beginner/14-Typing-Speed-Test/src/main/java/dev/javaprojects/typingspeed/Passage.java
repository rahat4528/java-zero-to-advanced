package dev.javaprojects.typingspeed;

import java.util.Objects;

/** Immutable typing prompt passage tagged with a difficulty tier. */
public record Passage(Difficulty difficulty, String text) {
  /** Validates non-null difficulty and non-blank passage text. */
  public Passage {
    Objects.requireNonNull(difficulty, "difficulty must not be null");
    Objects.requireNonNull(text, "text must not be null");
    text = text.trim();
    if (text.isEmpty()) {
      throw new TypingTestException("Passage text cannot be blank");
    }
  }
}
