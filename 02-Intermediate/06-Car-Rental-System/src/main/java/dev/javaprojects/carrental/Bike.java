package dev.javaprojects.carrental;

/** Motorbike / commuter two-wheeler tier ($25.00/day, $75.00 deposit). */
public final class Bike extends Vehicle {
  /** Base daily rate in cents. */
  public static final long DAILY_RATE_CENTS = 2500L;

  /** Security deposit in cents. */
  public static final long DEPOSIT_CENTS = 7500L;

  /** Creates a motorbike instance. */
  public Bike(long id, String plate, String model, int mileageKm) {
    super(id, plate, model, mileageKm);
  }

  @Override
  public VehicleType type() {
    return VehicleType.BIKE;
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
