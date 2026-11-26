package dev.javaprojects.carrental;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class CarRentalTest {
  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void set(Instant next) {
      this.now = next;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  void testsOverlapMatrixForHalfOpenDateRanges() {
    LocalDate baseStart = LocalDate.of(2026, 6, 10);
    LocalDate baseEnd = LocalDate.of(2026, 6, 15);

    // Touching before/after -> allowed
    assertFalse(
        AvailabilityService.intervalsOverlap(
            LocalDate.of(2026, 6, 5), baseStart, baseStart, baseEnd));
    assertFalse(
        AvailabilityService.intervalsOverlap(
            baseEnd, LocalDate.of(2026, 6, 20), baseStart, baseEnd));

    // Contained inside -> overlaps
    assertTrue(
        AvailabilityService.intervalsOverlap(
            LocalDate.of(2026, 6, 11), LocalDate.of(2026, 6, 14), baseStart, baseEnd));

    // Spanning across -> overlaps
    assertTrue(
        AvailabilityService.intervalsOverlap(
            LocalDate.of(2026, 6, 8), LocalDate.of(2026, 6, 18), baseStart, baseEnd));

    // Identical -> overlaps
    assertTrue(AvailabilityService.intervalsOverlap(baseStart, baseEnd, baseStart, baseEnd));

    // Partial left/right edge overlap
    assertTrue(
        AvailabilityService.intervalsOverlap(
            LocalDate.of(2026, 6, 8), LocalDate.of(2026, 6, 12), baseStart, baseEnd));
    assertTrue(
        AvailabilityService.intervalsOverlap(
            LocalDate.of(2026, 6, 13), LocalDate.of(2026, 6, 18), baseStart, baseEnd));
  }

  @Test
  void verifiesPolymorphicRatesWeekendSurchargeWeeklyDiscountBoundaryAndLateFee() {
    Vehicle car = new Car(1L, "CAR-1", "Sedan", 1000);
    Vehicle bike = new Bike(2L, "BIKE-1", "Commuter", 500);
    Vehicle van = new Van(3L, "VAN-1", "Sprinter", 5000);

    assertEquals(6000L, car.dailyRateCents());
    assertEquals(20000L, car.depositCents());
    assertEquals(2500L, bike.dailyRateCents());
    assertEquals(7500L, bike.depositCents());
    assertEquals(9500L, van.dailyRateCents());
    assertEquals(35000L, van.depositCents());

    PricingEngine pricing = new PricingEngine();

    // Weekend surcharge check: Fri 2026-07-10 -> Mon 2026-07-13 (Fri $60 + Sat $66 + Sun $66 =
    // $192.00)
    PricingEngine.PriceBreakdown friToMon =
        pricing.calculateQuote(car, LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 13));
    assertEquals(3L, friToMon.totalDays());
    assertEquals(2, friToMon.weekendDays());
    assertEquals(19200L, friToMon.finalQuoteCents());
    assertEquals(0L, friToMon.discountCents());

    // Bike weekend rounding check: Sat 2026-07-11 (2500 * 1.10 = 2750)
    PricingEngine.PriceBreakdown bikeWeekend =
        pricing.calculateQuote(bike, LocalDate.of(2026, 7, 11), LocalDate.of(2026, 7, 12));
    assertEquals(2750L, bikeWeekend.finalQuoteCents());

    // Discount boundary: 6 days Mon 2026-07-06 .. Sun 2026-07-12 (5 weekdays + Sat) -> no 10% off
    // Wait: Mon..Sat is 6 days (Mon..Fri = 5*6000 + Sat = 6600 = 36600)
    PricingEngine.PriceBreakdown sixDays =
        pricing.calculateQuote(car, LocalDate.of(2026, 7, 6), LocalDate.of(2026, 7, 12));
    assertEquals(6L, sixDays.totalDays());
    assertEquals(0L, sixDays.discountCents());
    assertEquals(36600L, sixDays.finalQuoteCents());

    // 7 days Mon 2026-07-06 .. Mon 2026-07-13 (5 weekdays 30000 + 2 weekend 13200 = 43200; -10% =
    // 38880)
    PricingEngine.PriceBreakdown sevenDays =
        pricing.calculateQuote(car, LocalDate.of(2026, 7, 6), LocalDate.of(2026, 7, 13));
    assertEquals(7L, sevenDays.totalDays());
    assertEquals(4320L, sevenDays.discountCents());
    assertEquals(38880L, sevenDays.finalQuoteCents());

    // Late fee: 2 late days on Car ($60 * 150% = $90/day -> $180.00)
    assertEquals(
        0L,
        pricing.calculateLateFeeCents(car, LocalDate.of(2026, 7, 13), LocalDate.of(2026, 7, 13)));
    assertEquals(
        18000L,
        pricing.calculateLateFeeCents(car, LocalDate.of(2026, 7, 13), LocalDate.of(2026, 7, 15)));
  }

  @Test
  void testsPersistenceOverlapRejectionCancellationTiersAndReturnInvoice() {
    MutableClock clock = new MutableClock(Instant.parse("2026-08-01T00:00:00Z"));
    try (Database db = Database.openInMemory()) {
      BookingService service = new BookingService(db, clock);
      Vehicle van = service.addVehicle(VehicleType.VAN, "VN-77", "Transit", 12000);
      Customer c1 = service.addCustomer("LIC-1", "Mia Patel", "555-1001");
      Customer c2 = service.addCustomer("LIC-2", "Noah Kim", "555-1002");

      LocalDate start = LocalDate.of(2026, 8, 10); // Start 2026-08-10T00:00:00Z
      LocalDate end = LocalDate.of(2026, 8, 13);   // Mon..Thu (3 weekdays @ $95 = $285.00)
      Booking b1 = service.createBooking(van.id(), c1.id(), start, end);
      assertEquals(28500L, b1.baseQuoteCents());

      // Overlapping booking for same vehicle rejected
      assertThrows(
          RentalException.class,
          () ->
              service.createBooking(
                  van.id(), c2.id(), LocalDate.of(2026, 8, 11), LocalDate.of(2026, 8, 14)));

      // Touching booking starting at 2026-08-13 succeeds
      Booking b2 =
          service.createBooking(
              van.id(), c2.id(), LocalDate.of(2026, 8, 13), LocalDate.of(2026, 8, 15));

      // Cancel b2 exactly 48h prior to 2026-08-13T00:00:00Z -> free refund ($0.00)
      clock.set(Instant.parse("2026-08-11T00:00:00Z"));
      Booking cancelledFree = service.cancelBooking(b2.id(), "Plans changed");
      assertEquals(BookingStatus.CANCELLED, cancelledFree.status());
      assertEquals(0L, cancelledFree.cancellationFeeCents());
      assertEquals(0L, cancelledFree.totalChargedCents());

      // Cancelled slot frees vehicle -> re-book 2026-08-13..15 and cancel at 47h 59m -> 1 day fee
      Booking b3 =
          service.createBooking(
              van.id(), c2.id(), LocalDate.of(2026, 8, 13), LocalDate.of(2026, 8, 15));
      clock.set(Instant.parse("2026-08-11T00:01:00Z"));
      Booking cancelledLate = service.cancelBooking(b3.id(), "Last minute cancel");
      assertEquals(9500L, cancelledLate.cancellationFeeCents());
      assertEquals(9500L, cancelledLate.totalChargedCents());

      // Return b1 1 day late (150% of $95 = $142.50) + $50.00 damage -> total = 28500 + 14250 +
      // 5000 = 47750 ($477.50)
      Booking returned =
          service.returnVehicle(
              b1.id(), LocalDate.of(2026, 8, 14), 12450, 5000L, "Scratch on side panel");
      assertEquals(BookingStatus.RETURNED, returned.status());
      assertEquals(14250L, returned.lateFeeCents());
      assertEquals(5000L, returned.damageFeeCents());
      assertEquals(47750L, returned.totalChargedCents());

      List<Vehicle> updatedFleet = service.listVehicles();
      assertEquals(12450, updatedFleet.get(0).mileageKm());

      String invoice = service.generateInvoice(b1.id());
      assertTrue(invoice.contains("$285.00"));
      assertTrue(invoice.contains("$142.50"));
      assertTrue(invoice.contains("$50.00"));
      assertTrue(invoice.contains("$477.50"));
      assertTrue(invoice.contains("12000 km -> 12450 km"));
    }
  }
}
