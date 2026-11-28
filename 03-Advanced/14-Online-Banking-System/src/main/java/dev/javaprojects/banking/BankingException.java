package dev.javaprojects.banking;

/** Domain runtime exception for ledger, authorization, TOTP, limit, and SQLite errors. */
public final class BankingException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Structured error category. */
  public enum ErrorCode {
    VALIDATION,
    UNAUTHORIZED,
    MFA_REQUIRED,
    NOT_FOUND,
    INSUFFICIENT_FUNDS,
    DAILY_LIMIT_EXCEEDED,
    IMMUTABLE_LEDGER,
    STORAGE
  }

  private final ErrorCode code;

  /** Constructs a banking exception with an explicit error code. */
  public BankingException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }

  /** Constructs a banking exception preserving an underlying cause. */
  public BankingException(ErrorCode code, String message, Throwable cause) {
    super(message, cause);
    this.code = code;
  }

  /** Structured domain error code. */
  public ErrorCode code() {
    return code;
  }
}
