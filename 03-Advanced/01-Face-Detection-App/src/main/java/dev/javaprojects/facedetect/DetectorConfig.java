package dev.javaprojects.facedetect;

/** Configurable detection parameters shared across Haar, YuNet DNN, and fake detectors. */
public record DetectorConfig(
    double scoreThreshold,
    double nmsThreshold,
    double haarScaleFactor,
    int haarMinNeighbors,
    int minFaceSizePx,
    boolean blurFaces,
    boolean showFpsOverlay) {
  /** Validates threshold ranges and positive geometric constraints cleanly. */
  public DetectorConfig {
    if (scoreThreshold < 0.0 || scoreThreshold > 1.0) {
      throw new FaceDetectException("scoreThreshold must be in [0,1]: " + scoreThreshold);
    }
    if (nmsThreshold < 0.0 || nmsThreshold > 1.0) {
      throw new FaceDetectException("nmsThreshold must be in [0,1]: " + nmsThreshold);
    }
    if (haarScaleFactor <= 1.0) {
      throw new FaceDetectException("haarScaleFactor must be > 1.0: " + haarScaleFactor);
    }
    if (haarMinNeighbors < 1) {
      throw new FaceDetectException("haarMinNeighbors must be >= 1: " + haarMinNeighbors);
    }
    if (minFaceSizePx < 8) {
      throw new FaceDetectException("minFaceSizePx must be >= 8: " + minFaceSizePx);
    }
  }

  /** Standard balanced preset suitable for general images and video streams. */
  public static DetectorConfig defaults() {
    return new DetectorConfig(0.55, 0.40, 1.15, 5, 30, false, false);
  }
}
