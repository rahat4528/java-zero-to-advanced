package dev.javaprojects.aichatbot;

/** Domain exception for chatbot configuration, HTTP transport, SSE, or file errors. */
public final class ChatbotException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs an exception with an already-redacted safe error message. */
  public ChatbotException(String message) {
    super(message);
  }

  /** Constructs an exception wrapping an underlying transport/JSON cause. */
  public ChatbotException(String message, Throwable cause) {
    super(message, cause);
  }
}
