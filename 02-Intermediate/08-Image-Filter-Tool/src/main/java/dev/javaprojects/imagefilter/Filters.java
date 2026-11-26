package dev.javaprojects.imagefilter;

import java.util.Locale;

/** Registry of hand-written pixel filters operating strictly on ARGB {@link Raster} arrays. */
public final class Filters {
  private static final double[][] SHARPEN_KERNEL = {
    {0.0, -1.0, 0.0},
    {-1.0, 5.0, -1.0},
    {0.0, -1.0, 0.0}
  };

  private Filters() {}

  /**
   * Resolves a filter specification such as {@code "grayscale"}, {@code "blur:2"}, or {@code
   * "rotate:90"}.
   */
  public static Filter resolve(String name, String param) {
    if (name == null || name.isBlank()) {
      throw new FilterException("Filter name cannot be blank");
    }
    String key = name.trim().toLowerCase(Locale.ROOT);
    return switch (key) {
      case "grayscale" -> Filters::grayscale;
      case "invert" -> Filters::invert;
      case "brightness" -> {
        int delta = param == null ? 30 : parseIntParam(key, param, -255, 255);
        yield (in, par) -> brightness(in, delta, par);
      }
      case "contrast" -> {
        double factor = param == null ? 1.3 : parseDoubleParam(key, param, 0.0, 10.0);
        yield (in, par) -> contrast(in, factor, par);
      }
      case "sepia" -> Filters::sepia;
      case "boxblur" -> {
        int radius = param == null ? 1 : parseIntParam(key, param, 1, 16);
        double[][] kernel = buildBoxKernel(radius);
        yield (in, par) -> Convolution.convolve2D(in, kernel, par);
      }
      case "blur", "gaussian" -> {
        int radius = param == null ? 1 : parseIntParam(key, param, 1, 32);
        yield (in, par) -> Convolution.gaussianBlur(in, radius, par);
      }
      case "sharpen" -> (in, par) -> Convolution.convolve2D(in, SHARPEN_KERNEL, par);
      case "sobel" -> Filters::sobel;
      case "threshold" -> {
        int cutoff = param == null ? 128 : parseIntParam(key, param, 0, 255);
        yield (in, par) -> threshold(in, cutoff, par);
      }
      case "flip" -> {
        String mode = param == null ? "h" : param.trim().toLowerCase(Locale.ROOT);
        if (!"h".equals(mode) && !"v".equals(mode)) {
          throw new FilterException("flip parameter must be 'h' or 'v', got: " + param);
        }
        boolean horizontal = "h".equals(mode);
        yield (in, par) -> flip(in, horizontal, par);
      }
      case "rotate" -> {
        int degrees = param == null ? 90 : parseIntParam(key, param, 90, 270);
        if (degrees != 90 && degrees != 180 && degrees != 270) {
          throw new FilterException("rotate parameter must be 90, 180, or 270, got: " + degrees);
        }
        yield (in, par) -> rotate(in, degrees);
      }
      default -> throw new FilterException("Unknown filter name: " + name);
    };
  }

