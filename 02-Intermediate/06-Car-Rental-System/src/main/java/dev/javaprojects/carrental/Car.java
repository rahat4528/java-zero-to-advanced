package dev.javaprojects.carrental;

/** Passenger sedan vehicle tier ($60.00/day, $200.00 deposit). */
public final class Car extends Vehicle {
  /** Base daily rate in cents. */
  public static final long DAILY_RATE_CENTS = 6000L;

  /** Security deposit in cents. */
  public static final long DEPOSIT_CENTS = 20000L;

  /** Creates a passenger car instance. */
  public Car(long id, String plate, String model, int mileageKm) {
    super(id, plate, model, mileageKm);
  }

  @Override
  public VehicleType type() {
    return VehicleType.CAR;
  }

  @Override
  public long dailyRateCents() {
    return DAILY_RATE_CENTS;
  }

  @Override
  public long depositCents() {
    return DEPOSIT_CENTS;
  }
}
