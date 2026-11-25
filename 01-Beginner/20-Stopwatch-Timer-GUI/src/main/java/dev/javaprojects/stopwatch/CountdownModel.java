package dev.javaprojects.stopwatch;

import java.util.Locale;
import java.util.Objects;

/**
 * Pure monotonic countdown timer model firing its zero-reached alert exactly once per run and
 * rejecting zero durations.
 */
public final class CountdownModel {
  private final TimeSource timeSource;
  private long configuredDurationNanos;
  private long remainingOnPauseNanos;
  private long runStartNanos;
  private boolean running;
  private boolean alertFired;

  /** Creates a countdown model defaulting to 1 minute. */
  public CountdownModel(TimeSource timeSource) {
    this.timeSource = Objects.requireNonNull(timeSource, "timeSource must not be null");
    setDurationSeconds(60L);
  }

  /** Sets a strictly positive duration from hours, minutes, and seconds and resets state. */
  public void setDuration(int hours, int minutes, int seconds) {
    if (hours < 0 || minutes < 0 || seconds < 0) {
      throw new IllegalArgumentException("Countdown components cannot be negative");
    }
    long totalSeconds = (hours * 3600L) + (minutes * 60L) + seconds;
    setDurationSeconds(totalSeconds);
  }

  /** Sets a strictly positive countdown duration in seconds and resets state. */
  public void setDurationSeconds(long totalSeconds) {
    if (totalSeconds <= 0L) {
      throw new IllegalArgumentException("Countdown duration must be greater than zero");
    }
    this.configuredDurationNanos = totalSeconds * 1_000_000_000L;
    reset();
  }

  /** Starts or resumes the countdown. */
  public void start() {
    if (running || remainingNanos() <= 0L) {
      return;
    }
    runStartNanos = timeSource.nanoTime();
    running = true;
  }

  /** Pauses the countdown while preserving remaining nanoseconds. */
  public void pause() {
    if (!running) {
      return;
    }
    remainingOnPauseNanos = remainingNanos();
    running = false;
  }

  /** Resets remaining time back to the configured duration and clears alert-fired state. */
  public void reset() {
    running = false;
    remainingOnPauseNanos = configuredDurationNanos;
    runStartNanos = 0L;
    alertFired = false;
  }

  /** Returns remaining nanoseconds clamped to {@code >= 0}. */
  public long remainingNanos() {
    if (!running) {
      return remainingOnPauseNanos;
    }
    long elapsed = Math.max(0L, timeSource.nanoTime() - runStartNanos);
    long rem = remainingOnPauseNanos - elapsed;
    return Math.max(0L, rem);
  }

  /**
   * Polls completion state; returns {@code true} on the exact transition to zero so callers fire
   * alerts only once per countdown cycle.
   */
  public boolean checkAndConsumeZeroAlert() {
    if (!alertFired && remainingNanos() == 0L) {
      running = false;
      remainingOnPauseNanos = 0L;
      alertFired = true;
      return true;
    }
    return false;
  }

  /** Returns {@code true} when currently running. */
  public boolean isRunning() {
    return running;
  }

  /** Returns {@code true} if zero-alert has already fired for this cycle. */
  public boolean isAlertFired() {
    return alertFired;
  }

  /** Formats remaining time as {@code HH:MM:SS}. */
  public String formatRemainingSeconds() {
    long remNanos = remainingNanos();
    long totalSeconds = (remNanos + 999_999_999L) / 1_000_000_000L;
    if (remNanos == 0L) {
      totalSeconds = 0L;
    }
    long secs = totalSeconds % 60L;
    long mins = (totalSeconds / 60L) % 60L;
    long hours = totalSeconds / 3600L;
    return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, mins, secs);
  }
}
