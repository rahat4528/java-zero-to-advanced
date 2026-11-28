package dev.javaprojects.ocrscanner;

/** Domain runtime exception for image preprocessing, OCR native runtime, or export failures. */
public final class OcrException extends RuntimeException {
  private static final long serialVersionUID = 1L;
  private final int exitCode;

  /** Constructs an OCR exception with explicit CLI exit code. */
  public OcrException(int exitCode, String message) {
    super(message);
    this.exitCode = exitCode;
  }

  /** Constructs an OCR exception wrapping an underlying cause. */
  public OcrException(int exitCode, String message, Throwable cause) {
    super(message, cause);
    this.exitCode = exitCode;
  }

  /** Mapped CLI exit status ({@code 1} runtime error, {@code 2} usage error). */
  public int exitCode() {
    return exitCode;
  }
}
