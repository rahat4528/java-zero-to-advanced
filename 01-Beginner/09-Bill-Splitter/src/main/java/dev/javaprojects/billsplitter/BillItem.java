package dev.javaprojects.billsplitter;

import java.util.List;
import java.util.Objects;

/**
 * Single bill line item assigned to one or more zero-based participant indices.
 */
public record BillItem(String description, Money price, List<Integer> assigneeIndices) {
  /** Validates item fields and copies assignee indices defensively. */
  public BillItem {
    Objects.requireNonNull(description, "description must not be null");
    Objects.requireNonNull(price, "price must not be null");
    Objects.requireNonNull(assigneeIndices, "assigneeIndices must not be null");
    description = description.trim();
    if (description.isEmpty()) {
      throw new BillValidationException("Item description must not be blank");
    }
    if (assigneeIndices.isEmpty()) {
      throw new BillValidationException("Item '" + description + "' must have >= 1 assignee");
    }
    assigneeIndices = List.copyOf(assigneeIndices);
  }
}
