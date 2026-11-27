package dev.javaprojects.voicecommand;

/** Domain exception for invalid voice commands, storage failures, or recognizer errors. */
public final class VoiceException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs a voice command exception with a concise message. */
  public VoiceException(String message) {
    super(message);
  }

  /** Constructs a voice command exception wrapping an underlying cause. */
  public VoiceException(String message, Throwable cause) {
    super(message, cause);
  }
}
