package dev.javaprojects.aichatbot;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Stream;

/**
 * HTTP streaming gateway decoupling {@link HttpClient} network I/O from deterministic offline
 * tests (`FakeHttpTransport`).
 */
public interface HttpTransport {
  /** Immutable streaming HTTP response exposing status code, headers, and lazy line stream. */
  record StreamingResponse(
      int statusCode, Map<String, String> headers, Stream<String> lines, String bodyIfError)
      implements AutoCloseable {
    /** Creates an immutable defensive copy of headers. */
    public StreamingResponse {
      headers = headers == null ? Map.of() : Map.copyOf(headers);
    }

    @Override
    public void close() {
      if (lines != null) {
        lines.close();
      }
    }
  }

  /** Asynchronously posts JSON and yields an inspectable response stream cleanly. */
  CompletableFuture<StreamingResponse> postJsonStream(
      String url, String apiKey, String jsonBody, Duration timeout);

  /** Real JDK {@link HttpClient} streaming implementation with explicit timeouts and TLS. */
  final class JdkHttpTransport implements HttpTransport {
    private final HttpClient client;

    /** Constructs a streaming client honoring standard TLS verification and timeout bounds. */
    public JdkHttpTransport(Duration connectTimeout) {
      this.client =
          HttpClient.newBuilder()
              .connectTimeout(connectTimeout)
              .followRedirects(HttpClient.Redirect.NORMAL)
              .build();
    }

    @Override
    public CompletableFuture<StreamingResponse> postJsonStream(
        String url, String apiKey, String jsonBody, Duration timeout) {
      HttpRequest.Builder builder =
          HttpRequest.newBuilder(URI.create(url))
              .timeout(timeout)
              .header("Content-Type", "application/json")
              .header("Accept", "text/event-stream")
              .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
      if (apiKey != null && !apiKey.isBlank()) {
        builder.header("Authorization", "Bearer " + apiKey);
      }
      return client
          .sendAsync(builder.build(), HttpResponse.BodyHandlers.ofLines())
          .thenApply(
              resp -> {
                String retryAfter = resp.headers().firstValue("Retry-After").orElse("");
                Map<String, String> hdrs =
                    retryAfter.isBlank() ? Map.of() : Map.of("retry-after", retryAfter);
                if (resp.statusCode() >= 400) {
                  String errBody;
                  try (Stream<String> bodyLines = resp.body()) {
                    errBody = String.join("\n", bodyLines.toList());
                  }
                  return new StreamingResponse(resp.statusCode(), hdrs, Stream.empty(), errBody);
                }
                return new StreamingResponse(resp.statusCode(), hdrs, resp.body(), "");
              });
    }
  }

  /** Scripted offline transport queueing canned responses cleanly and recording request JSONs. */
  final class FakeHttpTransport implements HttpTransport {
    private final Queue<StreamingResponse> scripted = new ConcurrentLinkedQueue<>();
    private final Queue<String> capturedBodies = new ConcurrentLinkedQueue<>();

    /** Queues one canned response (`200`, `429`, `500`, etc.) in FIFO order cleanly. */
    public FakeHttpTransport enqueue(StreamingResponse response) {
      scripted.add(Objects.requireNonNull(response, "response"));
      return this;
    }

    @Override
    public CompletableFuture<StreamingResponse> postJsonStream(
        String url, String apiKey, String jsonBody, Duration timeout) {
      capturedBodies.add(jsonBody);
      StreamingResponse next = scripted.poll();
      if (next == null) {
        return CompletableFuture.failedFuture(new ChatbotException("No scripted HTTP response left"));
      }
      return CompletableFuture.completedFuture(next);
    }

    /** Returns immutable list of request JSON payloads sent during the test run. */
    public List<String> capturedBodies() {
      return List.copyOf(capturedBodies);
    }
  }
}
