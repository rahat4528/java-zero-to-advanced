package dev.javaprojects.facelogin;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.objdetect.FaceDetectorYN;
import org.opencv.objdetect.FaceRecognizerSF;

/** Biometric embedding engine abstraction backed by OpenCV YuNet+SFace or deterministic fake. */
public interface FaceEngine {

  /** Extracts an L2-normalized 128-D face embedding from a camera/still frame. */
  float[] extractEmbedding(BufferedImage frame);

  /** Computes cosine similarity in {@code [-1.0, +1.0]} between two normalized embeddings. */
  static double cosineSimilarity(float[] a, float[] b) {
    Objects.requireNonNull(a, "a");
    Objects.requireNonNull(b, "b");
    if (a.length != b.length || a.length == 0) {
      throw new FaceAuthException(
          FaceAuthException.ErrorCode.VALIDATION, "Embedding dimensions must match and be non-empty.");
    }
    double dot = 0.0;
    double normA = 0.0;
    double normB = 0.0;
    for (int i = 0; i < a.length; i++) {
      dot += (double) a[i] * b[i];
      normA += (double) a[i] * a[i];
      normB += (double) b[i] * b[i];
    }
    double denom = Math.sqrt(normA) * Math.sqrt(normB);
    return denom == 0.0 ? 0.0 : dot / denom;
  }

  /** Real OpenCV YuNet + SFace ONNX implementation (skipped when model files are absent). */
  final class OpenCvFaceEngine implements FaceEngine {
    private static volatile boolean nativeLoaded;
    private final Path yunetModel;
    private final Path sfaceModel;

    /** Constructs engine pointing to downloaded OpenCV Zoo ONNX model files. */
    public OpenCvFaceEngine(Path yunetModel, Path sfaceModel) {
      this.yunetModel = Objects.requireNonNull(yunetModel, "yunetModel");
      this.sfaceModel = Objects.requireNonNull(sfaceModel, "sfaceModel");
    }

    /** True when both YuNet and SFace ONNX model binaries exist on disk. */
    public boolean modelsExist() {
      return Files.isRegularFile(yunetModel) && Files.isRegularFile(sfaceModel);
    }

    @Override
    public float[] extractEmbedding(BufferedImage frame) {
      Objects.requireNonNull(frame, "frame");
      if (!modelsExist()) {
        throw new FaceAuthException(
            FaceAuthException.ErrorCode.MODEL_MISSING,
            "Missing YuNet/SFace ONNX weights. Run scripts/fetch_models.ps1 or .sh first.");
      }
      ensureNativeLoaded();
      Mat bgr = toBgrMat(frame);
      Mat faces = new Mat();
      Mat aligned = new Mat();
      Mat feature = new Mat();
      try {
        FaceDetectorYN detector =
            FaceDetectorYN.create(
                yunetModel.toAbsolutePath().toString(),
                "",
                new Size(bgr.cols(), bgr.rows()),
                0.7f,
                0.3f,
                5);
        detector.detect(bgr, faces);
        if (faces.rows() < 1) {
          throw new FaceAuthException(
              FaceAuthException.ErrorCode.AUTH_FAILED, "No face detected in frame.");
        }
        FaceRecognizerSF recognizer =
            FaceRecognizerSF.create(sfaceModel.toAbsolutePath().toString(), "");
        Mat primaryBox = faces.row(0);
        recognizer.alignCrop(bgr, primaryBox, aligned);
        recognizer.feature(aligned, feature);
        float[] vec = new float[(int) feature.total()];
        feature.get(0, 0, vec);
        return normalizeL2(vec);
      } finally {
        bgr.release();
        faces.release();
        aligned.release();
        feature.release();
      }
    }

    private static void ensureNativeLoaded() {
      if (!nativeLoaded) {
        synchronized (OpenCvFaceEngine.class) {
          if (!nativeLoaded) {
            nu.pattern.OpenCV.loadLocally();
            nativeLoaded = true;
          }
        }
      }
    }

    private static Mat toBgrMat(BufferedImage image) {
      BufferedImage conv =
          new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_3BYTE_BGR);
      var g = conv.createGraphics();
      try {
        g.drawImage(image, 0, 0, null);
      } finally {
        g.dispose();
      }
      byte[] pixels = ((DataBufferByte) conv.getRaster().getDataBuffer()).getData();
      Mat mat = new Mat(conv.getHeight(), conv.getWidth(), CvType.CV_8UC3);
      mat.put(0, 0, pixels);
      return mat;
    }
  }

  /** Deterministic synthetic embedding engine deriving 128-D vectors from pixel tags for testing. */
  final class FakeFaceEngine implements FaceEngine {
    @Override
    public float[] extractEmbedding(BufferedImage frame) {
      Objects.requireNonNull(frame, "frame");
      // Synthetic test frames encode identity persona bucket in top-left pixel RGB!
      int tagRgb = frame.getRGB(0, 0);
      int identitySeed = (tagRgb >> 8) & 0xFFFF;
      int noiseBucket = tagRgb & 0x0F;
      float[] vec = new float[128];
      for (int i = 0; i < vec.length; i++) {
        double angle = (identitySeed + 1) * 0.37 + i * 0.19;
        vec[i] = (float) (Math.sin(angle) + (noiseBucket * 0.005) * Math.cos(i));
      }
      return normalizeL2(vec);
    }
  }

  /** Normalizes vector to unit Euclidean norm safely. */
  static float[] normalizeL2(float[] raw) {
    float[] copy = Arrays.copyOf(raw, raw.length);
    double sumSq = 0.0;
    for (float v : copy) {
      sumSq += (double) v * v;
    }
    double norm = Math.sqrt(sumSq);
    if (norm > 0.0) {
      for (int i = 0; i < copy.length; i++) {
        copy[i] = (float) (copy[i] / norm);
      }
    }
    return copy;
  }
}
