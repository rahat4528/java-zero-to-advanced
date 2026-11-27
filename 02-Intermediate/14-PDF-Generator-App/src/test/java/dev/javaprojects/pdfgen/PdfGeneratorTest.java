package dev.javaprojects.pdfgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfGeneratorTest {
  @Test
  void testsAstParsingRejectsEmptyInputAndWrapsLongWordsAndWideTablesWithFakeMeasurer() {
    assertThrows(PdfGenException.class, () -> MarkdownLiteParser.parse("   \n\t  "));

    String md =
        """
        # Document Title

        ## Overview

        Paragraph spanning cleanly across lines.

        - Bullet one
        - Bullet two

        1. First step
        2. Second step

        ---

        | Name | Role | Details |
        |---|---|---|
        | Alice | Backend | Distributed storage and verification tooling |

        ![Logo](assets/logo.png)

        \\pagebreak

        After break.
        """;
    List<MarkdownDocument.Block> ast = MarkdownLiteParser.parse(md);
    assertEquals(10, ast.size());
    assertTrue(ast.get(0) instanceof MarkdownDocument.Heading);
    assertTrue(ast.get(3) instanceof MarkdownDocument.ListBlock);
    assertTrue(ast.get(5) instanceof MarkdownDocument.HorizontalRule);
    assertTrue(ast.get(6) instanceof MarkdownDocument.TableBlock);
    assertTrue(ast.get(7) instanceof MarkdownDocument.ImageBlock);
    assertTrue(ast.get(8) instanceof MarkdownDocument.PageBreak);

    // Fixed-width measurer (10 pt per char)
    TextMeasurer fixed = (text, fontSize, bold) -> text.length() * 10.0f;

    // Very long unbroken word wraps cleanly without overflowing maxWidth=100 (10 chars per line)
    String unbroken = "A".repeat(25);
    List<String> wrappedLong = LayoutEngine.wrapText(unbroken, 100.0f, 11.0f, false, fixed);
    assertEquals(List.of("AAAAAAAAAA", "AAAAAAAAAA", "AAAAA"), wrappedLong);

    // Table wider than page shrinks column widths <= contentWidth
    PageConfig narrow = new PageConfig(PageConfig.PageSize.A4, 72.0f, "Wide Table Test");
    MarkdownDocument.TableBlock wideTable =
        new MarkdownDocument.TableBlock(
            List.of("ColA", "ColB", "ColC", "ColD"),
            List.of(
                List.of(
                    "LongCellValueOne",
                    "LongCellValueTwo",
                    "LongCellValueThree",
                    "LongCellValueFour")));
    LayoutEngine.LayoutPlan tablePlan =
        LayoutEngine.layout(List.of(wideTable), narrow, fixed, p -> null);
    LayoutEngine.DrawTableRow rowOp =
        tablePlan.pages().get(0).stream()
            .filter(op -> op instanceof LayoutEngine.DrawTableRow)
            .map(op -> (LayoutEngine.DrawTableRow) op)
            .findFirst()
            .orElseThrow();
    double widthSum = rowOp.colWidths().stream().mapToDouble(Float::doubleValue).sum();
    assertTrue(widthSum <= narrow.contentWidth() + 0.5f);
  }

  @Test
  void writesRealPdfVerifiedByPdfBoxHeaderPageCountFootersAndMissingImagePlaceholder(
      @TempDir Path dir) throws Exception {
    // Create one real PNG and reference one missing PNG
    Path validImg = dir.resolve("diagram.png");
    BufferedImage bi = new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
    ImageIO.write(bi, "png", validImg.toFile());

    StringBuilder sb = new StringBuilder("# Annual Engineering Report\n\n");
    for (int i = 1; i <= 55; i++) {
      sb.append("Paragraph ")
          .append(i)
          .append(": Consistent modular layout verification and multi-page break generation.\n\n");
    }
    sb.append("| Service | Throughput | Notes |\n|---|---|---|\n");
    sb.append("| Ingest | 4500/sec | Stable across peak traffic bursts |\n\n");
    sb.append("![Diagram](diagram.png)\n\n");
    sb.append("![Absent](does_not_exist.png)\n\n");
    sb.append("\\pagebreak\n\nFinal appendix page content.\n");

    Path pdfOut = dir.resolve("report.pdf");
    PageConfig config = new PageConfig(PageConfig.PageSize.LETTER, 54.0f, "");
    PdfWriter.PdfOutput result = PdfWriter.writeToFile(sb.toString(), pdfOut, config, null, dir);

    assertEquals(1, result.warnings().size());
    assertTrue(result.warnings().get(0).contains("does_not_exist.png"));
    assertTrue(result.pageCount() >= 3);

    byte[] raw = Files.readAllBytes(pdfOut);
    String magic = new String(raw, 0, 5, StandardCharsets.US_ASCII);
    assertEquals("%PDF-", magic);

    // Re-open generated PDF via Apache PDFBox Loader and verify page count + footer text
    try (PDDocument reopened = Loader.loadPDF(pdfOut.toFile())) {
      assertEquals(result.pageCount(), reopened.getNumberOfPages());
      String extracted = new PDFTextStripper().getText(reopened);
      assertTrue(extracted.contains("Page 1 of " + result.pageCount()));
      assertTrue(extracted.contains("Annual Engineering Report"));
      assertTrue(extracted.contains("[Missing image: does_not_exist.png]"));
      assertTrue(extracted.contains("Final appendix page content."));
    }
  }
}
