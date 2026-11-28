package dev.javaprojects.filecrypto;

/** Unchecked domain exception covering KDF, AEAD authentication, truncation, and CLI usage errors. */
public final class CryptoException extends RuntimeException {
  private static final long serialVersionUID = 1L;
  private final int exitCode;

  /** Creates a crypto exception mapped to exit code {@code 1} (crypto) or {@code 2} (CLI usage). */
  public CryptoException(int exitCode, String message) {
    super(message);
    this.exitCode = exitCode;
  }

  /** Creates a crypto exception wrapping a root cryptographic or I/O cause. */
  public CryptoException(int exitCode, String message, Throwable cause) {
    super(message, cause);
    this.exitCode = exitCode;
  }

  /** CLI exit code associated with this error. */
  public int exitCode() {
    return exitCode;
  }
}
