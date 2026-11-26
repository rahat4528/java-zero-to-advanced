package dev.javaprojects.carrental;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Evaluates half-open booking interval intersections {@code [start, end)} and queries currently
 * unbooked vehicles across the fleet.
 */
public final class AvailabilityService {
  private final VehicleRepository vehicleRepository;
  private final BookingRepository bookingRepository;

  /** Constructs availability logic backed by vehicle and booking repositories. */
  public AvailabilityService(
      VehicleRepository vehicleRepository, BookingRepository bookingRepository) {
    this.vehicleRepository =
        Objects.requireNonNull(vehicleRepository, "vehicleRepository must not be null");
    this.bookingRepository =
        Objects.requireNonNull(bookingRepository, "bookingRepository must not be null");
  }

  /**
   * Returns {@code true} iff two valid half-open date intervals {@code [startA, endA)} and {@code
   * [startB, endB)} share at least one day. Touching endpoints (e.g. {@code endA == startB}) return
   * {@code false}.
   */
  public static boolean intervalsOverlap(
      LocalDate startA, LocalDate endA, LocalDate startB, LocalDate endB) {
    Objects.requireNonNull(startA, "startA must not be null");
    Objects.requireNonNull(endA, "endA must not be null");
    Objects.requireNonNull(startB, "startB must not be null");
    Objects.requireNonNull(endB, "endB must not be null");
    if (!endA.isAfter(startA) || !endB.isAfter(startB)) {
      throw new RentalException("Date intervals must satisfy end > start");
    }
    return startA.isBefore(endB) && startB.isBefore(endA);
  }

  /** Lists all vehicles with zero overlapping active ({@code BOOKED}) reservations. */
  public List<Vehicle> findAvailableVehicles(LocalDate startDate, LocalDate endDate) {
    if (startDate == null || endDate == null || !endDate.isAfter(startDate)) {
      throw new RentalException("Search range must have end date strictly after start date");
    }
    List<Vehicle> all = vehicleRepository.findAll();
    return all.stream()
        .filter(v -> isVehicleAvailable(v.id(), startDate, endDate))
        .toList();
  }

  /** Returns {@code true} when {@code vehicleId} has no overlapping {@code BOOKED} reservations. */
  public boolean isVehicleAvailable(long vehicleId, LocalDate startDate, LocalDate endDate) {
    List<Booking> active = bookingRepository.findActiveByVehicle(vehicleId);
    for (Booking b : active) {
      if (intervalsOverlap(startDate, endDate, b.startDate(), b.endDate())) {
        return false;
      }
    }
    return true;
  }
}
