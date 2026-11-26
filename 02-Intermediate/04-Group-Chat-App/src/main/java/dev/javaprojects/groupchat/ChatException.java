package dev.javaprojects.groupchat;

/** Domain exception for chat protocol framing, validation, and session failures. */
public final class ChatException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with a message. */
  public ChatException(String message) {
    super(message);
  }

  /** Creates a domain exception with a message and cause. */
  public ChatException(String message, Throwable cause) {
    super(message, cause);
  }
}
