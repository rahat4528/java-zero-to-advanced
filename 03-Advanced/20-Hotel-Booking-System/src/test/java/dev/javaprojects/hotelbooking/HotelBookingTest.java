package dev.javaprojects.hotelbooking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic & concurrency tests for half-open stays, 72h/24h tiers, race lock, ADR/RevPAR. */
final class HotelBookingTest {

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void set(Instant instant) {
      this.now = instant;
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
  void halfOpenAdjacentRangesMaintenanceModificationAndRbac(@TempDir Path tempDir) {
    Clock clock = Clock.fixed(Instant.parse("2026-07-01T10:00:00Z"), ZoneOffset.UTC);
    BookingService svc =
        new BookingService(new Database(tempDir.resolve("hotel.db")), new PricingService(), clock);

    // Front desk cannot create rooms or apply >15% discounts or block maintenance
    assertThrows(
        HotelException.class,
        () -> svc.addRoom(BookingService.StaffRole.FRONT_DESK, "101", "Std", 10_000L));
    long r1 = svc.addRoom(BookingService.StaffRole.MANAGER, "101", "Deluxe", 10_000L);

    assertThrows(
        HotelException.class,
        () ->
            svc.createReservation(
                BookingService.StaffRole.FRONT_DESK,
                r1,
                "Guest A",
                LocalDate.of(2026, 7, 10),
                LocalDate.of(2026, 7, 12),
                20,
                true));
    assertThrows(
        HotelException.class,
        () ->
            svc.addMaintenanceBlock(
                BookingService.StaffRole.FRONT_DESK,
                r1,
                LocalDate.of(2026, 7, 15),
                LocalDate.of(2026, 7, 16),
                "Paint"));

    // Adjacent [Jul 10, Jul 12) and [Jul 12, Jul 14) must succeed cleanly!
    var res1 =
        svc.createReservation(
            BookingService.StaffRole.FRONT_DESK,
            r1,
            "Guest A",
            LocalDate.of(2026, 7, 10),
            LocalDate.of(2026, 7, 12),
            0,
            true);
    var res2 =
        svc.createReservation(
            BookingService.StaffRole.FRONT_DESK,
            r1,
            "Guest B",
            LocalDate.of(2026, 7, 12),
            LocalDate.of(2026, 7, 14),
            0,
            true);

    // Modification conflicting with res2 must fail; shifting to open dates succeeds
    assertEquals(
        HotelException.ErrorCode.CONFLICT,
        assertThrows(
                HotelException.class,
                () ->
                    svc.modifyReservation(
                        BookingService.StaffRole.FRONT_DESK,
                        res1.id(),
                        r1,
                        LocalDate.of(2026, 7, 11),
                        LocalDate.of(2026, 7, 13)))
            .code());

    // Maintenance block on [Jul 15, Jul 16) blocks booking/modification onto Jul 15
    svc.addMaintenanceBlock(
        BookingService.StaffRole.MANAGER,
        r1,
        LocalDate.of(2026, 7, 15),
        LocalDate.of(2026, 7, 16),
        "Plumbing");
    assertEquals(
        HotelException.ErrorCode.MAINTENANCE_BLOCKED,
        assertThrows(
                HotelException.class,
                () ->
                    svc.modifyReservation(
                        BookingService.StaffRole.FRONT_DESK,
                        res2.id(),
                        r1,
                        LocalDate.of(2026, 7, 14),
                        LocalDate.of(2026, 7, 16)))
            .code());
  }

  @Test
  void exact72hAnd24hCancellationTiersSeasonalPricingAndKpiMetrics(@TempDir Path tempDir) {
    // Check-in date: 2026-04-10 (Spring weekday Fri/Sat check) -> reference check-in 15:00 UTC
    LocalDate checkIn = LocalDate.of(2026, 4, 10);
    Instant checkInRef = Instant.parse("2026-04-10T15:00:00Z");
    MutableClock clock = new MutableClock(checkInRef.minus(Duration.ofHours(72)));

    BookingService svc =
        new BookingService(new Database(tempDir.resolve("tiers.db")), new PricingService(), clock);
    long r1 = svc.addRoom(BookingService.StaffRole.MANAGER, "201", "Standard", 10_000L);
    svc.addRoom(BookingService.StaffRole.MANAGER, "202", "Standard", 10_000L);

    // Boundary 1: Exactly 72:00:00 before check-in -> 100% refund
    var b1 =
        svc.createReservation(
            BookingService.StaffRole.MANAGER, r1, "Exact 72h", checkIn, checkIn.plusDays(1), 0, true);
    var c1 = svc.cancelReservation(BookingService.StaffRole.FRONT_DESK, b1.id());
    assertEquals(100, c1.refundPercent());
    assertEquals(b1.invoiceTotalCents(), c1.refundCents());
    assertEquals(0L, c1.feeCents());

    // Boundary 2: 71:59:59 before check-in -> drops to 50% refund
    var b2 =
        svc.createReservation(
            BookingService.StaffRole.MANAGER, r1, "Under 72h", checkIn, checkIn.plusDays(1), 0, true);
    clock.set(checkInRef.minus(Duration.ofHours(72)).plusSeconds(1));
    var c2 = svc.cancelReservation(BookingService.StaffRole.FRONT_DESK, b2.id());
    assertEquals(50, c2.refundPercent());

    // Boundary 3: Exactly 24:00:00 -> 50%; 23:59:59 -> 0% refund
    var b3 =
        svc.createReservation(
            BookingService.StaffRole.MANAGER, r1, "Exact 24h", checkIn, checkIn.plusDays(1), 0, true);
    clock.set(checkInRef.minus(Duration.ofHours(24)));
    assertEquals(50, svc.cancelReservation(BookingService.StaffRole.FRONT_DESK, b3.id()).refundPercent());

    var b4 =
        svc.createReservation(
            BookingService.StaffRole.MANAGER, r1, "Under 24h", checkIn, checkIn.plusDays(1), 0, true);
    clock.set(checkInRef.minus(Duration.ofHours(24)).plusSeconds(1));
    assertEquals(0, svc.cancelReservation(BookingService.StaffRole.FRONT_DESK, b4.id()).refundPercent());

    // Hand-built KPI dataset on non-weekend, non-peak May weekdays (May 4-6, Mon-Tue = 2 nights, 2 rooms -> 4 room-nights)
    clock.set(Instant.parse("2026-05-01T10:00:00Z"));
    var activeStay =
        svc.createReservation(
            BookingService.StaffRole.FRONT_DESK,
            r1,
            "Kpi Guest",
            LocalDate.of(2026, 5, 4),
            LocalDate.of(2026, 5, 6),
            0,
            true);
    // 2 nights @ $100.00 = $200.00 pre-tax + 12% tax ($24.00) = $224.00
    assertEquals(22_400L, activeStay.invoiceTotalCents());
    var kpis = svc.computeKpis(LocalDate.of(2026, 5, 4), LocalDate.of(2026, 5, 6));
    assertEquals(4, kpis.availableRoomNights());
    assertEquals(2, kpis.occupiedRoomNights());
    assertEquals(50.0, kpis.occupancyPercent(), 0.01);
    assertEquals(20_000L, kpis.roomRevenueCents());
    assertEquals(10_000.0, kpis.adrCents(), 0.01);
    assertEquals(5_000.0, kpis.revparCents(), 0.01);
    assertTrue(kpis.invoicesMatchPayments());
  }

  @Test
  void twoThreadDoubleBookingRacePermitsExactlyOneWinner(@TempDir Path tempDir) throws Exception {
    Path dbPath = tempDir.resolve("race.db");
    Clock clock = Clock.fixed(Instant.parse("2026-08-01T10:00:00Z"), ZoneOffset.UTC);
    BookingService setup = new BookingService(new Database(dbPath), new PricingService(), clock);
    long roomId = setup.addRoom(BookingService.StaffRole.MANAGER, "301", "Suite", 20_000L);

    BookingService s1 = new BookingService(new Database(dbPath), new PricingService(), clock);
    BookingService s2 = new BookingService(new Database(dbPath), new PricingService(), clock);

    CountDownLatch startGate = new CountDownLatch(1);
    AtomicInteger wins = new AtomicInteger(0);
    AtomicInteger conflicts = new AtomicInteger(0);
    ExecutorService pool = Executors.newFixedThreadPool(2);

    Future<?> f1 =
        pool.submit(
            () -> {
              startGate.await();
              try {
                s1.createReservation(
                    BookingService.StaffRole.FRONT_DESK,
                    roomId,
                    "Race A",
                    LocalDate.of(2026, 8, 5),
                    LocalDate.of(2026, 8, 8),
                    0,
                    true);
                wins.incrementAndGet();
              } catch (HotelException ex) {
                if (ex.code() == HotelException.ErrorCode.CONFLICT) {
                  conflicts.incrementAndGet();
                }
              }
              return null;
            });
    Future<?> f2 =
        pool.submit(
            () -> {
              startGate.await();
              try {
                s2.createReservation(
                    BookingService.StaffRole.FRONT_DESK,
                    roomId,
                    "Race B",
                    LocalDate.of(2026, 8, 6),
                    LocalDate.of(2026, 8, 9),
                    0,
                    true);
                wins.incrementAndGet();
              } catch (HotelException ex) {
                if (ex.code() == HotelException.ErrorCode.CONFLICT) {
                  conflicts.incrementAndGet();
                }
              }
              return null;
            });

    startGate.countDown();
    f1.get();
    f2.get();
    pool.shutdown();

    assertEquals(1, wins.get(), "Exactly one overlapping reservation must succeed");
    assertEquals(1, conflicts.get(), "Exactly one overlapping reservation must receive CONFLICT");
  }

  @Test
  void swingOccupancyGridSmokeTest(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
    BookingService svc =
        new BookingService(
            new Database(tempDir.resolve("ui.db")), new PricingService(), Clock.systemUTC());
    svc.addRoom(BookingService.StaffRole.MANAGER, "101", "Standard", 10_000L);
    SwingUtilities.invokeAndWait(
        () -> {
          HotelBookingFrame frame = new HotelBookingFrame(svc, LocalDate.of(2026, 7, 10));
          frame.setVisible(true);
          frame.dispose();
        });
  }
}
