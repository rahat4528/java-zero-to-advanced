package dev.javaprojects.downloader;

/** Domain runtime exception for resolution, HTTP transfer, checksum, and queue errors. */
public final class DownloadException extends RuntimeException {
  private static final long serialVersionUID = 1L;
  private final int exitCode;

  /** Constructs a domain exception with mapped CLI exit code ({@code 1} or {@code 2}). */
  public DownloadException(int exitCode, String message) {
    super(message);
    this.exitCode = exitCode;
  }

  /** Constructs a domain exception wrapping a root I/O or network cause. */
  public DownloadException(int exitCode, String message, Throwable cause) {
    super(message, cause);
    this.exitCode = exitCode;
  }

  /** CLI exit code associated with this error. */
  public int exitCode() {
    return exitCode;
  }
}
