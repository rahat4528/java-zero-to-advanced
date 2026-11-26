package dev.javaprojects.carrental;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Scanner;

/** Console menu controller handling rental operations with clean validation. */
public final class Menu {
  private final BookingService service;
  private final Scanner in;
  private final PrintStream out;

  /** Constructs a console controller bound to {@code service}, input scanner, and output stream. */
  public Menu(BookingService service, Scanner in, PrintStream out) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.in = Objects.requireNonNull(in, "in must not be null");
    this.out = Objects.requireNonNull(out, "out must not be null");
  }

  /** Runs the interactive CLI menu loop until EOF or option {@code 0}. */
  public void run() {
    out.println("=== Car Rental System ===");
    while (true) {
      printMenu();
      out.print("Select option: ");
      if (!in.hasNextLine()) {
        break;
      }
      String choice = in.nextLine().trim();
      try {
        switch (choice) {
          case "1" -> addVehicle();
          case "2" -> listVehicles();
          case "3" -> addCustomer();
          case "4" -> searchAvailable();
          case "5" -> bookVehicle();
          case "6" -> returnVehicle();
          case "7" -> cancelBooking();
          case "8" -> printInvoice();
          case "0" -> {
            out.println("Goodbye.");
            return;
          }
          default -> out.println("Unknown option: " + choice);
        }
      } catch (RentalException ex) {
        out.println("Error: " + ex.getMessage());
      }
    }
  }

  private void printMenu() {
    out.println();
    out.println("1. Add Vehicle (CAR/BIKE/VAN)   2. List Fleet");
    out.println("3. Register Customer            4. Search Available Vehicles");
    out.println("5. Create Booking               6. Return Vehicle");
    out.println("7. Cancel Booking               8. Print Invoice");
    out.println("0. Exit");
  }

  private void addVehicle() {
    String rawType = prompt("Type (CAR/BIKE/VAN): ").toUpperCase(Locale.ROOT);
    VehicleType type;
    try {
      type = VehicleType.valueOf(rawType);
    } catch (IllegalArgumentException ex) {
      throw new RentalException("Unknown vehicle type (expected CAR, BIKE, or VAN): " + rawType,
          ex);
    }
    String plate = prompt("Plate: ");
    String model = prompt("Model: ");
    int mileage = parseInt(prompt("Odometer (km): "));
    Vehicle v = service.addVehicle(type, plate, model, mileage);
    out.printf(
        Locale.ROOT,
        "Added #%d [%s] %s (%s) Rate=%s/day Deposit=%s%n",
        v.id(),
        v.type(),
        v.model(),
        v.plate(),
        new Money(v.dailyRateCents()).format(),
        new Money(v.depositCents()).format());
  }

  private void listVehicles() {
    List<Vehicle> list = service.listVehicles();
    if (list.isEmpty()) {
      out.println("No vehicles in fleet.");
      return;
    }
    for (Vehicle v : list) {
      out.printf(
          Locale.ROOT,
          "#%-3d | %-4s | %-10s | %-20s | %7d km | %s/day%n",
          v.id(),
          v.type(),
          v.plate(),
          v.model(),
          v.mileageKm(),
          new Money(v.dailyRateCents()).format());
    }
  }

  private void addCustomer() {
    String license = prompt("Driver License #: ");
    String name = prompt("Full Name: ");
    String phone = prompt("Phone: ");
    Customer c = service.addCustomer(license, name, phone);
    out.printf(Locale.ROOT, "Registered Customer #%d: %s (%s)%n", c.id(), c.name(), c.licenseNo());
  }

  private void searchAvailable() {
    LocalDate start = parseDate(prompt("Start date (YYYY-MM-DD): "));
    LocalDate end = parseDate(prompt("End date (YYYY-MM-DD): "));
    List<Vehicle> available = service.findAvailableVehicles(start, end);
    out.println("Available vehicles for [" + start + ", " + end + "):");
    for (Vehicle v : available) {
      out.printf(
          Locale.ROOT,
          " - #%d [%s] %s (%s) @ %s/day%n",
          v.id(),
          v.type(),
          v.model(),
          v.plate(),
          new Money(v.dailyRateCents()).format());
    }
  }

  private void bookVehicle() {
    long vid = parseLong(prompt("Vehicle ID: "));
    long cid = parseLong(prompt("Customer ID: "));
    LocalDate start = parseDate(prompt("Start date (YYYY-MM-DD): "));
    LocalDate end = parseDate(prompt("End date (YYYY-MM-DD): "));
    Booking b = service.createBooking(vid, cid, start, end);
    out.println("Created booking #" + b.id());
    out.println(service.generateInvoice(b.id()));
  }

  private void returnVehicle() {
    long bid = parseLong(prompt("Booking ID: "));
    LocalDate actualEnd = parseDate(prompt("Actual return date (YYYY-MM-DD): "));
    int endKm = parseInt(prompt("End odometer (km): "));
    long damageCents = parseMoneyCents(prompt("Damage fee ($ decimal, 0 if none): "));
    String notes = prompt("Condition notes: ");
    service.returnVehicle(bid, actualEnd, endKm, damageCents, notes);
    out.println(service.generateInvoice(bid));
  }

  private void cancelBooking() {
    long bid = parseLong(prompt("Booking ID: "));
    String reason = prompt("Reason: ");
    service.cancelBooking(bid, reason);
    out.println(service.generateInvoice(bid));
  }

  private void printInvoice() {
    long bid = parseLong(prompt("Booking ID: "));
    out.println(service.generateInvoice(bid));
  }

  private String prompt(String label) {
    out.print(label);
    return in.hasNextLine() ? in.nextLine().trim() : "";
  }

  private static LocalDate parseDate(String raw) {
    try {
      return LocalDate.parse(raw.trim());
    } catch (DateTimeParseException ex) {
      throw new RentalException("Invalid ISO date (expected YYYY-MM-DD): " + raw, ex);
    }
  }

  private static int parseInt(String raw) {
    try {
      return Integer.parseInt(raw.trim());
    } catch (NumberFormatException ex) {
      throw new RentalException("Expected integer, got: " + raw, ex);
    }
  }

  private static long parseLong(String raw) {
    try {
      return Long.parseLong(raw.trim());
    } catch (NumberFormatException ex) {
      throw new RentalException("Expected numeric ID, got: " + raw, ex);
    }
  }

  private static long parseMoneyCents(String raw) {
    if (raw == null || raw.isBlank()) {
      return 0L;
    }
    try {
      BigDecimal bd = new BigDecimal(raw.trim());
      if (bd.scale() > 2 || bd.signum() < 0) {
        throw new RentalException("Damage fee must be non-negative with <= 2 decimals");
      }
      return bd.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
    } catch (NumberFormatException | ArithmeticException ex) {
      throw new RentalException("Invalid currency amount: " + raw, ex);
    }
  }
}
