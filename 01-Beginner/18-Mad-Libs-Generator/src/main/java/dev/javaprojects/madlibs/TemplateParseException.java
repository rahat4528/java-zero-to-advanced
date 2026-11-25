package dev.javaprojects.madlibs;

/** Exception thrown when a template has malformed braces or blank answers are supplied. */
public class TemplateParseException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates a template exception with an explanatory error message. */
  public TemplateParseException(String message) {
    super(message);
  }
}
