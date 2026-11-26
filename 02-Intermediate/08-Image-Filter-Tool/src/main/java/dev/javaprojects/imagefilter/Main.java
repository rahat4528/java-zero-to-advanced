package dev.javaprojects.imagefilter;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.Locale;
import javax.swing.SwingUtilities;

/** CLI entry point for {@code 08-Image-Filter-Tool}. */
public final class Main {
  private Main() {}

  /** Executes filter pipeline CLI arguments or synthetic {@code --demo}. */
  public static void main(String[] args) {
    if (args.length == 0) {
      printUsage();
      return;
    }

    Path inputPath = null;
    Path outputPath = null;
    String applySpec = null;
    boolean parallel = false;
    boolean preview = false;
    boolean demo = false;

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--apply" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing pipeline expression after --apply");
            System.exit(1);
            return;
          }
          applySpec = args[++i];
        }
        case "-o", "--out" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing output path after -o");
            System.exit(1);
            return;
          }
          outputPath = Path.of(args[++i]);
        }
        case "--parallel" -> parallel = true;
        case "--preview" -> preview = true;
        case "--demo" -> demo = true;
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        default -> {
          if (args[i].startsWith("-")) {
            System.err.println("Unknown flag: " + args[i]);
            System.exit(1);
            return;
          }
          if (inputPath != null) {
            System.err.println("Unexpected extra argument: " + args[i]);
            System.exit(1);
            return;
          }
          inputPath = Path.of(args[i]);
        }
      }
    }

    if (demo) {
      runDemo(parallel);
      return;
    }

    if (inputPath == null || applySpec == null || (outputPath == null && !preview)) {
      System.err.println("Input file, --apply pipeline, and -o <out> (or --preview) are required.");
      printUsage();
      System.exit(1);
      return;
    }

    try {
      Raster input = ImageIoCodec.read(inputPath);
      PipelineParser.PipelineResult res = PipelineParser.execute(input, applySpec, parallel);
      if (outputPath != null) {
        ImageIoCodec.write(res.output(), outputPath);
      }
      System.out.printf(
          Locale.ROOT,
          "Applied [%s] (%s) %dx%d -> %dx%d in %d ms%n",
          String.join(", ", res.stageSpecs()),
          parallel ? "parallel" : "sequential",
          input.width(),
          input.height(),
          res.output().width(),
          res.output().height(),
          res.elapsedMillis());

      if (preview && !GraphicsEnvironment.isHeadless()) {
        final String label = applySpec;
        SwingUtilities.invokeLater(
            () ->
                new PreviewFrame(input, res.output(), label, res.elapsedMillis()).setVisible(true));
      }
    } catch (FilterException ex) {
      System.err.println("Filter error: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static void runDemo(boolean parallel) {
    int w = 64;
    int h = 64;
    int[] px = new int[w * h];
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        int r = (x * 4) % 256;
        int g = (y * 4) % 256;
        int b = ((x ^ y) % 16) * 16;
        px[y * w + x] = Raster.pack(255, r, g, b);
      }
    }
    Raster synthetic = new Raster(w, h, px);
    PipelineParser.PipelineResult seq =
        PipelineParser.execute(synthetic, "grayscale,blur:2,sharpen", parallel);
    System.out.printf(
        Locale.ROOT,
        "Demo [%s] (%s): %dx%d -> %dx%d completed in %d ms (sample pixel[0,0]=0x%08X)%n",
        String.join(",", seq.stageSpecs()),
        parallel ? "parallel" : "sequential",
        synthetic.width(),
        synthetic.height(),
        seq.output().width(),
        seq.output().height(),
        seq.elapsedMillis(),
        seq.output().get(0, 0));
  }

  private static void printUsage() {
    String msg =
        """
        Usage:
          imgfilter <in.png|jpg|bmp> -o <out.png|jpg|bmp> --apply "grayscale,blur:2,sharpen"
                    [--parallel] [--preview]
          imgfilter --demo [--parallel]
        """;
    System.out.println(msg);
  }
}
