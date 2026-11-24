package dev.javaprojects.quotes;

/** Domain exception thrown when quote data or repository operations fail validation. */
public class QuoteException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates a quote exception with an explanatory message. */
  public QuoteException(String message) {
    super(message);
  }
}
