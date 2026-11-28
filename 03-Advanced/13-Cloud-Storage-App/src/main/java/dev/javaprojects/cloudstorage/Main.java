package dev.javaprojects.cloudstorage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Comparator;
import java.util.stream.Stream;

/** Combined CLI launcher for {@code cloudd} server, {@code cloudctl} client, and {@code --demo}. */
public final class Main {
  private Main() {}

  /** Main CLI entrypoint returning non-zero exit code on failure. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (CloudException ex) {
      System.err.println("Error (" + ex.httpStatus() + "): " + ex.getMessage());
      System.exit(2);
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      System.err.println("Error: " + ex.getMessage());
      System.exit(1);
    }
  }

  static void run(String[] args) throws IOException, InterruptedException {
    if (args.length == 0) {
      printUsage();
      throw new CloudException(400, "Specify cloudd, cloudctl, or --demo.");
    }
    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      case "cloudd" -> runServer(args);
      case "cloudctl" -> runClient(args);
      default -> throw new CloudException(400, "Unknown option or command: " + args[0]);
    }
  }

  private static void runServer(String[] args) throws IOException, InterruptedException {
    int port = 8080;
    Path dataDir = Path.of("cloud-data");
    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--port" -> port = Integer.parseInt(requireArg(args, ++i, "--port"));
        case "--data-dir" -> dataDir = Path.of(requireArg(args, ++i, "--data-dir"));
        default -> throw new CloudException(400, "Unknown cloudd flag: " + args[i]);
      }
    }
    Database db = new Database(dataDir.resolve("cloud.db"));
    Clock clock = Clock.systemUTC();
    AuthService auth = AuthService.production(db, clock);
    StorageService storage = new StorageService(db, auth, dataDir, clock);
    try (CloudServer server = new CloudServer("127.0.0.1", port, auth, storage)) {
      server.start();
      System.out.println("cloudd listening on http://127.0.0.1:" + server.port());
      Thread.sleep(Long.MAX_VALUE);
    }
  }

  private static void runClient(String[] args) {
    if (args.length < 2) {
      throw new CloudException(400, "cloudctl requires subcommand (register|upload)");
    }
    String baseUrl = "http://127.0.0.1:8080";
    for (int i = 1; i < args.length - 1; i++) {
      if ("--url".equals(args[i])) {
        baseUrl = args[i + 1];
      }
    }
    CloudClient client = new CloudClient(baseUrl);
    switch (args[1]) {
      case "register" -> {
        String user = findFlag(args, "--user");
        String pass = readEnvOrFlag(args, "--pass-env");
        client.register(user, pass, 10L * 1024L * 1024L);
        System.out.println("Registered tenant: " + user);
      }
      case "upload" -> {
        String user = findFlag(args, "--user");
        String pass = readEnvOrFlag(args, "--pass-env");
        Path file = Path.of(findFlag(args, "--file"));
        String remote = findFlag(args, "--remote");
        String token = client.login(user, pass);
        StorageService.StoredFile stored = client.uploadFileParallel(token, file, remote, 65_536, 4);
        System.out.println("Uploaded id=" + stored.id() + " sha256=" + stored.sha256Hex());
      }
      default -> throw new CloudException(400, "Unknown cloudctl action: " + args[1]);
    }
  }

  private static void runDemo() throws IOException {
    Path tmp = Files.createTempDirectory("cloud-demo-");
    try {
      Database db = new Database(tmp.resolve("cloud.db"));
      Clock clock = Clock.systemUTC();
      AuthService auth = AuthService.forTests(db, clock);
      StorageService storage = new StorageService(db, auth, tmp.resolve("store"), clock);

      try (CloudServer server = new CloudServer("127.0.0.1", 0, auth, storage)) {
        server.start();
        CloudClient client = new CloudClient("http://127.0.0.1:" + server.port());
        client.register("alice", "demo-pass-alice", 512_000L);
        client.register("bob", "demo-pass-bob", 512_000L);
        String aliceToken = client.login("alice", "demo-pass-alice");
        String bobToken = client.login("bob", "demo-pass-bob");

        Path sample = tmp.resolve("upload.bin");
        byte[] data = new byte[40_000];
        for (int i = 0; i < data.length; i++) {
          data[i] = (byte) (i & 0xFF);
        }
        Files.write(sample, data);

        StorageService.StoredFile stored =
            client.uploadFileParallel(aliceToken, sample, "docs/demo.bin", 16_384, 3);
        var sliceResp = client.download(aliceToken, stored.id(), "bytes=100-199");

        boolean idorBlocked = false;
        try {
          client.download(bobToken, stored.id(), null);
        } catch (CloudException ex) {
          idorBlocked = ex.httpStatus() == 403;
        }

        StorageService.ShareLink link =
            client.createShare(aliceToken, stored.id(), 300L, "share-secret");
        var sharedOk = client.fetchShared(link.shareToken(), "share-secret");

        System.out.println(
            "UploadedBytes="
                + stored.sizeBytes()
                + " RangeStatus="
                + sliceResp.statusCode()
                + " IdorBlocked="
                + idorBlocked
                + " ShareStatus="
                + sharedOk.statusCode());
      }
    } finally {
      deleteTree(tmp);
    }
  }

  private static String readEnvOrFlag(String[] args, String envFlag) {
    String envVar = findFlag(args, envFlag);
    String val = System.getenv(envVar);
    if (val == null || val.isEmpty()) {
      throw new CloudException(400, "Environment variable " + envVar + " is unset.");
    }
    return val;
  }

  private static String findFlag(String[] args, String flag) {
    for (int i = 0; i + 1 < args.length; i++) {
      if (flag.equals(args[i])) {
        return args[i + 1];
      }
    }
    throw new CloudException(400, "Missing required flag: " + flag);
  }

  private static String requireArg(String[] args, int idx, String flag) {
    if (idx >= args.length) {
      throw new CloudException(400, "Missing value after " + flag);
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
        Usage: java -jar cloud-storage-app-1.0.0.jar <command>
          --demo        Boot ephemeral cloudd + cloudctl parallel upload, Range, IDOR, share demo
          cloudd        --port <port> --data-dir <dir>
          cloudctl      <register|upload> --url <http://host:port> ...
          -h, --help    Show usage
        """);
  }
}
