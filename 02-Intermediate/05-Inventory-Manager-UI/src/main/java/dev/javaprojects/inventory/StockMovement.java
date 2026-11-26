package dev.javaprojects.inventory;

import java.time.Instant;
import java.util.Objects;

/** Immutable ledger entry recorded atomically inside {@code stock_movements}. */
public record StockMovement(
    long id, long itemId, int delta, String reason, Instant timestamp, String note) {
  /** Validates movement fields. */
  public StockMovement {
    if (delta == 0) {
      throw new InventoryException("Stock movement delta cannot be zero");
    }
    if (reason == null || reason.isBlank()) {
      throw new InventoryException("Movement reason must not be blank");
    }
    Objects.requireNonNull(timestamp, "timestamp must not be null");
    reason = reason.trim();
    note = note == null ? "" : note.trim();
  }
}
