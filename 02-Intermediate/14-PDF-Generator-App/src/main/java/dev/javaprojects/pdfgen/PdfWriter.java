package dev.javaprojects.pdfgen;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.encoding.WinAnsiEncoding;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * Renders {@link MarkdownDocument.Block} AST elements into PDF documents via Apache PDFBox 3,
 * embedding headers/footers ({@code Page X of Y}), document metadata, optional TTF fonts, and
 * clean placeholders for missing images.
 */
public final class PdfWriter {
  /** Result summary containing final PDF bytes, page count, and non-fatal warnings. */
  public record PdfOutput(byte[] pdfBytes, int pageCount, List<String> warnings) {
    /** Copies byte array and warning list defensively. */
    public PdfOutput {
      pdfBytes = pdfBytes.clone();
      warnings = List.copyOf(warnings);
    }
  }

  private PdfWriter() {}

  /** Renders {@code markdown} to a PDF file at {@code outPath} and returns metadata/warnings. */
  public static PdfOutput writeToFile(
      String markdown, Path outPath, PageConfig config, Path ttfFontPath, Path baseDir) {
    Objects.requireNonNull(outPath, "outPath must not be null");
    PdfOutput result = renderToBytes(markdown, config, ttfFontPath, baseDir);
    try {
      Path abs = outPath.toAbsolutePath().normalize();
      Path parent = abs.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.write(abs, result.pdfBytes());
      return result;
    } catch (IOException ex) {
      throw new PdfGenException("Failed writing output PDF to " + outPath, ex);
    }
  }

  /** Parses and renders {@code markdown} into raw PDF bytes inside memory. */
  public static PdfOutput renderToBytes(
      String markdown, PageConfig config, Path ttfFontPath, Path baseDir) {
    Objects.requireNonNull(config, "config must not be null");
    List<MarkdownDocument.Block> blocks = MarkdownLiteParser.parse(markdown);
    String title =
        config.title().isBlank() ? inferTitle(blocks, "Generated Document") : config.title();
    PageConfig effectiveConfig = new PageConfig(config.pageSize(), config.marginPt(), title);

    try (PDDocument doc = new PDDocument();
        ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
      setMetadata(doc, title);

      boolean usingStandard14 = ttfFontPath == null;
      PDFont regularFont =
          usingStandard14
              ? new PDType1Font(Standard14Fonts.FontName.HELVETICA)
              : loadTtfFont(doc, ttfFontPath);
      PDFont boldFont =
          usingStandard14
              ? new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD)
              : regularFont;

      List<String> extraWarnings = new ArrayList<>();
      TextMeasurer measurer =
          (text, fontSize, bold) -> {
            PDFont f = bold ? boldFont : regularFont;
            String clean = usingStandard14 ? sanitizeWinAnsi(text) : text;
            try {
              return f.getStringWidth(clean) / 1000.0f * fontSize;
            } catch (IOException | IllegalArgumentException ex) {
              return text.length() * fontSize * 0.55f;
            }
          };

      LayoutEngine.ImageProber prober = rawPath -> probeImage(rawPath, baseDir);
      LayoutEngine.LayoutPlan plan = LayoutEngine.layout(blocks, effectiveConfig, measurer, prober);
      extraWarnings.addAll(plan.warnings());

      int totalPages = plan.pages().size();
      for (int p = 0; p < totalPages; p++) {
        PDPage page = new PDPage(effectiveConfig.pageSize().rectangle());
        doc.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
          drawHeaderFooter(
              cs,
              effectiveConfig,
              title,
              p + 1,
              totalPages,
              regularFont,
              boldFont,
              usingStandard14);
          for (LayoutEngine.DrawOp op : plan.pages().get(p)) {
            drawOperation(doc, cs, op, regularFont, boldFont, usingStandard14, baseDir);
          }
        }
      }

