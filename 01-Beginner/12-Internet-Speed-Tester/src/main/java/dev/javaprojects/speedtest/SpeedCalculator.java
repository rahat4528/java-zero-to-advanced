package dev.javaprojects.speedtest;

import java.util.List;
import java.util.Objects;

/** Pure network latency, jitter, and throughput math utilities. */
public final class SpeedCalculator {
  private SpeedCalculator() {}

  /**
   * Computes min, avg, max, and mean-consecutive-difference jitter in milliseconds from round-trip
   * nanosecond samples.
   */
  public static LatencyStats computeLatency(List<Long> rttNanos) {
    Objects.requireNonNull(rttNanos, "rttNanos must not be null");
    if (rttNanos.isEmpty()) {
      throw new SpeedTestException("At least one RTT sample is required");
    }
    double minMs = Double.POSITIVE_INFINITY;
    double maxMs = Double.NEGATIVE_INFINITY;
    double sumMs = 0.0;
    for (long nanos : rttNanos) {
      double ms = nanos / 1_000_000.0;
      minMs = Math.min(minMs, ms);
      maxMs = Math.max(maxMs, ms);
      sumMs += ms;
    }
    double avgMs = sumMs / rttNanos.size();

    double jitterMs = 0.0;
    if (rttNanos.size() >= 2) {
      double deltaSum = 0.0;
      for (int i = 1; i < rttNanos.size(); i++) {
        double prev = rttNanos.get(i - 1) / 1_000_000.0;
        double curr = rttNanos.get(i) / 1_000_000.0;
        deltaSum += Math.abs(curr - prev);
      }
      jitterMs = deltaSum / (rttNanos.size() - 1);
    }
    return new LatencyStats(minMs, avgMs, maxMs, jitterMs);
  }

  /**
   * Computes throughput in megabits per second ({@code bytes * 8 / seconds / 1e6}), returning
   * {@code 0.0} when bytes or elapsed time is non-positive.
   */
  public static double computeMbps(long bytes, long elapsedNanos) {
    if (bytes <= 0L || elapsedNanos <= 0L) {
      return 0.0;
    }
    double seconds = elapsedNanos / 1_000_000_000.0;
    return (bytes * 8.0) / seconds / 1_000_000.0;
  }

  /** Summary latency metrics in milliseconds. */
  public record LatencyStats(double minMs, double avgMs, double maxMs, double jitterMs) {}
}
