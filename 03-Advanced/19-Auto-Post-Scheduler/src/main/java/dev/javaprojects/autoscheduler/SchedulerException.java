package dev.javaprojects.autoscheduler;

/** Domain runtime exception covering cron syntax, channel publish, storage, and CLI failures. */
public final class SchedulerException extends RuntimeException {
  private static final long serialVersionUID = 1L;
  private final int exitCode;

  /** Creates a scheduler exception with mapped CLI exit status. */
  public SchedulerException(int exitCode, String message) {
    super(message);
    this.exitCode = exitCode;
  }

  /** Creates a scheduler exception wrapping an underlying cause. */
  public SchedulerException(int exitCode, String message, Throwable cause) {
    super(message, cause);
    this.exitCode = exitCode;
  }

  /** CLI exit code ({@code 1} runtime error, {@code 2} config/usage error). */
  public int exitCode() {
    return exitCode;
  }
}
