package dev.javaprojects.speedtest;

/** Domain exception thrown when speed-test configuration or network execution fails. */
public class SpeedTestException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a speed test exception with message and cause. */
  public SpeedTestException(String message, Throwable cause) {
    super(message, cause);
  }

  /** Creates a speed test exception with a user-facing message. */
  public SpeedTestException(String message) {
    super(message);
  }
}
