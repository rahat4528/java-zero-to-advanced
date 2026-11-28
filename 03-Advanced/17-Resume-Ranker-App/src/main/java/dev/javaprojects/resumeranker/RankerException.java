package dev.javaprojects.resumeranker;

/** Unchecked domain exception covering weight validation, parsing, taxonomy, and CLI errors. */
public final class RankerException extends RuntimeException {
  private static final long serialVersionUID = 1L;
  private final int exitCode;

  /** Creates an exception with explicit CLI exit status. */
  public RankerException(int exitCode, String message) {
    super(message);
    this.exitCode = exitCode;
  }

  /** Creates an exception wrapping a root I/O or parsing failure. */
  public RankerException(int exitCode, String message, Throwable cause) {
    super(message, cause);
    this.exitCode = exitCode;
  }

  /** Mapped CLI exit status ({@code 1} runtime error, {@code 2} config/usage error). */
  public int exitCode() {
    return exitCode;
  }
}
