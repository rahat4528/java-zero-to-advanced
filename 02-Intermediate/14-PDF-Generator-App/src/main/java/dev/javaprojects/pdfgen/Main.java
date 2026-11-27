package dev.javaprojects.pdfgen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** CLI entry point {@code pdfgen} rendering Markdown-lite documents into PDF files. */
public final class Main {
  private Main() {}

  /** Parses CLI arguments ({@code in.md -o out.pdf --page A4|Letter}) or {@code --demo}. */
  public static void main(String[] args) {
    if (args.length == 0) {
      printUsage();
      return;
    }

    Path inputPath = null;
    Path outPath = null;
    Path fontPath = null;
    PageConfig.PageSize pageSize = PageConfig.PageSize.A4;
    float marginPt = 54.0f;
    String title = "";
    boolean demo = false;

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "-o", "--out" -> outPath = Path.of(requireNext(args, ++i, "-o"));
        case "--page" ->
            pageSize = PageConfig.PageSize.parse(requireNext(args, ++i, "--page"));
        case "--margin" -> marginPt = parseMargin(requireNext(args, ++i, "--margin"));
        case "--font" -> fontPath = Path.of(requireNext(args, ++i, "--font"));
        case "--title" -> title = requireNext(args, ++i, "--title");
        case "--demo" -> demo = true;
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        default -> {
          if (args[i].startsWith("-")) {
            System.err.println("Unknown option: " + args[i]);
            System.exit(1);
            return;
          }
          inputPath = Path.of(args[i]);
        }
      }
    }

    try {
      if (demo) {
        runDemo();
        return;
      }
      if (inputPath == null || outPath == null) {
        System.err.println("Both input Markdown path and -o <out.pdf> are required.");
        printUsage();
        System.exit(1);
        return;
      }
      if (!Files.isRegularFile(inputPath)) {
        throw new PdfGenException("Markdown input file does not exist: " + inputPath);
      }
      String markdown = Files.readString(inputPath, StandardCharsets.UTF_8);
      PageConfig config = new PageConfig(pageSize, marginPt, title);
      PdfWriter.PdfOutput out =
          PdfWriter.writeToFile(
              markdown, outPath, config, fontPath, inputPath.toAbsolutePath().getParent());
      for (String w : out.warnings()) {
        System.err.println("Warning: " + w);
      }
      System.out.printf(
          Locale.ROOT,
          "Generated %s (%d pages, %d bytes, %d warning(s))%n",
          outPath,
          out.pageCount(),
          out.pdfBytes().length,
          out.warnings().size());
    } catch (PdfGenException | IOException ex) {
      System.err.println("PDF error: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static void runDemo() {
    String sample =
        """
        # Quarterly Engineering Summary

        Automated PDF layout generated using Apache PDFBox 3 and Markdown-lite AST nodes.

        ## Highlights

        - Word-wrapped body paragraphs using real font widths
        - Automatic multi-page layout and explicit page breaks

        | Module | Status | Notes |
        |---|---|---|
        | Parser | Complete | Headings, lists, tables, images |
        | Layout | Complete | Header/footer Page X of Y |

        ---

        ![Sample Diagram](missing_diagram.png)

        \\pagebreak

        ## Appendix

        1. First appendix item across second page boundary.
        2. Second numbered list entry.
        """;
    PdfWriter.PdfOutput result =
        PdfWriter.renderToBytes(
            sample, new PageConfig(PageConfig.PageSize.A4, 54.0f, ""), null, null);
    String magic =
        new String(result.pdfBytes(), 0, Math.min(5, result.pdfBytes().length),
            StandardCharsets.US_ASCII);
    System.out.printf(
        Locale.ROOT,
        "PDF Demo -> Header=%s | Pages=%d | Bytes=%d | Warnings=%s%n",
        magic,
        result.pageCount(),
        result.pdfBytes().length,
        result.warnings());
  }

  private static float parseMargin(String raw) {
    try {
      return Float.parseFloat(raw.trim());
    } catch (NumberFormatException ex) {
      throw new PdfGenException("Invalid margin value: " + raw, ex);
    }
  }

  private static String requireNext(String[] args, int idx, String flag) {
    if (idx >= args.length) {
      throw new PdfGenException("Missing argument after " + flag);
    }
    return args[idx];
  }

  private static void printUsage() {
    String msg =
        """
        Usage:
          pdfgen <in.md> -o <out.pdf> [--page A4|Letter] [--margin 54] [--font file.ttf]
          pdfgen --demo
        """;
    System.out.println(msg);
  }
}
