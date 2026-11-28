package dev.javaprojects.ocrscanner;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import javax.imageio.ImageIO;

/**
 * Pure-Java document image preprocessor performing luminance grayscale, 2x upscaling, dark-border
 * suppression, 3x3 median denoising, projection-profile deskew, and Otsu/adaptive thresholding.
 */
public final class ImagePreprocessor {

  /** Configuration options controlling preprocessing steps and optional debug image output. */
  public record Options(
      boolean upscale2x,
      boolean medianDenoise,
      boolean deskew,
      boolean removeBorders,
      boolean adaptiveThreshold,
      Path debugDir) {

    /** Balanced document scan preset writing no debug files. */
    public static Options defaults() {
      return new Options(false, true, true, true, false, null);
    }
  }

  /** Result bundle pairing preprocessed binary image with estimated skew angle in degrees. */
  public record ProcessedImage(BufferedImage binaryImage, double estimatedSkewDegrees) {}

  /** Executes full preprocessing pipeline cleanly and optionally emits intermediate PNGs. */
  public ProcessedImage process(BufferedImage input, Options opts) {
    Objects.requireNonNull(input, "input");
    Objects.requireNonNull(opts, "opts");

    BufferedImage gray = toGrayscale(input);
    dumpDebug(opts.debugDir(), "01_gray.png", gray);

    BufferedImage scaled = opts.upscale2x() ? upscale(gray, 2) : gray;
    if (opts.upscale2x()) {
      dumpDebug(opts.debugDir(), "02_upscaled.png", scaled);
    }

    BufferedImage cleaned = opts.removeBorders() ? suppressDarkBorders(scaled, 4) : scaled;
    BufferedImage denoised = opts.medianDenoise() ? medianFilter3x3(cleaned) : cleaned;
    dumpDebug(opts.debugDir(), "03_denoised.png", denoised);

    double skewDeg = 0.0;
    BufferedImage aligned = denoised;
    if (opts.deskew()) {
      skewDeg = estimateSkewAngle(denoised);
      if (Math.abs(skewDeg) >= 0.25) {
        aligned = rotateGrayscale(denoised, -skewDeg);
      }
      dumpDebug(opts.debugDir(), "04_deskewed.png", aligned);
    }

    BufferedImage binary =
        opts.adaptiveThreshold() ? adaptiveMeanThreshold(aligned, 15, 10) : otsuThreshold(aligned);
    dumpDebug(opts.debugDir(), "05_binary.png", binary);
    return new ProcessedImage(binary, skewDeg);
  }

