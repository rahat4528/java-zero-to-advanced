package dev.javaprojects.contactsaver;

/** Exception thrown when contact input fails validation or an entry cannot be found. */
public class ContactValidationException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates a validation exception with a user-facing message. */
  public ContactValidationException(String message) {
    super(message);
  }
}