      doc.save(baos);
      return new PdfOutput(baos.toByteArray(), totalPages, extraWarnings);
    } catch (IOException ex) {
      throw new PdfGenException("PDF generation error: " + ex.getMessage(), ex);
    }
  }

  private static void drawOperation(
      PDDocument doc,
      PDPageContentStream cs,
      LayoutEngine.DrawOp op,
      PDFont regularFont,
      PDFont boldFont,
      boolean winAnsiOnly,
      Path baseDir)
      throws IOException {
    switch (op) {
      case LayoutEngine.DrawText txt -> {
        PDFont f = txt.bold() ? boldFont : regularFont;
        writeText(cs, f, txt.fontSize(), txt.x(), txt.baselineY(), txt.text(), winAnsiOnly);
      }
      case LayoutEngine.DrawLine line -> {
        cs.setLineWidth(0.75f);
        cs.moveTo(line.startX(), line.y());
        cs.lineTo(line.endX(), line.y());
        cs.stroke();
      }
      case LayoutEngine.DrawTableRow row -> {
        float colX = row.x();
        cs.setLineWidth(0.6f);
        PDFont f = row.header() ? boldFont : regularFont;
        for (int c = 0; c < row.colWidths().size(); c++) {
          float w = row.colWidths().get(c);
          float bottom = row.topY() - row.rowHeight();
          cs.addRect(colX, bottom, w, row.rowHeight());
          cs.stroke();
          List<String> lines = row.cellLines().get(c);
          float textY = row.topY() - 13.0f;
          for (String cellLine : lines) {
            writeText(cs, f, row.fontSize(), colX + 5.0f, textY, cellLine, winAnsiOnly);
            textY -= 13.0f;
          }
          colX += w;
        }
      }
      case LayoutEngine.DrawImageBox imgBox -> {
        Path resolved = resolveAsset(imgBox.path(), baseDir);
        if (resolved != null && Files.isRegularFile(resolved)) {
          try {
            PDImageXObject pdImg = PDImageXObject.createFromFileByContent(resolved.toFile(), doc);
            cs.drawImage(pdImg, imgBox.x(), imgBox.bottomY(), imgBox.width(), imgBox.height());
            return;
          } catch (IOException ignored) {
            // Fall through cleanly to placeholder frame
          }
        }
        cs.setLineWidth(0.8f);
        cs.addRect(imgBox.x(), imgBox.bottomY(), imgBox.width(), imgBox.height());
        cs.stroke();
        String label = "[Missing image: " + imgBox.path() + "]";
        writeText(
            cs,
            regularFont,
            9.5f,
            imgBox.x() + 8.0f,
            imgBox.bottomY() + imgBox.height() / 2.0f - 3.0f,
            label,
            winAnsiOnly);
      }
      default -> {}
    }
  }

  private static void drawHeaderFooter(
      PDPageContentStream cs,
      PageConfig config,
      String title,
      int pageNum,
      int totalPages,
      PDFont regularFont,
      PDFont boldFont,
      boolean winAnsiOnly)
      throws IOException {
    float margin = config.marginPt();
    float pageH = config.pageSize().rectangle().getHeight();
    final float rightEdge = config.pageSize().rectangle().getWidth() - margin;

    float headerY = pageH - margin + 6.0f;
    writeText(cs, boldFont, 9.0f, margin, headerY, title, winAnsiOnly);
    cs.setLineWidth(0.5f);
    cs.moveTo(margin, headerY - 5.0f);
    cs.lineTo(rightEdge, headerY - 5.0f);
    cs.stroke();

    final String footer = "Page " + pageNum + " of " + totalPages;
    float footerY = margin - 14.0f;
    cs.moveTo(margin, footerY + 10.0f);
    cs.lineTo(rightEdge, footerY + 10.0f);
    cs.stroke();
    writeText(cs, regularFont, 9.0f, margin, footerY, footer, winAnsiOnly);
  }

  private static void writeText(
      PDPageContentStream cs,
      PDFont font,
      float fontSize,
      float x,
      float y,
      String text,
      boolean winAnsiOnly)
      throws IOException {
    String clean = winAnsiOnly ? sanitizeWinAnsi(text) : (text == null ? "" : text);
    cs.beginText();
    cs.setFont(font, fontSize);
    cs.newLineAtOffset(x, y);
    cs.showText(clean);
    cs.endText();
  }

  private static PDFont loadTtfFont(PDDocument doc, Path ttfPath) {
    if (!Files.isRegularFile(ttfPath)) {
      throw new PdfGenException("Custom TTF font file does not exist: " + ttfPath);
    }
    try {
      return PDType0Font.load(doc, ttfPath.toFile());
    } catch (IOException ex) {
      throw new PdfGenException("Failed loading TTF font: " + ttfPath, ex);
    }
  }

  private static LayoutEngine.ImageSize probeImage(String rawPath, Path baseDir) {
    Path resolved = resolveAsset(rawPath, baseDir);
    if (resolved == null || !Files.isRegularFile(resolved)) {
      return null;
    }
    try {
      BufferedImage img = ImageIO.read(resolved.toFile());
      if (img == null) {
        return null;
      }
      return new LayoutEngine.ImageSize(img.getWidth(), img.getHeight());
    } catch (IOException ex) {
      return null;
    }
  }

  private static Path resolveAsset(String rawPath, Path baseDir) {
    if (rawPath == null || rawPath.isBlank()) {
      return null;
    }
    Path p = Path.of(rawPath);
    if (p.isAbsolute() || baseDir == null) {
      return p;
    }
    return baseDir.resolve(p).normalize();
  }

  private static String inferTitle(List<MarkdownDocument.Block> blocks, String fallback) {
    for (MarkdownDocument.Block b : blocks) {
      if (b instanceof MarkdownDocument.Heading h && h.level() == 1) {
        return h.text();
      }
    }
    return fallback;
  }

  private static void setMetadata(PDDocument doc, String title) {
    PDDocumentInformation info = doc.getDocumentInformation();
    info.setTitle(title);
    info.setCreator("14-PDF-Generator-App");
    info.setProducer("Apache PDFBox 3.0.8");
    info.setCreationDate(new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT));
  }

  /** Normalizes characters safely when using built-in Standard 14 WinAnsi Helvetica. */
  public static String sanitizeWinAnsi(String input) {
    if (input == null || input.isEmpty()) {
      return "";
    }
    String mapped =
        input
            .replace('—', '-')
            .replace('–', '-')
            .replace('‘', '\'')
            .replace('’', '\'')
            .replace('“', '"')
            .replace('”', '"')
            .replace('•', '*')
            .replace('\t', ' ');
    StringBuilder sb = new StringBuilder(mapped.length());
    for (int i = 0; i < mapped.length(); i++) {
      char c = mapped.charAt(i);
      sb.append(WinAnsiEncoding.INSTANCE.contains(c) ? c : '?');
    }
    return sb.toString();
  }
}
