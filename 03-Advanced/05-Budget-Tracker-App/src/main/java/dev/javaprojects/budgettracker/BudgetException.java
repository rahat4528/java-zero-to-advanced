package dev.javaprojects.budgettracker;

/** Domain exception for invalid ledger entries, migration errors, or budget validation failures. */
public final class BudgetException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs a domain exception with a descriptive message. */
  public BudgetException(String message) {
    super(message);
  }

  /** Constructs a domain exception wrapping a database or I/O root cause. */
  public BudgetException(String message, Throwable cause) {
    super(message, cause);
  }
}
