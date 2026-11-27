package dev.javaprojects.phonebook;

/** Domain exception for phonebook validation, persistence, and import/export errors. */
public final class PhonebookException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates an exception with an explanatory error message. */
  public PhonebookException(String message) {
    super(message);
  }

  /** Creates an exception wrapping an underlying SQL or I/O cause. */
  public PhonebookException(String message, Throwable cause) {
    super(message, cause);
  }
}
