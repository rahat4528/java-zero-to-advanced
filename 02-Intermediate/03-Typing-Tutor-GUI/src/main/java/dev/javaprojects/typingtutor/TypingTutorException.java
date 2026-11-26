package dev.javaprojects.typingtutor;

/** Domain exception for lesson validation, typing session state, and persistence failures. */
public final class TypingTutorException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates an exception with an error message. */
  public TypingTutorException(String message) {
    super(message);
  }

  /** Creates an exception with a message and underlying cause. */
  public TypingTutorException(String message, Throwable cause) {
    super(message, cause);
  }
}
