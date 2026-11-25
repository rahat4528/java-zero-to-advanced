package dev.javaprojects.speedtest;

import java.io.IOException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic offline fake implementation of {@link HttpGateway} supporting offline demos,
 * configurable latencies/payloads, timeouts, and unreachable-host simulation.
 */
public final class FakeHttpGateway implements HttpGateway {
  private final List<Long> latencySamplesNanos;
  private final long downloadBytes;
  private final long downloadDurationNanos;
  private final FailureMode failureMode;
  private int headCallCount;

  /** Creates a standard deterministic offline mock producing ~12ms pings and 1 MB in 0.5 s. */
  public FakeHttpGateway() {
    this(
        List.of(12_000_000L, 15_000_000L, 11_000_000L, 14_000_000L, 13_000_000L),
        2_000_000L,
        500_000_000L,
        FailureMode.NONE);
  }

  /** Creates a configurable fake gateway for testing edge and error paths. */
  public FakeHttpGateway(
      List<Long> latencySamplesNanos,
      long downloadBytes,
      long downloadDurationNanos,
      FailureMode failureMode) {
    this.latencySamplesNanos =
        List.copyOf(Objects.requireNonNull(latencySamplesNanos, "latencySamples must not be null"));
    this.downloadBytes = downloadBytes;
    this.downloadDurationNanos = downloadDurationNanos;
    this.failureMode = Objects.requireNonNull(failureMode, "failureMode must not be null");
  }

  @Override
  public LatencyProbeResult head(URI uri, Duration timeout) throws IOException {
    if (failureMode == FailureMode.TIMEOUT) {
      throw new HttpTimeoutException("Simulated HEAD request timeout for " + uri);
    }
    if (failureMode == FailureMode.UNREACHABLE_HOST) {
      throw new UnknownHostException("Simulated unreachable host: " + uri.getHost());
    }
    long nanos =
        latencySamplesNanos.isEmpty()
            ? 10_000_000L
            : latencySamplesNanos.get(headCallCount % latencySamplesNanos.size());
    headCallCount++;
    return new LatencyProbeResult(200, nanos);
  }

  @Override
  public DownloadOutcome download(
      URI uri, Duration timeout, Duration maxDuration, ProgressListener progress)
      throws IOException {
    if (failureMode == FailureMode.TIMEOUT) {
      throw new HttpTimeoutException("Simulated download timeout for " + uri);
    }
    if (failureMode == FailureMode.UNREACHABLE_HOST) {
      throw new UnknownHostException("Simulated unreachable host: " + uri.getHost());
    }
    if (progress != null && downloadBytes > 0) {
      progress.onProgress(downloadBytes / 2, downloadDurationNanos / 2);
      progress.onProgress(downloadBytes, downloadDurationNanos);
    }
    boolean capped = downloadDurationNanos >= maxDuration.toNanos();
    return new DownloadOutcome(downloadBytes, downloadDurationNanos, capped);
  }

  /** Simulated network failure mode. */
  public enum FailureMode {
    NONE,
    TIMEOUT,
    UNREACHABLE_HOST
  }
}
