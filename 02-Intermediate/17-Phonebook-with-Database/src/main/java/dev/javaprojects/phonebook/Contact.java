package dev.javaprojects.phonebook;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Immutable domain snapshot of a phonebook contact with phones, emails, and group memberships. */
public record Contact(
    long id,
    String fullName,
    String nickname,
    String company,
    String note,
    boolean favorite,
    boolean deleted,
    Instant createdAt,
    Instant updatedAt,
    List<LabeledValue> phones,
    List<LabeledValue> emails,
    List<String> groups) {
  /** Labeled phone number or email address attached to a contact. */
  public record LabeledValue(String label, String value, String normalized) {}

  /** Write DTO used when creating, updating, or batch-importing contacts. */
  public record Draft(
      String fullName,
      String nickname,
      String company,
      String note,
      boolean favorite,
      List<LabeledValue> phones,
      List<LabeledValue> emails,
      List<String> groups) {
    /** Validates non-blank name and ensures immutable defensive copies of nested lists. */
    public Draft {
      if (fullName == null || fullName.isBlank()) {
        throw new PhonebookException("Contact full name must not be blank");
      }
      fullName = fullName.trim();
      nickname = nickname == null ? "" : nickname.trim();
      company = company == null ? "" : company.trim();
      note = note == null ? "" : note.trim();
      phones = phones == null ? List.of() : List.copyOf(phones);
      emails = emails == null ? List.of() : List.copyOf(emails);
      groups = groups == null ? List.of() : List.copyOf(groups);
    }
  }

  /** Ensures immutable defensive copies of phone, email, and group collections. */
  public Contact {
    Objects.requireNonNull(fullName, "fullName");
    phones = phones == null ? List.of() : List.copyOf(phones);
    emails = emails == null ? List.of() : List.copyOf(emails);
    groups = groups == null ? List.of() : List.copyOf(groups);
  }
}
