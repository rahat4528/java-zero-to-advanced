package dev.javaprojects.cloudstorage;

/** Domain exception mapping validation, auth, quota, IDOR, and I/O failures to HTTP/CLI codes. */
public final class CloudException extends RuntimeException {
  private static final long serialVersionUID = 1L;
  private final int httpStatus;

  /** Constructs a domain exception carrying an explicit HTTP status code. */
  public CloudException(int httpStatus, String message) {
    super(message);
    this.httpStatus = httpStatus;
  }

  /** Constructs a domain exception wrapping a lower-level failure. */
  public CloudException(int httpStatus, String message, Throwable cause) {
    super(message, cause);
    this.httpStatus = httpStatus;
  }

  /** Associated HTTP status code ({@code 400..500}). */
  public int httpStatus() {
    return httpStatus;
  }
}
