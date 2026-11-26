package dev.javaprojects.weather;

import java.io.IOException;

/**
 * HTTP transport abstraction allowing real {@link java.net.http.HttpClient} calls and deterministic
 * offline unit-test fakes.
 */
public interface HttpGateway {
  /** Immutable HTTP response snapshot. */
  record Response(int statusCode, String body) {}

  /** Injectable sleep hook for retry backoff loops. */
  @FunctionalInterface
  interface BackoffSleeper {
    /** Pauses execution for {@code millis} milliseconds between retry attempts. */
    void sleepMillis(long millis) throws InterruptedException;
  }

  /** Performs an HTTP GET request to {@code url}. */
  Response get(String url) throws IOException, InterruptedException;
}
