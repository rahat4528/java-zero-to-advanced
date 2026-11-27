package dev.javaprojects.alarmapp;

/** Domain exception for invalid alarm configuration, snooze limit violations, or I/O errors. */
public final class AlarmException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs an exception with an explanatory error message. */
  public AlarmException(String message) {
    super(message);
  }

  /** Constructs an exception wrapping a lower-level failure. */
  public AlarmException(String message, Throwable cause) {
    super(message, cause);
  }
}
