package dev.javaprojects.gradecalculator;

/** Exception thrown when grade input or configuration fails validation. */
public class InvalidGradeInputException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates an exception with a descriptive message. */
  public InvalidGradeInputException(String message) {
    super(message);
  }
}
