package dev.javaprojects.splitexpense;

import java.time.LocalDate;
import java.util.Objects;

/** Recorded settlement payment transferred from a debtor to a creditor. */
public record Settlement(
    long id,
    long groupId,
    long fromMemberId,
    long toMemberId,
    long amountCents,
    LocalDate date) {
  /** Validates distinct endpoints and positive transfer amount. */
  public Settlement {
    if (fromMemberId == toMemberId) {
      throw new SplitExpenseException("Settlement sender and recipient must differ");
    }
    if (amountCents <= 0L) {
      throw new SplitExpenseException("Settlement amount must be positive");
    }
    Objects.requireNonNull(date, "date must not be null");
  }
}
