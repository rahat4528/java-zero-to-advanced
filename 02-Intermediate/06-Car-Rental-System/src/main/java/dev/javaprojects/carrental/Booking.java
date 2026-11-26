package dev.javaprojects.carrental;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/** Persisted reservation spanning the half-open date interval {@code [startDate, endDate)}. */
public record Booking(
    long id,
    long vehicleId,
    long customerId,
    LocalDate startDate,
    LocalDate endDate,
    BookingStatus status,
    long baseQuoteCents,
    long depositCents,
    long lateFeeCents,
    long damageFeeCents,
    long cancellationFeeCents,
    long totalChargedCents,
    Instant createdAtUtc,
    Integer startMileageKm,
    Integer endMileageKm,
    String notes) {
  /** Ensures required temporal and status invariants hold. */
  public Booking {
    Objects.requireNonNull(startDate, "startDate must not be null");
    Objects.requireNonNull(endDate, "endDate must not be null");
    if (!endDate.isAfter(startDate)) {
      throw new RentalException("End date must be strictly after start date");
    }
    Objects.requireNonNull(status, "status must not be null");
    Objects.requireNonNull(createdAtUtc, "createdAtUtc must not be null");
    notes = notes == null ? "" : notes.trim();
  }
}
