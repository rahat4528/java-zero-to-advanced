package dev.javaprojects.carrental;

import java.util.Locale;

/**
 * Abstract sealed rental fleet entity defining polymorphic daily rental rates and security deposits
 * across {@link Car}, {@link Bike}, and {@link Van}.
 */
public abstract sealed class Vehicle permits Car, Bike, Van {
  private final long id;
  private final String plate;
  private final String model;
  private final int mileageKm;

  /** Initializes common validated fleet fields. */
  protected Vehicle(long id, String plate, String model, int mileageKm) {
    if (plate == null || plate.isBlank()) {
      throw new RentalException("License plate must not be blank");
    }
    if (model == null || model.isBlank()) {
      throw new RentalException("Vehicle model must not be blank");
    }
    if (mileageKm < 0) {
      throw new RentalException("Mileage cannot be negative");
    }
    this.id = id;
    this.plate = plate.trim().toUpperCase(Locale.ROOT);
    this.model = model.trim();
    this.mileageKm = mileageKm;
  }

  /** Returns the database row identifier. */
  public long id() {
    return id;
  }

  /** Returns the normalized vehicle registration plate. */
  public String plate() {
    return plate;
  }

  /** Returns the vehicle make/model description. */
  public String model() {
    return model;
  }

  /** Returns the recorded odometer reading in kilometers. */
  public int mileageKm() {
    return mileageKm;
  }

  /** Returns the concrete vehicle type discriminator. */
  public abstract VehicleType type();

  /** Returns the polymorphic base daily rental rate in cents. */
  public abstract long dailyRateCents();

  /** Returns the polymorphic refundable security deposit in cents. */
  public abstract long depositCents();

  /** Reconstructs the matching polymorphic subclass from persisted fields. */
  public static Vehicle of(
      long id, VehicleType type, String plate, String model, int mileageKm) {
    if (type == null) {
      throw new RentalException("Vehicle type must not be null");
    }
    return switch (type) {
      case CAR -> new Car(id, plate, model, mileageKm);
      case BIKE -> new Bike(id, plate, model, mileageKm);
      case VAN -> new Van(id, plate, model, mileageKm);
    };
  }
}
