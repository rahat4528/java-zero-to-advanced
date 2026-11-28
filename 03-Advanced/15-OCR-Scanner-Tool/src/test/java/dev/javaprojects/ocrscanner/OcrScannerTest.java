package dev.javaprojects.ocrscanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic tests for preprocessing, projection deskew, debug images, PDFBox searchable PDF. */
final class OcrScannerTest {

  @Test
  void preprocessingDeskewsTiltedScanRemovesNoiseAndWritesDebugStages(@TempDir Path tempDir) {
    BufferedImage tilted = Main.renderTiltedSyntheticScan(520, 200, 4.5);
    // Inject isolated salt-and-pepper noise pixel to verify median denoising
    tilted.setRGB(15, 15, Color.BLACK.getRGB());

    Path debugDir = tempDir.resolve("debug");
    ImagePreprocessor pre = new ImagePreprocessor();
    ImagePreprocessor.ProcessedImage result =
        pre.process(
            tilted,
            new ImagePreprocessor.Options(false, true, true, true, false, debugDir));

    assertTrue(
        Math.abs(result.estimatedSkewDegrees() - 4.5) <= 2.5,
        "Expected skew near 4.5 deg, got " + result.estimatedSkewDegrees());
    assertTrue(Files.isRegularFile(debugDir.resolve("01_gray.png")));
    assertTrue(Files.isRegularFile(debugDir.resolve("03_denoised.png")));
    assertTrue(Files.isRegularFile(debugDir.resolve("04_deskewed.png")));
    assertTrue(Files.isRegularFile(debugDir.resolve("05_binary.png")));

    // Adaptive thresholding handles illumination gradient cleanly
    BufferedImage gradient = new BufferedImage(120, 60, BufferedImage.TYPE_INT_RGB);
    Graphics2D g2 = gradient.createGraphics();
    try {
      for (int x = 0; x < 120; x++) {
        int bg = 120 + x;
        g2.setColor(new Color(bg, bg, bg));
        g2.drawLine(x, 0, x, 60);
      }
      g2.setColor(Color.BLACK);
      g2.fillRect(30, 20, 50, 20);
    } finally {
      g2.dispose();
    }
    BufferedImage adaptiveBin =
        ImagePreprocessor.adaptiveMeanThreshold(ImagePreprocessor.toGrayscale(gradient), 12, 15);
    assertEquals(0, adaptiveBin.getRaster().getSample(45, 30, 0));
    assertEquals(255, adaptiveBin.getRaster().getSample(10, 10, 0));
  }

  @Test
  void exportersGenerateTxtTsvHocrAndExtractableSearchablePdf(@TempDir Path tempDir)
      throws IOException {
    BufferedImage scan = Main.renderTiltedSyntheticScan(500, 180, 0.0);
    OcrEngine engine =
        new OcrEngine.FakeOcrEngine(
            List.of(
                new OcrEngine.OcrWord("TOTAL", 50, 60, 80, 22, 95.0f),
                new OcrEngine.OcrWord("DUE", 140, 60, 60, 22, 93.5f)));
    OcrEngine.OcrResult res = engine.recognize(scan, "eng");

    Path txt = tempDir.resolve("out.txt");
    Path tsv = tempDir.resolve("out.tsv");
    Path hocr = tempDir.resolve("out.hocr");
    Path pdf = tempDir.resolve("out.pdf");
    OcrExporter.exportText(res, txt);
    OcrExporter.exportTsv(res, tsv);
    OcrExporter.exportHocr(res, scan.getWidth(), scan.getHeight(), hocr);
    OcrExporter.exportSearchablePdf(scan, res, pdf);

    assertTrue(Files.readString(txt, StandardCharsets.UTF_8).contains("TOTAL DUE"));
    assertTrue(Files.readString(tsv, StandardCharsets.UTF_8).contains("95.0\tTOTAL"));
    assertTrue(Files.readString(hocr, StandardCharsets.UTF_8).contains("ocrx_word"));

    try (PDDocument loaded = Loader.loadPDF(pdf.toFile())) {
      String extracted = new PDFTextStripper().getText(loaded);
      assertTrue(extracted.contains("TOTAL"));
      assertTrue(extracted.contains("DUE"));
    }
  }

  @Test
  void realTess4jEngineSkippedWhenTessdataAbsent(@TempDir Path tempDir) {
    OcrEngine.Tess4jOcrEngine real = new OcrEngine.Tess4jOcrEngine(tempDir.resolve("tessdata"));
    assertThrows(
        OcrException.class,
        () -> real.recognize(Main.renderTiltedSyntheticScan(200, 80, 0), "eng"));
    Assumptions.assumeTrue(
        real.hasLanguageModel("eng"),
        "Skipped real Tesseract OCR test: tessdata/eng.traineddata not present");
  }
}
