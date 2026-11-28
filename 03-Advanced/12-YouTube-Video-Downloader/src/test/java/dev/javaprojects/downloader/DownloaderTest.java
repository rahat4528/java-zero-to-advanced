package dev.javaprojects.downloader;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic tests against local HttpServer: resume, segmented Range, backoff, SHA-256 .failed. */
final class DownloaderTest {

  @Test
  void safeFilenameNeutralizesTraversalAndReservedNames() {
    assertEquals("passwd", SafeFilename.sanitize("..\\..\\etc\\passwd"));
    assertEquals("evil.mp4", SafeFilename.sanitize("../../dir/evil.mp4"));
    assertEquals("_CON.txt", SafeFilename.sanitize("CON.txt"));
    assertEquals("_NUL", SafeFilename.sanitize("NUL"));
    assertEquals("a_b_c.bin", SafeFilename.sanitize("a:b?c.bin"));
    assertEquals("download.bin", SafeFilename.sanitize("   "));
  }

  @Test
  void singleStreamResumeSegmentedRetryBackoffAndShaFailureQuarantine(@TempDir Path tempDir)
      throws Exception {
    byte[] payload = new byte[120_000];
    for (int i = 0; i < payload.length; i++) {
      payload[i] = (byte) ((i * 19 + 3) & 0xFF);
    }
    String expectedSha =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));

    AtomicInteger transientFailures = new AtomicInteger(2);
    AtomicBoolean dropFirstConnectionMidway = new AtomicBoolean(true);
    AtomicInteger rangeRequestsSeen = new AtomicInteger(0);

    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setExecutor(Executors.newFixedThreadPool(4));
    server.createContext(
        "/video.bin",
        exchange -> servePayload(
            exchange, payload, transientFailures, dropFirstConnectionMidway, rangeRequestsSeen));
    server.start();

    try {
      HttpClient client = DownloadEngine.defaultHttpClient();
      DownloadEngine engine =
          new DownloadEngine(
              client,
              new SourceResolver.HttpSourceResolver(client),
              RetryPolicy.fast(new Random(7L)));
      URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/video.bin");

      // 1) Start single-stream transfer, simulate drop/cancel halfway, then resume via .part/.part.meta
      AtomicBoolean cancelFirst = new AtomicBoolean(false);
      assertThrows(
          DownloadException.class,
          () ->
              engine.download(
                  new DownloadEngine.DownloadRequest(uri, tempDir, "resumed.bin", 1, expectedSha),
                  cancelFirst,
                  (done, total) -> {
                    if (done >= 32_768) {
                      cancelFirst.set(true);
                    }
                  }));
      assertTrue(Files.isRegularFile(tempDir.resolve("resumed.bin.part")));
      assertTrue(Files.isRegularFile(tempDir.resolve("resumed.bin.part.meta")));

      DownloadEngine.DownloadOutcome resumedOut =
          engine.download(
              new DownloadEngine.DownloadRequest(uri, tempDir, "resumed.bin", 1, expectedSha),
              new AtomicBoolean(false),
              (d, t) -> {});
      assertTrue(resumedOut.resumed());
      assertArrayEquals(payload, Files.readAllBytes(resumedOut.targetFile()));
      assertFalse(Files.exists(tempDir.resolve("resumed.bin.part")));

      // 2) Parallel segmented download cleanly retries 503 transients & completes
      transientFailures.set(2);
      dropFirstConnectionMidway.set(false);
      DownloadEngine.DownloadOutcome segmentedOut =
          engine.download(
              new DownloadEngine.DownloadRequest(uri, tempDir, "segmented.bin", 4, expectedSha),
              new AtomicBoolean(false),
              (d, t) -> {});
      assertTrue(segmentedOut.segmented());
      assertArrayEquals(payload, Files.readAllBytes(segmentedOut.targetFile()));
      assertTrue(rangeRequestsSeen.get() >= 5);

      // 3) SHA-256 mismatch moves .part to .failed
      assertThrows(
          DownloadException.class,
          () ->
              engine.download(
                  new DownloadEngine.DownloadRequest(
                      uri, tempDir, "corrupt.bin", 2, "00000000000000000000"),
                  new AtomicBoolean(false),
                  (d, t) -> {}));
      assertTrue(Files.isRegularFile(tempDir.resolve("corrupt.bin.failed")));
      assertFalse(Files.exists(tempDir.resolve("corrupt.bin")));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void queuePersistenceAndDrmRefusalWorkCleanly(@TempDir Path tempDir) {
    HttpClient client = DownloadEngine.defaultHttpClient();
    SourceResolver resolver = new SourceResolver.HttpSourceResolver(client);
    assertThrows(
        DownloadException.class,
        () -> resolver.resolve(URI.create("https://example.invalid/stream.mpd")));

    DownloadQueueStore store = new DownloadQueueStore(tempDir.resolve("queue.json"));
    store.upsert(
        new DownloadQueueStore.QueueItem(
            "job-1",
            "http://127.0.0.1/file.bin",
            tempDir.toString(),
            "file.bin",
            4,
            "",
            DownloadQueueStore.QueueStatus.PAUSED,
            4096L,
            8192L,
            "Paused by user"));
    List<DownloadQueueStore.QueueItem> reloaded = store.loadAll();
    assertEquals(1, reloaded.size());
    assertEquals(DownloadQueueStore.QueueStatus.PAUSED, reloaded.get(0).status());
  }

  @Test
  void swingDownloaderFrameSmokeTest(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
    HttpClient client = DownloadEngine.defaultHttpClient();
    DownloadEngine engine =
        new DownloadEngine(
            client, new SourceResolver.HttpSourceResolver(client), RetryPolicy.standard());
    DownloadQueueStore store = new DownloadQueueStore(tempDir.resolve("ui-queue.json"));
    SwingUtilities.invokeAndWait(
        () -> {
          DownloaderFrame frame = new DownloaderFrame(engine, store);
          frame.setVisible(true);
          frame.dispose();
        });
  }

  private static void servePayload(
      HttpExchange exchange,
      byte[] payload,
      AtomicInteger transientFailures,
      AtomicBoolean unusedDropFlag,
      AtomicInteger rangeRequestsSeen)
      throws IOException {
    exchange.getResponseHeaders().add("Accept-Ranges", "bytes");
    exchange.getResponseHeaders().add("ETag", "\"etag-1\"");
    if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
      exchange.getResponseHeaders().add("Content-Length", Integer.toString(payload.length));
      exchange.sendResponseHeaders(200, -1);
      exchange.close();
      return;
    }

    if (transientFailures.getAndDecrement() > 0) {
      exchange.sendResponseHeaders(503, -1);
      exchange.close();
      return;
    }

    String range = exchange.getRequestHeaders().getFirst("Range");
    int start = 0;
    int end = payload.length - 1;
    int status = 200;
    if (range != null && range.startsWith("bytes=")) {
      rangeRequestsSeen.incrementAndGet();
      String[] parts = range.substring("bytes=".length()).split("-");
      start = Integer.parseInt(parts[0]);
      if (parts.length > 1 && !parts[1].isEmpty()) {
        end = Math.min(payload.length - 1, Integer.parseInt(parts[1]));
      }
      status = 206;
      exchange
          .getResponseHeaders()
          .add("Content-Range", "bytes " + start + "-" + end + "/" + payload.length);
    }
    int len = end - start + 1;
    exchange.sendResponseHeaders(status, len);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(payload, start, len);
    }
  }
}
