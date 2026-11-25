package dev.javaprojects.typingspeed;

/** Clock-style monotonic time source for measuring elapsed typing duration deterministically. */
@FunctionalInterface
public interface TimeSource {
  /** Returns current elapsed nanoseconds from an arbitrary fixed origin. */
  long nanoTime();
}
