package dev.javaprojects.carrental;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Coordinates rental availability checks, polymorphic pricing, atomic bookings/returns, and
 * time-tiered cancellations backed by SQLite repositories.
 */
public final class BookingService {
  private final Database database;
  private final VehicleRepository vehicleRepository;
  private final CustomerRepository customerRepository;
  private final BookingRepository bookingRepository;
  private final AvailabilityService availabilityService;
  private final PricingEngine pricingEngine;
  private final Clock clock;

  /** Constructs the booking service with injected repositories and UTC {@code clock}. */
  public BookingService(Database database, Clock clock) {
    this.database = Objects.requireNonNull(database, "database must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.vehicleRepository = new VehicleRepository(database);
    this.customerRepository = new CustomerRepository(database);
    this.bookingRepository = new BookingRepository(database);
    this.availabilityService =
        new AvailabilityService(vehicleRepository, bookingRepository);
    this.pricingEngine = new PricingEngine();
  }

  /** Registers a new fleet vehicle. */
  public Vehicle addVehicle(VehicleType type, String plate, String model, int mileageKm) {
    return vehicleRepository.create(type, plate, model, mileageKm);
  }

  /** Lists all vehicles in the fleet. */
  public List<Vehicle> listVehicles() {
    return vehicleRepository.findAll();
  }

  /** Registers a new rental customer. */
  public Customer addCustomer(String licenseNo, String name, String phone) {
    return customerRepository.create(licenseNo, name, phone);
  }

  /** Lists all registered customers. */
  public List<Customer> listCustomers() {
    return customerRepository.findAll();
  }

  /** Lists vehicles available across half-open date interval {@code [startDate, endDate)}. */
  public List<Vehicle> findAvailableVehicles(LocalDate startDate, LocalDate endDate) {
    return availabilityService.findAvailableVehicles(startDate, endDate);
  }

  /** Computes a quote breakdown without creating a persisted reservation. */
  public PricingEngine.PriceBreakdown quote(
      long vehicleId, LocalDate startDate, LocalDate endDate) {
    Vehicle vehicle =
        vehicleRepository
            .findById(vehicleId)
            .orElseThrow(() -> new RentalException("Vehicle not found: #" + vehicleId));
    return pricingEngine.calculateQuote(vehicle, startDate, endDate);
  }

  /**
   * Reserves {@code vehicleId} for {@code customerId} across half-open {@code [startDate,
   * endDate)}, rejecting any overlap against active bookings inside an atomic transaction.
   */
  public Booking createBooking(
      long vehicleId, long customerId, LocalDate startDate, LocalDate endDate) {
    Objects.requireNonNull(startDate, "startDate must not be null");
    Objects.requireNonNull(endDate, "endDate must not be null");
    if (!endDate.isAfter(startDate)) {
      throw new RentalException("End date must be strictly after start date");
    }

    return database.inTransaction(
        conn -> {
          Vehicle vehicle =
              vehicleRepository
                  .findByIdInConn(conn, vehicleId)
                  .orElseThrow(() -> new RentalException("Vehicle not found: #" + vehicleId));
          if (customerRepository.findByIdInConn(conn, customerId).isEmpty()) {
            throw new RentalException("Customer not found: #" + customerId);
          }

          List<Booking> active = bookingRepository.findActiveByVehicleInConn(conn, vehicleId);
          for (Booking existing : active) {
            if (AvailabilityService.intervalsOverlap(
                startDate, endDate, existing.startDate(), existing.endDate())) {
              throw new RentalException(
                  "Vehicle "
                      + vehicle.plate()
                      + " is already booked during ["
                      + existing.startDate()
                      + ", "
                      + existing.endDate()
                      + ")");
            }
          }

          PricingEngine.PriceBreakdown quote =
              pricingEngine.calculateQuote(vehicle, startDate, endDate);
          Booking draft =
              new Booking(
                  0L,
                  vehicleId,
                  customerId,
                  startDate,
                  endDate,
                  BookingStatus.BOOKED,
                  quote.finalQuoteCents(),
                  vehicle.depositCents(),
                  0L,
                  0L,
                  0L,
                  quote.finalQuoteCents(),
                  clock.instant(),
                  vehicle.mileageKm(),
                  null,
                  "");
          return bookingRepository.insertBookedInConn(conn, draft);
        });
  }

  /**
   * Completes vehicle return, updating fleet odometer reading, computing 150%/day late penalties,
   * recording damage charges, and settling final booking amount inside one transaction.
   */
  public Booking returnVehicle(
      long bookingId,
      LocalDate actualReturnDate,
      int endMileageKm,
      long damageFeeCents,
      String notes) {
    Objects.requireNonNull(actualReturnDate, "actualReturnDate must not be null");
    if (damageFeeCents < 0L) {
      throw new RentalException("Damage fee cannot be negative");
    }

    return database.inTransaction(
        conn -> {
          Booking booking =
              bookingRepository
                  .findByIdInConn(conn, bookingId)
                  .orElseThrow(() -> new RentalException("Booking not found: #" + bookingId));
          if (booking.status() != BookingStatus.BOOKED) {
            throw new RentalException(
                "Only active BOOKED reservations can be returned (status: "
                    + booking.status()
                    + ")");
          }
          Vehicle vehicle =
              vehicleRepository
                  .findByIdInConn(conn, booking.vehicleId())
                  .orElseThrow(
                      () -> new RentalException("Vehicle missing: #" + booking.vehicleId()));
          int baselineKm =
              booking.startMileageKm() != null ? booking.startMileageKm() : vehicle.mileageKm();
          if (endMileageKm < baselineKm) {
            throw new RentalException(
                "Return mileage (" + endMileageKm + ") cannot be less than start (" + baselineKm
                    + ")");
          }

          long lateFee =
              pricingEngine.calculateLateFeeCents(vehicle, booking.endDate(), actualReturnDate);
          long totalCharged =
              Math.addExact(
                  Math.addExact(booking.baseQuoteCents(), lateFee), damageFeeCents);
          bookingRepository.updateSettlementInConn(
              conn,
              bookingId,
              BookingStatus.RETURNED,
              lateFee,
              damageFeeCents,
              0L,
              totalCharged,
              endMileageKm,
              notes);
          vehicleRepository.updateMileageInConn(conn, vehicle.id(), endMileageKm);
          return bookingRepository
              .findByIdInConn(conn, bookingId)
              .orElseThrow(() -> new RentalException("Failed reloading returned booking"));
        });
  }

  /**
   * Cancels an active reservation according to {@code clock.instant()}: full refund {@code >=48h}
   * prior to start date, otherwise charges one base daily rate.
   */
  public Booking cancelBooking(long bookingId, String reason) {
    return database.inTransaction(
        conn -> {
          Booking booking =
              bookingRepository
                  .findByIdInConn(conn, bookingId)
                  .orElseThrow(() -> new RentalException("Booking not found: #" + bookingId));
          if (booking.status() != BookingStatus.BOOKED) {
            throw new RentalException(
                "Booking #" + bookingId + " cannot be cancelled in state " + booking.status());
          }
          Vehicle vehicle =
              vehicleRepository
                  .findByIdInConn(conn, booking.vehicleId())
                  .orElseThrow(
                      () -> new RentalException("Vehicle missing: #" + booking.vehicleId()));
          long cancelFee =
              pricingEngine.calculateCancellationFeeCents(
                  vehicle, booking.startDate(), clock.instant());
          bookingRepository.updateSettlementInConn(
              conn,
              bookingId,
              BookingStatus.CANCELLED,
              0L,
              0L,
              cancelFee,
              cancelFee,
              null,
              reason == null || reason.isBlank() ? "Cancelled" : reason);
          return bookingRepository
              .findByIdInConn(conn, bookingId)
              .orElseThrow(() -> new RentalException("Failed reloading cancelled booking"));
        });
  }

  /** Lists all reservations across all statuses. */
  public List<Booking> listBookings() {
    return bookingRepository.findAll();
  }

  /** Builds a printable text invoice for booking {@code bookingId}. */
  public String generateInvoice(long bookingId) {
    Booking booking =
        bookingRepository
            .findById(bookingId)
            .orElseThrow(() -> new RentalException("Booking not found: #" + bookingId));
    Vehicle vehicle =
        vehicleRepository
            .findById(booking.vehicleId())
            .orElseThrow(() -> new RentalException("Vehicle missing: #" + booking.vehicleId()));
    Customer customer =
        customerRepository
            .findById(booking.customerId())
            .orElseThrow(() -> new RentalException("Customer missing: #" + booking.customerId()));
    return pricingEngine.buildTextInvoice(booking, vehicle, customer);
  }
}
