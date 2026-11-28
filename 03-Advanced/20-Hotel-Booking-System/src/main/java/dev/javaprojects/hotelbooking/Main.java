package dev.javaprojects.hotelbooking;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Locale;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;

/** Entry point supporting Swing occupancy grid launch and headless {@code --demo}. */
public final class Main {
  private Main() {}

  /** CLI and Swing application entry point. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (HotelException ex) {
      System.err.println("Error (" + ex.code() + "): " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    if (args.length == 0) {
      Database db = new Database(Path.of("hotel-booking.db"));
      BookingService svc = new BookingService(db, new PricingService(), Clock.systemUTC());
      if (svc.listRooms().isEmpty()) {
        svc.addRoom(BookingService.StaffRole.MANAGER, "101", "Deluxe", 15_000L);
        svc.addRoom(BookingService.StaffRole.MANAGER, "102", "Standard", 10_000L);
        svc.addRoom(BookingService.StaffRole.MANAGER, "201", "Suite", 24_000L);
      }
      SwingUtilities.invokeLater(
          () -> new HotelBookingFrame(svc, LocalDate.now(Clock.systemUTC())).setVisible(true));
      return;
    }

    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      default ->
          throw new HotelException(HotelException.ErrorCode.VALIDATION, "Unknown option: " + args[0]);
    }
  }

  private static void runDemo() {
    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("hotel-demo-");
      BookingService svc =
          new BookingService(
              new Database(tmp.resolve("hotel.db")), new PricingService(), Clock.systemUTC());
      long r1 = svc.addRoom(BookingService.StaffRole.MANAGER, "101", "Deluxe", 10_000L);
      long r2 = svc.addRoom(BookingService.StaffRole.MANAGER, "102", "Standard", 10_000L);

      // Peak summer + Fri/Sat + adjacent [10,12) and [12,14) check-in/out
      var b1 =
          svc.createReservation(
              BookingService.StaffRole.FRONT_DESK,
              r1,
              "Morgan Reid (Fictional)",
              LocalDate.of(2026, 7, 10),
              LocalDate.of(2026, 7, 12),
              10,
              true);
      var b2 =
          svc.createReservation(
              BookingService.StaffRole.FRONT_DESK,
              r1,
              "Jamie Cole (Fictional)",
              LocalDate.of(2026, 7, 12),
              LocalDate.of(2026, 7, 14),
              0,
              true);
      svc.addMaintenanceBlock(
          BookingService.StaffRole.MANAGER,
          r2,
          LocalDate.of(2026, 7, 10),
          LocalDate.of(2026, 7, 11),
          "HVAC inspection");

      BookingService.HotelKpis kpis =
          svc.computeKpis(LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 14));
      System.out.printf(
          Locale.ROOT,
          "BookedIds=[%d,%d] OccupancyPct=%.1f AdrCents=%.1f RevparCents=%.1f Balanced=%s%n",
          b1.id(),
          b2.id(),
          kpis.occupancyPercent(),
          kpis.adrCents(),
          kpis.revparCents(),
          kpis.invoicesMatchPayments());
    } catch (IOException ex) {
      throw new HotelException(HotelException.ErrorCode.STORAGE, "Demo failed", ex);
    } finally {
      deleteTree(tmp);
    }
  }

  private static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                  // Best-effort temp cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar hotel-booking-system-1.0.0.jar [options]
          (no args)    Launch Swing Occupancy Grid & Reservation UI
          --demo       Run half-open range, maintenance lock, pricing, and ADR/RevPAR demo
          -h, --help   Show usage text
        """);
  }
}
