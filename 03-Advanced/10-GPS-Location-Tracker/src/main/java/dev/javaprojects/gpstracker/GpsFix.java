package dev.javaprojects.gpstracker;

import java.time.Instant;
import java.util.Objects;

/** Normalized GPS position fix merged from GGA/RMC sentences. */
public record GpsFix(
    Instant timestamp,
    double latitudeDeg,
    double longitudeDeg,
    double altitudeMeters,
    double speedMs,
    int satellites,
    boolean valid) {

  /** Validates non-null timestamp and geographic angle bounds. */
  public GpsFix {
    Objects.requireNonNull(timestamp, "timestamp");
    if (latitudeDeg < -90.0 || latitudeDeg > 90.0) {
      throw new GpsException("Latitude out of bounds: " + latitudeDeg);
    }
    if (longitudeDeg < -180.0 || longitudeDeg > 180.0) {
      throw new GpsException("Longitude out of bounds: " + longitudeDeg);
    }
  }
}
