package dev.javaprojects.pdfgen;

/** Domain exception for invalid Markdown inputs, font issues, and PDF generation failures. */
public final class PdfGenException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an explanatory message. */
  public PdfGenException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public PdfGenException(String message, Throwable cause) {
    super(message, cause);
  }
}
