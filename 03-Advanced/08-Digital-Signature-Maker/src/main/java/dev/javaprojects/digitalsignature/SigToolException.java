package dev.javaprojects.digitalsignature;

/** Domain exception covering key handling, streaming limits, and signature verification errors. */
public final class SigToolException extends RuntimeException {
  private static final long serialVersionUID = 1L;
  private final int exitCode;

  /** Creates an exception associated with a deterministic CLI exit status ({@code 1} or {@code 2}). */
  public SigToolException(int exitCode, String message) {
    super(message);
    this.exitCode = exitCode;
  }

  /** Creates an exception wrapping a root cryptographic or I/O cause. */
  public SigToolException(int exitCode, String message, Throwable cause) {
    super(message, cause);
    this.exitCode = exitCode;
  }

  /** Exit code mapped for CLI error reporting ({@code 1} verify/crypto fail, {@code 2} CLI usage). */
  public int exitCode() {
    return exitCode;
  }
}
