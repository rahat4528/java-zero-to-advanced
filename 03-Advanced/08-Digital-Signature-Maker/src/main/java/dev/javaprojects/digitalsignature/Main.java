package dev.javaprojects.digitalsignature;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;

/** Entry point providing CLI {@code sigtool} subcommands, {@code --demo}, and Swing pad UI. */
public final class Main {
  private Main() {}

  /** Dispatches CLI subcommands or opens Swing Signature Pad when invoked with no arguments. */
  public static void main(String[] args) {
    try {
      int code = run(args, new PemKeyStore(), Clock.systemUTC());
      if (code != 0) {
        System.exit(code);
      }
    } catch (SigToolException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(ex.exitCode());
    }
  }

  static int run(String[] args, PemKeyStore keyStore, Clock clock) {
    if (args.length == 0) {
      SwingUtilities.invokeLater(() -> new SignaturePadFrame().setVisible(true));
      return 0;
    }

    switch (args[0]) {
      case "-h", "--help" -> {
        printUsage();
        return 0;
      }
      case "--demo" -> {
        runDemo(keyStore, clock);
        return 0;
      }
      case "keygen" -> {
        handleKeygen(args, keyStore);
        return 0;
      }
      case "sign" -> {
        handleSign(args, keyStore, clock);
        return 0;
      }
      case "verify" -> {
        return handleVerify(args, keyStore, clock);
      }
      default -> throw new SigToolException(2, "Unknown option or command: " + args[0]);
    }
  }

