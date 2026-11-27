package dev.javaprojects.splitexpense;

/** Member belonging to an expense-splitting group. */
public record Member(long id, long groupId, String name) {
  /** Validates member display name. */
  public Member {
    if (name == null || name.isBlank()) {
      throw new SplitExpenseException("Member name must not be blank");
    }
    name = name.trim();
  }
}
