package dev.javaprojects.notessaver;

import java.time.Duration;

/** Abstraction over delayed task execution so autosave debouncing tests deterministically. */
public interface Scheduler extends AutoCloseable {
  /** Handle allowing pending delayed tasks to be cancelled cleanly. */
  interface Cancellable {
    /** Cancels this pending scheduled execution if not yet completed. */
    void cancel();
  }

  /** Schedules {@code task} to execute after {@code delay}. */
  Cancellable schedule(Duration delay, Runnable task);

  @Override
  void close();
}
