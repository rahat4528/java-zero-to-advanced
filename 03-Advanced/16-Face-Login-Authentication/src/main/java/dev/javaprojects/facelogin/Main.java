package dev.javaprojects.facelogin;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** CLI entry point for face authentication {@code --demo}, {@code --threshold-eval}, and help. */
public final class Main {
  private Main() {}

  /** Main CLI entrypoint returning non-zero exit code on validation or auth error. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (FaceAuthException ex) {
      System.err.println("Error (" + ex.code() + "): " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    if (args.length == 0) {
      printUsage();
      throw new FaceAuthException(
          FaceAuthException.ErrorCode.VALIDATION, "Specify --demo, --threshold-eval, or --help.");
    }
    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      case "--threshold-eval" -> runThresholdEval();
      default ->
          throw new FaceAuthException(
              FaceAuthException.ErrorCode.VALIDATION, "Unknown option: " + args[0]);
    }
  }

  private static void runThresholdEval() {
    List<AuthController.ScoreSample> dataset =
        List.of(
            new AuthController.ScoreSample(0.92, true),
            new AuthController.ScoreSample(0.84, true),
            new AuthController.ScoreSample(0.61, true),
            new AuthController.ScoreSample(0.22, false),
            new AuthController.ScoreSample(0.45, false),
            new AuthController.ScoreSample(0.71, false));
    double[] thresholds = {0.40, 0.55, 0.70, 0.85};
    for (AuthController.ThresholdMetric m : AuthController.evaluateThresholds(dataset, thresholds)) {
      System.out.printf(
          Locale.ROOT, "threshold=%.2f FAR=%.3f FRR=%.3f%n", m.threshold(), m.far(), m.frr());
    }
  }

  private static void runDemo() {
    System.out.println(
        "WARNING: 16-Face-Login-Authentication contains NO liveness/anti-spoofing detection.");
    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("face-login-demo-");
      TemplateStore store = TemplateStore.forTests(tmp.resolve("face.db"), Clock.systemUTC());
      AuthController controller =
          new AuthController(new FaceEngine.FakeFaceEngine(), QualityChecker.defaults(), store, 0.85);

      BufferedImage aliceGood1 = buildSharpPatternFrame(10, 0);
      BufferedImage aliceGood2 = buildSharpPatternFrame(10, 1);
      BufferedImage aliceBlurry = new BufferedImage(120, 120, BufferedImage.TYPE_INT_RGB);
      BufferedImage bobProbe = buildSharpPatternFrame(99, 0);

      controller.enroll(
          "alice",
          "fallback-pass".toCharArray(),
          "vault-master-key".toCharArray(),
          List.of(aliceGood1, aliceGood2),
          true);

      AuthController.LoginDecision majorityPass =
          controller.verifyLogin(
              "alice",
              "vault-master-key".toCharArray(),
              List.of(aliceGood1, aliceGood2, aliceBlurry));
      AuthController.LoginDecision impostorReject =
          controller.verifyLogin(
              "alice",
              "vault-master-key".toCharArray(),
              List.of(bobProbe, bobProbe, bobProbe));

      store.deleteMyData("alice");
      boolean purged = !store.getUserStatus("alice").hasEncryptedTemplate();

      System.out.println(
          "MajorityAccepted="
              + majorityPass.authenticated()
              + " ImpostorRejected="
              + !impostorReject.authenticated()
              + " DeleteMyDataPurged="
              + purged);
    } catch (IOException ex) {
      throw new FaceAuthException(FaceAuthException.ErrorCode.STORAGE, "Demo failed", ex);
    } finally {
      deleteTree(tmp);
    }
  }

  static BufferedImage buildSharpPatternFrame(int identityId, int variant) {
    BufferedImage img = new BufferedImage(120, 120, BufferedImage.TYPE_INT_RGB);
    Graphics2D g2 = img.createGraphics();
    try {
      g2.setColor(new Color(140, 140, 140));
      g2.fillRect(0, 0, 120, 120);
      g2.setColor(new Color(20, 20, 20));
      for (int i = 10; i < 110; i += 10) {
        g2.fillRect(i, 10, 4, 100);
        g2.fillRect(10, i, 100, 4);
      }
    } finally {
      g2.dispose();
    }
    // Encode deterministic synthetic identity signature in top-left pixel
    int encoded = ((identityId & 0xFFFF) << 8) | (variant & 0x0F);
    img.setRGB(0, 0, encoded);
    return img;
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
        Usage: java -jar face-login-authentication-1.0.0.jar [options]
          --demo             Run encrypted template + N-frame majority + delete-my-data demo
          --threshold-eval   Print FAR/FRR calibration sweep across thresholds
          -h, --help         Show usage help
        """);
  }
}
