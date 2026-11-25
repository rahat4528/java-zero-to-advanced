package dev.javaprojects.atm;

import java.util.Objects;

/**
 * Fictional ATM account state persisted in {@code accounts.csv}. Note: sample PINs are plaintext
 * solely for this offline educational simulation.
 */
public record Account(
    String accountNumber,
    String holderName,
    String pin,
    long balance,
    boolean locked,
    int failedAttempts) {
  /** Validates account invariants. */
  public Account {
    Objects.requireNonNull(accountNumber, "accountNumber must not be null");
    Objects.requireNonNull(holderName, "holderName must not be null");
    accountNumber = accountNumber.trim();
    holderName = holderName.trim();
    if (accountNumber.isEmpty() || holderName.isEmpty()) {
      throw new AtmException("Account number and holder name must not be blank");
    }
    pin = PinPolicy.requireValidFormat(pin);
    if (balance < 0L) {
      throw new AtmException("Account balance cannot be negative");
    }
    if (failedAttempts < 0) {
      throw new AtmException("Failed attempts cannot be negative");
    }
  }

  /** Returns an updated account with a new balance. */
  public Account withBalance(long newBalance) {
    return new Account(accountNumber, holderName, pin, newBalance, locked, failedAttempts);
  }

  /** Returns an updated account with a new PIN. */
  public Account withPin(String newPin) {
    return new Account(accountNumber, holderName, newPin, balance, locked, failedAttempts);
  }

  /** Returns an updated account recording failed login attempt and potential card lock. */
  public Account withAuthState(boolean newLocked, int newFailedAttempts) {
    return new Account(accountNumber, holderName, pin, balance, newLocked, newFailedAttempts);
  }
}
