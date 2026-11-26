package dev.javaprojects.inventory;

/** Domain exception for inventory validation, stock constraint, and storage failures. */
public final class InventoryException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an explanatory message. */
  public InventoryException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping an underlying cause. */
  public InventoryException(String message, Throwable cause) {
    super(message, cause);
  }
}
