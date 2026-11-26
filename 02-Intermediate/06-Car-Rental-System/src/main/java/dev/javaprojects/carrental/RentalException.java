package dev.javaprojects.carrental;

/** Domain exception for booking conflicts, validation errors, and persistence failures. */
public final class RentalException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an explanatory message. */
  public RentalException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public RentalException(String message, Throwable cause) {
    super(message, cause);
  }
}
