package dev.javaprojects.zipper;

/** Domain exception for archive creation, extraction, zip-slip, and integrity errors. */
public final class ZipperException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates an exception with an error message. */
  public ZipperException(String message) {
    super(message);
  }

  /** Creates an exception with an error message and underlying cause. */
  public ZipperException(String message, Throwable cause) {
    super(message, cause);
  }
}
