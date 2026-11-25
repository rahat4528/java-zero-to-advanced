package dev.javaprojects.quizgame;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/** Immutable multiple-choice question with four options and a zero-based answer index. */
public record Question(
    String category, String prompt, List<String> options, int answerIndex) {
  /** Validates non-empty text, exactly four options, and answer index in [0, 3]. */
  public Question {
    category = requireNonBlank(category, "Category");
    prompt = requireNonBlank(prompt, "Question prompt");
    Objects.requireNonNull(options, "Options must not be null");
    if (options.size() != 4) {
      throw new QuizException("Question must have exactly 4 options");
    }
    List<String> cleaned = new ArrayList<>(4);
    for (int i = 0; i < 4; i++) {
      cleaned.add(requireNonBlank(options.get(i), "Option " + (i + 1)));
    }
    if (answerIndex < 0 || answerIndex > 3) {
      throw new QuizException("Answer index must be between 0 and 3");
    }
    options = List.copyOf(cleaned);
  }

  /** Returns a new question with the four options shuffled while preserving the correct answer. */
  public Question withShuffledOptions(Random random) {
    Objects.requireNonNull(random, "random must not be null");
    List<Integer> indices = new ArrayList<>(List.of(0, 1, 2, 3));
    Collections.shuffle(indices, random);
    List<String> shuffledOptions = new ArrayList<>(4);
    int newAnswerIdx = -1;
    for (int i = 0; i < 4; i++) {
      int origIdx = indices.get(i);
      shuffledOptions.add(options.get(origIdx));
      if (origIdx == answerIndex) {
        newAnswerIdx = i;
      }
    }
    return new Question(category, prompt, shuffledOptions, newAnswerIdx);
  }

  private static String requireNonBlank(String value, String label) {
    Objects.requireNonNull(value, label + " must not be null");
    String trimmed = value.trim();
    if (trimmed.isEmpty()) {
      throw new QuizException(label + " must not be blank");
    }
    return trimmed;
  }
}
