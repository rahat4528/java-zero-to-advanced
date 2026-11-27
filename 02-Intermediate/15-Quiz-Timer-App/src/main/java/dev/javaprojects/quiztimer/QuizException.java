package dev.javaprojects.quiztimer;

/** Domain exception for invalid quiz configs, corrupt question JSON, and persistence errors. */
public final class QuizException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an explanatory message. */
  public QuizException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public QuizException(String message, Throwable cause) {
    super(message, cause);
  }
}
