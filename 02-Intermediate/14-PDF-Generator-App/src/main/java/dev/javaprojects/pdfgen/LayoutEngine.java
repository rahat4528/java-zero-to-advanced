package dev.javaprojects.pdfgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure pagination, word-wrapping, and table-sizing engine transforming AST blocks into positioned
 * page draw operations using an injectable {@link TextMeasurer}.
 */
public final class LayoutEngine {
  /** Sealed positioned draw operations consumed by {@link PdfWriter}. */
  public sealed interface DrawOp
      permits DrawText, DrawLine, DrawTableRow, DrawImageBox {}

  /** Single wrapped text line placed at `(x, baselineY)`. */
  public record DrawText(float x, float baselineY, String text, float fontSize, boolean bold)
      implements DrawOp {}

  /** Horizontal divider line spanning {@code [startX, endX]} at {@code y}. */
  public record DrawLine(float startX, float endX, float y) implements DrawOp {}

  /** Single table row (header or body) with computed wrapped cells and column widths. */
  public record DrawTableRow(
      float x,
      float topY,
      float rowHeight,
      List<Float> colWidths,
      List<List<String>> cellLines,
      float fontSize,
      boolean header)
      implements DrawOp {
    /** Copies lists defensively. */
    public DrawTableRow {
      colWidths = List.copyOf(colWidths);
      cellLines = cellLines.stream().map(List::copyOf).toList();
    }
  }

  /** Image frame (loaded image or placeholder box when image asset is missing). */
  public record DrawImageBox(
      float x, float bottomY, float width, float height, String path, String altText)
      implements DrawOp {}

  /** Probed natural pixel dimensions for image sizing; empty when file missing/unreadable. */
  public record ImageSize(int widthPx, int heightPx) {}

  /** Functional callback inspecting image bounds cleanly during layout without rendering PDF. */
  @FunctionalInterface
  public interface ImageProber {
    /** Returns pixel dimensions or {@code null} if missing/unreadable. */
    ImageSize probe(String path);
  }

  /** Paginated layout plan plus non-fatal warnings such as missing images. */
  public record LayoutPlan(List<List<DrawOp>> pages, List<String> warnings) {
    /** Copies page lists and warnings defensively. */
    public LayoutPlan {
      pages = pages.stream().map(List::copyOf).toList();
      warnings = List.copyOf(warnings);
    }
  }

  private LayoutEngine() {}

  /**
   * Breaks {@code text} into lines fitting strictly within {@code maxWidth} points, splitting very
   * long unbroken words cleanly across lines without horizontal clipping.
   */
  public static List<String> wrapText(
      String text, float maxWidth, float fontSize, boolean bold, TextMeasurer measurer) {
    Objects.requireNonNull(measurer, "measurer must not be null");
    if (text == null || text.isBlank()) {
      return List.of("");
    }
    String clean = text.trim().replaceAll("\\s+", " ");
    String[] words = clean.split(" ");
    List<String> lines = new ArrayList<>();
    StringBuilder current = new StringBuilder();

    for (String word : words) {
      if (current.isEmpty()) {
        appendWordHandlingOversize(word, maxWidth, fontSize, bold, measurer, lines, current);
      } else {
        String candidate = current + " " + word;
        if (measurer.measureWidth(candidate, fontSize, bold) <= maxWidth) {
          current.append(' ').append(word);
        } else {
          lines.add(current.toString());
          current.setLength(0);
          appendWordHandlingOversize(word, maxWidth, fontSize, bold, measurer, lines, current);
        }
      }
    }
    if (!current.isEmpty()) {
      lines.add(current.toString());
    }
    return lines.isEmpty() ? List.of("") : List.copyOf(lines);
  }

