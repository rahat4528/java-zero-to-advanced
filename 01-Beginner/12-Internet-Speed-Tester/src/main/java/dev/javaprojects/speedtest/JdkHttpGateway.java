package dev.javaprojects.speedtest;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Real {@link HttpClient}-backed HTTP gateway with timeouts and TLS verification enabled. */
public final class JdkHttpGateway implements HttpGateway {
  private static final int BUFFER_SIZE = 16_384;
  private final HttpClient client;

  /** Creates a gateway backed by {@link HttpClient} with redirect support and connect timeout. */
  public JdkHttpGateway(Duration connectTimeout) {
    this.client =
        HttpClient.newBuilder()
            .connectTimeout(connectTimeout)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
  }

  @Override
  public LatencyProbeResult head(URI uri, Duration timeout)
      throws IOException, InterruptedException {
    HttpRequest request =
        HttpRequest.newBuilder(uri)
            .timeout(timeout)
            .method("HEAD", HttpRequest.BodyPublishers.noBody())
            .build();
    long start = System.nanoTime();
    HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
    long elapsed = Math.max(1L, System.nanoTime() - start);
    if (response.statusCode() >= 400) {
      throw new IOException("HTTP HEAD failed with status " + response.statusCode());
    }
    return new LatencyProbeResult(response.statusCode(), elapsed);
  }

  @Override
  public DownloadOutcome download(
      URI uri, Duration timeout, Duration maxDuration, ProgressListener progress)
      throws IOException, InterruptedException {
    HttpRequest request = HttpRequest.newBuilder(uri).timeout(timeout).GET().build();
    long start = System.nanoTime();
    HttpResponse<InputStream> response =
        client.send(request, HttpResponse.BodyHandlers.ofInputStream());
    if (response.statusCode() >= 400) {
      try (InputStream body = response.body()) {
        if (body != null) {
          body.readAllBytes();
        }
        throw new IOException("HTTP GET failed with status " + response.statusCode());
      }
    }

    long capNanos = maxDuration.toNanos();
    long totalBytes = 0L;
    boolean capped = false;
    byte[] buffer = new byte[BUFFER_SIZE];
    try (InputStream in = response.body()) {
      while (true) {
        long elapsedNow = System.nanoTime() - start;
        if (elapsedNow >= capNanos) {
          capped = true;
          break;
        }
        int read = in.read(buffer);
        if (read < 0) {
          break;
        }
        totalBytes += read;
        if (progress != null) {
          progress.onProgress(totalBytes, System.nanoTime() - start);
        }
      }
    }
    long totalElapsed = Math.max(1L, System.nanoTime() - start);
    return new DownloadOutcome(totalBytes, totalElapsed, capped);
  }
}
