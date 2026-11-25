package dev.javaprojects.stopwatch;

/** Monotonic nanosecond time source abstraction for deterministic testing. */
@FunctionalInterface
public interface TimeSource {
  /** Returns monotonic elapsed nanoseconds. */
  long nanoTime();
}
