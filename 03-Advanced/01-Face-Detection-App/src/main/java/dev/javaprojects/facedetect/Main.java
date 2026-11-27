package dev.javaprojects.facedetect;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

/** CLI entry point for OpenCV Haar / YuNet / Fake face detection pipelines. */
public final class Main {
  private Main() {}

  /** Parses CLI arguments, validates models/inputs, and runs detection with non-zero errors. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (FaceDetectException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    String mode = "image";
    String backend = "haar";
    String target = null;
    Path modelPath = null;
    Path outDir = Path.of("out");
    boolean demo = false;
    boolean blur = false;
    double scoreThresh = 0.55;
    double nmsThresh = 0.40;
    double scaleFactor = 1.15;
    int minNeighbors = 5;
    int minFacePx = 30;
    int maxFrames = 60;

    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--demo" -> demo = true;
        case "--mode" -> mode = nextArg(args, ++index, "--mode").toLowerCase(Locale.ROOT);
        case "--backend" -> backend = nextArg(args, ++index, "--backend").toLowerCase(Locale.ROOT);
        case "--model" -> modelPath = Path.of(nextArg(args, ++index, "--model"));
        case "--out" -> outDir = Path.of(nextArg(args, ++index, "--out"));
        case "--blur" -> blur = true;
        case "--score" -> scoreThresh = parseDouble(nextArg(args, ++index, "--score"), "--score");
        case "--nms" -> nmsThresh = parseDouble(nextArg(args, ++index, "--nms"), "--nms");
        case "--scale" -> scaleFactor = parseDouble(nextArg(args, ++index, "--scale"), "--scale");
        case "--min-neighbors" ->
            minNeighbors = Integer.parseInt(nextArg(args, ++index, "--min-neighbors"));
        case "--min-face" -> minFacePx = Integer.parseInt(nextArg(args, ++index, "--min-face"));
        case "--max-frames" -> maxFrames = Integer.parseInt(nextArg(args, ++index, "--max-frames"));
        default -> {
          if (arg.startsWith("-")) {
            throw new FaceDetectException("Unknown option: " + arg);
          }
          if (target == null) {
            target = arg;
          } else {
            throw new FaceDetectException("Unexpected extra argument: " + arg);
          }
        }
      }
    }

    DetectorConfig config =
        new DetectorConfig(
            scoreThresh, nmsThresh, scaleFactor, minNeighbors, minFacePx, blur, false);

    if (demo) {
      runDemo(config);
      return;
    }

    if (target == null && !"webcam".equals(mode)) {
      throw new FaceDetectException(
          "Missing input path for mode '" + mode + "'. Use --help for options.");
    }

    Path resolvedModel = resolveModelPath(backend, modelPath);
    try (FaceDetector detector = createDetector(backend, resolvedModel, config);
        VideoSource source = createSource(mode, target, maxFrames)) {
      DetectionPipeline pipeline = new DetectionPipeline(detector, config);
      ReportWriter.DetectionReport report = pipeline.process(source, outDir, true);
      Path jsonPath = ReportWriter.writeJson(outDir.resolve("face_report.json"), report);
      Path csvPath = ReportWriter.writeCsv(outDir.resolve("face_report.csv"), report);
      System.out.printf(
          Locale.ROOT,
          "Backend=%s Frames=%d TotalFaces=%d JSON=%s CSV=%s%n",
          report.backend(),
          report.totalFrames(),
          report.totalFaces(),
          jsonPath,
          csvPath);
    }
  }

  private static Path resolveModelPath(String backend, Path override) {
    if (override != null) {
      return override;
    }
    return switch (backend) {
      case "haar" -> Path.of("models", "haarcascade_frontalface_default.xml");
      case "yunet" -> Path.of("models", "face_detection_yunet_2023mar.onnx");
      case "fake" -> Path.of("models", "unused");
      default -> throw new FaceDetectException("Unknown detector backend: " + backend);
    };
  }

  private static FaceDetector createDetector(
      String backend, Path modelPath, DetectorConfig config) {
    return switch (backend) {
      case "haar" -> new FaceDetector.HaarFaceDetector(modelPath);
      case "yunet" -> new FaceDetector.DnnFaceDetector(modelPath, config);
      case "fake" ->
          new FaceDetector.FakeFaceDetector(List.of(new FaceBox(60, 40, 80, 80, 0.94)));
      default -> throw new FaceDetectException("Unsupported backend: " + backend);
    };
  }

  private static VideoSource createSource(String mode, String target, int maxFrames) {
    return switch (mode) {
      case "image" -> new VideoSource.ImageFileSource(Path.of(target));
      case "folder" -> new VideoSource.FolderSource(Path.of(target));
      case "video" -> new VideoSource.VideoFileSource(Path.of(target));
      case "webcam" -> {
        int camIndex = 0;
        if (target != null) {
          try {
            camIndex = Integer.parseInt(target.trim());
          } catch (NumberFormatException ex) {
            throw new FaceDetectException("Webcam index must be an integer: " + target, ex);
          }
        }
        yield new VideoSource.WebcamSource(camIndex, maxFrames);
      }
      default ->
          throw new FaceDetectException(
              "Unknown mode '" + mode + "'. Expected image, folder, video, or webcam.");
    };
  }

  private static void runDemo(DetectorConfig baseConfig) {
    OpenCvLoader.ensureLoaded();
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("facedetect-demo-");
      Path sampleImg = tempDir.resolve("synthetic_scene.png");
      Path outDir = tempDir.resolve("out");

      Mat canvas = new Mat(240, 320, CvType.CV_8UC3, new Scalar(230, 235, 240));
      Imgproc.circle(canvas, new Point(120, 110), 42, new Scalar(180, 200, 220), -1);
      Imgcodecs.imwrite(sampleImg.toString(), canvas);
      canvas.release();

      DetectorConfig demoCfg =
          new DetectorConfig(
              baseConfig.scoreThreshold(),
              baseConfig.nmsThreshold(),
              baseConfig.haarScaleFactor(),
              baseConfig.haarMinNeighbors(),
              baseConfig.minFaceSizePx(),
              true,
              false);

      List<FaceBox> rawInjected =
          List.of(
              new FaceBox(78, 68, 84, 84, 0.96),
              new FaceBox(82, 72, 84, 84, 0.65),
              new FaceBox(200, 120, 50, 50, 0.88));

      try (FaceDetector detector = new FaceDetector.FakeFaceDetector(rawInjected);
          VideoSource source = new VideoSource.ImageFileSource(sampleImg)) {
        DetectionPipeline pipeline = new DetectionPipeline(detector, demoCfg);
        ReportWriter.DetectionReport report = pipeline.process(source, outDir, true);
        Path json = ReportWriter.writeJson(outDir.resolve("face_report.json"), report);
        Path csv = ReportWriter.writeCsv(outDir.resolve("face_report.csv"), report);
        Mat annotated = Imgcodecs.imread(outDir.resolve("synthetic_scene_annotated.png").toString());
        int cols = annotated.cols();
        int rows = annotated.rows();
        annotated.release();
        System.out.printf(
            Locale.ROOT,
            "Demo OpenCVLoaded=true RawBoxes=%d PostNmsFaces=%d AnnotatedDims=%dx%d "
                + "JsonBytes=%d CsvBytes=%d%n",
            rawInjected.size(),
            report.totalFaces(),
            cols,
            rows,
            Files.size(json),
            Files.size(csv));
      }
    } catch (Exception ex) {
      throw new FaceDetectException("Face detection demo failed: " + ex.getMessage(), ex);
    } finally {
      deleteQuietly(tempDir);
    }
  }

  private static void deleteQuietly(Path dir) {
    if (dir == null) {
      return;
    }
    try (var walk = Files.walk(dir)) {
      List<Path> paths = walk.sorted((left, right) -> right.compareTo(left)).toList();
      for (Path p : paths) {
        Files.deleteIfExists(p);
      }
    } catch (Exception ignored) {
      // Best-effort cleanup of temp demo files.
    }
  }

  private static double parseDouble(String raw, String flag) {
    try {
      return Double.parseDouble(raw);
    } catch (NumberFormatException ex) {
      throw new FaceDetectException("Invalid number for " + flag + ": " + raw, ex);
    }
  }

  private static String nextArg(String[] args, int index, String flag) {
    if (index >= args.length) {
      throw new FaceDetectException("Missing value after " + flag);
    }
    return args[index];
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar face-detection-app.jar [options] <input-path-or-cam-index>
          --mode <image|folder|video|webcam>   Input source mode (default: image)
          --backend <haar|yunet|fake>          Detection backend (default: haar)
          --model <path>                       Custom Haar XML or YuNet ONNX file
          --out <dir>                          Output directory for media & reports (default: out)
          --blur                               Anonymize detected faces with Gaussian blur
          --score <0..1>                       Confidence threshold (default: 0.55)
          --nms <0..1>                         NMS IoU suppression threshold (default: 0.40)
          --min-face <px>                      Minimum face width/height in pixels (default: 30)
          --scale <factor>                     Haar scale factor > 1.0 (default: 1.15)
          --demo                               Run synthetic OpenCV + Fake + NMS + Blur showcase
          -h, --help                           Show help
        """);
  }
}
