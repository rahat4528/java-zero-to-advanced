package dev.javaprojects.facedetect;

/**
 * Thread-safe one-time native OpenCV loader wrapping {@code nu.pattern.OpenCV.loadLocally()} and
 * reporting missing or incompatible native libraries cleanly.
 */
public final class OpenCvLoader {
  private static boolean loaded;

  private OpenCvLoader() {}

  /** Ensures OpenCV JNI native binaries are loaded exactly once. */
  public static synchronized void ensureLoaded() {
    if (loaded) {
      return;
    }
    try {
      nu.pattern.OpenCV.loadLocally();
      loaded = true;
    } catch (Throwable ex) {
      throw new FaceDetectException(
          "Failed loading OpenCV native libraries via org.openpnp:opencv: " + ex.getMessage(),
          ex);
    }
  }
}
