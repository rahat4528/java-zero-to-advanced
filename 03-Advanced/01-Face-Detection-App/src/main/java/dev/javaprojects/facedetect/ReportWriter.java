package dev.javaprojects.facedetect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Writes structured JSON (Jackson) and RFC 4180 CSV detection reports cleanly. */
public final class ReportWriter {
  /** Single annotated file/frame summary recorded in reports. */
  public record FrameReport(
      String file, int frameIndex, int faceCount, List<FaceBox> boxes) {
    /** Creates an unmodifiable defensive copy of detected boxes. */
    public FrameReport {
      boxes = boxes == null ? List.of() : List.copyOf(boxes);
    }
  }

  /** Run-level summary serialized as JSON report root object. */
  public record DetectionReport(
      String backend, int totalFrames, int totalFaces, List<FrameReport> entries) {
    /** Creates an unmodifiable defensive copy of entry list. */
    public DetectionReport {
      entries = entries == null ? List.of() : List.copyOf(entries);
    }
  }

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  private ReportWriter() {}

  /** Writes JSON detection report containing run summary and per-frame face coordinates. */
  public static Path writeJson(Path outFile, DetectionReport report) {
    Objects.requireNonNull(outFile, "outFile");
    Objects.requireNonNull(report, "report");
    try {
      ensureParent(outFile);
      String json = MAPPER.writeValueAsString(report);
      Files.writeString(outFile, json, StandardCharsets.UTF_8);
      return outFile;
    } catch (IOException ex) {
      throw new FaceDetectException("Failed writing JSON report: " + outFile, ex);
    }
  }

  /** Writes RFC 4180 CSV report containing one row per detected face (or zero-count frame). */
  public static Path writeCsv(Path outFile, DetectionReport report) {
    Objects.requireNonNull(outFile, "outFile");
    Objects.requireNonNull(report, "report");
    final StringBuilder sb =
        new StringBuilder("file,frame_index,face_count,box_x,box_y,box_w,box_h,confidence\n");
    for (FrameReport frame : report.entries()) {
      if (frame.boxes().isEmpty()) {
        sb.append(csvCell(frame.file()))
            .append(',')
            .append(frame.frameIndex())
            .append(",0,,,,,")
            .append('\n');
      } else {
        for (FaceBox box : frame.boxes()) {
          sb.append(csvCell(frame.file()))
              .append(',')
              .append(frame.frameIndex())
              .append(',')
              .append(frame.faceCount())
              .append(',')
              .append(box.x())
              .append(',')
              .append(box.y())
              .append(',')
              .append(box.width())
              .append(',')
              .append(box.height())
              .append(',')
              .append(String.format(Locale.ROOT, "%.4f", box.confidence()))
              .append('\n');
        }
      }
    }
    try {
      ensureParent(outFile);
      Files.writeString(outFile, sb.toString(), StandardCharsets.UTF_8);
      return outFile;
    } catch (IOException ex) {
      throw new FaceDetectException("Failed writing CSV report: " + outFile, ex);
    }
  }

  private static String csvCell(String value) {
    String clean = value == null ? "" : value;
    if (clean.contains(",") || clean.contains("\"") || clean.contains("\n")) {
      return '"' + clean.replace("\"", "\"\"") + '"';
    }
    return clean;
  }

  private static void ensureParent(Path file) throws IOException {
    Path parent = file.toAbsolutePath().normalize().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
  }
}
