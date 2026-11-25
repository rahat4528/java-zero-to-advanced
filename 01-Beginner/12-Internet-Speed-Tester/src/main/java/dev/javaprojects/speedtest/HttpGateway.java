package dev.javaprojects.speedtest;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;

/** Abstraction over HTTP latency probes and streamed downloads for online and mock execution. */
public interface HttpGateway {
  /** Sends a HEAD probe to {@code uri} and returns status + elapsed nanoseconds. */
  LatencyProbeResult head(URI uri, Duration timeout) throws IOException, InterruptedException;

  /** Streams a GET download from {@code uri}, stopping cleanly after {@code maxDuration}. */
  DownloadOutcome download(
      URI uri, Duration timeout, Duration maxDuration, ProgressListener progress)
      throws IOException, InterruptedException;

  /** Callback receiving incremental byte counts during download. */
  @FunctionalInterface
  interface ProgressListener {
    /** Called periodically with total bytes read and elapsed nanoseconds so far. */
    void onProgress(long bytesSoFar, long elapsedNanos);
  }

  /** Result of one HTTP HEAD request. */
  record LatencyProbeResult(int statusCode, long elapsedNanos) {}

  /** Outcome of a streamed download probe. */
  record DownloadOutcome(long bytesRead, long elapsedNanos, boolean cappedByTimeLimit) {}
}
