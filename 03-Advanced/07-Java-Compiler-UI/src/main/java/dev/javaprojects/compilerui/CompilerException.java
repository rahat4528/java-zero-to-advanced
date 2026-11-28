package dev.javaprojects.compilerui;

/** Domain runtime exception for compilation, parsing, or execution failures. */
public final class CompilerException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates an exception with a descriptive message. */
  public CompilerException(String message) {
    super(message);
  }

  /** Creates an exception wrapping an underlying cause. */
  public CompilerException(String message, Throwable cause) {
    super(message, cause);
  }
}
