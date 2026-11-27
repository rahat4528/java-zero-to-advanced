package dev.javaprojects.facedetect;

/** Domain exception for native load failures, missing models, corrupt media, or bad inputs. */
public final class FaceDetectException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs a domain exception with a descriptive message. */
  public FaceDetectException(String message) {
    super(message);
  }

  /** Constructs a domain exception wrapping a native/I/O root cause. */
  public FaceDetectException(String message, Throwable cause) {
    super(message, cause);
  }
}
