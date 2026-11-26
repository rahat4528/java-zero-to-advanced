package dev.javaprojects.carrental;

import java.util.Locale;

/** Registered customer permitted to rent vehicles. */
public record Customer(long id, String licenseNo, String name, String phone) {
  /** Validates and normalizes customer details. */
  public Customer {
    if (licenseNo == null || licenseNo.isBlank()) {
      throw new RentalException("Driver license number must not be blank");
    }
    if (name == null || name.isBlank()) {
      throw new RentalException("Customer name must not be blank");
    }
    if (phone == null || phone.isBlank()) {
      throw new RentalException("Customer phone must not be blank");
    }
    licenseNo = licenseNo.trim().toUpperCase(Locale.ROOT);
    name = name.trim();
    phone = phone.trim();
  }
}
