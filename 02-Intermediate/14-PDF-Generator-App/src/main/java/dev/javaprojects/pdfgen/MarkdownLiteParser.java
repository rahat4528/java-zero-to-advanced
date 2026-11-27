package dev.javaprojects.pdfgen;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Markdown-lite text into a flat sequence of {@link MarkdownDocument.Block} AST nodes.
 * Rejects empty/blank input cleanly via {@link PdfGenException}.
 */
public final class MarkdownLiteParser {
  private static final Pattern IMAGE_PATTERN =
      Pattern.compile("^!\\[(.*?)\\]\\((.+?)\\)$");
  private static final Pattern ORDERED_ITEM = Pattern.compile("^\\d+\\.\\s+(.+)$");

  private MarkdownLiteParser() {}

  /** Parses non-empty Markdown-lite source text into AST blocks. */
  public static List<MarkdownDocument.Block> parse(String markdown) {
    if (markdown == null || markdown.isBlank()) {
      throw new PdfGenException("Markdown input must not be empty");
    }
    String[] lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
    List<MarkdownDocument.Block> blocks = new ArrayList<>();
    int idx = 0;

    while (idx < lines.length) {
      String line = lines[idx].trim();
      if (line.isEmpty()) {
        idx++;
        continue;
      }
      if ("\\pagebreak".equals(line)) {
        blocks.add(new MarkdownDocument.PageBreak());
        idx++;
        continue;
      }
      if ("---".equals(line) || "***".equals(line)) {
        blocks.add(new MarkdownDocument.HorizontalRule());
        idx++;
        continue;
      }
      if (line.startsWith("#")) {
        int level = countLeadingHashes(line);
        if (level >= 1 && level <= 3 && line.length() > level && line.charAt(level) == ' ') {
          blocks.add(new MarkdownDocument.Heading(level, line.substring(level + 1).trim()));
          idx++;
          continue;
        }
      }
      Matcher imgMatcher = IMAGE_PATTERN.matcher(line);
      if (imgMatcher.matches()) {
        blocks.add(new MarkdownDocument.ImageBlock(imgMatcher.group(1).trim(),
            imgMatcher.group(2).trim()));
        idx++;
        continue;
      }
      if (line.startsWith("|") && idx + 1 < lines.length && isTableSeparator(lines[idx + 1])) {
        List<String> headers = splitPipeRow(line);
        idx += 2; // skip header + separator line
        List<List<String>> rows = new ArrayList<>();
        while (idx < lines.length && lines[idx].trim().startsWith("|")) {
          rows.add(normalizeColumns(splitPipeRow(lines[idx].trim()), headers.size()));
          idx++;
        }
        blocks.add(new MarkdownDocument.TableBlock(headers, rows));
        continue;
      }
      if (line.startsWith("- ") || line.startsWith("* ")) {
        List<String> items = new ArrayList<>();
        while (idx < lines.length) {
          String cur = lines[idx].trim();
          if (cur.startsWith("- ") || cur.startsWith("* ")) {
            items.add(cur.substring(2).trim());
            idx++;
          } else {
            break;
          }
        }
        blocks.add(new MarkdownDocument.ListBlock(false, items));
        continue;
      }
      Matcher ord = ORDERED_ITEM.matcher(line);
      if (ord.matches()) {
        List<String> items = new ArrayList<>();
        while (idx < lines.length) {
          Matcher m = ORDERED_ITEM.matcher(lines[idx].trim());
          if (m.matches()) {
            items.add(m.group(1).trim());
            idx++;
          } else {
            break;
          }
        }
        blocks.add(new MarkdownDocument.ListBlock(true, items));
        continue;
      }

      StringBuilder para = new StringBuilder(line);
      idx++;
      while (idx < lines.length) {
        String next = lines[idx].trim();
        if (next.isEmpty() || startsSpecialBlock(next)) {
          break;
        }
        para.append(' ').append(next);
        idx++;
      }
      blocks.add(new MarkdownDocument.Paragraph(para.toString()));
    }
    if (blocks.isEmpty()) {
      throw new PdfGenException("Markdown input produced zero renderable blocks");
    }
    return List.copyOf(blocks);
  }

  private static boolean startsSpecialBlock(String trimmed) {
    return "\\pagebreak".equals(trimmed)
        || "---".equals(trimmed)
        || "***".equals(trimmed)
        || trimmed.startsWith("#")
        || trimmed.startsWith("- ")
        || trimmed.startsWith("* ")
        || trimmed.startsWith("|")
        || IMAGE_PATTERN.matcher(trimmed).matches()
        || ORDERED_ITEM.matcher(trimmed).matches();
  }

  private static int countLeadingHashes(String line) {
    int count = 0;
    while (count < line.length() && line.charAt(count) == '#') {
      count++;
    }
    return count;
  }

  private static boolean isTableSeparator(String rawLine) {
    String clean = rawLine.trim();
    if (!clean.startsWith("|")) {
      return false;
    }
    String stripped = clean.replace("|", "").replace("-", "").replace(":", "").trim();
    return stripped.isEmpty() && clean.contains("-");
  }

  private static List<String> splitPipeRow(String row) {
    String work = row.trim();
    if (work.startsWith("|")) {
      work = work.substring(1);
    }
    if (work.endsWith("|")) {
      work = work.substring(0, work.length() - 1);
    }
    String[] rawCells = work.split("\\|", -1);
    List<String> cells = new ArrayList<>(rawCells.length);
    for (String c : rawCells) {
      cells.add(c.trim());
    }
    return cells;
  }

  private static List<String> normalizeColumns(List<String> row, int colCount) {
    List<String> out = new ArrayList<>(colCount);
    for (int i = 0; i < colCount; i++) {
      out.add(i < row.size() ? row.get(i) : "");
    }
    return out;
  }
}