  /** Converts any ARGB/RGB image to luminance grayscale ({@code TYPE_BYTE_GRAY}). */
  public static BufferedImage toGrayscale(BufferedImage src) {
    int w = src.getWidth();
    int h = src.getHeight();
    BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
    var raster = out.getRaster();
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        int rgb = src.getRGB(x, y);
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        int lum = (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
        raster.setSample(x, y, 0, Math.max(0, Math.min(255, lum)));
      }
    }
    return out;
  }

  /** Upscales grayscale scan using bicubic interpolation for low-DPI text. */
  public static BufferedImage upscale(BufferedImage src, int factor) {
    int w = src.getWidth() * factor;
    int h = src.getHeight() * factor;
    BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
    Graphics2D g2 = out.createGraphics();
    try {
      g2.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      g2.drawImage(src, 0, 0, w, h, null);
    } finally {
      g2.dispose();
    }
    return out;
  }

  /** Whitens dark scanner frame borders along the outer {@code borderPx} margin. */
  public static BufferedImage suppressDarkBorders(BufferedImage gray, int borderPx) {
    int w = gray.getWidth();
    int h = gray.getHeight();
    BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
    var inR = gray.getRaster();
    var outR = out.getRaster();
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        boolean edge = x < borderPx || y < borderPx || x >= w - borderPx || y >= h - borderPx;
        int val = inR.getSample(x, y, 0);
        outR.setSample(x, y, 0, (edge && val < 96) ? 255 : val);
      }
    }
    return out;
  }

  /** Applies 3x3 median filtering removing impulse salt-and-pepper noise cleanly. */
  public static BufferedImage medianFilter3x3(BufferedImage gray) {
    int w = gray.getWidth();
    int h = gray.getHeight();
    BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
    var inR = gray.getRaster();
    var outR = out.getRaster();
    int[] win = new int[9];
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        int idx = 0;
        for (int dy = -1; dy <= 1; dy++) {
          int ny = Math.max(0, Math.min(h - 1, y + dy));
          for (int dx = -1; dx <= 1; dx++) {
            int nx = Math.max(0, Math.min(w - 1, x + dx));
            win[idx++] = inR.getSample(nx, ny, 0);
          }
        }
        Arrays.sort(win);
        outR.setSample(x, y, 0, win[4]);
      }
    }
    return out;
  }

  /** Estimates page skew in degrees across [-10, +10] by maximizing horizontal projection variance. */
  public static double estimateSkewAngle(BufferedImage gray) {
    double bestAngle = 0.0;
    double bestVariance = -1.0;
    int w = gray.getWidth();
    int h = gray.getHeight();
    int stepX = Math.max(1, w / 250);
    int stepY = Math.max(1, h / 250);

    for (double deg = -10.0; deg <= 10.0; deg += 0.5) {
      double rad = Math.toRadians(-deg);
      double cos = Math.cos(rad);
      double sin = Math.sin(rad);
      double cx = w / 2.0;
      double cy = h / 2.0;
      int[] rowInk = new int[h];
      var raster = gray.getRaster();

      for (int y = 0; y < h; y += stepY) {
        for (int x = 0; x < w; x += stepX) {
          if (raster.getSample(x, y, 0) < 160) {
            int ry = (int) Math.round((x - cx) * sin + (y - cy) * cos + cy);
            if (ry >= 0 && ry < h) {
              rowInk[ry]++;
            }
          }
        }
      }
      double var = variance(rowInk);
      if (var > bestVariance) {
        bestVariance = var;
        bestAngle = deg;
      }
    }
    return bestAngle;
  }

  /** Rotates grayscale image cleanly around its center filling exposed corners white. */
  public static BufferedImage rotateGrayscale(BufferedImage gray, double degrees) {
    int w = gray.getWidth();
    int h = gray.getHeight();
    BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
    Graphics2D g2 = out.createGraphics();
    try {
      g2.setColor(Color.WHITE);
      g2.fillRect(0, 0, w, h);
      g2.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      AffineTransform tx = AffineTransform.getRotateInstance(Math.toRadians(degrees), w / 2.0, h / 2.0);
      g2.drawImage(gray, tx, null);
    } finally {
      g2.dispose();
    }
    return out;
  }

  /** Global Otsu variance-maximizing binarization. */
  public static BufferedImage otsuThreshold(BufferedImage gray) {
    int w = gray.getWidth();
    int h = gray.getHeight();
    int[] hist = new int[256];
    var inR = gray.getRaster();
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        hist[inR.getSample(x, y, 0)]++;
      }
    }
    int total = w * h;
    double sumAll = 0.0;
    for (int i = 0; i < 256; i++) {
      sumAll += i * hist[i];
    }
    double sumBg = 0.0;
    int weightBg = 0;
    double maxVar = -1.0;
    int threshold = 128;
    for (int t = 0; t < 256; t++) {
      weightBg += hist[t];
      if (weightBg == 0) {
        continue;
      }
      int weightFg = total - weightBg;
      if (weightFg == 0) {
        break;
      }
      sumBg += t * hist[t];
      double meanBg = sumBg / weightBg;
      double meanFg = (sumAll - sumBg) / weightFg;
      double between = (double) weightBg * weightFg * (meanBg - meanFg) * (meanBg - meanFg);
      if (between > maxVar) {
        maxVar = between;
        threshold = t;
      }
    }

    BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
    var outR = out.getRaster();
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        outR.setSample(x, y, 0, inR.getSample(x, y, 0) > threshold ? 255 : 0);
      }
    }
    return out;
  }

  /** Integral-image local adaptive mean thresholding handling uneven illumination gradients. */
  public static BufferedImage adaptiveMeanThreshold(
      BufferedImage gray, int radius, int offsetC) {
    int w = gray.getWidth();
    int h = gray.getHeight();
    long[][] integral = new long[h + 1][w + 1];
    var inR = gray.getRaster();
    for (int y = 1; y <= h; y++) {
      long rowSum = 0L;
      for (int x = 1; x <= w; x++) {
        rowSum += inR.getSample(x - 1, y - 1, 0);
        integral[y][x] = integral[y - 1][x] + rowSum;
      }
    }

    BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
    var outR = out.getRaster();
    for (int y = 0; y < h; y++) {
      int y1 = Math.max(0, y - radius);
      int y2 = Math.min(h - 1, y + radius);
      for (int x = 0; x < w; x++) {
        int x1 = Math.max(0, x - radius);
        int x2 = Math.min(w - 1, x + radius);
        int count = (x2 - x1 + 1) * (y2 - y1 + 1);
        long sum =
            integral[y2 + 1][x2 + 1]
                - integral[y1][x2 + 1]
                - integral[y2 + 1][x1]
                + integral[y1][x1];
        double localMean = (double) sum / count;
        int val = inR.getSample(x, y, 0);
        outR.setSample(x, y, 0, val < (localMean - offsetC) ? 0 : 255);
      }
    }
    return out;
  }

  private static double variance(int[] values) {
    double sum = 0.0;
    for (int v : values) {
      sum += v;
    }
    double mean = sum / values.length;
    double sq = 0.0;
    for (int v : values) {
      double d = v - mean;
      sq += d * d;
    }
    return sq / values.length;
  }

  private static void dumpDebug(Path debugDir, String filename, BufferedImage image) {
    if (debugDir == null) {
      return;
    }
    try {
      Files.createDirectories(debugDir);
      ImageIO.write(image, "PNG", debugDir.resolve(filename).toFile());
    } catch (IOException ex) {
      throw new OcrException(1, "Failed writing debug stage image " + filename, ex);
    }
  }
}
