package dev.javaprojects.facedetect;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

/**
 * Abstraction over still image, folder batch, video file, live camera index, and fake test frame
 * sources cleanly.
 */
public interface VideoSource extends AutoCloseable {
  /** Single decoded video/image frame with source metadata; caller owns {@code bgrMat} lifecycle. */
  record FramePacket(String sourceName, int frameIndex, Mat bgrMat, boolean videoStream) {}

  /** Supported still-image extensions scanned in folder mode. */
  Set<String> IMAGE_EXTS = Set.of(".png", ".jpg", ".jpeg", ".bmp", ".webp");

  /** Returns the next frame or {@link Optional#empty()} when exhausted. */
  Optional<FramePacket> nextFrame();

  /** Nominal stream FPS (`0` for static images). */
  double nominalFps();

  /** Frame geometry if known ahead of time (`new Size(0, 0)` when dynamic per image). */
  Size frameSize();

  @Override
  void close();

  /** Single image file source throwing clearly when missing or corrupt. */
  final class ImageFileSource implements VideoSource {
    private final Path file;
    private boolean consumed;

    /** Constructs an image reader for {@code file}. */
    public ImageFileSource(Path file) {
      this.file = Objects.requireNonNull(file, "file");
      if (!Files.isRegularFile(file)) {
        throw new FaceDetectException("Input image file not found: " + file);
      }
      OpenCvLoader.ensureLoaded();
    }

    @Override
    public Optional<FramePacket> nextFrame() {
      if (consumed) {
        return Optional.empty();
      }
      consumed = true;
      Mat mat = Imgcodecs.imread(file.toAbsolutePath().toString());
      if (mat.empty()) {
        mat.release();
        throw new FaceDetectException("Corrupt or unreadable image file: " + file);
      }
      String name = file.getFileName() == null ? "image.png" : file.getFileName().toString();
      return Optional.of(new FramePacket(name, 0, mat, false));
    }

    @Override
    public double nominalFps() {
      return 0.0;
    }

    @Override
    public Size frameSize() {
      return new Size(0, 0);
    }

    @Override
    public void close() {}
  }

  /** Sorted image batch source scanning a directory recursively/shallowly for images. */
  final class FolderSource implements VideoSource {
    private final List<Path> files;
    private int cursor;

    /** Discovers supported images directly inside {@code folder}. */
    public FolderSource(Path folder) {
      Objects.requireNonNull(folder, "folder");
      if (!Files.isDirectory(folder)) {
        throw new FaceDetectException("Input directory not found: " + folder);
      }
      OpenCvLoader.ensureLoaded();
      try (var stream = Files.list(folder)) {
        this.files =
            stream
                .filter(Files::isRegularFile)
                .filter(FolderSource::isImageExtension)
                .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                .toList();
      } catch (IOException ex) {
        throw new FaceDetectException("Failed listing folder " + folder, ex);
      }
      if (this.files.isEmpty()) {
        throw new FaceDetectException("No supported images found in folder: " + folder);
      }
    }

    private static boolean isImageExtension(Path path) {
      String lower =
          path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase(Locale.ROOT);
      for (String ext : IMAGE_EXTS) {
        if (lower.endsWith(ext)) {
          return true;
        }
      }
      return false;
    }

    @Override
    public Optional<FramePacket> nextFrame() {
      if (cursor >= files.size()) {
        return Optional.empty();
      }
      Path file = files.get(cursor);
      int frameIdx = cursor++;
      Mat mat = Imgcodecs.imread(file.toAbsolutePath().toString());
      if (mat.empty()) {
        mat.release();
        throw new FaceDetectException("Corrupt or unreadable image in folder: " + file);
      }
      return Optional.of(new FramePacket(file.getFileName().toString(), frameIdx, mat, false));
    }

    @Override
    public double nominalFps() {
      return 0.0;
    }

    @Override
    public Size frameSize() {
      return new Size(0, 0);
    }

    @Override
    public void close() {}
  }

  /** Video file stream backed by OpenCV {@link VideoCapture}. */
  final class VideoFileSource implements VideoSource {
    private final VideoCapture capture;
    private final String label;
    private final double fps;
    private final Size size;
    private int frameIndex;

