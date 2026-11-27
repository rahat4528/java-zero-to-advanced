package dev.javaprojects.splitexpense;

import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

/** Group expense record capturing payer, exact total cents, date, and per-member share map. */
public record Expense(
    long id,
    long groupId,
    long payerMemberId,
    String description,
    LocalDate date,
    long totalCents,
    Map<Long, Long> sharesByMember) {
  /** Validates required fields and copies shares defensively. */
  public Expense {
    if (description == null || description.isBlank()) {
      throw new SplitExpenseException("Expense description must not be blank");
    }
    Objects.requireNonNull(date, "date must not be null");
    if (totalCents <= 0L) {
      throw new SplitExpenseException("Expense total must be positive");
    }
    sharesByMember = sharesByMember == null ? Map.of() : Map.copyOf(sharesByMember);
    description = description.trim();
  }
}
