package dev.javaprojects.ocrscanner;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;

/** Exports OCR recognition output to plain UTF-8 text, TSV boxes, hOCR XHTML, and searchable PDF. */
public final class OcrExporter {
  private OcrExporter() {}

  /** Writes recognized UTF-8 plain text to {@code target}. */
  public static void exportText(OcrEngine.OcrResult result, Path target) {
    Objects.requireNonNull(result, "result");
    Objects.requireNonNull(target, "target");
    writeUtf8(target, result.fullText() + System.lineSeparator());
  }

  /** Writes Tesseract-compatible TSV word box table to {@code target}. */
  public static void exportTsv(OcrEngine.OcrResult result, Path target) {
    Objects.requireNonNull(result, "result");
    Objects.requireNonNull(target, "target");
    StringBuilder sb = new StringBuilder();
    sb.append("level\tpage_num\tleft\ttop\twidth\theight\tconf\ttext\n");
    for (OcrEngine.OcrWord w : result.words()) {
      sb.append(
          String.format(
              Locale.ROOT,
              "5\t1\t%d\t%d\t%d\t%d\t%.1f\t%s%n",
              w.left(),
              w.top(),
              w.width(),
              w.height(),
              w.confidence(),
              w.text().replace('\t', ' ')));
    }
    writeUtf8(target, sb.toString());
  }

  /** Writes hOCR XHTML embedding bounding box titles and word confidence metadata. */
  public static void exportHocr(OcrEngine.OcrResult result, int pageW, int pageH, Path target) {
    Objects.requireNonNull(result, "result");
    Objects.requireNonNull(target, "target");
    StringBuilder sb = new StringBuilder();
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    sb.append("<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\">\n");
    sb.append("<head><meta charset=\"UTF-8\"/><title>hOCR</title></head>\n<body>\n");
    sb.append(
        String.format(
            Locale.ROOT,
            "  <div class=\"ocr_page\" title=\"bbox 0 0 %d %d\">\n", pageW, pageH));
    for (OcrEngine.OcrWord w : result.words()) {
      int x2 = w.left() + w.width();
      int y2 = w.top() + w.height();
      sb.append(
          String.format(
              Locale.ROOT,
              "    <span class=\"ocrx_word\" title=\"bbox %d %d %d %d; x_wconf %d\">%s</span>%n",
              w.left(),
              w.top(),
              x2,
              y2,
              Math.round(w.confidence()),
              escapeXml(w.text())));
    }
    sb.append("  </div>\n</body>\n</html>\n");
    writeUtf8(target, sb.toString());
  }

  /**
   * Generates a searchable PDF embedding the scanned page raster plus an invisible text layer
   * aligned at each word's PDF coordinate box using {@link RenderingMode#NEITHER}.
   */
  public static void exportSearchablePdf(
      BufferedImage pageImage, OcrEngine.OcrResult result, Path target) {
    Objects.requireNonNull(pageImage, "pageImage");
    Objects.requireNonNull(result, "result");
    Objects.requireNonNull(target, "target");
    try {
      Path abs = target.toAbsolutePath();
      if (abs.getParent() != null) {
        Files.createDirectories(abs.getParent());
      }
      int imgW = pageImage.getWidth();
      int imgH = pageImage.getHeight();

      try (PDDocument doc = new PDDocument()) {
        PDPage page = new PDPage(new PDRectangle(imgW, imgH));
        doc.addPage(page);
        PDImageXObject pdImg = LosslessFactory.createFromImage(doc, pageImage);
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
          cs.drawImage(pdImg, 0, 0, imgW, imgH);
          cs.setRenderingMode(RenderingMode.NEITHER);
          for (OcrEngine.OcrWord w : result.words()) {
            float fontSize = Math.max(8f, Math.min(48f, w.height() * 0.85f));
            float pdfY = Math.max(4f, imgH - (w.top() + w.height()));
            cs.beginText();
            cs.setFont(font, fontSize);
            cs.newLineAtOffset(w.left(), pdfY);
            cs.showText(sanitizeWinAnsi(w.text()));
            cs.endText();
          }
        }
        doc.save(abs.toFile());
      }
    } catch (IOException ex) {
      throw new OcrException(1, "Failed generating searchable PDF: " + target, ex);
    }
  }

  private static String sanitizeWinAnsi(String s) {
    StringBuilder out = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      out.append((c >= 0x20 && c <= 0x7E) ? c : ' ');
    }
    return out.toString();
  }

  private static String escapeXml(String s) {
    return s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }

  private static void writeUtf8(Path target, String content) {
    try {
      Path abs = target.toAbsolutePath();
      if (abs.getParent() != null) {
        Files.createDirectories(abs.getParent());
      }
      Files.writeString(abs, content, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new OcrException(1, "Failed writing export file: " + target, ex);
    }
  }
}