    /** Opens a video file via {@link VideoCapture} and validates stream readability. */
    public VideoFileSource(Path videoFile) {
      Objects.requireNonNull(videoFile, "videoFile");
      if (!Files.isRegularFile(videoFile)) {
        throw new FaceDetectException("Input video file not found: " + videoFile);
      }
      OpenCvLoader.ensureLoaded();
      this.capture = new VideoCapture(videoFile.toAbsolutePath().toString());
      if (!capture.isOpened()) {
        capture.release();
        throw new FaceDetectException("Unable to decode video stream (corrupt or unsupported): "
            + videoFile);
      }
      this.label = videoFile.getFileName() == null ? "video" : videoFile.getFileName().toString();
      double rawFps = capture.get(Videoio.CAP_PROP_FPS);
      this.fps = rawFps > 1.0 && rawFps < 240.0 ? rawFps : 25.0;
      double w = capture.get(Videoio.CAP_PROP_FRAME_WIDTH);
      double h = capture.get(Videoio.CAP_PROP_FRAME_HEIGHT);
      this.size = new Size(Math.max(1.0, w), Math.max(1.0, h));
    }

    @Override
    public Optional<FramePacket> nextFrame() {
      Mat mat = new Mat();
      if (!capture.read(mat) || mat.empty()) {
        mat.release();
        if (frameIndex == 0) {
          throw new FaceDetectException("Video stream yielded zero readable frames: " + label);
        }
        return Optional.empty();
      }
      return Optional.of(new FramePacket(label, frameIndex++, mat, true));
    }

    @Override
    public double nominalFps() {
      return fps;
    }

    @Override
    public Size frameSize() {
      return size;
    }

    @Override
    public void close() {
      capture.release();
    }
  }

  /** Live camera capture source failing fast with a clear message when no camera is attached. */
  final class WebcamSource implements VideoSource {
    private final VideoCapture capture;
    private final int cameraIndex;
    private final int maxFrames;
    private int frameIndex;

    /** Opens device {@code cameraIndex} up to {@code maxFrames} (`<= 0` for unlimited until EOF). */
    public WebcamSource(int cameraIndex, int maxFrames) {
      if (cameraIndex < 0) {
        throw new FaceDetectException("Camera index must be >= 0: " + cameraIndex);
      }
      OpenCvLoader.ensureLoaded();
      this.cameraIndex = cameraIndex;
      this.maxFrames = maxFrames;
      this.capture = new VideoCapture(cameraIndex);
      if (!capture.isOpened()) {
        capture.release();
        throw new FaceDetectException("No camera available at device index " + cameraIndex);
      }
    }

    @Override
    public Optional<FramePacket> nextFrame() {
      if (maxFrames > 0 && frameIndex >= maxFrames) {
        return Optional.empty();
      }
      Mat mat = new Mat();
      if (!capture.read(mat) || mat.empty()) {
        mat.release();
        return Optional.empty();
      }
      return Optional.of(
          new FramePacket("webcam-" + cameraIndex, frameIndex++, mat, true));
    }

    @Override
    public double nominalFps() {
      double fps = capture.get(Videoio.CAP_PROP_FPS);
      return fps > 1.0 && fps < 120.0 ? fps : 30.0;
    }

    @Override
    public Size frameSize() {
      return new Size(
          Math.max(1.0, capture.get(Videoio.CAP_PROP_FRAME_WIDTH)),
          Math.max(1.0, capture.get(Videoio.CAP_PROP_FRAME_HEIGHT)));
    }

    @Override
    public void close() {
      capture.release();
    }
  }

  /** In-memory test frame sequence eliminating disk/camera dependencies. */
  final class FakeVideoSource implements VideoSource {
    private final List<FramePacket> frames;
    private final double fps;
    private final Size size;
    private int cursor;

    /** Wraps caller-created synthetic {@link FramePacket}s for deterministic testing. */
    public FakeVideoSource(List<FramePacket> frames, double fps, Size size) {
      this.frames = new ArrayList<>(Objects.requireNonNull(frames, "frames"));
      this.fps = fps;
      this.size = Objects.requireNonNull(size, "size");
    }

    @Override
    public Optional<FramePacket> nextFrame() {
      if (cursor >= frames.size()) {
        return Optional.empty();
      }
      return Optional.of(frames.get(cursor++));
    }

    @Override
    public double nominalFps() {
      return fps;
    }

    @Override
    public Size frameSize() {
      return size;
    }

    @Override
    public void close() {}
  }
}
