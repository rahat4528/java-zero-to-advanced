package dev.javaprojects.gpstracker;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Evaluates circular geographic fences and emits {@code ENTER}/{@code EXIT} state transitions. */
public final class GeofenceMonitor {

  /** Circular geofence boundary defined by center point and radius in meters. */
  public record Geofence(String name, double centerLat, double centerLon, double radiusMeters) {
    /** Validates geofence configuration bounds. */
    public Geofence {
      Objects.requireNonNull(name, "name");
      if (name.isBlank() || radiusMeters <= 0.0) {
        throw new GpsException("Geofence requires non-blank name and positive radius.");
      }
    }
  }

  /** Boundary transition type emitted when fix crosses fence radius. */
  public enum Transition {
    ENTER,
    EXIT
  }

  /** Recorded boundary crossing event. */
  public record GeofenceEvent(
      Instant timestamp, String geofenceName, Transition transition, double distanceMeters) {}

  private final List<Geofence> fences;
  private final Map<String, Boolean> insideState = new HashMap<>();

  /** Initializes monitor over immutable geofence list cleanly. */
  public GeofenceMonitor(List<Geofence> fences) {
    this.fences = List.copyOf(Objects.requireNonNull(fences, "fences"));
  }

  /** Evaluates one fix against all registered geofences and returns any new boundary crossings. */
  public List<GeofenceEvent> evaluate(GpsFix fix) {
    Objects.requireNonNull(fix, "fix");
    List<GeofenceEvent> events = new ArrayList<>();
    for (Geofence fence : fences) {
      double dist =
          TrackAnalytics.haversineMeters(
              fix.latitudeDeg(), fix.longitudeDeg(), fence.centerLat(), fence.centerLon());
      boolean nowInside = dist <= fence.radiusMeters();
      Boolean previouslyInside = insideState.put(fence.name(), nowInside);
      if (previouslyInside == null) {
        if (nowInside) {
          events.add(new GeofenceEvent(fix.timestamp(), fence.name(), Transition.ENTER, dist));
        }
      } else if (!previouslyInside && nowInside) {
        events.add(new GeofenceEvent(fix.timestamp(), fence.name(), Transition.ENTER, dist));
      } else if (previouslyInside && !nowInside) {
        events.add(new GeofenceEvent(fix.timestamp(), fence.name(), Transition.EXIT, dist));
      }
    }
    return List.copyOf(events);
  }
}
