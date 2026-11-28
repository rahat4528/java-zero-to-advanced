package dev.javaprojects.cloudstorage;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** HTTP client SDK ({@code cloudctl}) supporting auth, parallel chunk uploads, Range download, and shares. */
public final class CloudClient {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private final String baseUrl;
  private final HttpClient http;

  /** Constructs a client pointing cleanly at {@code baseUrl} (e.g. {@code http://127.0.0.1:8080}). */
  public CloudClient(String baseUrl) {
    this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl").replaceAll("/+$", "");
    this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
  }

  /** Registers a tenant with explicit storage quota. */
  public void register(String username, String password, long quotaBytes) {
    Map<String, Object> body =
        Map.of("username", username, "password", password, "quotaBytes", quotaBytes);
    postJson("/api/auth/register", null, body, 201);
  }

  /** Authenticates credentials and retrieves 256-bit bearer token. */
  public String login(String username, String password) {
    Map<String, Object> resp =
        postJson(
            "/api/auth/login",
            null,
            Map.of("username", username, "password", password),
            200);
    return resp.get("token").toString();
  }

  /** Parallel-uploads a local file in fixed-size chunks with per-chunk {@code X-Chunk-SHA256}. */
  public StorageService.StoredFile uploadFileParallel(
      String token, Path localFile, String remotePath, int chunkSize, int concurrency) {
    try {
      byte[] allBytes = Files.readAllBytes(localFile);
      Map<String, Object> initMap =
          postJson(
              "/api/uploads/init",
              token,
              Map.of("path", remotePath, "totalBytes", allBytes.length, "chunkSize", chunkSize),
              201);
      String uploadId = initMap.get("uploadId").toString();
      int totalChunks = ((Number) initMap.get("totalChunks")).intValue();

      ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, concurrency));
      try {
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (int idx = 0; idx < totalChunks; idx++) {
          final int chunkIdx = idx;
          int start = chunkIdx * chunkSize;
          int end = Math.min(allBytes.length, start + chunkSize);
          byte[] slice = java.util.Arrays.copyOfRange(allBytes, start, end);
          futures.add(
              CompletableFuture.runAsync(() -> putChunk(token, uploadId, chunkIdx, slice), pool));
        }
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
      } finally {
        pool.shutdownNow();
      }

      Map<String, Object> committed =
          postJson("/api/uploads/" + uploadId + "/commit", token, Map.of(), 200);
      return new StorageService.StoredFile(
          committed.get("id").toString(),
          committed.get("virtualPath").toString(),
          ((Number) committed.get("sizeBytes")).longValue(),
          committed.get("sha256Hex").toString(),
          committed.get("createdAtUtc").toString());
    } catch (IOException ex) {
      throw new CloudException(500, "Failed uploading file: " + localFile, ex);
    }
  }

  /** Downloads a full or byte-range file slice using authenticated GET. */
  public HttpResponse<byte[]> download(String token, String fileId, String optionalRangeHeader) {
    try {
      HttpRequest.Builder b =
          HttpRequest.newBuilder(URI.create(baseUrl + "/api/files/" + fileId + "/download"))
              .GET()
              .header("Authorization", "Bearer " + token)
              .timeout(Duration.ofSeconds(30));
      if (optionalRangeHeader != null && !optionalRangeHeader.isBlank()) {
        b.header("Range", optionalRangeHeader);
      }
      HttpResponse<byte[]> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
      if (resp.statusCode() >= 400) {
        throw new CloudException(resp.statusCode(), new String(resp.body(), java.nio.charset.StandardCharsets.UTF_8));
      }
      return resp;
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new CloudException(500, "Download request failed", ex);
    }
  }

  /** Creates an expiring/passphrase-protected share link via HTTP API. */
  public StorageService.ShareLink createShare(
      String token, String fileId, long expiresInSec, String optionalPassphrase) {
    Map<String, Object> req = new HashMap<>();
    req.put("fileId", fileId);
    req.put("expiresInSec", expiresInSec);
    if (optionalPassphrase != null && !optionalPassphrase.isEmpty()) {
      req.put("passphrase", optionalPassphrase);
    }
    Map<String, Object> resp = postJson("/api/shares", token, req, 201);
    return new StorageService.ShareLink(
        resp.get("shareToken").toString(),
        resp.get("fileId").toString(),
        resp.get("expiresAtUtc").toString(),
        Boolean.TRUE.equals(resp.get("passwordProtected")));
  }

  /** Retrieves public share payload optionally presenting {@code X-Share-Passphrase}. */
  public HttpResponse<byte[]> fetchShared(String shareToken, String optionalPassphrase) {
    try {
      HttpRequest.Builder b =
          HttpRequest.newBuilder(URI.create(baseUrl + "/s/" + shareToken))
              .GET()
              .timeout(Duration.ofSeconds(15));
      if (optionalPassphrase != null && !optionalPassphrase.isEmpty()) {
        b.header("X-Share-Passphrase", optionalPassphrase);
      }
      return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new CloudException(500, "Shared fetch failed", ex);
    }
  }

  private void putChunk(String token, String uploadId, int idx, byte[] chunkBytes) {
    try {
      String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(chunkBytes));
      HttpRequest req =
          HttpRequest.newBuilder(URI.create(baseUrl + "/api/uploads/" + uploadId + "/chunks/" + idx))
              .PUT(HttpRequest.BodyPublishers.ofByteArray(chunkBytes))
              .header("Authorization", "Bearer " + token)
              .header("X-Chunk-SHA256", sha)
              .timeout(Duration.ofSeconds(20))
              .build();
      HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
      if (resp.statusCode() != 200) {
        throw new CloudException(resp.statusCode(), resp.body());
      }
    } catch (NoSuchAlgorithmException | IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new CloudException(500, "Chunk PUT failed at index " + idx, ex);
    }
  }

  private Map<String, Object> postJson(
      String route, String token, Map<String, Object> payload, int expectedStatus) {
    try {
      String json = MAPPER.writeValueAsString(payload);
      HttpRequest.Builder b =
          HttpRequest.newBuilder(URI.create(baseUrl + route))
              .POST(HttpRequest.BodyPublishers.ofString(json))
              .header("Content-Type", "application/json")
              .timeout(Duration.ofSeconds(15));
      if (token != null) {
        b.header("Authorization", "Bearer " + token);
      }
      HttpResponse<String> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
      if (resp.statusCode() != expectedStatus) {
        throw new CloudException(resp.statusCode(), resp.body());
      }
      return MAPPER.readValue(resp.body(), new TypeReference<Map<String, Object>>() {});
    } catch (CloudException ex) {
      throw ex;
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new CloudException(500, "HTTP POST failed: " + route, ex);
    }
  }
}
