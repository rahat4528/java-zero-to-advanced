package dev.javaprojects.library;

/** Domain exception for invalid book/member data or blocked circulation operations. */
public class LibraryException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates an exception with an explanatory error message. */
  public LibraryException(String message) {
    super(message);
  }
}
