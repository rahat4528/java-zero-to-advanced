package dev.javaprojects.hotelbooking;

/** Unchecked domain exception covering double-booking conflicts, RBAC, maintenance, and SQLite errors. */
public final class HotelException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Categorized failure mode. */
  public enum ErrorCode {
    CONFLICT,
    MAINTENANCE_BLOCKED,
    UNAUTHORIZED,
    NOT_FOUND,
    VALIDATION,
    STORAGE
  }

  private final ErrorCode code;

  /** Creates a categorized hotel booking exception. */
  public HotelException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }

  /** Creates a categorized hotel booking exception wrapping underlying cause. */
  public HotelException(ErrorCode code, String message, Throwable cause) {
    super(message, cause);
    this.code = code;
  }

  /** Structured domain error code. */
  public ErrorCode code() {
    return code;
  }
}
