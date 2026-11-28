package dev.javaprojects.facelogin;

import java.awt.image.BufferedImage;
import java.util.Objects;

/** Evaluates frame sharpness (3x3 Laplacian variance) and exposure brightness prior to embedding. */
public final class QualityChecker {
  private final double minLaplacianVariance;
  private final double minBrightness;
  private final double maxBrightness;

  /** Metrics evaluated over a candidate capture frame. */
  public record QualityReport(boolean passed, double laplacianVariance, double meanBrightness, String reason) {}

  /** Configures sharpness and luminance thresholds cleanly. */
  public QualityChecker(double minLaplacianVariance, double minBrightness, double maxBrightness) {
    this.minLaplacianVariance = minLaplacianVariance;
    this.minBrightness = minBrightness;
    this.maxBrightness = maxBrightness;
  }

  /** Balanced quality thresholds filtering blur, darkness, and blown-out frames. */
  public static QualityChecker defaults() {
    return new QualityChecker(40.0, 35.0, 225.0);
  }

  /** Checks mean grayscale luminance and 3x3 Laplacian variance over {@code image}. */
  public QualityReport assess(BufferedImage image) {
    Objects.requireNonNull(image, "image");
    int w = image.getWidth();
    int h = image.getHeight();
    if (w < 8 || h < 8) {
      return new QualityReport(false, 0.0, 0.0, "Frame dimensions too small.");
    }

    double[][] lum = new double[h][w];
    double sumLum = 0.0;
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        int rgb = image.getRGB(x, y);
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        double val = 0.299 * r + 0.587 * g + 0.114 * b;
        lum[y][x] = val;
        sumLum += val;
      }
    }
    double meanBright = sumLum / (w * h);

    int interiorCount = (w - 2) * (h - 2);
    double sumLap = 0.0;
    double sumLapSq = 0.0;
    for (int y = 1; y < h - 1; y++) {
      for (int x = 1; x < w - 1; x++) {
        double lap =
            lum[y - 1][x]
                + lum[y + 1][x]
                + lum[y][x - 1]
                + lum[y][x + 1]
                - 4.0 * lum[y][x];
        sumLap += lap;
        sumLapSq += lap * lap;
      }
    }
    double meanLap = sumLap / interiorCount;
    double lapVar = (sumLapSq / interiorCount) - (meanLap * meanLap);

    if (meanBright < minBrightness) {
      return new QualityReport(false, lapVar, meanBright, "Frame too dark.");
    }
    if (meanBright > maxBrightness) {
      return new QualityReport(false, lapVar, meanBright, "Frame overexposed.");
    }
    if (lapVar < minLaplacianVariance) {
      return new QualityReport(false, lapVar, meanBright, "Frame too blurry.");
    }
    return new QualityReport(true, lapVar, meanBright, "OK");
  }
}
