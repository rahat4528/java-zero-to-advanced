package dev.javaprojects.crimerecord;

/** Domain exception capturing security, validation, lockout, and storage failures cleanly. */
public final class CrimeRecordException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** High-level error classification for UI/CLI mapping. */
  public enum ErrorCode {
    UNAUTHORIZED,
    LOCKED_OUT,
    SESSION_EXPIRED,
    NOT_FOUND,
    VALIDATION,
    TAMPER_DETECTED,
    STORAGE
  }

  private final ErrorCode code;

  /** Creates a categorized domain exception. */
  public CrimeRecordException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }

  /** Creates a categorized domain exception preserving underlying cause. */
  public CrimeRecordException(ErrorCode code, String message, Throwable cause) {
    super(message, cause);
    this.code = code;
  }

  /** Structured error code associated with this failure. */
  public ErrorCode code() {
    return code;
  }
}
