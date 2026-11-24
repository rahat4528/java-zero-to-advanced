package dev.javaprojects.quotes;

import java.util.Objects;

/** Immutable quote entry consisting of category, author, and quote text. */
public record Quote(String category, String author, String text) {
  /** Validates non-blank fields and rejects embedded pipe or newline characters. */
  public Quote {
    category = cleanRequired(category, "Category");
    author = cleanRequired(author, "Author");
    text = cleanRequired(text, "Quote text");
    if (category.contains("|") || author.contains("|") || text.contains("|")) {
      throw new QuoteException("Quote fields cannot contain the '|' delimiter");
    }
  }

  /** Formats the quote for console display. */
  public String formatDisplay() {
    return "\"" + text + "\" - " + author + " [" + category + "]";
  }

  /** Serializes to pipe-delimited storage line. */
  public String toStorageLine() {
    return category + "|" + author + "|" + text;
  }

  private static String cleanRequired(String value, String label) {
    Objects.requireNonNull(value, label + " must not be null");
    String trimmed = value.replace("\r", " ").replace("\n", " ").trim();
    if (trimmed.isEmpty()) {
      throw new QuoteException(label + " must not be blank");
    }
    return trimmed;
  }
}
