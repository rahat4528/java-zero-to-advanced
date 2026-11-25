package dev.javaprojects.quizgame;

/** Domain exception thrown when quiz files or game actions are invalid. */
public class QuizException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates a quiz exception with an explanatory error message. */
  public QuizException(String message) {
    super(message);
  }
}
