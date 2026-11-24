package dev.javaprojects.contactsaver;

import java.util.Objects;

/** Immutable contact entry stored in the address book. */
public record Contact(long id, String name, String phone, String email, String note) {
  /** Validates required fields and normalizes optional fields. */
  public Contact {
    if (id <= 0) {
      throw new ContactValidationException("Contact id must be positive");
    }
    name = Validators.requireValidName(name);
    phone = Validators.requireValidPhone(phone);
    email = Validators.validateOptionalEmail(email);
    note = Objects.requireNonNullElse(note, "").trim();
  }
}
