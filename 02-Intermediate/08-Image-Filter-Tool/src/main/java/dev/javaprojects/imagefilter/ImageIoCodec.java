package dev.javaprojects.imagefilter;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import javax.imageio.ImageIO;

/** Validates and performs ImageIO PNG/JPG/BMP read and write conversions safely. */
public final class ImageIoCodec {
  private static final Set<String> SUPPORTED = Set.of("png", "jpg", "jpeg", "bmp");

  private ImageIoCodec() {}

  /** Loads an image file into an ARGB {@link Raster}, failing cleanly on empty/corrupt inputs. */
  public static Raster read(Path path) {
    Objects.requireNonNull(path, "path must not be null");
    if (!Files.isRegularFile(path)) {
      throw new FilterException("Input image file does not exist: " + path);
    }
    String ext = extensionOf(path);
    if (!SUPPORTED.contains(ext)) {
      throw new FilterException("Unsupported input format (expected PNG/JPG/BMP): " + ext);
    }
    try {
      byte[] bytes = Files.readAllBytes(path);
      if (bytes.length == 0) {
        throw new FilterException("Input image file is zero bytes: " + path);
      }
      BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
      if (img == null) {
        throw new FilterException("Corrupt or unreadable image data: " + path);
      }
      return Raster.fromBufferedImage(img);
    } catch (IOException ex) {
      throw new FilterException("Failed reading image " + path, ex);
    }
  }

  /**
   * Writes {@code raster} to {@code path}, stripping alpha via RGB conversion for JPG and BMP
   * targets so opaque exports succeed cleanly.
   */
  public static void write(Raster raster, Path path) {
    Objects.requireNonNull(raster, "raster must not be null");
    Objects.requireNonNull(path, "path must not be null");
    String ext = extensionOf(path);
    if (!SUPPORTED.contains(ext)) {
      throw new FilterException("Unsupported output format (expected PNG/JPG/BMP): " + ext);
    }
    String format = "jpeg".equals(ext) ? "jpg" : ext;
    BufferedImage outImage =
        "png".equals(format) ? raster.toArgbBufferedImage() : raster.toRgbBufferedImage();
    try {
      Path parent = path.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      boolean wrote = ImageIO.write(outImage, format, path.toFile());
      if (!wrote) {
        throw new FilterException("No ImageIO writer found for format: " + format);
      }
    } catch (IOException ex) {
      throw new FilterException("Failed writing output image " + path, ex);
    }
  }

  private static String extensionOf(Path path) {
    String name = path.getFileName().toString();
    int dot = name.lastIndexOf('.');
    if (dot < 0 || dot == name.length() - 1) {
      return "";
    }
    return name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }
}
