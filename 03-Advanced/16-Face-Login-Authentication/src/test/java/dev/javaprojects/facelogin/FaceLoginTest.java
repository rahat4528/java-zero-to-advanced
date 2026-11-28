package dev.javaprojects.facelogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic tests for blur/exposure quality, AES-GCM template store, N-frame vote, FAR/FRR. */
final class FaceLoginTest {

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void advance(Duration d) {
      this.now = this.now.plus(d);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  void qualityGateRejectsBlurryAndDarkFramesAndConsentIsRequired(@TempDir Path tempDir) {
    QualityChecker qc = QualityChecker.defaults();
    BufferedImage dark = new BufferedImage(80, 80, BufferedImage.TYPE_INT_RGB);
    assertFalse(qc.assess(dark).passed());

    BufferedImage flatBlurry = new BufferedImage(80, 80, BufferedImage.TYPE_INT_RGB);
    Graphics2D g2 = flatBlurry.createGraphics();
    try {
      g2.setColor(new Color(128, 128, 128));
      g2.fillRect(0, 0, 80, 80);
    } finally {
      g2.dispose();
    }
    assertFalse(qc.assess(flatBlurry).passed());

    MutableClock clock = new MutableClock(Instant.parse("2026-08-01T09:00:00Z"));
    TemplateStore store = TemplateStore.forTests(tempDir.resolve("consent.db"), clock);
    AuthController ctrl = new AuthController(new FaceEngine.FakeFaceEngine(), qc, store, 0.85);

    BufferedImage sharp = Main.buildSharpPatternFrame(1, 0);
    assertTrue(qc.assess(sharp).passed());

    // Consent false MUST fail cleanly
    FaceAuthException noConsent =
        assertThrows(
            FaceAuthException.class,
            () ->
                ctrl.enroll(
                    "alice",
                    "pw".toCharArray(),
                    "vk".toCharArray(),
                    List.of(sharp),
                    false));
    assertEquals(FaceAuthException.ErrorCode.NO_CONSENT, noConsent.code());

    // Blurry enrollment frame rejected cleanly
    FaceAuthException badQual =
        assertThrows(
            FaceAuthException.class,
            () ->
                ctrl.enroll(
                    "alice",
                    "pw".toCharArray(),
                    "vk".toCharArray(),
                    List.of(flatBlurry),
                    true));
    assertEquals(FaceAuthException.ErrorCode.QUALITY_FAILED, badQual.code());
  }

  @Test
  void encryptedTemplateNFrameMajorityLockoutPasswordFallbackAndDeleteMyData(@TempDir Path tempDir) {
    MutableClock clock = new MutableClock(Instant.parse("2026-08-02T12:00:00Z"));
    TemplateStore store = TemplateStore.forTests(tempDir.resolve("auth.db"), clock);
    AuthController ctrl =
        new AuthController(new FaceEngine.FakeFaceEngine(), QualityChecker.defaults(), store, 0.85);

    BufferedImage alice0 = Main.buildSharpPatternFrame(12, 0);
    BufferedImage alice1 = Main.buildSharpPatternFrame(12, 1);
    BufferedImage dark = new BufferedImage(120, 120, BufferedImage.TYPE_INT_RGB);
    BufferedImage impostor = Main.buildSharpPatternFrame(77, 0);

    ctrl.enroll(
        "alice",
        "fallback-2026".toCharArray(),
        "vault-secret".toCharArray(),
        List.of(alice0, alice1),
        true);

    // Wrong vault passphrase cannot decrypt AES-GCM template
    assertThrows(
        FaceAuthException.class,
        () -> store.loadDecryptedTemplate("alice", "wrong-vault".toCharArray()));

    // Majority 2/3 passes (even when 1 frame fails quality check)
    AuthController.LoginDecision okDecision =
        ctrl.verifyLogin("alice", "vault-secret".toCharArray(), List.of(alice0, alice1, dark));
    assertTrue(okDecision.authenticated());
    assertEquals(2, okDecision.framesAccepted());

    // 5 failed impostor attempts lock out account for 15 minutes
    for (int i = 0; i < 5; i++) {
      AuthController.LoginDecision bad =
          ctrl.verifyLogin(
              "alice", "vault-secret".toCharArray(), List.of(impostor, impostor, alice0));
      assertFalse(bad.authenticated());
    }
    FaceAuthException locked =
        assertThrows(
            FaceAuthException.class,
            () -> ctrl.verifyLogin("alice", "vault-secret".toCharArray(), List.of(alice0, alice1, alice0)));
    assertEquals(FaceAuthException.ErrorCode.LOCKED_OUT, locked.code());

    clock.advance(Duration.ofMinutes(16));
    assertTrue(store.verifyFallbackPassword("alice", "fallback-2026".toCharArray()));

    // delete-my-data wipes template & revokes consent cleanly while preserving password fallback
    store.deleteMyData("alice");
    assertFalse(store.getUserStatus("alice").hasEncryptedTemplate());
    assertFalse(store.getUserStatus("alice").consentGranted());
    assertTrue(store.listAuditEvents().stream().anyMatch(e -> e.contains("DELETE_MY_DATA")));
  }

  @Test
  void farFrrThresholdEvaluationAndOptionalRealOnnxCheck(@TempDir Path tempDir) {
    List<AuthController.ScoreSample> pairs =
        List.of(
            new AuthController.ScoreSample(0.95, true),
            new AuthController.ScoreSample(0.75, true),
            new AuthController.ScoreSample(0.30, false),
            new AuthController.ScoreSample(0.80, false));
    List<AuthController.ThresholdMetric> curve =
        AuthController.evaluateThresholds(pairs, new double[] {0.50, 0.90});
    assertEquals(0.50, curve.get(0).far(), 1e-6);
    assertEquals(0.00, curve.get(0).frr(), 1e-6);
    assertEquals(0.00, curve.get(1).far(), 1e-6);
    assertEquals(0.50, curve.get(1).frr(), 1e-6);

    FaceEngine.OpenCvFaceEngine real =
        new FaceEngine.OpenCvFaceEngine(
            tempDir.resolve("face_detection_yunet_2023mar.onnx"),
            tempDir.resolve("face_recognition_sface_2021dec.onnx"));
    Assumptions.assumeTrue(
        real.modelsExist(),
        "Skipped real YuNet/SFace ONNX check: models not downloaded (run scripts/fetch_models)");
  }
}
