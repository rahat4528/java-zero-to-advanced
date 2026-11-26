package dev.javaprojects.carrental;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure pricing calculator enforcing weekend surcharges (+10%), weekly discounts (-10% at >= 7
 * days), late return penalties (150% daily rate/day), 48h cancellation rules, and text invoices.
 */
public final class PricingEngine {
  /** Cancellation threshold before pickup start (00:00 UTC on startDate). */
  public static final Duration FREE_CANCEL_WINDOW = Duration.ofHours(48);

  /** Detailed quote summary across a booking interval {@code [startDate, endDate)}. */
  public record PriceBreakdown(
      long totalDays,
      int weekendDays,
      long subtotalBeforeDiscountCents,
      long discountCents,
      long finalQuoteCents) {}

  /** Computes itemized quote for {@code vehicle} across half-open {@code [startDate, endDate)}. */
  public PriceBreakdown calculateQuote(Vehicle vehicle, LocalDate startDate, LocalDate endDate) {
    Objects.requireNonNull(vehicle, "vehicle must not be null");
    Objects.requireNonNull(startDate, "startDate must not be null");
    Objects.requireNonNull(endDate, "endDate must not be null");
    if (!endDate.isAfter(startDate)) {
      throw new RentalException("Booking endDate must be strictly after startDate");
    }

    long daily = vehicle.dailyRateCents();
    long weekendRate = scalePercent(daily, 110);
    long subtotal = 0L;
    int weekendDays = 0;

    for (LocalDate day = startDate; day.isBefore(endDate); day = day.plusDays(1)) {
      DayOfWeek dow = day.getDayOfWeek();
      if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
        weekendDays++;
        subtotal = Math.addExact(subtotal, weekendRate);
      } else {
        subtotal = Math.addExact(subtotal, daily);
      }
    }

    long totalDays = ChronoUnit.DAYS.between(startDate, endDate);
    long finalTotal = totalDays >= 7L ? scalePercent(subtotal, 90) : subtotal;
    long discount = subtotal - finalTotal;
    return new PriceBreakdown(totalDays, weekendDays, subtotal, discount, finalTotal);
  }

  /** Computes late return fee at 150% of base daily rate per late day past {@code plannedEnd}. */
  public long calculateLateFeeCents(
      Vehicle vehicle, LocalDate plannedEnd, LocalDate actualReturnDate) {
    Objects.requireNonNull(vehicle, "vehicle must not be null");
    Objects.requireNonNull(plannedEnd, "plannedEnd must not be null");
    Objects.requireNonNull(actualReturnDate, "actualReturnDate must not be null");
    if (!actualReturnDate.isAfter(plannedEnd)) {
      return 0L;
    }
    long lateDays = ChronoUnit.DAYS.between(plannedEnd, actualReturnDate);
    long perLateDay = scalePercent(vehicle.dailyRateCents(), 150);
    return Math.multiplyExact(perLateDay, lateDays);
  }

  /**
   * Computes cancellation fee at {@code cancelInstant}: 0 cents if cancelled >= 48 hours prior to
   * start (00:00 UTC of {@code startDate}), otherwise one full base daily rate.
   */
  public long calculateCancellationFeeCents(
      Vehicle vehicle, LocalDate startDate, Instant cancelInstant) {
    Objects.requireNonNull(vehicle, "vehicle must not be null");
    Objects.requireNonNull(startDate, "startDate must not be null");
    Objects.requireNonNull(cancelInstant, "cancelInstant must not be null");
    Instant pickupStart = startDate.atStartOfDay(ZoneOffset.UTC).toInstant();
    Duration lead = Duration.between(cancelInstant, pickupStart);
    return lead.compareTo(FREE_CANCEL_WINDOW) >= 0 ? 0L : vehicle.dailyRateCents();
  }

  /** Formats a deterministic human-readable text invoice for any booking state. */
  public String buildTextInvoice(Booking booking, Vehicle vehicle, Customer customer) {
    Objects.requireNonNull(booking, "booking must not be null");
    Objects.requireNonNull(vehicle, "vehicle must not be null");
    Objects.requireNonNull(customer, "customer must not be null");
    long days = ChronoUnit.DAYS.between(booking.startDate(), booking.endDate());
    StringBuilder sb = new StringBuilder();
    sb.append("========================================\n");
    sb.append(String.format(Locale.ROOT, "INVOICE #%-6d  Status: %s%n",
        booking.id(), booking.status()));
    sb.append("========================================\n");
    sb.append(String.format(Locale.ROOT, "Customer : %s (License: %s | Tel: %s)%n",
        customer.name(), customer.licenseNo(), customer.phone()));
    sb.append(String.format(Locale.ROOT, "Vehicle  : [%s] %s (%s)%n",
        vehicle.type(), vehicle.model(), vehicle.plate()));
    sb.append(String.format(Locale.ROOT, "Period   : [%s, %s) (%d day(s))%n",
        booking.startDate(), booking.endDate(), days));
    if (booking.startMileageKm() != null) {
      String endKm = booking.endMileageKm() == null ? "-" : booking.endMileageKm().toString();
      sb.append(String.format(Locale.ROOT, "Odometer : %d km -> %s km%n",
          booking.startMileageKm(), endKm));
    }
    sb.append("----------------------------------------\n");
    sb.append(String.format(Locale.ROOT, "Base Quote       : %10s%n",
        new Money(booking.baseQuoteCents()).format()));
    sb.append(String.format(Locale.ROOT, "Security Deposit : %10s%n",
        new Money(booking.depositCents()).format()));
    sb.append(String.format(Locale.ROOT, "Late Fee         : %10s%n",
        new Money(booking.lateFeeCents()).format()));
    sb.append(String.format(Locale.ROOT, "Damage Fee       : %10s%n",
        new Money(booking.damageFeeCents()).format()));
    sb.append(String.format(Locale.ROOT, "Cancellation Fee : %10s%n",
        new Money(booking.cancellationFeeCents()).format()));
    sb.append("----------------------------------------\n");
    sb.append(String.format(Locale.ROOT, "TOTAL CHARGED    : %10s%n",
        new Money(booking.totalChargedCents()).format()));
    if (!booking.notes().isBlank()) {
      sb.append("Notes            : ").append(booking.notes()).append('\n');
    }
    sb.append("========================================");
    return sb.toString();
  }

  private static long scalePercent(long cents, int percent) {
    return BigDecimal.valueOf(cents)
        .multiply(BigDecimal.valueOf(percent))
        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
        .longValueExact();
  }
}
