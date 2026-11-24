package dev.javaprojects.library;

import java.time.LocalDate;
import java.util.Objects;

/** Immutable circulation loan record tracking issue, due, optional return date, and fine. */
public record Loan(
    long id,
    long bookId,
    long memberId,
    LocalDate issueDate,
    LocalDate dueDate,
    LocalDate returnDate,
    long fineUnits) {
  /** Validates loan invariants. */
  public Loan {
    if (id <= 0 || bookId <= 0 || memberId <= 0) {
      throw new LibraryException("Loan, book, and member IDs must be positive");
    }
    Objects.requireNonNull(issueDate, "issueDate must not be null");
    Objects.requireNonNull(dueDate, "dueDate must not be null");
    if (dueDate.isBefore(issueDate)) {
      throw new LibraryException("Due date cannot precede issue date");
    }
    if (fineUnits < 0) {
      throw new LibraryException("Fine units cannot be negative");
    }
  }

  /** Returns {@code true} if the book has not yet been returned. */
  public boolean isActive() {
    return returnDate == null;
  }

  /** Returns {@code true} if the loan is still active after {@code dueDate}. */
  public boolean isOverdue(LocalDate today) {
    Objects.requireNonNull(today, "today must not be null");
    return isActive() && today.isAfter(dueDate);
  }
}
