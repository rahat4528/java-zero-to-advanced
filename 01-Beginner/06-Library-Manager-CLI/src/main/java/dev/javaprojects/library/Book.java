package dev.javaprojects.library;

import java.util.Objects;

/** Immutable library book record with validated copy counts and normalized ISBN. */
public record Book(
    long id, String title, String author, String isbn, int totalCopies, int availableCopies) {
  /** Validates book invariants. */
  public Book {
    if (id <= 0) {
      throw new LibraryException("Book id must be positive");
    }
    title = requireNonBlank(title, "Book title");
    author = requireNonBlank(author, "Book author");
    isbn = IsbnValidator.normalizeAndValidate(isbn);
    if (totalCopies < 1) {
      throw new LibraryException("Total copies must be at least 1");
    }
    if (availableCopies < 0 || availableCopies > totalCopies) {
      throw new LibraryException("Available copies must be between 0 and total copies");
    }
  }

  /** Returns a copy with updated available copy count. */
  public Book withAvailableCopies(int updatedAvailable) {
    return new Book(id, title, author, isbn, totalCopies, updatedAvailable);
  }

  private static String requireNonBlank(String value, String label) {
    Objects.requireNonNull(value, label + " must not be null");
    String trimmed = value.trim();
    if (trimmed.isEmpty()) {
      throw new LibraryException(label + " must not be blank");
    }
    return trimmed;
  }
}
