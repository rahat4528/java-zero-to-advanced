package dev.javaprojects.hotelbooking;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Objects;

/** Computes seasonal/weekend rates, taxes, discounts, and 72:00/24:00 cancellation tiers. */
public final class PricingService {
  public static final int DEFAULT_TAX_PERCENT = 12;
  public static final int CHECK_IN_HOUR_UTC = 15;

  /** Itemized quote for a half-open {@code [checkIn, checkOut)} stay. */
  public record PriceBreakdown(
      long roomSubtotalCents,
      long discountCents,
      long taxCents,
      long totalInvoiceCents,
      int nights) {}

  /** Cancellation fee and refundable amount computed at cancel time against check-in deadline. */
  public record CancellationQuote(
      int refundPercent, long refundCents, long feeCents, long hoursUntilCheckIn) {}

  /** Computes itemized total invoice over {@code [checkIn, checkOut)}. */
  public PriceBreakdown calculateStay(
      long baseNightlyRateCents,
      LocalDate checkIn,
      LocalDate checkOut,
      int discountPercent) {
    Objects.requireNonNull(checkIn, "checkIn");
    Objects.requireNonNull(checkOut, "checkOut");
    if (!checkOut.isAfter(checkIn)) {
      throw new HotelException(
          HotelException.ErrorCode.VALIDATION, "Check-out date must be strictly after check-in.");
    }
    if (discountPercent < 0 || discountPercent > 100) {
      throw new HotelException(
          HotelException.ErrorCode.VALIDATION, "Discount percent must be 0..100.");
    }

    long roomSubtotal = 0L;
    int nights = 0;
    for (LocalDate day = checkIn; day.isBefore(checkOut); day = day.plusDays(1)) {
      roomSubtotal += nightlyRateCents(baseNightlyRateCents, day);
      nights++;
    }
    long discount = Money.percentOf(roomSubtotal, discountPercent);
    long taxable = Math.max(0L, roomSubtotal - discount);
    long tax = Money.percentOf(taxable, DEFAULT_TAX_PERCENT);
    return new PriceBreakdown(roomSubtotal, discount, tax, taxable + tax, nights);
  }

  /** Computes single-night price applying seasonal multiplier and Fri/Sat +20% weekend surcharge. */
  public static long nightlyRateCents(long baseRateCents, LocalDate stayNight) {
    int month = stayNight.getMonthValue();
    BigDecimal seasonMultiplier =
        switch (month) {
          case 6, 7, 8 -> new BigDecimal("1.25");
          case 12 -> new BigDecimal("1.35");
          default -> BigDecimal.ONE;
        };
    long seasonal = Money.multiplyRounded(baseRateCents, seasonMultiplier);
    return switch (stayNight.getDayOfWeek()) {
      case FRIDAY, SATURDAY -> Money.multiplyRounded(seasonal, new BigDecimal("1.20"));
      default -> seasonal;
    };
  }

  /** Evaluates cancellation tier at exact {@code 72:00} (>=72h: 100%) and {@code 24:00} (>=24h: 50%). */
  public CancellationQuote evaluateCancellation(
      long paidTotalCents, LocalDate checkInDate, Instant cancelAt) {
    Instant checkInAt =
        checkInDate.atTime(CHECK_IN_HOUR_UTC, 0).toInstant(ZoneOffset.UTC);
    Duration remaining = Duration.between(cancelAt, checkInAt);
    long remainingMillis = remaining.toMillis();
    long h72Millis = Duration.ofHours(72).toMillis();
    long h24Millis = Duration.ofHours(24).toMillis();

    int refundPct;
    if (remainingMillis >= h72Millis) {
      refundPct = 100;
    } else if (remainingMillis >= h24Millis) {
      refundPct = 50;
    } else {
      refundPct = 0;
    }

    long refundCents = Money.percentOf(paidTotalCents, refundPct);
    long feeCents = paidTotalCents - refundCents;
    long wholeHours = remaining.toHours();
    return new CancellationQuote(refundPct, refundCents, feeCents, wholeHours);
  }
}
