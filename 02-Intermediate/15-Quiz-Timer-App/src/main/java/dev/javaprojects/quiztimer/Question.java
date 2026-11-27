package dev.javaprojects.quiztimer;

import java.util.List;
import java.util.Locale;

/** Immutable multiple-choice trivia question with validated 4-option invariants. */
public record Question(
    String id,
    String category,
    String difficulty,
    String prompt,
    List<String> options,
    int correctIndex) {
  /** Validates non-empty fields, exact 4 options, and {@code correctIndex} inside {@code 0..3}. */
  public Question {
    if (id == null || id.isBlank()) {
      throw new QuizException("Question id must not be blank");
    }
    if (category == null || category.isBlank()) {
      throw new QuizException("Question category must not be blank");
    }
    if (difficulty == null || difficulty.isBlank()) {
      throw new QuizException("Question difficulty must not be blank");
    }
    if (prompt == null || prompt.isBlank()) {
      throw new QuizException("Question prompt must not be blank");
    }
    if (options == null || options.size() != 4) {
      throw new QuizException("Question must have exactly 4 options: " + id);
    }
    for (String opt : options) {
      if (opt == null || opt.isBlank()) {
        throw new QuizException("Question option cannot be blank: " + id);
      }
    }
    if (correctIndex < 0 || correctIndex > 3) {
      throw new QuizException("Question correctIndex must be 0..3: " + correctIndex);
    }
    id = id.trim();
    category = category.trim();
    difficulty = difficulty.trim().toUpperCase(Locale.ROOT);
    prompt = prompt.trim();
    options = options.stream().map(String::trim).toList();
  }
}
