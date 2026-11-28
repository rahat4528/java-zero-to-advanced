package dev.javaprojects.gpstracker;

/** Unchecked domain exception for NMEA parsing, I/O, or telemetry pipeline failures. */
public final class GpsException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs a GPS exception with a descriptive message. */
  public GpsException(String message) {
    super(message);
  }

  /** Constructs a GPS exception preserving the root cause. */
  public GpsException(String message, Throwable cause) {
    super(message, cause);
  }
}