  /** Lays out AST {@code blocks} across pages honoring margins and explicit page breaks. */
  public static LayoutPlan layout(
      List<MarkdownDocument.Block> blocks,
      PageConfig config,
      TextMeasurer measurer,
      ImageProber imageProber) {
    Objects.requireNonNull(blocks, "blocks must not be null");
    Objects.requireNonNull(config, "config must not be null");
    Objects.requireNonNull(measurer, "measurer must not be null");

    List<List<DrawOp>> pages = new ArrayList<>();
    List<DrawOp> currentPage = new ArrayList<>();
    pages.add(currentPage);
    List<String> warnings = new ArrayList<>();

    final float margin = config.marginPt();
    final float contentWidth = config.contentWidth();
    final float bottomY = config.bodyBottomY();
    float cursorY = config.bodyTopY();

    for (MarkdownDocument.Block block : blocks) {
      switch (block) {
        case MarkdownDocument.PageBreak unused -> {
          currentPage = new ArrayList<>();
          pages.add(currentPage);
          cursorY = config.bodyTopY();
        }
        case MarkdownDocument.Heading heading -> {
          float size = headingSize(heading.level());
          float leading = size * 1.35f;
          List<String> lines = wrapText(heading.text(), contentWidth, size, true, measurer);
          cursorY -= leading * 0.25f;
          for (String line : lines) {
            if (cursorY - leading < bottomY) {
              currentPage = new ArrayList<>();
              pages.add(currentPage);
              cursorY = config.bodyTopY();
            }
            currentPage.add(new DrawText(margin, cursorY, line, size, true));
            cursorY -= leading;
          }
          cursorY -= 4.0f;
        }
        case MarkdownDocument.Paragraph para -> {
          float size = 11.0f;
          float leading = 15.0f;
          List<String> lines = wrapText(para.text(), contentWidth, size, false, measurer);
          for (String line : lines) {
            if (cursorY - leading < bottomY) {
              currentPage = new ArrayList<>();
              pages.add(currentPage);
              cursorY = config.bodyTopY();
            }
            currentPage.add(new DrawText(margin, cursorY, line, size, false));
            cursorY -= leading;
          }
          cursorY -= 6.0f;
        }
        case MarkdownDocument.ListBlock list -> {
          float size = 11.0f;
          float leading = 15.0f;
          float indent = 16.0f;
          for (int i = 0; i < list.items().size(); i++) {
            String prefix = list.ordered() ? ((i + 1) + ". ") : "- ";
            String fullItem = prefix + list.items().get(i);
            List<String> lines =
                wrapText(fullItem, contentWidth - indent, size, false, measurer);
            for (int l = 0; l < lines.size(); l++) {
              if (cursorY - leading < bottomY) {
                currentPage = new ArrayList<>();
                pages.add(currentPage);
                cursorY = config.bodyTopY();
              }
              float posX = l == 0 ? margin + 6.0f : margin + indent;
              currentPage.add(new DrawText(posX, cursorY, lines.get(l), size, false));
              cursorY -= leading;
            }
          }
          cursorY -= 6.0f;
        }
        case MarkdownDocument.HorizontalRule unused -> {
          if (cursorY - 12.0f < bottomY) {
            currentPage = new ArrayList<>();
            pages.add(currentPage);
            cursorY = config.bodyTopY();
          }
          currentPage.add(new DrawLine(margin, margin + contentWidth, cursorY - 4.0f));
          cursorY -= 14.0f;
        }
        case MarkdownDocument.TableBlock table -> {
          List<Float> colWidths = computeTableWidths(table, contentWidth, measurer);
          float fontSize = 10.0f;
          float lineHeight = 13.0f;
          float padding = 5.0f;
          List<List<String>> allRows = new ArrayList<>();
          allRows.add(table.headers());
          allRows.addAll(table.rows());

          for (int r = 0; r < allRows.size(); r++) {
            boolean isHeader = r == 0;
            List<String> rowCells = allRows.get(r);
            List<List<String>> wrappedCells = new ArrayList<>(colWidths.size());
            int maxLines = 1;
            for (int c = 0; c < colWidths.size(); c++) {
              String raw = c < rowCells.size() ? rowCells.get(c) : "";
              float avail = Math.max(12.0f, colWidths.get(c) - 2.0f * padding);
              List<String> cellLines = wrapText(raw, avail, fontSize, isHeader, measurer);
              wrappedCells.add(cellLines);
              maxLines = Math.max(maxLines, cellLines.size());
            }
            float rowHeight = maxLines * lineHeight + 2.0f * padding;
            if (cursorY - rowHeight < bottomY) {
              currentPage = new ArrayList<>();
              pages.add(currentPage);
              cursorY = config.bodyTopY();
            }
            currentPage.add(
                new DrawTableRow(
                    margin, cursorY, rowHeight, colWidths, wrappedCells, fontSize, isHeader));
            cursorY -= rowHeight;
          }
          cursorY -= 8.0f;
        }
        case MarkdownDocument.ImageBlock img -> {
          ImageSize dims = imageProber == null ? null : imageProber.probe(img.path());
          float drawW;
          float drawH;
          if (dims == null || dims.widthPx() <= 0 || dims.heightPx() <= 0) {
            warnings.add("Missing or unreadable image: " + img.path());
            drawW = Math.min(contentWidth, 240.0f);
            drawH = 44.0f;
          } else {
            float scale = Math.min(1.0f, Math.min(contentWidth / dims.widthPx(),
                260.0f / dims.heightPx()));
            drawW = Math.max(24.0f, dims.widthPx() * scale);
            drawH = Math.max(24.0f, dims.heightPx() * scale);
          }
          if (cursorY - drawH - 8.0f < bottomY) {
            currentPage = new ArrayList<>();
            pages.add(currentPage);
            cursorY = config.bodyTopY();
          }
          float boxBottom = cursorY - drawH;
          currentPage.add(
              new DrawImageBox(margin, boxBottom, drawW, drawH, img.path(), img.altText()));
          cursorY = boxBottom - 10.0f;
        }
      }
    }
    return new LayoutPlan(pages, warnings);
  }

