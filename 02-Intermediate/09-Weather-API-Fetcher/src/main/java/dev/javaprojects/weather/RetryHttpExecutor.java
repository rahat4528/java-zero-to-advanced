package dev.javaprojects.weather;

import java.io.IOException;
import java.util.Objects;

/**
 * Executes HTTP GET calls through {@link HttpGateway} with up to {@value #MAX_RETRIES} retries
 * using exponential backoff on HTTP 429, 5xx responses, and transient {@link IOException}s.
 */
public final class RetryHttpExecutor {
  /** Maximum number of retry attempts after an initial transient failure. */
  public static final int MAX_RETRIES = 3;

  /** Base backoff duration in milliseconds before the first retry. */
  public static final long BASE_BACKOFF_MS = 500L;

  private final HttpGateway gateway;
  private final HttpGateway.BackoffSleeper sleeper;
  private final int maxRetries;
  private final long baseBackoffMs;

  /** Constructs a retry executor with standard 3-retry exponential backoff (500ms, 1s, 2s). */
  public RetryHttpExecutor(HttpGateway gateway) {
    this(gateway, Thread::sleep, MAX_RETRIES, BASE_BACKOFF_MS);
  }

  /** Constructs a retry executor with custom sleeper/backoff for deterministic unit tests. */
  public RetryHttpExecutor(
      HttpGateway gateway,
      HttpGateway.BackoffSleeper sleeper,
      int maxRetries,
      long baseBackoffMs) {
    this.gateway = Objects.requireNonNull(gateway, "gateway must not be null");
    this.sleeper = Objects.requireNonNull(sleeper, "sleeper must not be null");
    if (maxRetries < 0 || baseBackoffMs < 0L) {
      throw new WeatherException("Retry limits must be non-negative");
    }
    this.maxRetries = maxRetries;
    this.baseBackoffMs = baseBackoffMs;
  }

  /** Fetches response body on HTTP 2xx or throws {@link WeatherException} after retries. */
  public String getWithRetry(String url) {
    Objects.requireNonNull(url, "url must not be null");
    String lastError = "Unknown error";

    for (int attempt = 0; attempt <= maxRetries; attempt++) {
      try {
        HttpGateway.Response resp = gateway.get(url);
        int status = resp.statusCode();
        if (status >= 200 && status < 300) {
          if (resp.body() == null) {
            throw new WeatherException("Empty HTTP response body from " + url);
          }
          return resp.body();
        }
        if (status == 429 || status >= 500) {
          lastError = "HTTP " + status + " from weather service";
        } else {
          throw new WeatherException("HTTP " + status + " rejected request: " + url);
        }
      } catch (IOException ex) {
        lastError = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new WeatherException("Weather HTTP request interrupted", ex);
      }

      if (attempt < maxRetries) {
        long delayMs = baseBackoffMs * (1L << attempt);
        try {
          sleeper.sleepMillis(delayMs);
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
          throw new WeatherException("Retry backoff interrupted", ex);
        }
      }
    }
    throw new WeatherException(
        "Weather API failed after " + (maxRetries + 1) + " attempts: " + lastError);
  }
}
