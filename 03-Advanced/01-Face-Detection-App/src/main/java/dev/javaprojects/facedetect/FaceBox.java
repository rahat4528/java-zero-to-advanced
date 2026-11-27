package dev.javaprojects.facedetect;

/** Immutable detected face bounding box in pixel coordinates with confidence in {@code [0,1]}. */
public record FaceBox(int x, int y, int width, int height, double confidence) {
  /** Validates positive geometry and bounded confidence score. */
  public FaceBox {
    if (width <= 0 || height <= 0) {
      throw new FaceDetectException("Face box dimensions must be positive: " + width + "x" + height);
    }
    if (confidence < 0.0 || confidence > 1.0) {
      throw new FaceDetectException("Confidence must be in [0.0, 1.0]: " + confidence);
    }
  }

  /** Area of this bounding box in square pixels. */
  public double area() {
    return (double) width * height;
  }

  /** Returns box clamped inside an image of {@code frameWidth} × {@code frameHeight}. */
  public FaceBox clampToFrame(int frameWidth, int frameHeight) {
    int cx = Math.max(0, Math.min(x, Math.max(0, frameWidth - 1)));
    int cy = Math.max(0, Math.min(y, Math.max(0, frameHeight - 1)));
    int cw = Math.max(1, Math.min(width - Math.max(0, -x), frameWidth - cx));
    int ch = Math.max(1, Math.min(height - Math.max(0, -y), frameHeight - cy));
    return new FaceBox(cx, cy, cw, ch, confidence);
  }
}
