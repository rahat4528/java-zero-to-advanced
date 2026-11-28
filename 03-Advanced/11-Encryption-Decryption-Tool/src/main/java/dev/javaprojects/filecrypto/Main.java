package dev.javaprojects.filecrypto;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/** CLI entry point supporting streaming {@code encrypt}, {@code decrypt}, and {@code --demo}. */
public final class Main {
  private Main() {}

  /** Main CLI entrypoint returning non-zero exit status on crypto/auth failure or invalid args. */
  public static void main(String[] args) {
    try {
      run(args, KeyDerivation.production());
    } catch (CryptoException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(ex.exitCode());
    }
  }

  static void run(String[] args, KeyDerivation defaultKdf) {
    if (args.length == 0) {
      printUsage();
      throw new CryptoException(2, "Missing command. Use encrypt, decrypt, or --demo.");
    }
    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      case "encrypt" -> handleEncrypt(args, defaultKdf);
      case "decrypt" -> handleDecrypt(args, defaultKdf);
      default -> throw new CryptoException(2, "Unknown option or command: " + args[0]);
    }
  }

  private static void handleEncrypt(String[] args, KeyDerivation kdfPolicy) {
    Path in = null;
    Path out = null;
    Path passFile = null;
    KdfAlgorithm algo = KdfAlgorithm.ARGON2ID;
    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--in" -> in = Path.of(requireArg(args, ++i, "--in"));
        case "--out" -> out = Path.of(requireArg(args, ++i, "--out"));
        case "--kdf" -> algo = KdfAlgorithm.fromCliName(requireArg(args, ++i, "--kdf"));
        case "--passphrase-file" ->
            passFile = Path.of(requireArg(args, ++i, "--passphrase-file"));
        default -> throw new CryptoException(2, "Unknown encrypt flag: " + args[i]);
      }
    }
    if (in == null || out == null) {
      throw new CryptoException(2, "encrypt requires --in <file> and --out <file>");
    }
    char[] pass = readPassphrase(passFile, "Enter encryption passphrase: ");
    try {
      new ChunkedAesGcmCipher(kdfPolicy).encryptFile(in, out, pass, algo);
      System.out.println("Encrypted " + in + " -> " + out + " (" + algo.cliName() + ")");
    } finally {
      KeyDerivation.zero(pass);
    }
  }

  private static void handleDecrypt(String[] args, KeyDerivation kdfPolicy) {
    Path in = null;
    Path out = null;
    Path passFile = null;
    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--in" -> in = Path.of(requireArg(args, ++i, "--in"));
        case "--out" -> out = Path.of(requireArg(args, ++i, "--out"));
        case "--passphrase-file" ->
            passFile = Path.of(requireArg(args, ++i, "--passphrase-file"));
        default -> throw new CryptoException(2, "Unknown decrypt flag: " + args[i]);
      }
    }
    if (in == null || out == null) {
      throw new CryptoException(2, "decrypt requires --in <file> and --out <file>");
    }
    char[] pass = readPassphrase(passFile, "Enter decryption passphrase: ");
    try {
      new ChunkedAesGcmCipher(kdfPolicy).decryptFile(in, out, pass);
      System.out.println("Decrypted " + in + " -> " + out);
    } finally {
      KeyDerivation.zero(pass);
    }
  }

  private static char[] readPassphrase(Path passFile, String prompt) {
    if (passFile != null) {
      try {
        String s = Files.readString(passFile, StandardCharsets.UTF_8);
        if (s.endsWith("\r\n")) {
          s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("\n") || s.endsWith("\r")) {
          s = s.substring(0, s.length() - 1);
        }
        if (s.isEmpty()) {
          throw new CryptoException(2, "Passphrase file is empty.");
        }
        return s.toCharArray();
      } catch (IOException ex) {
        throw new CryptoException(1, "Cannot read passphrase file: " + passFile, ex);
      }
    }
    Console console = System.console();
    if (console != null) {
      char[] chars = console.readPassword("%s", prompt);
      if (chars == null || chars.length == 0) {
        throw new CryptoException(2, "Passphrase cannot be empty.");
      }
      return chars;
    }
    try {
      BufferedReader reader =
          new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
      String line = reader.readLine();
      if (line == null || line.isEmpty()) {
        throw new CryptoException(2, "No passphrase supplied on console or stdin.");
      }
      return line.toCharArray();
    } catch (IOException ex) {
      throw new CryptoException(1, "Failed reading passphrase from stdin", ex);
    }
  }

  private static void runDemo() {
    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("javaenc-demo-");
      Path plain = tmp.resolve("sample.txt");
      Path enc = tmp.resolve("sample.enc");
      Path dec = tmp.resolve("sample.dec.txt");
      String msg = "Chunked AES-256-GCM JAVAENC1 Verified Payload!\n".repeat(4096);
      Files.writeString(plain, msg, StandardCharsets.UTF_8);

      ChunkedAesGcmCipher cipher = new ChunkedAesGcmCipher(KeyDerivation.production());
      cipher.encryptFile(plain, enc, "demo-pass-only".toCharArray(), KdfAlgorithm.ARGON2ID);
      cipher.decryptFile(enc, dec, "demo-pass-only".toCharArray());

      boolean exactMatch = Files.readString(dec, StandardCharsets.UTF_8).equals(msg);
      System.out.println(
          "Magic=JAVAENC1 EncBytes=" + Files.size(enc) + " RoundTripMatch=" + exactMatch);
    } catch (IOException ex) {
      throw new CryptoException(1, "Demo failed", ex);
    } finally {
      deleteTree(tmp);
    }
  }

  private static String requireArg(String[] args, int idx, String flag) {
    if (idx >= args.length) {
      throw new CryptoException(2, "Missing value after " + flag);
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
        Usage: java -jar encryption-decryption-tool-1.0.0.jar <command> [options]
          encrypt  --in <file> --out <file.enc> [--kdf argon2id|pbkdf2] [--passphrase-file <p>]
          decrypt  --in <file.enc> --out <file> [--passphrase-file <p>]
          --demo   Run JAVAENC1 production Argon2id + chunked AES-256-GCM round-trip demo
          -h, --help
        """);
  }
}
