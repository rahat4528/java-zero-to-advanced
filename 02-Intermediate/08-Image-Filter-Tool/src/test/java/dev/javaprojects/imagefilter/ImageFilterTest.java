package dev.javaprojects.imagefilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ImageFilterTest {
  @Test
  void verifiesSyntheticOutputsIdentityInvertTwiceGrayscaleRgbAndClamping() {
    // Grayscale on pure Red, Green, Blue (Rec.601 weights: 0.299, 0.587, 0.114)
    Raster rgb =
        new Raster(
            3,
            1,
            new int[] {
              Raster.pack(255, 255, 0, 0),
              Raster.pack(255, 0, 255, 0),
              Raster.pack(255, 0, 0, 255)
            });
    Raster gray = Filters.grayscale(rgb, false);
    assertEquals(76, Raster.red(gray.get(0, 0)));
    assertEquals(150, Raster.red(gray.get(1, 0)));
    assertEquals(29, Raster.red(gray.get(2, 0)));

    // Invert twice yields exact original raster
    Raster invertedTwice = Filters.invert(Filters.invert(rgb, false), false);
    assertEquals(rgb, invertedTwice);

    // Clamping at 0 and 255
    Raster bright = Filters.brightness(rgb, 200, false);
    assertEquals(255, Raster.red(bright.get(0, 0)));
    assertEquals(200, Raster.green(bright.get(0, 0)));
    Raster dark = Filters.brightness(rgb, -200, false);
    assertEquals(55, Raster.red(dark.get(0, 0)));
    assertEquals(0, Raster.green(dark.get(0, 0)));

    // 3x3 identity kernel leaves arbitrary pixels exact
    int[] pattern3x3 = {
      Raster.pack(255, 10, 20, 30),
      Raster.pack(255, 40, 50, 60),
      Raster.pack(255, 70, 80, 90),
      Raster.pack(255, 11, 21, 31),
      Raster.pack(255, 41, 51, 61),
      Raster.pack(255, 71, 81, 91),
      Raster.pack(255, 12, 22, 32),
      Raster.pack(255, 42, 52, 62),
      Raster.pack(255, 72, 82, 92)
    };
    Raster grid3 = new Raster(3, 3, pattern3x3);
    double[][] identityKernel = {{0, 0, 0}, {0, 1, 0}, {0, 0, 0}};
    assertEquals(grid3, Convolution.convolve2D(grid3, identityKernel, false));

    // Uniform 5x5 grid under box blur / gaussian blur remains constant; sharpen preserves constant
    int uniformColor = Raster.pack(255, 120, 140, 160);
    int[] uniform5x5 = new int[25];
    java.util.Arrays.fill(uniform5x5, uniformColor);
    Raster u5 = new Raster(5, 5, uniform5x5);
    assertEquals(u5, Filters.resolve("boxblur", "1").apply(u5, false));
    assertEquals(u5, Filters.resolve("blur", "2").apply(u5, false));
    assertEquals(u5, Filters.resolve("sharpen", null).apply(u5, false));

    // Known 3x3 sharpen center with dark cross and bright center: 5*100 - 4*10 = 460 -> clamped 255
    int[] cross3 = new int[9];
    java.util.Arrays.fill(cross3, Raster.pack(255, 10, 10, 10));
    cross3[4] = Raster.pack(255, 100, 100, 100);
    Raster sharpened = Filters.resolve("sharpen", null).apply(new Raster(3, 3, cross3), false);
    assertEquals(255, Raster.red(sharpened.get(1, 1)));

    // Rotate 90 clockwise checks geometry + corner placement on 3x2 raster
    Raster rect =
        new Raster(
            3,
            2,
            new int[] {
              Raster.pack(255, 1, 0, 0),
              Raster.pack(255, 2, 0, 0),
              Raster.pack(255, 3, 0, 0),
              Raster.pack(255, 4, 0, 0),
              Raster.pack(255, 5, 0, 0),
              Raster.pack(255, 6, 0, 0)
            });
    Raster rot90 = Filters.rotate(rect, 90);
    assertEquals(2, rot90.width());
    assertEquals(3, rot90.height());
    assertEquals(4, Raster.red(rot90.get(0, 0)));
    assertEquals(1, Raster.red(rot90.get(1, 0)));
    assertEquals(3, Raster.red(rot90.get(1, 2)));
  }

  @Test
  void parallelOutputMatchesSequentialAndRejectsUnknownFiltersAndBadFiles(@TempDir Path dir)
      throws Exception {
    Random rnd = new Random(2026L);
    int w = 48;
    int h = 36;
    int[] px = new int[w * h];
    for (int i = 0; i < px.length; i++) {
      px[i] = Raster.pack(255, rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256));
    }
    Raster source = new Raster(w, h, px);

    String pipeline = "grayscale,sepia,contrast:1.15,blur:2,sharpen,sobel,threshold:100,flip:h";
    PipelineParser.PipelineResult seq = PipelineParser.execute(source, pipeline, false);
    PipelineParser.PipelineResult par = PipelineParser.execute(source, pipeline, true);
    assertEquals(seq.output(), par.output());

    // Unknown filter name and bad pipeline parameters throw FilterException
    assertThrows(FilterException.class, () -> PipelineParser.parse("grayscale,nosuchfilter"));
    assertThrows(FilterException.class, () -> PipelineParser.parse("blur:abc"));
    assertThrows(FilterException.class, () -> PipelineParser.parse("rotate:45"));

    // PNG and JPG (ARGB->RGB conversion) write/read round trips
    Path outPng = dir.resolve("out.png");
    Path outJpg = dir.resolve("out.jpg");
    Path outBmp = dir.resolve("out.bmp");
    ImageIoCodec.write(seq.output(), outPng);
    ImageIoCodec.write(source, outJpg);
    ImageIoCodec.write(source, outBmp);
    assertEquals(seq.output(), ImageIoCodec.read(outPng));
    assertEquals(w, ImageIoCodec.read(outJpg).width());
    assertEquals(source, ImageIoCodec.read(outBmp));

    // Error handling: unsupported format, zero-byte file, and corrupt image bytes
    Path webp = dir.resolve("bad.webp");
    Files.writeString(webp, "dummy", StandardCharsets.UTF_8);
    assertThrows(FilterException.class, () -> ImageIoCodec.read(webp));

    Path zeroByte = dir.resolve("empty.png");
    Files.createFile(zeroByte);
    assertThrows(FilterException.class, () -> ImageIoCodec.read(zeroByte));

    Path corrupt = dir.resolve("corrupt.png");
    Files.writeString(corrupt, "not a png header", StandardCharsets.UTF_8);
    assertThrows(FilterException.class, () -> ImageIoCodec.read(corrupt));
  }

  @Test
  void previewUiSmokeTestOpensAndDisposesCleanly() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");
    Raster sample = new Raster(4, 4, new int[16]);
    Raster filtered = Filters.invert(sample, false);
    SwingUtilities.invokeAndWait(
        () -> {
          PreviewFrame frame = new PreviewFrame(sample, filtered, "invert", 2L);
          assertTrue(frame.getTitle().contains("invert"));
          frame.dispose();
        });
  }
}
