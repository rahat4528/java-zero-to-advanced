package dev.javaprojects.facedetect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

class FaceDetectionTest {
  @Test
  void nmsIoUMathAndConfidenceOrderingAreExact() {
    FaceBox a = new FaceBox(0, 0, 100, 100, 0.90);
    FaceBox b = new FaceBox(50, 0, 100, 100, 0.70);
    // intersection = 50*100 = 5000, union = 10000+10000-5000 = 15000 => IoU = 1/3
    assertEquals(1.0 / 3.0, NonMaxSuppression.computeIoU(a, b), 1e-6);

    FaceBox disjoint = new FaceBox(300, 300, 50, 50, 0.80);
    assertEquals(0.0, NonMaxSuppression.computeIoU(a, disjoint), 1e-6);

    FaceBox duplicateHighOverlap = new FaceBox(10, 10, 100, 100, 0.85);
    FaceBox belowThreshold = new FaceBox(10, 10, 40, 40, 0.25);

    List<FaceBox> kept =
        NonMaxSuppression.suppress(
            List.of(duplicateHighOverlap, belowThreshold, a, disjoint), 0.50, 0.40);
    assertEquals(2, kept.size());
    assertEquals(0.90, kept.get(0).confidence());
    assertEquals(0.80, kept.get(1).confidence());
  }

  @Test
  void pipelineWithFakeDetectorAnnotatesBlursAndWritesJsonCsv(@TempDir Path tempDir)
      throws Exception {
    OpenCvLoader.ensureLoaded();
    Path imgPath = tempDir.resolve("scene.png");
    Mat mat = new Mat(240, 320, CvType.CV_8UC3, new Scalar(200, 210, 220));
    Imgproc.rectangle(mat, new Point(60, 50), new Point(140, 130), new Scalar(20, 40, 200), -1);
    Imgcodecs.imwrite(imgPath.toString(), mat);
    mat.release();

    DetectorConfig config = new DetectorConfig(0.55, 0.40, 1.15, 5, 30, true, false);
    List<FaceBox> rawDetections =
        List.of(
            new FaceBox(60, 50, 80, 80, 0.95),
            new FaceBox(64, 54, 80, 80, 0.70),
            new FaceBox(200, 100, 60, 60, 0.85));

    Path outDir = tempDir.resolve("out");
    try (FaceDetector detector = new FaceDetector.FakeFaceDetector(rawDetections);
        VideoSource source = new VideoSource.ImageFileSource(imgPath)) {
      DetectionPipeline pipeline = new DetectionPipeline(detector, config);
      ReportWriter.DetectionReport report = pipeline.process(source, outDir, true);

      assertEquals(1, report.totalFrames());
      assertEquals(2, report.totalFaces());

      Path annotatedPath = outDir.resolve("scene_annotated.png");
      assertTrue(Files.isRegularFile(annotatedPath));
      Mat loaded = Imgcodecs.imread(annotatedPath.toString());
      try {
        assertEquals(320, loaded.cols());
        assertEquals(240, loaded.rows());
        // Corner pixel inside blur box should no longer remain exact pure uniform color near edge
        double[] borderPixel = loaded.get(60, 60);
        assertNotEquals(20.0, borderPixel[0]);
      } finally {
        loaded.release();
      }

      Path jsonFile = ReportWriter.writeJson(outDir.resolve("report.json"), report);
      Path csvFile = ReportWriter.writeCsv(outDir.resolve("report.csv"), report);
      String json = Files.readString(jsonFile, StandardCharsets.UTF_8);
      String csv = Files.readString(csvFile, StandardCharsets.UTF_8);
      assertTrue(json.contains("\"backend\" : \"fake\""));
      assertTrue(json.contains("\"totalFaces\" : 2"));
      assertTrue(csv.contains("scene.png,0,2,60,50,80,80,0.9500"));
      assertTrue(csv.contains("scene.png,0,2,200,100,60,60,0.8500"));
    }
  }

  @Test
  void videoSourceFpsOverlayFakeSequenceProcessesMultipleFrames(@TempDir Path tempDir) {
    OpenCvLoader.ensureLoaded();
    Mat frame1 = new Mat(120, 160, CvType.CV_8UC3, new Scalar(50, 50, 50));
    Mat frame2 = new Mat(120, 160, CvType.CV_8UC3, new Scalar(80, 80, 80));
    List<VideoSource.FramePacket> packets =
        List.of(
            new VideoSource.FramePacket("cam", 0, frame1, true),
            new VideoSource.FramePacket("cam", 1, frame2, true));

    DetectorConfig cfg = DetectorConfig.defaults();
    try (FaceDetector detector =
            new FaceDetector.FakeFaceDetector(List.of(new FaceBox(20, 20, 40, 40, 0.90)));
        VideoSource source = new VideoSource.FakeVideoSource(packets, 30.0, new Size(160, 120))) {
      DetectionPipeline pipeline = new DetectionPipeline(detector, cfg);
      ReportWriter.DetectionReport report =
          pipeline.process(source, tempDir.resolve("vidout"), false);
      assertEquals(2, report.totalFrames());
      assertEquals(2, report.totalFaces());
    }
  }

  @Test
  void missingModelsCorruptInputsAndAbsentCameraFailClearly(@TempDir Path tempDir)
      throws Exception {
    OpenCvLoader.ensureLoaded();
    assertThrows(
        FaceDetectException.class,
        () -> new FaceDetector.HaarFaceDetector(tempDir.resolve("missing.xml")));
    assertThrows(
        FaceDetectException.class,
        () ->
            new FaceDetector.DnnFaceDetector(
                tempDir.resolve("missing.onnx"), DetectorConfig.defaults()));

    Path corruptPng = Files.write(tempDir.resolve("corrupt.png"), new byte[0]);
    try (VideoSource.ImageFileSource badImg = new VideoSource.ImageFileSource(corruptPng)) {
      assertThrows(FaceDetectException.class, badImg::nextFrame);
    }

    Path corruptVideo = Files.writeString(tempDir.resolve("corrupt.mp4"), "not-a-video");
    assertThrows(FaceDetectException.class, () -> new VideoSource.VideoFileSource(corruptVideo));
    assertThrows(
        FaceDetectException.class, () -> new VideoSource.WebcamSource(99, 5));
  }

  @Test
  void realHaarAndYunetModelsRunOnlyIfModelFilesPresent(@TempDir Path tempDir) {
    OpenCvLoader.ensureLoaded();
    Path haar = Path.of("models", "haarcascade_frontalface_default.xml");
    Path yunet = Path.of("models", "face_detection_yunet_2023mar.onnx");
    boolean bothPresent = Files.isRegularFile(haar) && Files.isRegularFile(yunet);
    if (!bothPresent) {
      System.out.println("SKIPPED real Haar/YuNet model check: model files not downloaded.");
    }
    Assumptions.assumeTrue(bothPresent, "Models absent — run scripts/fetch_models.*");

    Mat blank = new Mat(240, 320, CvType.CV_8UC3, new Scalar(128, 128, 128));
    try (FaceDetector haarDet = new FaceDetector.HaarFaceDetector(haar);
        FaceDetector yunetDet =
            new FaceDetector.DnnFaceDetector(yunet, DetectorConfig.defaults())) {
      assertTrue(haarDet.detect(blank, DetectorConfig.defaults()).isEmpty());
      assertTrue(yunetDet.detect(blank, DetectorConfig.defaults()).isEmpty());
    } finally {
      blank.release();
    }
  }
}
