package dev.javaprojects.facedetect;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/**
 * Renders bounding boxes, confidence scores, face counts, optional Gaussian anonymization blur,
 * and FPS overlays directly onto OpenCV BGR frames while preserving exact dimensions.
 */
public final class FrameAnnotator {
  private static final Scalar BOX_COLOR = new Scalar(40, 220, 40);
  private static final Scalar TEXT_COLOR = new Scalar(255, 255, 255);
  private static final Scalar BADGE_BG = new Scalar(24, 24, 24);

  private FrameAnnotator() {}

  /** Returns a freshly annotated clone of {@code sourceFrame} leaving input intact. */
  public static Mat annotate(
      Mat sourceFrame, List<FaceBox> faces, DetectorConfig config, double measuredFps) {
    Objects.requireNonNull(sourceFrame, "sourceFrame");
    Objects.requireNonNull(faces, "faces");
    Objects.requireNonNull(config, "config");
    Mat output = sourceFrame.clone();
    int width = output.cols();
    int height = output.rows();

    for (FaceBox rawBox : faces) {
      FaceBox box = rawBox.clampToFrame(width, height);
      if (config.blurFaces()) {
        blurRegion(output, box);
      }
      Point topLeft = new Point(box.x(), box.y());
      Point bottomRight = new Point(box.x() + box.width(), box.y() + box.height());
      Imgproc.rectangle(output, topLeft, bottomRight, BOX_COLOR, 2);

      String scoreText = String.format(Locale.ROOT, "%.2f", box.confidence());
      int textY = Math.max(16, box.y() - 6);
      Imgproc.putText(
          output,
          scoreText,
          new Point(box.x(), textY),
          Imgproc.FONT_HERSHEY_SIMPLEX,
          0.55,
          BOX_COLOR,
          2);
    }

    String header =
        config.showFpsOverlay()
            ? String.format(Locale.ROOT, "Faces: %d | FPS: %.1f", faces.size(), measuredFps)
            : String.format(Locale.ROOT, "Faces: %d", faces.size());
    Imgproc.rectangle(
        output, new Point(6, 6), new Point(Math.min(width - 2, 260), 34), BADGE_BG, -1);
    Imgproc.putText(
        output, header, new Point(12, 26), Imgproc.FONT_HERSHEY_SIMPLEX, 0.65, TEXT_COLOR, 2);
    return output;
  }

  private static void blurRegion(Mat image, FaceBox box) {
    Rect roiRect = new Rect(box.x(), box.y(), box.width(), box.height());
    Mat roi = image.submat(roiRect);
    try {
      int kernelW = ensureOddAtLeast3(Math.min(61, Math.max(15, box.width() / 2)));
      int kernelH = ensureOddAtLeast3(Math.min(61, Math.max(15, box.height() / 2)));
      Imgproc.GaussianBlur(roi, roi, new Size(kernelW, kernelH), 0);
    } finally {
      roi.release();
    }
  }

  private static int ensureOddAtLeast3(int value) {
    int clamped = Math.max(3, value);
    return clamped % 2 == 0 ? clamped + 1 : clamped;
  }
}
