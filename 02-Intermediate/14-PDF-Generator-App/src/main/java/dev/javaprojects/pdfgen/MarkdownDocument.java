package dev.javaprojects.pdfgen;

import java.util.List;

/**
 * Sealed Markdown-lite AST nodes parsed from source documents and laid out into paginated PDF
 * blocks.
 */
public final class MarkdownDocument {
  private MarkdownDocument() {}

  /** Sealed AST block union type. */
  public sealed interface Block
      permits Heading, Paragraph, ListBlock, HorizontalRule, TableBlock, ImageBlock, PageBreak {}

  /** Heading level 1..3. */
  public record Heading(int level, String text) implements Block {}

  /** Body text paragraph. */
  public record Paragraph(String text) implements Block {}

  /** Bullet or numbered list block. */
  public record ListBlock(boolean ordered, List<String> items) implements Block {
    /** Copies list items defensively. */
    public ListBlock {
      items = items == null ? List.of() : List.copyOf(items);
    }
  }

  /** Horizontal divider rule ({@code ---}). */
  public record HorizontalRule() implements Block {}

  /** Markdown pipe table with header cells and data rows. */
  public record TableBlock(List<String> headers, List<List<String>> rows) implements Block {
    /** Copies headers and table rows defensively. */
    public TableBlock {
      headers = headers == null ? List.of() : List.copyOf(headers);
      rows = rows == null ? List.of() : rows.stream().map(List::copyOf).toList();
    }
  }

  /** Embedded image directive ({@code ![alt](path)}). */
  public record ImageBlock(String altText, String path) implements Block {}

  /** Explicit page-break marker ({@code \pagebreak}). */
  public record PageBreak() implements Block {}
}