  private static void handleKeygen(String[] args, PemKeyStore keyStore) {
    SignatureAlgorithm algo = SignatureAlgorithm.ECDSA_P256;
    Path outPrefix = null;
    Path passFile = null;
    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--algo" -> algo = SignatureAlgorithm.fromId(requireArg(args, ++i, "--algo"));
        case "--out" -> outPrefix = Path.of(requireArg(args, ++i, "--out"));
        case "--passphrase-file" ->
            passFile = Path.of(requireArg(args, ++i, "--passphrase-file"));
        default -> throw new SigToolException(2, "Unknown keygen flag: " + args[i]);
      }
    }
    if (outPrefix == null) {
      throw new SigToolException(2, "keygen requires --out <prefix>");
    }
    char[] pass = PassphraseReader.read(passFile, "Enter passphrase for new private key: ");
    try {
      var pair = keyStore.generateKeyPair(algo);
      Path priv = Path.of(outPrefix + ".key.pem");
      Path pub = Path.of(outPrefix + ".pub.pem");
      keyStore.saveKeyPair(pair, priv, pub, pass);
      System.out.println("Generated " + priv + " and " + pub);
    } finally {
      PassphraseReader.zero(pass);
    }
  }

  private static void handleSign(String[] args, PemKeyStore keyStore, Clock clock) {
    SignatureAlgorithm algo = null;
    Path priv = null;
    Path pub = null;
    Path in = null;
    Path out = null;
    Path passFile = null;
    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--algo" -> algo = SignatureAlgorithm.fromId(requireArg(args, ++i, "--algo"));
        case "--key" -> priv = Path.of(requireArg(args, ++i, "--key"));
        case "--pub" -> pub = Path.of(requireArg(args, ++i, "--pub"));
        case "--in" -> in = Path.of(requireArg(args, ++i, "--in"));
        case "--out" -> out = Path.of(requireArg(args, ++i, "--out"));
        case "--passphrase-file" ->
            passFile = Path.of(requireArg(args, ++i, "--passphrase-file"));
        default -> throw new SigToolException(2, "Unknown sign flag: " + args[i]);
      }
    }
    if (algo == null || priv == null || pub == null || in == null || out == null) {
      throw new SigToolException(
          2, "sign requires --algo, --key, --pub, --in, and --out");
    }
    char[] pass = PassphraseReader.read(passFile, "Enter private key passphrase: ");
    try {
      FileSigner signer = new FileSigner(keyStore, clock);
      SignatureEnvelope env = signer.sign(in, priv, pub, pass, algo);
      env.writeToFile(out);
      System.out.println("Signed " + in + " -> " + out);
    } finally {
      PassphraseReader.zero(pass);
    }
  }

  private static int handleVerify(String[] args, PemKeyStore keyStore, Clock clock) {
    Path pub = null;
    Path sig = null;
    Path in = null;
    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--pub" -> pub = Path.of(requireArg(args, ++i, "--pub"));
        case "--sig" -> sig = Path.of(requireArg(args, ++i, "--sig"));
        case "--in" -> in = Path.of(requireArg(args, ++i, "--in"));
        default -> throw new SigToolException(2, "Unknown verify flag: " + args[i]);
      }
    }
    if (pub == null || sig == null || in == null) {
      throw new SigToolException(2, "verify requires --pub, --sig, and --in");
    }
    FileSigner signer = new FileSigner(keyStore, clock);
    FileSigner.VerifyResult result = signer.verify(in, sig, pub);
    System.out.println(result.message());
    return result.valid() ? 0 : 1;
  }

  private static void runDemo(PemKeyStore keyStore, Clock clock) {
    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("sigtool-demo-");
      char[] pass = "demo-only-passphrase".toCharArray();
      Path priv = tmp.resolve("demo.key.pem");
      Path pub = tmp.resolve("demo.pub.pem");
      Path doc = tmp.resolve("contract.txt");
      Path envPath = tmp.resolve("contract.txt.sig.json");
      Files.writeString(doc, "Fictional Agreement v1.0\n", StandardCharsets.UTF_8);

      var pair = keyStore.generateKeyPair(SignatureAlgorithm.ECDSA_P256);
      keyStore.saveKeyPair(pair, priv, pub, pass);

      FileSigner signer = new FileSigner(keyStore, clock);
      SignatureEnvelope env = signer.sign(doc, priv, pub, pass, SignatureAlgorithm.ECDSA_P256);
      PassphraseReader.zero(pass);
      env.writeToFile(envPath);
      boolean validBefore = signer.verify(doc, envPath, pub).valid();

      Files.writeString(doc, "Tampered Agreement v1.0\n", StandardCharsets.UTF_8);
      boolean validAfter = signer.verify(doc, envPath, pub).valid();

      SignaturePadModel pad = new SignaturePadModel();
      pad.addStroke(
          new SignaturePadModel.Stroke(
              List.of(
                  new SignaturePadModel.StrokePoint(20, 40, 100),
                  new SignaturePadModel.StrokePoint(90, 25, 120),
                  new SignaturePadModel.StrokePoint(160, 50, 150)),
              Color.BLUE,
              4.0));
      BufferedImage raw = pad.renderTransparent(300, 100);
      BufferedImage trimmed = SignaturePadModel.trimTransparent(raw, 4);
      Path png = tmp.resolve("sig.png");
      Path svg = tmp.resolve("sig.svg");
      SignaturePadModel.exportPng(trimmed, png);
      pad.exportSvg(300, 100, svg);

      System.out.println(
          "ValidSignature="
              + validBefore
              + " TamperedRejected="
              + !validAfter
              + " TrimmedWidth="
              + trimmed.getWidth()
              + " SvgBytes="
              + Files.size(svg));
    } catch (IOException ex) {
      throw new SigToolException(1, "Demo failed", ex);
    } finally {
      deleteTree(tmp);
    }
  }

  private static String requireArg(String[] args, int index, String flag) {
    if (index >= args.length) {
      throw new SigToolException(2, "Missing value after " + flag);
    }
    return args[index];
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
                  // Best-effort cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar digital-signature-maker-1.0.0.jar [command]
          (no args)    Launch Swing Visual Signature Pad & File Signer
          --demo       Run ECDSA sign/tamper verify + PNG/SVG pad export demo
          keygen       --algo <ecdsa-p256|rsa3072|ed25519> --out <prefix> [--passphrase-file <f>]
          sign         --algo <...> --key <k> --pub <p> --in <file> --out <sig.json>
          verify       --pub <p> --sig <sig.json> --in <file>   (exit 0=valid, 1=invalid)
        """);
  }
}
