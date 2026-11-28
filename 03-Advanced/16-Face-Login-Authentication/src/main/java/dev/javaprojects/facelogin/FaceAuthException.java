package dev.javaprojects.facelogin;

/** Domain exception covering consent, frame quality, lockout, template crypto, and model errors. */
public final class FaceAuthException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Categorized authentication failure mode. */
  public enum ErrorCode {
    VALIDATION,
    NO_CONSENT,
    QUALITY_FAILED,
    AUTH_FAILED,
    LOCKED_OUT,
    MODEL_MISSING,
    STORAGE
  }

  private final ErrorCode code;

  /** Creates a categorized face authentication exception. */
  public FaceAuthException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }

  /** Creates a categorized face authentication exception preserving cause. */
  public FaceAuthException(ErrorCode code, String message, Throwable cause) {
    super(message, cause);
    this.code = code;
  }

  /** Structured error code. */
  public ErrorCode code() {
    return code;
  }
}
