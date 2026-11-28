package dev.javaprojects.downloader;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;

/** Entry point supporting CLI direct HTTP download, {@code --demo}, and Swing manager UI. */
public final class Main {
  private Main() {}

  /** Main CLI and GUI entry point. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (DownloadException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(ex.exitCode());
    }
  }

  static void run(String[] args) {
    HttpClient client = DownloadEngine.defaultHttpClient();
    DownloadEngine engine =
        new DownloadEngine(
            client, new SourceResolver.HttpSourceResolver(client), RetryPolicy.standard());

    if (args.length == 0) {
      DownloadQueueStore store = new DownloadQueueStore(Path.of("downloads", "queue.json"));
      SwingUtilities.invokeLater(() -> new DownloaderFrame(engine, store).setVisible(true));
      return;
    }

    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      case "download" -> handleDownload(args, engine);
      default -> throw new DownloadException(2, "Unknown option or command: " + args[0]);
    }
  }

  private static void handleDownload(String[] args, DownloadEngine engine) {
    URI url = null;
    Path outDir = Path.of("downloads");
    String sha = "";
    int segments = 4;
    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--url" -> url = URI.create(requireArg(args, ++i, "--url"));
        case "--out" -> outDir = Path.of(requireArg(args, ++i, "--out"));
        case "--sha256" -> sha = requireArg(args, ++i, "--sha256");
        case "--segments" -> segments = Integer.parseInt(requireArg(args, ++i, "--segments"));
        default -> throw new DownloadException(2, "Unknown download flag: " + args[i]);
      }
    }
    if (url == null) {
      throw new DownloadException(2, "download requires --url <http/https url>");
    }
    DownloadEngine.DownloadOutcome outcome =
        engine.download(
            new DownloadEngine.DownloadRequest(url, outDir, null, segments, sha),
            new AtomicBoolean(false),
            (done, total) -> {});
    System.out.println(
        "Downloaded " + outcome.targetFile() + " bytes=" + outcome.bytesDownloaded());
  }

  private static void runDemo() {
    System.out.println(
        "NOTE: General HTTP/HTTPS direct downloader only (no DRM circumvention).");
    byte[] payload = new byte[128 * 1024];
    for (int i = 0; i < payload.length; i++) {
      payload[i] = (byte) ((i * 13) & 0xFF);
    }

    Path tmp = null;
    HttpServer server = null;
    try {
      String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
      tmp = Files.createTempDirectory("dl-demo-");
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext(
          "/sample-media.bin",
          exchange -> {
            exchange.getResponseHeaders().add("Accept-Ranges", "bytes");
            exchange.getResponseHeaders().add("ETag", "\"v1\"");
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
              exchange.getResponseHeaders().add("Content-Length", Integer.toString(payload.length));
              exchange.sendResponseHeaders(200, -1);
              exchange.close();
              return;
            }
            String range = exchange.getRequestHeaders().getFirst("Range");
            int start = 0;
            int end = payload.length - 1;
            int status = 200;
            if (range != null && range.startsWith("bytes=")) {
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
          });
      server.start();

      HttpClient client = DownloadEngine.defaultHttpClient();
      DownloadEngine engine =
          new DownloadEngine(
              client,
              new SourceResolver.HttpSourceResolver(client),
              RetryPolicy.fast(new Random(42L)));
      URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/sample-media.bin");
      DownloadEngine.DownloadOutcome outcome =
          engine.download(
              new DownloadEngine.DownloadRequest(url, tmp, null, 4, sha),
              new AtomicBoolean(false),
              (d, t) -> {});

      System.out.println(
          "Segmented="
              + outcome.segmented()
              + " DownloadedBytes="
              + outcome.bytesDownloaded()
              + " ShaMatch="
              + outcome.sha256Hex().equals(sha));
    } catch (Exception ex) {
      throw new DownloadException(1, "Demo failed", ex);
    } finally {
      if (server != null) {
        server.stop(0);
      }
      deleteTree(tmp);
    }
  }

  private static String requireArg(String[] args, int idx, String flag) {
    if (idx >= args.length) {
      throw new DownloadException(2, "Missing argument after " + flag);
    }
    return args[idx];
  }

  private static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                  // Best-effort temp cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar youtube-video-downloader-1.0.0.jar [command]
          (no args)    Launch Swing Download Queue UI (Direct authorized HTTP/HTTPS URLs only)
          --demo       Run loopback HttpServer segmented + SHA-256 download verification demo
          download     --url <http/https url> [--out <dir>] [--segments <1-8>] [--sha256 <hex>]
          -h, --help   Show help message
        """);
  }
}
