package dev.javaprojects.gpstracker;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Objects;

/** NMEA 0183 GGA/RMC sentence parser with strict XOR checksum verification and fix merging. */
public final class NmeaParser {
  private static final double KNOTS_TO_MS = 0.514444;

  private LocalDate lastKnownDate = LocalDate.of(2026, 1, 1);
  private double lastSpeedMs;
  private double lastAltitudeMeters;
  private int lastSatellites;

  /** Validates {@code $...*XX} NMEA 0183 XOR checksum strictly. */
  public static boolean verifyChecksum(String rawSentence) {
    if (rawSentence == null) {
      return false;
    }
    String s = rawSentence.trim();
    if (!s.startsWith("$")) {
      return false;
    }
    int star = s.indexOf('*');
    if (star < 2 || star + 3 != s.length()) {
      return false;
    }
    int expected;
    try {
      expected = Integer.parseInt(s.substring(star + 1), 16);
    } catch (NumberFormatException ex) {
      return false;
    }
    int xor = 0;
    byte[] bytes = s.substring(1, star).getBytes(StandardCharsets.US_ASCII);
    for (byte b : bytes) {
      xor ^= (b & 0xFF);
    }
    return xor == expected;
  }

  /** Appends {@code *} and 2-hex XOR checksum to an NMEA body without leading {@code $}. */
  public static String formatWithChecksum(String body) {
    Objects.requireNonNull(body, "body");
    int xor = 0;
    for (byte b : body.getBytes(StandardCharsets.US_ASCII)) {
      xor ^= (b & 0xFF);
    }
    return String.format(Locale.ROOT, "$%s*%02X", body, xor);
  }

  /** Parses one NMEA line cleanly, returning a merged valid fix or {@code null} if invalid/void. */
  public GpsFix parseLine(String line) {
    if (!verifyChecksum(line)) {
      return null;
    }
    String trimmed = line.trim();
    String body = trimmed.substring(1, trimmed.indexOf('*'));
    String[] fields = body.split(",", -1);
    if (fields.length < 7) {
      return null;
    }
    String type = fields[0];
    if (type.endsWith("RMC")) {
      return parseRmc(fields);
    }
    if (type.endsWith("GGA")) {
      return parseGga(fields);
    }
    return null;
  }

  private GpsFix parseRmc(String[] f) {
    if (f.length < 10 || !"A".equals(f[2])) {
      return null;
    }
    LocalTime time = parseUtcTime(f[1]);
    LocalDate date = parseUtcDate(f[9]);
    if (date != null) {
      lastKnownDate = date;
    }
    Double lat = parseLatLon(f[3], f[4]);
    Double lon = parseLatLon(f[5], f[6]);
    if (time == null || lat == null || lon == null) {
      return null;
    }
    double speed = f[7].isEmpty() ? 0.0 : Double.parseDouble(f[7]) * KNOTS_TO_MS;
    lastSpeedMs = speed;
    Instant ts = Instant.ofEpochSecond(lastKnownDate.toEpochSecond(time, ZoneOffset.UTC));
    return new GpsFix(ts, lat, lon, lastAltitudeMeters, speed, lastSatellites, true);
  }

  private GpsFix parseGga(String[] f) {
    if (f.length < 10) {
      return null;
    }
    int quality = f[6].isEmpty() ? 0 : Integer.parseInt(f[6]);
    if (quality <= 0) {
      return null;
    }
    LocalTime time = parseUtcTime(f[1]);
    Double lat = parseLatLon(f[2], f[3]);
    Double lon = parseLatLon(f[4], f[5]);
    if (time == null || lat == null || lon == null) {
      return null;
    }
    int sats = f[7].isEmpty() ? 0 : Integer.parseInt(f[7]);
    double alt = f[9].isEmpty() ? lastAltitudeMeters : Double.parseDouble(f[9]);
    lastSatellites = sats;
    lastAltitudeMeters = alt;
    Instant ts = Instant.ofEpochSecond(lastKnownDate.toEpochSecond(time, ZoneOffset.UTC));
    return new GpsFix(ts, lat, lon, alt, lastSpeedMs, sats, true);
  }

  private static LocalTime parseUtcTime(String raw) {
    if (raw == null || raw.length() < 6) {
      return null;
    }
    try {
      int hh = Integer.parseInt(raw.substring(0, 2));
      int mm = Integer.parseInt(raw.substring(2, 4));
      int ss = Integer.parseInt(raw.substring(4, 6));
      return LocalTime.of(hh, mm, ss);
    } catch (RuntimeException ex) {
      return null;
    }
  }

  private static LocalDate parseUtcDate(String raw) {
    if (raw == null || raw.length() != 6) {
      return null;
    }
    try {
      int dd = Integer.parseInt(raw.substring(0, 2));
      int mm = Integer.parseInt(raw.substring(2, 4));
      int yy = 2000 + Integer.parseInt(raw.substring(4, 6));
      return LocalDate.of(yy, mm, dd);
    } catch (RuntimeException ex) {
      return null;
    }
  }

  private static Double parseLatLon(String coord, String hemi) {
    if (coord == null || coord.isEmpty() || hemi == null || hemi.isEmpty()) {
      return null;
    }
    int dot = coord.indexOf('.');
    int degDigits = dot >= 5 ? 3 : 2;
    if (coord.length() < degDigits + 2) {
      return null;
    }
    try {
      double degrees = Double.parseDouble(coord.substring(0, degDigits));
      double minutes = Double.parseDouble(coord.substring(degDigits));
      double decimal = degrees + minutes / 60.0;
      char h = Character.toUpperCase(hemi.charAt(0));
      if (h == 'S' || h == 'W') {
        decimal = -decimal;
      } else if (h != 'N' && h != 'E') {
        return null;
      }
      return decimal;
    } catch (NumberFormatException ex) {
      return null;
    }
  }
}
