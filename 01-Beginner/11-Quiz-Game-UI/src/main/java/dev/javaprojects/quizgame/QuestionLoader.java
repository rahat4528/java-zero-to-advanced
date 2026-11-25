package dev.javaprojects.quizgame;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Loads and validates pipe-delimited quiz questions from disk or classpath resources. */
public final class QuestionLoader {
  private QuestionLoader() {}

  /** Parses {@code category|question|A|B|C|D|answerIndex} text, rejecting any malformed line. */
  public static List<Question> parse(String content) {
    Objects.requireNonNull(content, "content must not be null");
    String[] lines = content.split("\\R", -1);
    List<Question> questions = new ArrayList<>();
    for (int i = 0; i < lines.length; i++) {
      int lineNum = i + 1;
      String trimmed = lines[i].trim();
      if (trimmed.isEmpty() || trimmed.startsWith("#")) {
        continue;
      }
      String[] parts = trimmed.split("\\|", -1);
      if (parts.length != 7) {
        throw new QuizException(
            "Line " + lineNum + ": expected 7 pipe-delimited fields, got " + parts.length);
      }
      int answerIndex;
      try {
        answerIndex = Integer.parseInt(parts[6].trim());
      } catch (NumberFormatException ex) {
        throw new QuizException("Line " + lineNum + ": invalid answer index '" + parts[6] + "'");
      }
      try {
        questions.add(
            new Question(
                parts[0],
                parts[1],
                List.of(parts[2], parts[3], parts[4], parts[5]),
                answerIndex));
      } catch (QuizException ex) {
        throw new QuizException("Line " + lineNum + ": " + ex.getMessage());
      }
    }
    if (questions.isEmpty()) {
      throw new QuizException("Question source contains zero valid questions");
    }
    return List.copyOf(questions);
  }

  /** Loads questions from a filesystem path. */
  public static List<Question> loadFromFile(Path filePath) throws IOException {
    Objects.requireNonNull(filePath, "filePath must not be null");
    return parse(Files.readString(filePath, StandardCharsets.UTF_8));
  }

  /** Loads from {@code optionalFile} if present, otherwise from bundled {@code /questions.txt}. */
  public static List<Question> loadDefaultOrFile(Path optionalFile) throws IOException {
    if (optionalFile != null && Files.exists(optionalFile)) {
      return loadFromFile(optionalFile);
    }
    try (InputStream in = QuestionLoader.class.getResourceAsStream("/questions.txt")) {
      if (in == null) {
        throw new QuizException("Bundled /questions.txt resource not found");
      }
      return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
  }
}
