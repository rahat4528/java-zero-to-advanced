package dev.javaprojects.facedetect;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.videoio.VideoWriter;

/**
 * End-to-end orchestration pipeline: {@code VideoSource -> FaceDetector -> NonMaxSuppression ->
 * FrameAnnotator -> Annotated outputs & JSON/CSV reports}.
 */
public final class DetectionPipeline {
  private final FaceDetector detector;
  private final DetectorConfig config;

  /** Constructs a pipeline pairing any {@link FaceDetector} with {@link DetectorConfig}. */
  public DetectionPipeline(FaceDetector detector, DetectorConfig config) {
    this.detector = Objects.requireNonNull(detector, "detector");
    this.config = Objects.requireNonNull(config, "config");
  }

  /**
   * Processes all frames yielded by {@code source}, saves annotated PNG/video artifacts under
   * {@code outputDir}, and returns a complete {@link ReportWriter.DetectionReport}.
   */
  public ReportWriter.DetectionReport process(
      VideoSource source, Path outputDir, boolean saveAnnotatedMedia) {
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(outputDir, "outputDir");
    OpenCvLoader.ensureLoaded();
    try {
      Files.createDirectories(outputDir);
    } catch (IOException ex) {
      throw new FaceDetectException("Failed creating output directory: " + outputDir, ex);
    }

    final List<ReportWriter.FrameReport> entries = new ArrayList<>();
    int totalFaces = 0;
    VideoWriter videoWriter = null;
    double smoothedFps = source.nominalFps() > 0 ? source.nominalFps() : 30.0;
    long prevNs = System.nanoTime();

    try {
      Optional<VideoSource.FramePacket> next;
      while ((next = source.nextFrame()).isPresent()) {
        VideoSource.FramePacket packet = next.get();
        Mat rawMat = packet.bgrMat();
        Mat annotated = null;
        try {
          List<FaceBox> rawBoxes = detector.detect(rawMat, config);
          List<FaceBox> finalBoxes =
              NonMaxSuppression.suppress(
                  rawBoxes, config.scoreThreshold(), config.nmsThreshold());

          long nowNs = System.nanoTime();
          double deltaSec = Math.max(1e-4, (nowNs - prevNs) / 1_000_000_000.0);
          prevNs = nowNs;
          double instantFps = 1.0 / deltaSec;
          smoothedFps = (smoothedFps * 0.7) + (instantFps * 0.3);

          DetectorConfig renderConfig =
              packet.videoStream() && !config.showFpsOverlay()
                  ? new DetectorConfig(
                      config.scoreThreshold(),
                      config.nmsThreshold(),
                      config.haarScaleFactor(),
                      config.haarMinNeighbors(),
                      config.minFaceSizePx(),
                      config.blurFaces(),
                      true)
                  : config;
          annotated = FrameAnnotator.annotate(rawMat, finalBoxes, renderConfig, smoothedFps);

          if (saveAnnotatedMedia) {
            if (packet.videoStream()) {
              if (videoWriter == null) {
                Path outVideo = outputDir.resolve("annotated_output.avi");
                double outFps = source.nominalFps() > 0 ? source.nominalFps() : 25.0;
                Size outSize = new Size(annotated.cols(), annotated.rows());
                videoWriter =
                    new VideoWriter(
                        outVideo.toAbsolutePath().toString(),
                        VideoWriter.fourcc('M', 'J', 'P', 'G'),
                        outFps,
                        outSize);
                if (!videoWriter.isOpened()) {
                  videoWriter.release();
                  videoWriter = null;
                }
              }
              if (videoWriter != null) {
                videoWriter.write(annotated);
              }
            } else {
              String baseName = stripExt(packet.sourceName()) + "_annotated.png";
              Path outImg = outputDir.resolve(baseName);
              if (!Imgcodecs.imwrite(outImg.toAbsolutePath().toString(), annotated)) {
                throw new FaceDetectException("Failed saving annotated image: " + outImg);
              }
            }
          }

          entries.add(
              new ReportWriter.FrameReport(
                  packet.sourceName(), packet.frameIndex(), finalBoxes.size(), finalBoxes));
          totalFaces += finalBoxes.size();
        } finally {
          rawMat.release();
          if (annotated != null) {
            annotated.release();
          }
        }
      }
    } finally {
      if (videoWriter != null) {
        videoWriter.release();
      }
    }

    return new ReportWriter.DetectionReport(
        detector.backendName(), entries.size(), totalFaces, entries);
  }

  private static String stripExt(String filename) {
    int dot = filename.lastIndexOf('.');
    return dot > 0 ? filename.substring(0, dot) : filename;
  }
}
