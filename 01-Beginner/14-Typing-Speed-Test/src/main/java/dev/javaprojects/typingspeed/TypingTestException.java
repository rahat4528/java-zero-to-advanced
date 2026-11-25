package dev.javaprojects.typingspeed;

/** Domain exception thrown when passages or typing configuration cannot be loaded. */
public class TypingTestException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a typing test exception with a descriptive message. */
  public TypingTestException(String message) {
    super(message);
  }
}
