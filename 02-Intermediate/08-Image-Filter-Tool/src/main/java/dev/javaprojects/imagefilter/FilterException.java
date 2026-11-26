package dev.javaprojects.imagefilter;

/** Domain exception for invalid filter pipelines, pixel operations, and image I/O errors. */
public final class FilterException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an explanatory message. */
  public FilterException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public FilterException(String message, Throwable cause) {
    super(message, cause);
  }
}
