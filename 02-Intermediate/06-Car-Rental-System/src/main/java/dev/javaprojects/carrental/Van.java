package dev.javaprojects.carrental;

/** Cargo/utility van tier ($95.00/day, $350.00 deposit). */
public final class Van extends Vehicle {
  /** Base daily rate in cents. */
  public static final long DAILY_RATE_CENTS = 9500L;

  /** Security deposit in cents. */
  public static final long DEPOSIT_CENTS = 35000L;

  /** Creates a cargo van instance. */
  public Van(long id, String plate, String model, int mileageKm) {
    super(id, plate, model, mileageKm);
  }

  @Override
  public VehicleType type() {
    return VehicleType.VAN;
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
