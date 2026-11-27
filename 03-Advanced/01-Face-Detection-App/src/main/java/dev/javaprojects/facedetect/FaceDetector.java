package dev.javaprojects.facedetect;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.opencv.core.Mat;
import org.opencv.core.MatOfDouble;
import org.opencv.core.MatOfInt;
import org.opencv.core.MatOfRect;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.opencv.objdetect.CascadeClassifier;
import org.opencv.objdetect.FaceDetectorYN;
import org.opencv.objdetect.Objdetect;

/**
 * Pluggable face detector contract supporting OpenCV Haar cascades, OpenCV YuNet DNN ONNX, and
 * deterministic fake detection for offline tests.
 */
public interface FaceDetector extends AutoCloseable {
  /** Detects raw un-suppressed candidate faces on a BGR OpenCV frame. */
  List<FaceBox> detect(Mat bgrFrame, DetectorConfig config);

  /** Human-readable backend name for logs and reports. */
  String backendName();

  @Override
  void close();

  /** Deterministic fake detector returning predefined detections without external models. */
  final class FakeFaceDetector implements FaceDetector {
    private final List<FaceBox> fixedDetections;

    /** Constructs a fake detector emitting {@code fixedDetections} on non-empty frames. */
    public FakeFaceDetector(List<FaceBox> fixedDetections) {
      this.fixedDetections = List.copyOf(Objects.requireNonNull(fixedDetections, "fixedDetections"));
    }

    @Override
    public List<FaceBox> detect(Mat bgrFrame, DetectorConfig config) {
      Objects.requireNonNull(bgrFrame, "bgrFrame");
      if (bgrFrame.empty()) {
        throw new FaceDetectException("Cannot run detection on empty image matrix");
      }
      return fixedDetections;
    }

    @Override
    public String backendName() {
      return "fake";
    }

    @Override
    public void close() {}
  }

  /** OpenCV Haar cascade detector ({@code haarcascade_frontalface_default.xml}). */
  final class HaarFaceDetector implements FaceDetector {
    private final CascadeClassifier classifier;

    /** Loads a Haar cascade XML file via OpenCV after initializing native libraries. */
    public HaarFaceDetector(Path xmlPath) {
      Objects.requireNonNull(xmlPath, "xmlPath");
      if (!Files.isRegularFile(xmlPath)) {
        throw new FaceDetectException(
            "Haar cascade model not found: "
                + xmlPath
                + ". Run scripts/fetch_models.(sh|ps1) first.");
      }
      OpenCvLoader.ensureLoaded();
      this.classifier = new CascadeClassifier(xmlPath.toAbsolutePath().toString());
      if (this.classifier.empty()) {
        throw new FaceDetectException("Failed parsing Haar cascade XML: " + xmlPath);
      }
    }

    @Override
    public List<FaceBox> detect(Mat bgrFrame, DetectorConfig config) {
      Mat gray = new Mat();
      MatOfRect rects = new MatOfRect();
      MatOfInt rejectLevels = new MatOfInt();
      MatOfDouble levelWeights = new MatOfDouble();
      try {
        if (bgrFrame.channels() >= 3) {
          Imgproc.cvtColor(bgrFrame, gray, Imgproc.COLOR_BGR2GRAY);
        } else {
          bgrFrame.copyTo(gray);
        }
        Imgproc.equalizeHist(gray, gray);
        Size minSize = new Size(config.minFaceSizePx(), config.minFaceSizePx());
        classifier.detectMultiScale3(
            gray,
            rects,
            rejectLevels,
            levelWeights,
            config.haarScaleFactor(),
            config.haarMinNeighbors(),
            Objdetect.CASCADE_SCALE_IMAGE,
            minSize,
            new Size(),
            true);
        Rect[] boxes = rects.toArray();
        double[] weights = levelWeights.toArray();
        final List<FaceBox> out = new ArrayList<>(boxes.length);
        for (int index = 0; index < boxes.length; index++) {
          Rect rect = boxes[index];
          double rawWeight = index < weights.length ? weights[index] : 1.0;
          double confidence = 1.0 / (1.0 + Math.exp(-Math.max(-5.0, Math.min(5.0, rawWeight))));
          out.add(new FaceBox(rect.x, rect.y, rect.width, rect.height, confidence));
        }
        return List.copyOf(out);
      } finally {
        gray.release();
        rects.release();
        rejectLevels.release();
        levelWeights.release();
      }
    }

    @Override
    public String backendName() {
      return "haar";
    }

    @Override
    public void close() {}
  }

  /** OpenCV YuNet ONNX neural face detector ({@code FaceDetectorYN}). */
  final class DnnFaceDetector implements FaceDetector {
    private final FaceDetectorYN detector;

    /** Loads an ONNX YuNet model file using OpenCV {@link FaceDetectorYN}. */
    public DnnFaceDetector(Path onnxPath, DetectorConfig config) {
      Objects.requireNonNull(onnxPath, "onnxPath");
      Objects.requireNonNull(config, "config");
      if (!Files.isRegularFile(onnxPath)) {
        throw new FaceDetectException(
            "YuNet ONNX model not found: "
                + onnxPath
                + ". Run scripts/fetch_models.(sh|ps1) first.");
      }
      OpenCvLoader.ensureLoaded();
      this.detector =
          FaceDetectorYN.create(
              onnxPath.toAbsolutePath().toString(),
              "",
              new Size(320, 320),
              (float) config.scoreThreshold(),
              (float) config.nmsThreshold(),
              5000);
    }

    @Override
    public List<FaceBox> detect(Mat bgrFrame, DetectorConfig config) {
      if (bgrFrame.empty()) {
        throw new FaceDetectException("Cannot detect faces on empty frame");
      }
      detector.setInputSize(new Size(bgrFrame.cols(), bgrFrame.rows()));
      detector.setScoreThreshold((float) config.scoreThreshold());
      detector.setNMSThreshold((float) config.nmsThreshold());
      Mat detections = new Mat();
      try {
        detector.detect(bgrFrame, detections);
        int rows = detections.rows();
        if (rows <= 0) {
          return List.of();
        }
        final List<FaceBox> boxes = new ArrayList<>(rows);
        for (int row = 0; row < rows; row++) {
          float x = (float) detections.get(row, 0)[0];
          float y = (float) detections.get(row, 1)[0];
          float w = (float) detections.get(row, 2)[0];
          float h = (float) detections.get(row, 3)[0];
          double conf = detections.get(row, 14)[0];
          if (w >= config.minFaceSizePx() && h >= config.minFaceSizePx()) {
            boxes.add(
                new FaceBox(
                    Math.round(x),
                    Math.round(y),
                    Math.max(1, Math.round(w)),
                    Math.max(1, Math.round(h)),
                    Math.max(0.0, Math.min(1.0, conf))));
          }
        }
        return List.copyOf(boxes);
      } finally {
        detections.release();
      }
    }

    @Override
    public String backendName() {
      return "yunet";
    }

    @Override
    public void close() {}
  }
}
