package dev.javaprojects.downloader;

import java.util.Objects;
import java.util.random.RandomGenerator;

/** Exponential backoff with bounded deterministic jitter for transient HTTP retries. */
public final class RetryPolicy {
  private final int maxAttempts;
  private final long baseDelayMs;
  private final long maxDelayMs;
  private final RandomGenerator random;

  /** Configures retry attempts, delay bounds, and jitter RNG cleanly. */
  public RetryPolicy(
      int maxAttempts, long baseDelayMs, long maxDelayMs, RandomGenerator random) {
    if (maxAttempts < 1 || baseDelayMs < 0 || maxDelayMs < baseDelayMs) {
      throw new DownloadException(2, "Invalid retry policy parameters.");
    }
    this.maxAttempts = maxAttempts;
    this.baseDelayMs = baseDelayMs;
    this.maxDelayMs = maxDelayMs;
    this.random = Objects.requireNonNull(random, "random");
  }

  /** Standard network retry preset (5 attempts, 250ms base, 8s cap). */
  public static RetryPolicy standard() {
    return new RetryPolicy(5, 250L, 8_000L, RandomGenerator.getDefault());
  }

  /** Fast seeded retry policy for deterministic automated unit tests. */
  public static RetryPolicy fast(RandomGenerator random) {
    return new RetryPolicy(4, 15L, 80L, random);
  }

  /** Maximum number of attempts before failing transfer. */
  public int maxAttempts() {
    return maxAttempts;
  }

  /** Computes jittered sleep interval in milliseconds for 1-based failed attempt index. */
  public long computeDelayMs(int attempt) {
    if (baseDelayMs == 0L) {
      return 0L;
    }
    long shift = Math.min(10, Math.max(0, attempt - 1));
    long exp = baseDelayMs * (1L << shift);
    long capped = Math.min(maxDelayMs, exp);
    long half = Math.max(1L, capped / 2L);
    return half + random.nextLong(half + 1L);
  }
}
