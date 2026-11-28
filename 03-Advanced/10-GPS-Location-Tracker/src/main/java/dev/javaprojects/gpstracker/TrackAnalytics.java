package dev.javaprojects.gpstracker;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Track analytics: WGS-84 Haversine distance, smoothed elevation gain, and stationary filtering. */
public final class TrackAnalytics {
  private static final double EARTH_RADIUS_M = 6_371_000.0;
  private static final double STATIONARY_SPEED_MS = 0.5;
  private static final long STATIONARY_MIN_SECS = 10L;
  private static final double ELEV_HYSTERESIS_M = 1.0;

  /** Aggregated metrics derived from a sequence of GPS fixes. */
  public record TrackSummary(
      double totalDistanceMeters,
      double smoothedElevationGainMeters,
      long movingSeconds,
      long stationarySeconds,
      int pointCount) {}

  private TrackAnalytics() {}

  /** Computes great-circle WGS-84 Haversine distance in meters between two coordinates. */
  public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
    double phi1 = Math.toRadians(lat1);
    double phi2 = Math.toRadians(lat2);
    double dPhi = Math.toRadians(lat2 - lat1);
    double dLambda = Math.toRadians(lon2 - lon1);

    double sinHalfLat = Math.sin(dPhi / 2.0);
    double sinHalfLon = Math.sin(dLambda / 2.0);
    double a =
        sinHalfLat * sinHalfLat + Math.cos(phi1) * Math.cos(phi2) * sinHalfLon * sinHalfLon;
    double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    return EARTH_RADIUS_M * c;
  }

  /** Summarizes distance, smoothed elevation climb, and moving vs stationary intervals. */
  public static TrackSummary summarize(List<GpsFix> fixes) {
    Objects.requireNonNull(fixes, "fixes");
    if (fixes.size() < 2) {
      return new TrackSummary(0.0, 0.0, 0L, 0L, fixes.size());
    }

    double distance = 0.0;
    long movingSecs = 0L;
    long stationarySecs = 0L;

    List<Segment> segments = new ArrayList<>();
    for (int i = 1; i < fixes.size(); i++) {
      GpsFix a = fixes.get(i - 1);
      GpsFix b = fixes.get(i);
      long dt = Math.max(0L, Duration.between(a.timestamp(), b.timestamp()).getSeconds());
      double d = haversineMeters(a.latitudeDeg(), a.longitudeDeg(), b.latitudeDeg(), b.longitudeDeg());
      double derivedSpeed = dt > 0 ? d / dt : b.speedMs();
      double effectiveSpeed = b.speedMs() > 0.0 ? b.speedMs() : derivedSpeed;
      segments.add(new Segment(dt, d, effectiveSpeed < STATIONARY_SPEED_MS));
    }

    // Detect contiguous stationary runs lasting >= 10 seconds to discard micro-drift.
    boolean[] stationaryRun = new boolean[segments.size()];
    int idx = 0;
    while (idx < segments.size()) {
      if (!segments.get(idx).slow()) {
        idx++;
        continue;
      }
      int end = idx;
      long runSecs = 0L;
      while (end < segments.size() && segments.get(end).slow()) {
        runSecs += segments.get(end).dtSeconds();
        end++;
      }
      if (runSecs >= STATIONARY_MIN_SECS) {
        for (int k = idx; k < end; k++) {
          stationaryRun[k] = true;
        }
      }
      idx = end;
    }

    for (int i = 0; i < segments.size(); i++) {
      Segment s = segments.get(i);
      if (stationaryRun[i]) {
        stationarySecs += s.dtSeconds();
      } else {
        movingSecs += s.dtSeconds();
        distance += s.distanceMeters();
      }
    }

    double gain = computeSmoothedElevationGain(fixes);
    return new TrackSummary(distance, gain, movingSecs, stationarySecs, fixes.size());
  }

  /** Applies 3-sample moving average + 1.0 m hysteresis so vertical noise does not inflate climb. */
  public static double computeSmoothedElevationGain(List<GpsFix> fixes) {
    if (fixes.size() < 2) {
      return 0.0;
    }
    double[] smoothed = new double[fixes.size()];
    for (int i = 0; i < fixes.size(); i++) {
      int lo = Math.max(0, i - 1);
      int hi = Math.min(fixes.size() - 1, i + 1);
      double sum = 0.0;
      for (int k = lo; k <= hi; k++) {
        sum += fixes.get(k).altitudeMeters();
      }
      smoothed[i] = sum / (hi - lo + 1);
    }

    double gain = 0.0;
    double baseline = smoothed[0];
    for (int i = 1; i < smoothed.length; i++) {
      double delta = smoothed[i] - baseline;
      if (delta >= ELEV_HYSTERESIS_M) {
        gain += delta;
        baseline = smoothed[i];
      } else if (smoothed[i] < baseline - ELEV_HYSTERESIS_M) {
        baseline = smoothed[i];
      }
    }
    return gain;
  }

  private record Segment(long dtSeconds, double distanceMeters, boolean slow) {}
}
