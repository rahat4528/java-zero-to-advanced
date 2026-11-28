package dev.javaprojects.autoscheduler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Pluggable post delivery targets: local File archive, deterministic Mock, and signed Webhook. */
public interface PublishChannel {

  /** Channel identifier matched against {@code scheduled_posts.channel_name}. */
  String name();

  /** Delivers post payload and returns a confirmation receipt reference. */
  String publish(long postId, String title, String body, Instant scheduledAt) throws Exception;

  /** Writes JSON post snapshots to disk inside an output directory. */
  final class FileChannel implements PublishChannel {
    private static final ObjectMapper MAPPER =
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private final String name;
    private final Path outputDir;

    /** Creates a file-based publishing sink under {@code outputDir}. */
    public FileChannel(String name, Path outputDir) {
      this.name = Objects.requireNonNull(name, "name");
      this.outputDir = Objects.requireNonNull(outputDir, "outputDir");
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public String publish(long postId, String title, String body, Instant scheduledAt)
        throws IOException {
      Files.createDirectories(outputDir);
      Path out = outputDir.resolve("post_" + postId + "_" + scheduledAt.getEpochSecond() + ".json");
      String json =
          MAPPER.writeValueAsString(
              Map.of(
                  "postId", postId,
                  "title", title,
                  "body", body,
                  "scheduledAt", scheduledAt.toString()));
      Files.writeString(out, json + "\n", StandardCharsets.UTF_8);
      return out.getFileName().toString();
    }
  }

  /** Thread-safe in-memory sink supporting failure injection for automated retry tests. */
  final class MockChannel implements PublishChannel {
    private final String name;
    private final List<String> published = new CopyOnWriteArrayList<>();
    private final AtomicInteger failRemaining = new AtomicInteger(0);

    /** Creates a mock publisher channel. */
    public MockChannel(String name) {
      this.name = Objects.requireNonNull(name, "name");
    }

    /** Configures next N delivery calls to fail cleanly for retry verification. */
    public void failNextAttempts(int count) {
      failRemaining.set(count);
    }

    /** Snapshot of captured published titles/IDs. */
    public List<String> publishedEntries() {
      return List.copyOf(published);
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public String publish(long postId, String title, String body, Instant scheduledAt) {
      if (failRemaining.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
        throw new SchedulerException(1, "Simulated mock transport outage");
      }
      published.add(postId + ":" + title);
      return "mock-ok-" + postId;
    }
  }

  /** HTTP POST webhook publisher signing JSON bodies with {@code X-Signature-256: sha256=<HMAC>}. */
  final class WebhookChannel implements PublishChannel {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String name;
    private final URI endpoint;
    private final byte[] hmacSecret;
    private final HttpClient http;

    /** Creates a webhook publisher signing requests with UTF-8 {@code secret}. */
    public WebhookChannel(String name, URI endpoint, String secret) {
      this.name = Objects.requireNonNull(name, "name");
      this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
      Objects.requireNonNull(secret, "secret");
      if (secret.isEmpty()) {
        throw new SchedulerException(2, "Webhook HMAC secret cannot be empty.");
      }
      this.hmacSecret = secret.getBytes(StandardCharsets.UTF_8);
      this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    /** Computes standard {@code sha256=<hex>} HMAC-SHA256 signature over raw UTF-8 payload. */
    public static String signPayload(byte[] secret, byte[] payload) {
      try {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload));
      } catch (GeneralSecurityException ex) {
        throw new SchedulerException(1, "HmacSHA256 computation failed", ex);
      }
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public String publish(long postId, String title, String body, Instant scheduledAt)
        throws IOException, InterruptedException {
      byte[] jsonBytes =
          MAPPER
              .writeValueAsString(
                  Map.of(
                      "postId", postId,
                      "title", title,
                      "body", body,
                      "scheduledAt", scheduledAt.toString()))
              .getBytes(StandardCharsets.UTF_8);
      String signature = signPayload(hmacSecret, jsonBytes);
      HttpRequest req =
          HttpRequest.newBuilder(endpoint)
              .POST(HttpRequest.BodyPublishers.ofByteArray(jsonBytes))
              .header("Content-Type", "application/json; charset=utf-8")
              .header("X-Signature-256", signature)
              .timeout(Duration.ofSeconds(15))
              .build();
      HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new SchedulerException(1, "Webhook returned HTTP " + resp.statusCode());
      }
      return "http-" + resp.statusCode();
    }
  }
}
