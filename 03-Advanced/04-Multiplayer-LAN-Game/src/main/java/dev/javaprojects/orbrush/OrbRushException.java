package dev.javaprojects.orbrush;

/** Domain exception for invalid protocol frames, lobby errors, or socket failures. */
public final class OrbRushException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs a domain exception with a descriptive message. */
  public OrbRushException(String message) {
    super(message);
  }

  /** Constructs a domain exception wrapping a network or I/O root cause. */
  public OrbRushException(String message, Throwable cause) {
    super(message, cause);
  }
}