  /** Converts pixels to Rec.601 luminance ({@code 0.299 R + 0.587 G + 0.114 B}). */
  public static Raster grayscale(Raster input, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            int argb = input.get(x, y);
            int lum = luminance(argb);
            out[y * w + x] = Raster.pack(Raster.alpha(argb), lum, lum, lum);
          }
        });
    return new Raster(w, h, out);
  }

  /** Inverts RGB channels ({@code 255 - c}) while keeping alpha intact. */
  public static Raster invert(Raster input, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            int argb = input.get(x, y);
            out[y * w + x] =
                Raster.pack(
                    Raster.alpha(argb),
                    255 - Raster.red(argb),
                    255 - Raster.green(argb),
                    255 - Raster.blue(argb));
          }
        });
    return new Raster(w, h, out);
  }

  /** Shifts RGB channels uniformly by signed {@code delta}, clamping to {@code 0..255}. */
  public static Raster brightness(Raster input, int delta, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            int argb = input.get(x, y);
            out[y * w + x] =
                Raster.pack(
                    Raster.alpha(argb),
                    Raster.red(argb) + delta,
                    Raster.green(argb) + delta,
                    Raster.blue(argb) + delta);
          }
        });
    return new Raster(w, h, out);
  }

  /** Scales RGB distance from midpoint 128 by {@code factor}, clamping to {@code 0..255}. */
  public static Raster contrast(Raster input, double factor, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            int argb = input.get(x, y);
            int r = (int) Math.round((Raster.red(argb) - 128.0) * factor + 128.0);
            int g = (int) Math.round((Raster.green(argb) - 128.0) * factor + 128.0);
            int b = (int) Math.round((Raster.blue(argb) - 128.0) * factor + 128.0);
            out[y * w + x] = Raster.pack(Raster.alpha(argb), r, g, b);
          }
        });
    return new Raster(w, h, out);
  }

  /** Applies warm sepia color tone transformation clamped cleanly to {@code 0..255}. */
  public static Raster sepia(Raster input, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            int argb = input.get(x, y);
            int r = Raster.red(argb);
            int g = Raster.green(argb);
            int b = Raster.blue(argb);
            int tr = (int) Math.round(0.393 * r + 0.769 * g + 0.189 * b);
            int tg = (int) Math.round(0.349 * r + 0.686 * g + 0.168 * b);
            int tb = (int) Math.round(0.272 * r + 0.534 * g + 0.131 * b);
            out[y * w + x] = Raster.pack(Raster.alpha(argb), tr, tg, tb);
          }
        });
    return new Raster(w, h, out);
  }

  /** Computes edge gradient magnitudes using horizontal and vertical 3x3 Sobel operators. */
  public static Raster sobel(Raster input, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] luma = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            luma[y * w + x] = luminance(input.get(x, y));
          }
        });

    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            int p00 = luma[Math.clamp(y - 1, 0, h - 1) * w + Math.clamp(x - 1, 0, w - 1)];
            int p01 = luma[Math.clamp(y - 1, 0, h - 1) * w + x];
            int p02 = luma[Math.clamp(y - 1, 0, h - 1) * w + Math.clamp(x + 1, 0, w - 1)];
            int p10 = luma[y * w + Math.clamp(x - 1, 0, w - 1)];
            int p12 = luma[y * w + Math.clamp(x + 1, 0, w - 1)];
            int p20 = luma[Math.clamp(y + 1, 0, h - 1) * w + Math.clamp(x - 1, 0, w - 1)];
            int p21 = luma[Math.clamp(y + 1, 0, h - 1) * w + x];
            int p22 = luma[Math.clamp(y + 1, 0, h - 1) * w + Math.clamp(x + 1, 0, w - 1)];

            int gx = (-p00 + p02) + (-2 * p10 + 2 * p12) + (-p20 + p22);
            int gy = (-p00 - 2 * p01 - p02) + (p20 + 2 * p21 + p22);
            int mag = (int) Math.round(Math.hypot(gx, gy));
            out[y * w + x] = Raster.pack(Raster.alpha(input.get(x, y)), mag, mag, mag);
          }
        });
    return new Raster(w, h, out);
  }

  /** Binarizes luminance against {@code cutoff} (`>= cutoff -> 255`, else `0`). */
  public static Raster threshold(Raster input, int cutoff, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          for (int x = 0; x < w; x++) {
            int argb = input.get(x, y);
            int v = luminance(argb) >= cutoff ? 255 : 0;
            out[y * w + x] = Raster.pack(Raster.alpha(argb), v, v, v);
          }
        });
    return new Raster(w, h, out);
  }

  /** Mirrors image either horizontally (`horizontal = true`) or vertically. */
  public static Raster flip(Raster input, boolean horizontal, boolean parallel) {
    int w = input.width();
    int h = input.height();
    int[] out = new int[w * h];
    Filter.forEachRow(
        h,
        parallel,
        y -> {
          int sy = horizontal ? y : (h - 1 - y);
          for (int x = 0; x < w; x++) {
            int sx = horizontal ? (w - 1 - x) : x;
            out[y * w + x] = input.get(sx, sy);
          }
        });
    return new Raster(w, h, out);
  }

  /** Rotates image clockwise by 90, 180, or 270 degrees. */
  public static Raster rotate(Raster input, int degrees) {
    int w = input.width();
    int h = input.height();
    if (degrees == 180) {
      int[] out = new int[w * h];
      for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) {
          out[(h - 1 - y) * w + (w - 1 - x)] = input.get(x, y);
        }
      }
      return new Raster(w, h, out);
    }
    int newW = h;
    int newH = w;
    int[] out = new int[newW * newH];
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        if (degrees == 90) {
          out[x * newW + (h - 1 - y)] = input.get(x, y);
        } else {
          out[(w - 1 - x) * newW + y] = input.get(x, y);
        }
      }
    }
    return new Raster(newW, newH, out);
  }

  private static int luminance(int argb) {
    return (int)
        Math.round(
            0.299 * Raster.red(argb) + 0.587 * Raster.green(argb) + 0.114 * Raster.blue(argb));
  }

  private static double[][] buildBoxKernel(int radius) {
    int size = radius * 2 + 1;
    double weight = 1.0 / (size * size);
    double[][] kernel = new double[size][size];
    for (int y = 0; y < size; y++) {
      for (int x = 0; x < size; x++) {
        kernel[y][x] = weight;
      }
    }
    return kernel;
  }

  private static int parseIntParam(String name, String raw, int min, int max) {
    try {
      int val = Integer.parseInt(raw.trim());
      if (val < min || val > max) {
        throw new FilterException(
            name + " parameter out of range [" + min + ".." + max + "]: " + val);
      }
      return val;
    } catch (NumberFormatException ex) {
      throw new FilterException("Invalid integer parameter for " + name + ": " + raw, ex);
    }
  }

  private static double parseDoubleParam(String name, String raw, double min, double max) {
    try {
      double val = Double.parseDouble(raw.trim());
      if (!Double.isFinite(val) || val < min || val > max) {
        throw new FilterException(
            name + " parameter out of range [" + min + ".." + max + "]: " + raw);
      }
      return val;
    } catch (NumberFormatException ex) {
      throw new FilterException("Invalid numeric parameter for " + name + ": " + raw, ex);
    }
  }
}
