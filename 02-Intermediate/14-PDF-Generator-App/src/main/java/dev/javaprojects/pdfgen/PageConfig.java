package dev.javaprojects.pdfgen;

import java.util.Locale;
import java.util.Objects;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

/** Immutable page geometry and document title settings supporting {@code A4} and {@code Letter}. */
public record PageConfig(PageSize pageSize, float marginPt, String title) {
  /** Standard paper dimensions in points (`72 pt = 1 inch`). */
  public enum PageSize {
    A4(PDRectangle.A4),
    LETTER(PDRectangle.LETTER);

    private final PDRectangle rectangle;

    PageSize(PDRectangle rectangle) {
      this.rectangle = rectangle;
    }

    /** Parses {@code A4} or {@code Letter} case-insensitively. */
    public static PageSize parse(String raw) {
      if (raw == null || raw.isBlank()) {
        throw new PdfGenException("Page size must not be blank");
      }
      return switch (raw.trim().toUpperCase(Locale.ROOT)) {
        case "A4" -> A4;
        case "LETTER" -> LETTER;
        default -> throw new PdfGenException("Unknown page size (expected A4 or Letter): " + raw);
      };
    }

    /** Returns matching PDFBox media box dimensions. */
    public PDRectangle rectangle() {
      return rectangle;
    }
  }

  /** Validates margins leave adequate printable space on the chosen paper size. */
  public PageConfig {
    Objects.requireNonNull(pageSize, "pageSize must not be null");
    if (!Float.isFinite(marginPt) || marginPt < 18.0f) {
      throw new PdfGenException("Margin must be at least 18 pt: " + marginPt);
    }
    PDRectangle rect = pageSize.rectangle();
    if (rect.getWidth() - 2.0f * marginPt < 100.0f
        || rect.getHeight() - 2.0f * marginPt < 140.0f) {
      throw new PdfGenException("Margins too large for paper size " + pageSize + ": " + marginPt);
    }
    title = title == null ? "" : title.trim();
  }

  /** Returns horizontal printable width in points. */
  public float contentWidth() {
    return pageSize.rectangle().getWidth() - 2.0f * marginPt;
  }

  /** Returns highest baseline Y coordinate inside the body area (below header). */
  public float bodyTopY() {
    return pageSize.rectangle().getHeight() - marginPt - 26.0f;
  }

  /** Returns lowest allowable baseline Y coordinate inside the body area (above footer). */
  public float bodyBottomY() {
    return marginPt + 24.0f;
  }
}
