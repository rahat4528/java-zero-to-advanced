package dev.javaprojects.resumeranker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/** Loads candidate resume text cleanly from PDF (PDFBox 3) or plain UTF-8 text documents. */
public final class ResumeParser {
  private ResumeParser() {}

  /** Reads full textual contents of a {@code .pdf} or {@code .txt}/{@code .md} file. */
  public static String readDocumentText(Path file) {
    Objects.requireNonNull(file, "file");
    if (!Files.isRegularFile(file)) {
      throw new RankerException(1, "Document not found: " + file);
    }
    String lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
    try {
      if (lower.endsWith(".pdf")) {
        try (PDDocument doc = Loader.loadPDF(file.toFile())) {
          return new PDFTextStripper().getText(doc);
        }
      }
      return Files.readString(file, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new RankerException(1, "Failed reading document text: " + file, ex);
    }
  }
}
