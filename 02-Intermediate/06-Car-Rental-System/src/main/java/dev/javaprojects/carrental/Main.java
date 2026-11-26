package dev.javaprojects.carrental;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Scanner;

/** Entry point for {@code 06-Car-Rental-System} supporting interactive CLI or {@code --demo}. */
public final class Main {
  private Main() {}

  /** Launches interactive menu on SQLite file or runs deterministic {@code --demo}. */
  public static void main(String[] args) {
    boolean demo = false;
    Path dbPath = Path.of("car_rental.db");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--demo" -> demo = true;
        case "--db" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing file path after --db");
            System.exit(1);
            return;
          }
          dbPath = Path.of(args[++i]);
        }
        case "--help", "-h" -> {
          System.out.println("Usage: car-rental [--db car_rental.db] [--demo]");
          return;
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    try (Database db = Database.openFile(dbPath);
        Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      BookingService service = new BookingService(db, Clock.systemUTC());
      new Menu(service, scanner, System.out).run();
    } catch (RentalException ex) {
      System.err.println("Rental error: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static void runDemo() {
    try (Database db = Database.openInMemory()) {
      BookingService service = new BookingService(db, Clock.systemUTC());
      Vehicle car = service.addVehicle(VehicleType.CAR, "ABC-101", "Toyota Camry", 18400);
      service.addVehicle(VehicleType.BIKE, "BK-202", "Honda CB300", 4200);
      Vehicle van = service.addVehicle(VehicleType.VAN, "VN-303", "Ford Transit", 52100);
      Customer alice = service.addCustomer("DL-9001", "Alice Rivera", "+1-555-0102");
      Customer bob = service.addCustomer("DL-9002", "Bob Chen", "+1-555-0199");

      // Weekend booking across Fri-Mon (Fri base, Sat +10%, Sun +10%)
      Booking carBooking =
          service.createBooking(
              car.id(), alice.id(), LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 13));
      service.returnVehicle(
          carBooking.id(), LocalDate.of(2026, 7, 14), 18820, 2500L, "Minor bumper scuff");

      // 7-day van rental earning -10% discount
      Booking vanBooking =
          service.createBooking(
              van.id(), bob.id(), LocalDate.of(2026, 8, 3), LocalDate.of(2026, 8, 10));

      System.out.println(service.generateInvoice(carBooking.id()));
      System.out.println();
      System.out.println(service.generateInvoice(vanBooking.id()));
    }
  }
}
