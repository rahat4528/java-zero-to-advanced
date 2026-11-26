package dev.javaprojects.inventory;

import java.util.Objects;

/** Immutable snapshot of one row joined from {@code items} and {@code categories}. */
public record InventoryItem(
    long id,
    String sku,
    String name,
    long categoryId,
    String categoryName,
    long unitPriceCents,
    int quantity,
    int reorderLevel) {
  /** Validates required invariants. */
  public InventoryItem {
    if (sku == null || sku.isBlank()) {
      throw new InventoryException("SKU must not be blank");
    }
    if (name == null || name.isBlank()) {
      throw new InventoryException("Item name must not be blank");
    }
    Objects.requireNonNull(categoryName, "categoryName must not be null");
    if (unitPriceCents < 0L) {
      throw new InventoryException("Unit price cents cannot be negative");
    }
    if (quantity < 0) {
      throw new InventoryException("Quantity cannot be negative");
    }
    if (reorderLevel < 0) {
      throw new InventoryException("Reorder level cannot be negative");
    }
    sku = sku.trim();
    name = name.trim();
  }

  /** Returns {@code true} when stock has fallen to or below the reorder threshold. */
  public boolean isLowStock() {
    return quantity <= reorderLevel;
  }

  /** Computes item total valuation in minor units ({@code unitPriceCents * quantity}). */
  public long totalValuationCents() {
    return Math.multiplyExact(unitPriceCents, (long) quantity);
  }
}
