package dev.javaprojects.splitexpense;

/** Domain exception for invalid split rules, group limits, and persistence errors. */
public final class SplitExpenseException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an explanatory message. */
  public SplitExpenseException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public SplitExpenseException(String message, Throwable cause) {
    super(message, cause);
  }
}
