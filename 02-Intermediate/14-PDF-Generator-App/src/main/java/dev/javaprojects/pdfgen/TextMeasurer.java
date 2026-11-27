package dev.javaprojects.pdfgen;

/** Font width measurement abstraction enabling deterministic unit tests of word wrapping. */
@FunctionalInterface
public interface TextMeasurer {
  /** Measures rendered width in PDF points for {@code text} at {@code fontSize} points. */
  float measureWidth(String text, float fontSize, boolean bold);
}
