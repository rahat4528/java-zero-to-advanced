package dev.javaprojects.typingtutor;

/** Immutable typing lesson loaded and validated from JSON resources. */
public record Lesson(String id, String title, String category, int targetWpm, String text) {
  /** Validates required metadata and prompt content. */
  public Lesson {
    if (id == null || id.isBlank()) {
      throw new TypingTutorException("Lesson id must not be blank");
    }
    if (title == null || title.isBlank()) {
      throw new TypingTutorException("Lesson title must not be blank");
    }
    if (category == null || category.isBlank()) {
      throw new TypingTutorException("Lesson category must not be blank");
    }
    if (targetWpm <= 0) {
      throw new TypingTutorException("Lesson targetWpm must be positive");
    }
    if (text == null || text.isBlank() || text.length() < 5) {
      throw new TypingTutorException("Lesson text must contain at least 5 characters");
    }
  }
}
