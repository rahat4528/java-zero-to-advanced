package dev.javaprojects.notessaver;

import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

/**
 * Renders Markdown text via {@code commonmark-java} into sanitized HTML documents suitable for
 * Swing {@link javax.swing.JEditorPane}, escaping raw HTML blocks and inline tags cleanly.
 */
public final class MarkdownRenderer {
  private final Parser parser = Parser.builder().build();
  private final HtmlRenderer renderer = HtmlRenderer.builder().escapeHtml(true).build();

  /** Converts Markdown source into an HTML document with raw HTML escaped. */
  public String renderToSafeHtml(String title, String markdownBody) {
    String safeTitle = escapeHtmlText(title == null ? "" : title);
    String safeMarkdown = markdownBody == null ? "" : markdownBody;
    Node document = parser.parse(safeMarkdown);
    String bodyHtml = renderer.render(document);
    String template =
        """
        <!DOCTYPE html>
        <html>
        <head>
        <meta charset="UTF-8">
        <style>
          body { font-family: sans-serif; padding: 12px; color: #1e293b; }
          h1, h2, h3 { color: #0f172a; }
          pre, code { background: #f1f5f9; padding: 2px 4px; font-family: monospace; }
        </style>
        </head>
        <body>
        <h1>%s</h1>
        <hr>
        %s
        </body>
        </html>
        """;
    return template.formatted(safeTitle, bodyHtml);
  }

  /** Escapes HTML special characters for literal text slots such as note headings. */
  public static String escapeHtmlText(String input) {
    if (input == null || input.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder(input.length());
    for (int i = 0; i < input.length(); i++) {
      char ch = input.charAt(i);
      switch (ch) {
        case '&' -> sb.append("&amp;");
        case '<' -> sb.append("&lt;");
        case '>' -> sb.append("&gt;");
        case '"' -> sb.append("&quot;");
        case '\'' -> sb.append("&#39;");
        default -> sb.append(ch);
      }
    }
    return sb.toString();
  }
}
