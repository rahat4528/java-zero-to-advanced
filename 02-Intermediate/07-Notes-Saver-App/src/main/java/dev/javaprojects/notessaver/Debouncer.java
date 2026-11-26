package dev.javaprojects.notessaver;

import java.time.Duration;
import java.util.Objects;

/**
 * Coalesces rapid bursts of triggers so only the trailing edit executes after {@code idleDelay}.
 */
public final class Debouncer {
  private final Scheduler scheduler;
  private final Duration idleDelay;
  private final Object lock = new Object();
  private Scheduler.Cancellable pending;

  /** Constructs a debouncer backed by {@code scheduler} and trailing wait {@code idleDelay}. */
  public Debouncer(Scheduler scheduler, Duration idleDelay) {
    this.scheduler = Objects.requireNonNull(scheduler, "scheduler must not be null");
    this.idleDelay = Objects.requireNonNull(idleDelay, "idleDelay must not be null");
    if (idleDelay.isNegative() || idleDelay.isZero()) {
      throw new NotesException("Debounce delay must be positive");
    }
  }

  /** Schedules {@code action}, cancelling any not-yet-fired previous pending trigger. */
  public void trigger(Runnable action) {
    Objects.requireNonNull(action, "action must not be null");
    synchronized (lock) {
      if (pending != null) {
        pending.cancel();
      }
      pending = scheduler.schedule(idleDelay, action);
    }
  }

  /** Cancels any pending scheduled action without running it. */
  public void cancelPending() {
    synchronized (lock) {
      if (pending != null) {
        pending.cancel();
        pending = null;
      }
    }
  }
}
