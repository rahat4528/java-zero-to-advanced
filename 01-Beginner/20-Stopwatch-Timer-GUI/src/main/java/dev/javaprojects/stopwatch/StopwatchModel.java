package dev.javaprojects.stopwatch;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure monotonic stopwatch model tracking accumulated nanoseconds, split/lap times, and best/worst
 * lap identification without relying on timer tick counts.
 */
public final class StopwatchModel {
  private final TimeSource timeSource;
  private boolean running;
  private long startNanos;
  private long accumulatedNanos;
  private long lastLapTotalNanos;
  private final List<LapRecord> laps = new ArrayList<>();

  /** Creates a stopwatch model driven by {@code timeSource}. */
  public StopwatchModel(TimeSource timeSource) {
    this.timeSource = Objects.requireNonNull(timeSource, "timeSource must not be null");
  }

  /** Starts or resumes elapsed time accumulation. */
  public void start() {
    if (!running) {
      startNanos = timeSource.nanoTime();
      running = true;
    }
  }

  /** Stops (pauses) the stopwatch and accumulates elapsed nanoseconds since start. */
  public void stop() {
    if (running) {
      accumulatedNanos += Math.max(0L, timeSource.nanoTime() - startNanos);
      running = false;
    }
  }

  /** Resets elapsed time and clears recorded laps. */
  public void reset() {
    running = false;
    startNanos = 0L;
    accumulatedNanos = 0L;
    lastLapTotalNanos = 0L;
    laps.clear();
  }

  /** Records a new lap with split duration and cumulative elapsed time while running. */
  public LapRecord lap() {
    if (!running) {
      throw new IllegalStateException("Cannot record a lap while stopwatch is stopped");
    }
    long total = elapsedNanos();
    long split = Math.max(0L, total - lastLapTotalNanos);
    lastLapTotalNanos = total;
    LapRecord entry = new LapRecord(laps.size() + 1, split, total);
    laps.add(entry);
    return entry;
  }

  /** Returns total elapsed nanoseconds as of now. */
  public long elapsedNanos() {
    if (!running) {
      return accumulatedNanos;
    }
    return accumulatedNanos + Math.max(0L, timeSource.nanoTime() - startNanos);
  }

  /** Returns {@code true} if the stopwatch is currently running. */
  public boolean isRunning() {
    return running;
  }

  /** Formats elapsed time at 10 ms precision ({@code HH:MM:SS.cc} or {@code MM:SS.cc}). */
  public String formatElapsedCentiseconds() {
    return formatCentiseconds(elapsedNanos());
  }

  /** Returns an immutable snapshot of recorded laps. */
  public List<LapRecord> laps() {
    return List.copyOf(laps);
  }

  /** Returns the 1-based lap number with the shortest lap split (or -1 if fewer than 2 laps). */
  public int bestLapNumber() {
    if (laps.size() < 2) {
      return -1;
    }
    LapRecord best = laps.get(0);
    for (LapRecord lap : laps) {
      if (lap.lapNanos() < best.lapNanos()) {
        best = lap;
      }
    }
    return best.number();
  }

  /** Returns the 1-based lap number with the longest lap split (or -1 if fewer than 2 laps). */
  public int worstLapNumber() {
    if (laps.size() < 2) {
      return -1;
    }
    LapRecord worst = laps.get(0);
    for (LapRecord lap : laps) {
      if (lap.lapNanos() > worst.lapNanos()) {
        worst = lap;
      }
    }
    return worst.number();
  }

  /** Formats nanosecond duration into {@code HH:MM:SS.cc} truncated to 10 ms centiseconds. */
  public static String formatCentiseconds(long nanos) {
    long totalCentis = Math.max(0L, nanos) / 10_000_000L;
    long centis = totalCentis % 100L;
    long totalSeconds = totalCentis / 100L;
    long secs = totalSeconds % 60L;
    long mins = (totalSeconds / 60L) % 60L;
    long hours = totalSeconds / 3600L;
    return String.format(Locale.ROOT, "%02d:%02d:%02d.%02d", hours, mins, secs, centis);
  }

  /** Immutable lap entry with lap number, lap duration, and cumulative split duration. */
  public record LapRecord(int number, long lapNanos, long splitTotalNanos) {}
}
