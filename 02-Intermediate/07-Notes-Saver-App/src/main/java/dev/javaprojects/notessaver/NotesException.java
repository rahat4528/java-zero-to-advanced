package dev.javaprojects.notessaver;

/** Domain exception for note validation, repository I/O, and storage errors. */
public final class NotesException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with a descriptive message. */
  public NotesException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public NotesException(String message, Throwable cause) {
    super(message, cause);
  }
}
