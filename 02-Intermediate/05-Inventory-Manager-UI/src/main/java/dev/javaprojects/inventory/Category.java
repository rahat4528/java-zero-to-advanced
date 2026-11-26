package dev.javaprojects.inventory;

/** Inventory category record stored in {@code categories}. */
public record Category(long id, String name) {
  /** Validates category name. */
  public Category {
    if (name == null || name.isBlank()) {
      throw new InventoryException("Category name must not be blank");
    }
    name = name.trim();
  }
}
