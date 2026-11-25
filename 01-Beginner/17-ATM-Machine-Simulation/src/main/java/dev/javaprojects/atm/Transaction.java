package dev.javaprojects.atm;

import java.time.Instant;
import java.util.Objects;

/** Immutable ledger transaction persisted to {@code transactions.csv}. */
public record Transaction(
    long id,
    String accountNumber,
    Type type,
    long amount,
    long balanceAfter,
    Instant timestamp,
    String note) {
  /** Validates transaction fields. */
  public Transaction {
    if (id <= 0L) {
      throw new AtmException("Transaction ID must be positive");
    }
    Objects.requireNonNull(accountNumber, "accountNumber must not be null");
    Objects.requireNonNull(type, "type must not be null");
    Objects.requireNonNull(timestamp, "timestamp must not be null");
    note = Objects.requireNonNullElse(note, "").trim();
  }

  /** Transaction categories. */
  public enum Type {
    DEPOSIT,
    WITHDRAWAL,
    PIN_CHANGE
  }
}
