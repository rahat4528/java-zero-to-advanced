package dev.javaprojects.billsplitter;

/** Domain exception thrown when monetary input, percentages, or split rules are invalid. */
public class BillValidationException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates a validation exception with an explanatory error message. */
  public BillValidationException(String message) {
    super(message);
  }
}
