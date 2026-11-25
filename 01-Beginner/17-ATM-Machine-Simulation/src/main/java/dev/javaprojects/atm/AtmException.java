package dev.javaprojects.atm;

/** Domain exception thrown when authentication, PIN policy, or transaction rules fail. */
public class AtmException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates an ATM domain exception with a descriptive message. */
  public AtmException(String message) {
    super(message);
  }
}
