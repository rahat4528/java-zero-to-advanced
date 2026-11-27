package dev.javaprojects.facedetect;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Pure Java Non-Maximum Suppression (NMS) utility filtering low-confidence boxes and suppressing
 * redundant high-IoU overlapping detections cleanly.
 */
public final class NonMaxSuppression {
  private NonMaxSuppression() {}

  /** Computes Intersection-over-Union (IoU) ratio in {@code [0.0, 1.0]} for two bounding boxes. */
  public static double computeIoU(FaceBox first, FaceBox second) {
    Objects.requireNonNull(first, "first");
    Objects.requireNonNull(second, "second");
    int xLeft = Math.max(first.x(), second.x());
    int yTop = Math.max(first.y(), second.y());
    int xRight = Math.min(first.x() + first.width(), second.x() + second.width());
    int yBottom = Math.min(first.y() + first.height(), second.y() + second.height());

    int interWidth = xRight - xLeft;
    int interHeight = yBottom - yTop;
    if (interWidth <= 0 || interHeight <= 0) {
      return 0.0;
    }
    double intersection = (double) interWidth * interHeight;
    double union = first.area() + second.area() - intersection;
    return union <= 0.0 ? 0.0 : intersection / union;
  }

  /** Filters detections by {@code scoreThreshold}, sorts descending, and suppresses IoU overlaps. */
  public static List<FaceBox> suppress(
      List<FaceBox> rawBoxes, double scoreThreshold, double nmsThreshold) {
    Objects.requireNonNull(rawBoxes, "rawBoxes");
    if (rawBoxes.isEmpty()) {
      return List.of();
    }
    final List<FaceBox> candidates = new ArrayList<>();
    for (FaceBox box : rawBoxes) {
      if (box.confidence() >= scoreThreshold) {
        candidates.add(box);
      }
    }
    candidates.sort(Comparator.comparingDouble(FaceBox::confidence).reversed());

    final List<FaceBox> kept = new ArrayList<>();
    boolean[] suppressed = new boolean[candidates.size()];
    for (int idx = 0; idx < candidates.size(); idx++) {
      if (suppressed[idx]) {
        continue;
      }
      FaceBox leader = candidates.get(idx);
      kept.add(leader);
      for (int probe = idx + 1; probe < candidates.size(); probe++) {
        if (!suppressed[probe] && computeIoU(leader, candidates.get(probe)) > nmsThreshold) {
          suppressed[probe] = true;
        }
      }
    }
    return List.copyOf(kept);
  }
}
