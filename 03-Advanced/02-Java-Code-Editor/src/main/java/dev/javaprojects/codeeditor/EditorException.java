package dev.javaprojects.codeeditor;

/** Domain exception for document I/O, JSON language/theme parsing, and regex errors. */
public final class EditorException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs an exception with a human-readable message. */
  public EditorException(String message) {
    super(message);
  }

  /** Constructs an exception wrapping an underlying cause. */
  public EditorException(String message, Throwable cause) {
    super(message, cause);
  }
}
