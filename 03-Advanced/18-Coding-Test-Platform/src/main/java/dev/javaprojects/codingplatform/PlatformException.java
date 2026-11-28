package dev.javaprojects.codingplatform;

/** Domain runtime exception for platform database, problem layout, and CLI failures. */
public final class PlatformException extends RuntimeException {
  private static final long serialVersionUID = 1L;
  private final int exitCode;

  /** Creates a platform exception with explicit CLI exit status. */
  public PlatformException(int exitCode, String message) {
    super(message);
    this.exitCode = exitCode;
  }

  /** Creates a platform exception wrapping an underlying error. */
  public PlatformException(int exitCode, String message, Throwable cause) {
    super(message, cause);
    this.exitCode = exitCode;
  }

  /** Mapped CLI exit status. */
  public int exitCode() {
    return exitCode;
  }
}
