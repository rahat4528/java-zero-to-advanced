package dev.javaprojects.facelogin;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Orchestrates enrollment, quality checks, N-frame majority verification, lockout, and FAR/FRR. */
public final class AuthController {

  /** Outcome of a multi-frame biometric login attempt. */
  public record LoginDecision(
      boolean authenticated, int framesAccepted, int totalFrames, double maxSimilarity, String reason) {}

  /** Sample pair for threshold evaluation sweeps. */
  public record ScoreSample(double cosineSimilarity, boolean genuine) {}

  /** False Accept Rate / False Reject Rate point at a candidate similarity threshold. */
  public record ThresholdMetric(double threshold, double far, double frr) {}

  private final FaceEngine engine;
  private final QualityChecker qualityChecker;
  private final TemplateStore store;
  private final double cosineThreshold;

  /** Constructs controller wiring engine, quality gate, encrypted store, and cosine threshold. */
  public AuthController(
      FaceEngine engine,
      QualityChecker qualityChecker,
      TemplateStore store,
      double cosineThreshold) {
    this.engine = Objects.requireNonNull(engine, "engine");
    this.qualityChecker = Objects.requireNonNull(qualityChecker, "qualityChecker");
    this.store = Objects.requireNonNull(store, "store");
    this.cosineThreshold = cosineThreshold;
  }

  /** Enrolls a user cleanly after enforcing quality checks on every supplied reference frame. */
  public void enroll(
      String username,
      char[] fallbackPassword,
      char[] vaultPassphrase,
      List<BufferedImage> referenceFrames,
      boolean consentGranted) {
    Objects.requireNonNull(referenceFrames, "referenceFrames");
    if (referenceFrames.isEmpty()) {
      throw new FaceAuthException(
          FaceAuthException.ErrorCode.VALIDATION, "At least one reference frame required.");
    }
    float[] sumVec = null;
    for (BufferedImage frame : referenceFrames) {
      QualityChecker.QualityReport report = qualityChecker.assess(frame);
      if (!report.passed()) {
        throw new FaceAuthException(
            FaceAuthException.ErrorCode.QUALITY_FAILED,
            "Enrollment frame failed quality check: " + report.reason());
      }
      float[] vec = engine.extractEmbedding(frame);
      if (sumVec == null) {
        sumVec = new float[vec.length];
      }
      for (int i = 0; i < vec.length; i++) {
        sumVec[i] += vec[i];
      }
    }
    float[] centroid = FaceEngine.normalizeL2(sumVec);
    store.enrollUser(username, fallbackPassword, vaultPassphrase, centroid, consentGranted);
  }

  /** Verifies user over N capture frames requiring strict majority passing quality and similarity. */
  public LoginDecision verifyLogin(
      String username, char[] vaultPassphrase, List<BufferedImage> probeFrames) {
    Objects.requireNonNull(probeFrames, "probeFrames");
    if (probeFrames.isEmpty()) {
      throw new FaceAuthException(
          FaceAuthException.ErrorCode.VALIDATION, "At least one capture frame is required.");
    }
    float[] enrolled = store.loadDecryptedTemplate(username, vaultPassphrase);
    int majorityNeeded = (probeFrames.size() / 2) + 1;
    int accepted = 0;
    double bestSim = -1.0;

    for (BufferedImage frame : probeFrames) {
      QualityChecker.QualityReport q = qualityChecker.assess(frame);
      if (!q.passed()) {
        continue;
      }
      float[] probeVec = engine.extractEmbedding(frame);
      double sim = FaceEngine.cosineSimilarity(enrolled, probeVec);
      bestSim = Math.max(bestSim, sim);
      if (sim >= cosineThreshold) {
        accepted++;
      }
    }

    boolean ok = accepted >= majorityNeeded;
    store.recordAttemptOutcome(
        username,
        ok,
        ok ? "FACE_LOGIN_OK" : "FACE_LOGIN_FAIL",
        "matched=" + accepted + "/" + probeFrames.size() + ", maxSim=" + bestSim);
    String reason =
        ok
            ? "Face majority accepted (" + accepted + "/" + probeFrames.size() + ")"
            : "Insufficient matching frames (" + accepted + "/" + probeFrames.size() + ")";
    return new LoginDecision(ok, accepted, probeFrames.size(), bestSim, reason);
  }

  /** Sweeps thresholds across labeled genuine/impostor pairs to compute FAR and FRR curves. */
  public static List<ThresholdMetric> evaluateThresholds(
      List<ScoreSample> samples, double[] thresholds) {
    Objects.requireNonNull(samples, "samples");
    Objects.requireNonNull(thresholds, "thresholds");
    int genuineCount = 0;
    int impostorCount = 0;
    for (ScoreSample s : samples) {
      if (s.genuine()) {
        genuineCount++;
      } else {
        impostorCount++;
      }
    }
    List<ThresholdMetric> out = new ArrayList<>(thresholds.length);
    for (double t : thresholds) {
      int falseAccepts = 0;
      int falseRejects = 0;
      for (ScoreSample s : samples) {
        boolean accepted = s.cosineSimilarity() >= t;
        if (s.genuine() && !accepted) {
          falseRejects++;
        } else if (!s.genuine() && accepted) {
          falseAccepts++;
        }
      }
      double far = impostorCount == 0 ? 0.0 : (double) falseAccepts / impostorCount;
      double frr = genuineCount == 0 ? 0.0 : (double) falseRejects / genuineCount;
      out.add(new ThresholdMetric(t, far, frr));
    }
    return List.copyOf(out);
  }
}
