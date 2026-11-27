package dev.javaprojects.resumebuilder;

/**
 * Domain exception for invalid resume inputs, template errors, and profile serialization errors.
 */
public final class ResumeException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an explanatory message. */
  public ResumeException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public ResumeException(String message, Throwable cause) {
    super(message, cause);
  }
}
