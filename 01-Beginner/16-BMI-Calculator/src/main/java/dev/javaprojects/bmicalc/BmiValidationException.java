package dev.javaprojects.bmicalc;

/** Domain exception thrown when weight, height, or age falls outside supported bounds. */
public class BmiValidationException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates a validation exception with an explanatory error message. */
  public BmiValidationException(String message) {
    super(message);
  }
}
