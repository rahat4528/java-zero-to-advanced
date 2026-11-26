package dev.javaprojects.imagefilter;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Objects;

/** Immutable-dimension ARGB pixel buffer backed by {@code int[]} with defensive copy helpers. */
public final class Raster {
  private final int width;
  private final int height;
  private final int[] pixels;

  /** Constructs a raster backed by a defensive copy of {@code argbPixels}. */
  public Raster(int width, int height, int[] argbPixels) {
    if (width <= 0 || height <= 0) {
      throw new FilterException("Image dimensions must be positive: " + width + "x" + height);
    }
    Objects.requireNonNull(argbPixels, "argbPixels must not be null");
    int expected = Math.multiplyExact(width, height);
    if (argbPixels.length != expected) {
      throw new FilterException(
          "Expected " + expected + " pixels, received " + argbPixels.length);
    }
    this.width = width;
    this.height = height;
    this.pixels = argbPixels.clone();
  }

  /** Converts a Swing/AWT {@link BufferedImage} into an ARGB {@link Raster}. */
  public static Raster fromBufferedImage(BufferedImage image) {
    Objects.requireNonNull(image, "image must not be null");
    int w = image.getWidth();
    int h = image.getHeight();
    int[] buf = new int[Math.multiplyExact(w, h)];
    image.getRGB(0, 0, w, h, buf, 0, w);
    return new Raster(w, h, buf);
  }

  /** Converts this raster into an ARGB {@link BufferedImage}. */
  public BufferedImage toArgbBufferedImage() {
    BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    img.setRGB(0, 0, width, height, pixels, 0, width);
    return img;
  }

  /** Converts this raster into an opaque 24-bit RGB {@link BufferedImage} suitable for JPEG. */
  public BufferedImage toRgbBufferedImage() {
    BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    img.setRGB(0, 0, width, height, pixels, 0, width);
    return img;
  }

  /** Returns image width in pixels. */
  public int width() {
    return width;
  }

  /** Returns image height in pixels. */
  public int height() {
    return height;
  }

  /** Returns a defensive copy of the packed ARGB pixel buffer. */
  public int[] copyPixels() {
    return pixels.clone();
  }

  /** Reads clamped ARGB pixel at coordinate {@code (x, y)}. */
  public int getClamped(int x, int y) {
    int cx = Math.clamp(x, 0, width - 1);
    int cy = Math.clamp(y, 0, height - 1);
    return pixels[cy * width + cx];
  }

  /** Reads direct ARGB pixel at valid coordinates {@code (x, y)}. */
  public int get(int x, int y) {
    return pixels[y * width + x];
  }

  /** Clamps integer color channel strictly into {@code 0..255}. */
  public static int clampByte(int value) {
    return Math.clamp(value, 0, 255);
  }

  /** Extracts alpha channel {@code 0..255}. */
  public static int alpha(int argb) {
    return (argb >>> 24) & 0xFF;
  }

  /** Extracts red channel {@code 0..255}. */
  public static int red(int argb) {
    return (argb >>> 16) & 0xFF;
  }

  /** Extracts green channel {@code 0..255}. */
  public static int green(int argb) {
    return (argb >>> 8) & 0xFF;
  }

  /** Extracts blue channel {@code 0..255}. */
  public static int blue(int argb) {
    return argb & 0xFF;
  }

  /** Packs clamped ARGB channels back into 32-bit int. */
  public static int pack(int a, int r, int g, int b) {
    return ((clampByte(a) & 0xFF) << 24)
        | ((clampByte(r) & 0xFF) << 16)
        | ((clampByte(g) & 0xFF) << 8)
        | (clampByte(b) & 0xFF);
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof Raster other)) {
      return false;
    }
    return width == other.width && height == other.height && Arrays.equals(pixels, other.pixels);
  }

  @Override
  public int hashCode() {
    int res = Integer.hashCode(width);
    res = 31 * res + Integer.hashCode(height);
    res = 31 * res + Arrays.hashCode(pixels);
    return res;
  }
}
