package dev.javaprojects.imagefilter;

import java.util.Objects;

/**
 * Hand-written 2D convolution and separable 1D Gaussian blur kernel processor using edge clamping
 * and preserving the alpha channel.
 */
public final class Convolution {
  private Convolution() {}

  /** Applies an odd-sized square 2D convolution kernel (e.g. 3x3 identity, box, sharpen). */
  public static Raster convolve2D(Raster input, double[][] kernel, boolean parallel) {
    Objects.requireNonNull(input, "input must not be null");
    Objects.requireNonNull(kernel, "kernel must not be null");
    int size = kernel.length;
    if (size == 0 || size % 2 == 0) {
      throw new FilterException("Convolution kernel must have non-zero odd dimensions");
    }
    for (double[] row : kernel) {
      if (row == null || row.length != size) {
        throw new FilterException("Convolution kernel must be square");
      }
    }

    int w = input.width();
    int h = input.height();
    int radius = size / 2;
    int[] out = new int[w * h];

    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            double redSum = 0.0;
            double greenSum = 0.0;
            double blueSum = 0.0;
            for (int ky = -radius; ky <= radius; ky++) {
              for (int kx = -radius; kx <= radius; kx++) {
                int px = input.getClamped(x + kx, y + ky);
                double weight = kernel[ky + radius][kx + radius];
                redSum += Raster.red(px) * weight;
                greenSum += Raster.green(px) * weight;
                blueSum += Raster.blue(px) * weight;
              }
            }
            int centerAlpha = Raster.alpha(input.get(x, y));
            out[y * w + x] =
                Raster.pack(
                    centerAlpha,
                    (int) Math.round(redSum),
                    (int) Math.round(greenSum),
                    (int) Math.round(blueSum));
          }
        });
    return new Raster(w, h, out);
  }

  /** Applies a separable 1D normalized Gaussian blur of integer {@code radius >= 1}. */
  public static Raster gaussianBlur(Raster input, int radius, boolean parallel) {
    Objects.requireNonNull(input, "input must not be null");
    if (radius < 1 || radius > 32) {
      throw new FilterException("Gaussian blur radius must be 1..32, got: " + radius);
    }
    double[] weights = buildGaussian1D(radius);
    Raster horizontal = convolveHorizontal(input, weights, radius, parallel);
    return convolveVertical(horizontal, weights, radius, parallel);
  }

  /** Builds a normalized 1D Gaussian weight vector for {@code radius}. */
  public static double[] buildGaussian1D(int radius) {
    int len = radius * 2 + 1;
    double sigma = Math.max(0.5, radius / 2.0);
    double twoSigmaSq = 2.0 * sigma * sigma;
    double[] weights = new double[len];
    double sum = 0.0;
    for (int i = -radius; i <= radius; i++) {
      double w = Math.exp(-(i * i) / twoSigmaSq);
      weights[i + radius] = w;
      sum += w;
    }
    for (int i = 0; i < len; i++) {
      weights[i] /= sum;
    }
    return weights;
  }

  private static Raster convolveHorizontal(
      Raster input, double[] weights, int radius, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            double r = 0.0;
            double g = 0.0;
            double b = 0.0;
            for (int k = -radius; k <= radius; k++) {
              int px = input.getClamped(x + k, y);
              double weight = weights[k + radius];
              r += Raster.red(px) * weight;
              g += Raster.green(px) * weight;
              b += Raster.blue(px) * weight;
            }
            out[y * w + x] =
                Raster.pack(
                    Raster.alpha(input.get(x, y)),
                    (int) Math.round(r),
                    (int) Math.round(g),
                    (int) Math.round(b));
          }
        });
    return new Raster(w, h, out);
  }

  private static Raster convolveVertical(
      Raster input, double[] weights, int radius, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            double r = 0.0;
            double g = 0.0;
            double b = 0.0;
            for (int k = -radius; k <= radius; k++) {
              int px = input.getClamped(x, y + k);
              double weight = weights[k + radius];
              r += Raster.red(px) * weight;
              g += Raster.green(px) * weight;
              b += Raster.blue(px) * weight;
            }
            out[y * w + x] =
                Raster.pack(
                    Raster.alpha(input.get(x, y)),
                    (int) Math.round(r),
                    (int) Math.round(g),
                    (int) Math.round(b));
          }
        });
    return new Raster(w, h, out);
  }
}