  private static List<Float> computeTableWidths(
      MarkdownDocument.TableBlock table, float contentWidth, TextMeasurer measurer) {
    int cols = Math.max(1, table.headers().size());
    float[] desired = new float[cols];
    float totalDesired = 0.0f;
    for (int c = 0; c < cols; c++) {
      float maxW = measurer.measureWidth(table.headers().get(c), 10.0f, true) + 14.0f;
      for (List<String> row : table.rows()) {
        if (c < row.size()) {
          maxW = Math.max(maxW, measurer.measureWidth(row.get(c), 10.0f, false) + 14.0f);
        }
      }
      desired[c] = Math.max(36.0f, maxW);
      totalDesired += desired[c];
    }
    List<Float> result = new ArrayList<>(cols);
    float scale = totalDesired > contentWidth ? (contentWidth / totalDesired) : 1.0f;
    for (int c = 0; c < cols; c++) {
      result.add(desired[c] * scale);
    }
    return result;
  }

  private static void appendWordHandlingOversize(
      String word,
      float maxWidth,
      float fontSize,
      boolean bold,
      TextMeasurer measurer,
      List<String> lines,
      StringBuilder current) {
    if (measurer.measureWidth(word, fontSize, bold) <= maxWidth) {
      current.append(word);
      return;
    }
    StringBuilder chunk = new StringBuilder();
    for (int i = 0; i < word.length(); i++) {
      char ch = word.charAt(i);
      String probe = chunk.toString() + ch;
      if (!chunk.isEmpty() && measurer.measureWidth(probe, fontSize, bold) > maxWidth) {
        lines.add(chunk.toString());
        chunk.setLength(0);
      }
      chunk.append(ch);
    }
    current.append(chunk);
  }

  private static float headingSize(int level) {
    return switch (level) {
      case 1 -> 20.0f;
      case 2 -> 15.0f;
      default -> 12.5f;
    };
  }
}
