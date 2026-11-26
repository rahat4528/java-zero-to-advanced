package dev.javaprojects.studentdb;

/** Domain exception for SQLite persistence, validation, constraint, and CSV import errors. */
public final class StudentDbException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an error message. */
  public StudentDbException(String message) {
    super(message);
  }

  /** Creates a domain exception with a message and underlying cause. */
  public StudentDbException(String message, Throwable cause) {
    super(message, cause);
  }
}
