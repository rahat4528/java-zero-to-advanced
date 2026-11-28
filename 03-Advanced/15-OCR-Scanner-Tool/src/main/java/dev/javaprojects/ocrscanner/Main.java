package dev.javaprojects.ocrscanner;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/** CLI entrypoint for preprocessing, OCR extraction, debug image dumping, and searchable PDF. */
public final class Main {
  private Main() {}

  /** Main CLI entrypoint mapping failures to non-zero exit status. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (OcrException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(ex.exitCode());
    }
  }

  static void run(String[] args) {
    if (args.length == 0) {
      printUsage();
      throw new OcrException(2, "Missing command. Use scan or --demo.");
    }
    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      case "scan" -> handleScan(args);
      default -> throw new OcrException(2, "Unknown option or command: " + args[0]);
    }
  }

  private static void handleScan(String[] args) {
    Path inImg = null;
    Path outPrefix = Path.of("ocr-out");
    Path debugDir = null;
    Path tessdata = Path.of("tessdata");
    String lang = "eng";
    boolean upscale = false;
    boolean adaptive = false;

    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--in" -> inImg = Path.of(requireArg(args, ++i, "--in"));
        case "--out" -> outPrefix = Path.of(requireArg(args, ++i, "--out"));
        case "--debug-dir" -> debugDir = Path.of(requireArg(args, ++i, "--debug-dir"));
        case "--tessdata" -> tessdata = Path.of(requireArg(args, ++i, "--tessdata"));
        case "--lang" -> lang = requireArg(args, ++i, "--lang");
        case "--upscale" -> upscale = true;
        case "--adaptive" -> adaptive = true;
        default -> throw new OcrException(2, "Unknown scan flag: " + args[i]);
      }
    }
    if (inImg == null || !Files.isRegularFile(inImg)) {
      throw new OcrException(2, "scan requires existing image after --in");
    }
    try {
      BufferedImage raw = ImageIO.read(inImg.toFile());
      if (raw == null) {
        throw new OcrException(1, "Unsupported image file: " + inImg);
      }
      ImagePreprocessor pre = new ImagePreprocessor();
      var proc =
          pre.process(
              raw, new ImagePreprocessor.Options(upscale, true, true, true, adaptive, debugDir));
      OcrEngine engine = new OcrEngine.Tess4jOcrEngine(tessdata);
      OcrEngine.OcrResult res = engine.recognize(proc.binaryImage(), lang);
      OcrExporter.exportText(res, Path.of(outPrefix + ".txt"));
      OcrExporter.exportTsv(res, Path.of(outPrefix + ".tsv"));
      OcrExporter.exportHocr(
          res, proc.binaryImage().getWidth(), proc.binaryImage().getHeight(), Path.of(outPrefix + ".hocr"));
      OcrExporter.exportSearchablePdf(proc.binaryImage(), res, Path.of(outPrefix + ".pdf"));
      System.out.println("Wrote " + outPrefix + ".{txt,tsv,hocr,pdf}");
    } catch (IOException ex) {
      throw new OcrException(1, "Scan failed: " + ex.getMessage(), ex);
    }
  }

  private static void runDemo() {
    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("ocr-demo-");
      BufferedImage tilted = renderTiltedSyntheticScan(640, 220, 4.0);
      Path debugDir = tmp.resolve("debug");
      ImagePreprocessor pre = new ImagePreprocessor();
      ImagePreprocessor.ProcessedImage proc =
          pre.process(
              tilted, new ImagePreprocessor.Options(false, true, true, true, false, debugDir));

      OcrEngine fake =
          new OcrEngine.FakeOcrEngine(
              List.of(
                  new OcrEngine.OcrWord("INVOICE", 60, 75, 110, 24, 96.5f),
                  new OcrEngine.OcrWord("#2026-041", 185, 75, 130, 24, 94.0f),
                  new OcrEngine.OcrWord("VERIFIED", 330, 75, 120, 24, 97.2f)));
      OcrEngine.OcrResult result = fake.recognize(proc.binaryImage(), "eng");

      Path pdf = tmp.resolve("searchable.pdf");
      Path hocr = tmp.resolve("out.hocr");
      OcrExporter.exportHocr(
          result, proc.binaryImage().getWidth(), proc.binaryImage().getHeight(), hocr);
      OcrExporter.exportSearchablePdf(proc.binaryImage(), result, pdf);

      System.out.printf(
          Locale.ROOT,
          "EstimatedSkewDeg=%.1f DebugStages=%d SearchablePdfBytes=%d HocrBytes=%d%n",
          proc.estimatedSkewDegrees(),
          Files.list(debugDir).count(),
          Files.size(pdf),
          Files.size(hocr));
    } catch (IOException ex) {
      throw new OcrException(1, "Demo failed", ex);
    } finally {
      deleteTree(tmp);
    }
  }

  static BufferedImage renderTiltedSyntheticScan(int w, int h, double tiltDegrees) {
    BufferedImage base = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g2 = base.createGraphics();
    try {
      g2.setColor(Color.WHITE);
      g2.fillRect(0, 0, w, h);
      g2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.rotate(Math.toRadians(tiltDegrees), w / 2.0, h / 2.0);
      g2.setColor(Color.BLACK);
      g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
      g2.drawString("INVOICE #2026-041 VERIFIED", 60, 95);
      g2.drawString("TOTAL DUE USD 149.50", 60, 145);
    } finally {
      g2.dispose();
    }
    return base;
  }

  private static String requireArg(String[] args, int idx, String flag) {
    if (idx >= args.length) {
      throw new OcrException(2, "Missing value after " + flag);
    }
    return args[idx];
  }

  private static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                  // Best-effort temp cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar ocr-scanner-tool-1.0.0.jar <command>
          --demo        Run deskew, debug-stage PNGs, FakeOcrEngine, hOCR, searchable PDF demo
          scan          --in <img.png> --out <prefix> [--tessdata <dir>] [--debug-dir <dir>]
          -h, --help    Show usage help
        """);
  }
}
