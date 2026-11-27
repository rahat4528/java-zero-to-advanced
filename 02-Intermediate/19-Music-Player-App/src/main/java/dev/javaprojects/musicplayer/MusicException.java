package dev.javaprojects.musicplayer;

/** Domain exception for playlist, M3U8 parsing, session persistence, or audio decoding errors. */
public final class MusicException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs a music player exception with a descriptive message. */
  public MusicException(String message) {
    super(message);
  }

  /** Constructs a music player exception wrapping an underlying I/O or audio failure. */
  public MusicException(String message, Throwable cause) {
    super(message, cause);
  }
}
