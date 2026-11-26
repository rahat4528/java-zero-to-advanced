package dev.javaprojects.notifications;

/** Domain exception for invalid schedules, DND windows, and JSON persistence errors. */
public final class NotificationException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an explanatory message. */
  public NotificationException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public NotificationException(String message, Throwable cause) {
    super(message, cause);
  }
}
