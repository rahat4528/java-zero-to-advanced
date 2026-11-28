package dev.javaprojects.cloudstorage;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Multi-threaded HTTP cloud storage daemon ({@code cloudd}) backed by JDK {@link HttpServer}. */
public final class CloudServer implements AutoCloseable {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final long DEFAULT_QUOTA = 10L * 1024L * 1024L;

  private final AuthService authService;
  private final StorageService storageService;
  private final HttpServer server;
  private final ExecutorService executor;

  /** Constructs and binds cloud HTTP endpoints cleanly without starting until {@link #start()}. */
  public CloudServer(
      String host, int port, AuthService authService, StorageService storageService)
      throws IOException {
    this.authService = Objects.requireNonNull(authService, "authService");
    this.storageService = Objects.requireNonNull(storageService, "storageService");
    this.server = HttpServer.create(new InetSocketAddress(host, port), 0);
    this.executor = Executors.newVirtualThreadPerTaskExecutor();
    this.server.setExecutor(executor);
    registerRoutes();
  }

  /** Starts listening for HTTP requests. */
  public void start() {
    server.start();
  }

  /** Returns actual bound TCP port (useful when binding ephemeral port {@code 0}). */
  public int port() {
    return server.getAddress().getPort();
  }

  @Override
  public void close() {
    server.stop(1);
    executor.shutdown();
    try {
      executor.awaitTermination(3, TimeUnit.SECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private void registerRoutes() {
    server.createContext("/api/auth/register", ex -> handleJson(ex, this::handleRegister));
    server.createContext("/api/auth/login", ex -> handleJson(ex, this::handleLogin));
    server.createContext("/api/uploads/init", ex -> handleJson(ex, this::handleUploadInit));
    server.createContext("/api/uploads/", ex -> handleJson(ex, this::handleUploadSubroute));
    server.createContext("/api/files", ex -> handleJson(ex, this::handleFilesRoute));
    server.createContext("/api/shares", ex -> handleJson(ex, this::handleCreateShare));
    server.createContext("/s/", ex -> handleJson(ex, this::handleSharedDownload));
  }

  @FunctionalInterface
  private interface Handler {
    void accept(HttpExchange exchange) throws IOException;
  }

  private void handleJson(HttpExchange exchange, Handler handler) throws IOException {
    try {
      handler.accept(exchange);
    } catch (CloudException ex) {
      sendJson(exchange, ex.httpStatus(), Map.of("error", ex.getMessage()));
    } catch (RuntimeException ex) {
      sendJson(exchange, 400, Map.of("error", ex.getMessage() == null ? "Bad request" : ex.getMessage()));
    } finally {
      exchange.close();
    }
  }

  private void handleRegister(HttpExchange exchange) throws IOException {
    requireMethod(exchange, "POST");
    Map<String, Object> body = readJsonMap(exchange);
    String user = str(body, "username");
    char[] pass = str(body, "password").toCharArray();
    long quota =
        body.get("quotaBytes") instanceof Number n ? n.longValue() : DEFAULT_QUOTA;
    long userId = authService.register(user, pass, quota);
    sendJson(exchange, 201, Map.of("userId", userId, "username", user, "quotaBytes", quota));
  }

  private void handleLogin(HttpExchange exchange) throws IOException {
    requireMethod(exchange, "POST");
    Map<String, Object> body = readJsonMap(exchange);
    String user = str(body, "username");
    char[] pass = str(body, "password").toCharArray();
    String token = authService.login(user, pass);
    sendJson(exchange, 200, Map.of("token", token, "username", user));
  }

  private void handleUploadInit(HttpExchange exchange) throws IOException {
    requireMethod(exchange, "POST");
    AuthService.AuthenticatedUser user = requireBearer(exchange);
    Map<String, Object> body = readJsonMap(exchange);
    String path = str(body, "path");
    long totalBytes = ((Number) body.get("totalBytes")).longValue();
    int chunkSize = ((Number) body.get("chunkSize")).intValue();
    StorageService.UploadSession sess = storageService.initUpload(user, path, totalBytes, chunkSize);
    sendJson(exchange, 201, sess);
  }

  private void handleUploadSubroute(HttpExchange exchange) throws IOException {
    AuthService.AuthenticatedUser user = requireBearer(exchange);
    String path = exchange.getRequestURI().getPath();
    String rel = path.substring("/api/uploads/".length());
    String[] parts = rel.split("/");
    if (parts.length == 3 && "chunks".equals(parts[1]) && "PUT".equalsIgnoreCase(exchange.getRequestMethod())) {
      int chunkIdx = Integer.parseInt(parts[2]);
      String expectedSha = exchange.getRequestHeaders().getFirst("X-Chunk-SHA256");
      byte[] chunkBytes;
      try (InputStream in = exchange.getRequestBody()) {
        chunkBytes = in.readAllBytes();
      }
      storageService.uploadChunk(user, parts[0], chunkIdx, chunkBytes, expectedSha);
      sendJson(exchange, 200, Map.of("chunkIndex", chunkIdx, "status", "OK"));
      return;
    }
    if (parts.length == 2 && "chunks".equals(parts[1]) && "GET".equalsIgnoreCase(exchange.getRequestMethod())) {
      List<Integer> list = storageService.listUploadedChunks(user, parts[0]);
      sendJson(exchange, 200, Map.of("chunks", list));
      return;
    }
    if (parts.length == 2 && "commit".equals(parts[1]) && "POST".equalsIgnoreCase(exchange.getRequestMethod())) {
      StorageService.StoredFile stored = storageService.commitUpload(user, parts[0]);
      sendJson(exchange, 200, stored);
      return;
    }
    throw new CloudException(404, "Unknown upload endpoint: " + path);
  }

  private void handleFilesRoute(HttpExchange exchange) throws IOException {
    AuthService.AuthenticatedUser user = requireBearer(exchange);
    String path = exchange.getRequestURI().getPath();
    if ("/api/files".equals(path) && "GET".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendJson(exchange, 200, storageService.listFiles(user));
      return;
    }
    if (path.startsWith("/api/files/") && path.endsWith("/download")
        && "GET".equalsIgnoreCase(exchange.getRequestMethod())) {
      String id =
          path.substring("/api/files/".length(), path.length() - "/download".length());
      StorageService.BlobResource res = storageService.openOwnedFile(user, id);
      serveBlobWithRange(exchange, res);
      return;
    }
    throw new CloudException(404, "Unknown files route: " + path);
  }

  private void handleCreateShare(HttpExchange exchange) throws IOException {
    requireMethod(exchange, "POST");
    AuthService.AuthenticatedUser user = requireBearer(exchange);
    Map<String, Object> body = readJsonMap(exchange);
    String fileId = str(body, "fileId");
    long expiresSec =
        body.get("expiresInSec") instanceof Number n ? n.longValue() : 3600L;
    Object rawPass = body.get("passphrase");
    char[] pass = rawPass == null ? new char[0] : rawPass.toString().toCharArray();
    StorageService.ShareLink link = storageService.createShareLink(user, fileId, expiresSec, pass);
    sendJson(exchange, 201, link);
  }

  private void handleSharedDownload(HttpExchange exchange) throws IOException {
    requireMethod(exchange, "GET");
    String path = exchange.getRequestURI().getPath();
    String token = path.substring("/s/".length());
    String passHeader = exchange.getRequestHeaders().getFirst("X-Share-Passphrase");
    char[] pass = passHeader == null ? new char[0] : passHeader.toCharArray();
    StorageService.BlobResource res = storageService.openSharedFile(token, pass);
    serveBlobWithRange(exchange, res);
  }

  private static void serveBlobWithRange(HttpExchange exchange, StorageService.BlobResource res)
      throws IOException {
    long total = res.totalBytes();
    String range = exchange.getRequestHeaders().getFirst("Range");
    exchange.getResponseHeaders().add("Accept-Ranges", "bytes");
    exchange.getResponseHeaders().add("ETag", "\"" + res.sha256Hex() + "\"");

    long start = 0L;
    long end = total > 0 ? total - 1L : -1L;
    int status = 200;

    if (range != null && range.startsWith("bytes=")) {
      if (total == 0) {
        throw new CloudException(416, "Empty file cannot satisfy byte Range");
      }
      String spec = range.substring("bytes=".length()).trim();
      String[] bounds = spec.split("-", -1);
      start = bounds[0].isEmpty() ? 0L : Long.parseLong(bounds[0]);
      end = bounds.length > 1 && !bounds[1].isEmpty() ? Long.parseLong(bounds[1]) : total - 1L;
      if (start < 0 || start >= total || end < start) {
        throw new CloudException(416, "Unsatisfiable Range: " + range);
      }
      end = Math.min(total - 1L, end);
      status = 206;
      exchange
          .getResponseHeaders()
          .add("Content-Range", "bytes " + start + "-" + end + "/" + total);
    }

    long len = total == 0 ? 0L : (end - start + 1L);
    exchange.sendResponseHeaders(status, len);
    if (len > 0) {
      try (FileChannel fc = FileChannel.open(res.physicalPath(), StandardOpenOption.READ);
          OutputStream os = exchange.getResponseBody()) {
        byte[] buf = new byte[16_384];
        long pos = start;
        long remaining = len;
        while (remaining > 0) {
          int want = (int) Math.min(buf.length, remaining);
          java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(buf, 0, want);
          int n = fc.read(bb, pos);
          if (n == -1) {
            break;
          }
          os.write(buf, 0, n);
          pos += n;
          remaining -= n;
        }
      }
    }
  }

  private AuthService.AuthenticatedUser requireBearer(HttpExchange exchange) {
    String header = exchange.getRequestHeaders().getFirst("Authorization");
    if (header == null || !header.startsWith("Bearer ")) {
      throw new CloudException(401, "Missing Bearer authorization header.");
    }
    return authService.authenticateBearer(header.substring("Bearer ".length()));
  }

  private static void requireMethod(HttpExchange exchange, String expected) {
    if (!expected.equalsIgnoreCase(exchange.getRequestMethod())) {
      throw new CloudException(405, "Expected HTTP " + expected);
    }
  }

  private static Map<String, Object> readJsonMap(HttpExchange exchange) throws IOException {
    try (InputStream in = exchange.getRequestBody()) {
      return MAPPER.readValue(in, new TypeReference<Map<String, Object>>() {});
    }
  }

  private static String str(Map<String, Object> map, String key) {
    Object v = map.get(key);
    if (v == null) {
      throw new CloudException(400, "Missing field: " + key);
    }
    return v.toString();
  }

  private static void sendJson(HttpExchange exchange, int status, Object payload)
      throws IOException {
    byte[] bytes = MAPPER.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(bytes);
    }
  }
}
