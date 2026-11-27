package dev.javaprojects.fileexplorer;

/** Domain exception for file explorer I/O, validation, permission, or cancellation errors. */
public final class ExplorerException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs a file explorer exception with a descriptive message. */
  public ExplorerException(String message) {
    super(message);
  }

  /** Constructs a file explorer exception wrapping an underlying {@link java.io.IOException}. */
  public ExplorerException(String message, Throwable cause) {
    super(message, cause);
  }
}
