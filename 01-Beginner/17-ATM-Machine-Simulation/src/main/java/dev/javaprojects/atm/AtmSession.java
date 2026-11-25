package dev.javaprojects.atm;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * Stateful ATM session enforcing 3-attempt card lockout, withdrawal limits, PIN policy, and
 * transaction logging.
 */
public final class AtmSession {
  /** Maximum consecutive failed PIN entries before card lock. */
  public static final int MAX_ATTEMPTS = 3;

  /** Required withdrawal increment. */
  public static final long WITHDRAW_MULTIPLE = 100L;

  /** Maximum amount allowed in a single withdrawal. */
  public static final long MAX_PER_TRANSACTION = 20_000L;

  /** Maximum total withdrawals permitted in a single calendar day. */
  public static final long MAX_DAILY_WITHDRAWAL = 50_000L;

  private final Bank bank;
  private String authenticatedAccountNumber;

  /** Creates an unauthenticated ATM session backed by {@code bank}. */
  public AtmSession(Bank bank) {
    this.bank = Objects.requireNonNull(bank, "bank must not be null");
  }

  /** Attempts login with {@code accountNumber} and {@code pin}, locking card after 3 failures. */
  public Account login(String accountNumber, String pin) throws IOException {
    if (accountNumber == null || accountNumber.isBlank()) {
      throw new AtmException("Account number is required");
    }
    Account acc =
        bank.findAccount(accountNumber)
            .orElseThrow(() -> new AtmException("Unknown account number: " + accountNumber.trim()));
    if (acc.locked()) {
      throw new AtmException("Card is locked due to 3 failed PIN attempts.");
    }
    if (pin == null || !acc.pin().equals(pin.trim())) {
      int attempts = acc.failedAttempts() + 1;
      boolean nowLocked = attempts >= MAX_ATTEMPTS;
      bank.saveAccount(acc.withAuthState(nowLocked, attempts));
      if (nowLocked) {
        throw new AtmException("Incorrect PIN. Card is now LOCKED after 3 failed attempts.");
      }
      int remaining = MAX_ATTEMPTS - attempts;
      throw new AtmException("Incorrect PIN. Attempts remaining: " + remaining);
    }
    Account cleared = acc.withAuthState(false, 0);
    bank.saveAccount(cleared);
    this.authenticatedAccountNumber = cleared.accountNumber();
    return cleared;
  }

  /** Returns {@code true} if an account is currently logged in. */
  public boolean isAuthenticated() {
    return authenticatedAccountNumber != null;
  }

  /** Returns the current account balance. */
  public long balance() {
    return requireCurrentAccount().balance();
  }

  /** Deposits a strictly positive amount and logs the transaction. */
  public Account deposit(long amount) throws IOException {
    Account acc = requireCurrentAccount();
    if (amount <= 0L) {
      throw new AtmException("Deposit amount must be greater than zero");
    }
    Account updated = acc.withBalance(Math.addExact(acc.balance(), amount));
    bank.saveAccount(updated);
    bank.recordTransaction(
        updated.accountNumber(),
        Transaction.Type.DEPOSIT,
        amount,
        updated.balance(),
        "Cash deposit");
    return updated;
  }

  /**
   * Withdraws cash subject to multiples of 100, per-tx max 20,000, daily max 50,000, and available
   * balance.
   */
  public Account withdraw(long amount) throws IOException {
    final Account acc = requireCurrentAccount();
    if (amount <= 0L) {
      throw new AtmException("Withdrawal amount must be greater than zero");
    }
    if (amount % WITHDRAW_MULTIPLE != 0L) {
      throw new AtmException("Withdrawal amount must be a multiple of " + WITHDRAW_MULTIPLE);
    }
    if (amount > MAX_PER_TRANSACTION) {
      throw new AtmException(
          "Per-transaction withdrawal limit is " + MAX_PER_TRANSACTION);
    }
    long withdrawnToday = bank.withdrawnToday(acc.accountNumber());
    if (withdrawnToday + amount > MAX_DAILY_WITHDRAWAL) {
      throw new AtmException(
          "Daily withdrawal limit of "
              + MAX_DAILY_WITHDRAWAL
              + " exceeded (already withdrawn today: "
              + withdrawnToday
              + ")");
    }
    if (amount > acc.balance()) {
      throw new AtmException("Insufficient funds (balance: " + acc.balance() + ")");
    }

    Account updated = acc.withBalance(acc.balance() - amount);
    bank.saveAccount(updated);
    bank.recordTransaction(
        updated.accountNumber(),
        Transaction.Type.WITHDRAWAL,
        amount,
        updated.balance(),
        "ATM withdrawal");
    return updated;
  }

  /** Changes the authenticated account's PIN after verifying old PIN and {@link PinPolicy}. */
  public Account changePin(String currentPin, String newPin) throws IOException {
    Account acc = requireCurrentAccount();
    if (currentPin == null || !acc.pin().equals(currentPin.trim())) {
      throw new AtmException("Current PIN does not match");
    }
    String validated = PinPolicy.validateNewPin(newPin, acc.pin());
    Account updated = acc.withPin(validated);
    bank.saveAccount(updated);
    bank.recordTransaction(
        updated.accountNumber(), Transaction.Type.PIN_CHANGE, 0L, updated.balance(), "PIN updated");
    return updated;
  }

  /** Returns the last 5 transactions (newest-first) for the authenticated account. */
  public List<Transaction> miniStatement() {
    Account acc = requireCurrentAccount();
    return bank.recentTransactions(acc.accountNumber(), 5);
  }

  /** Logs out the current user session. */
  public void logout() {
    this.authenticatedAccountNumber = null;
  }

  private Account requireCurrentAccount() {
    if (authenticatedAccountNumber == null) {
      throw new AtmException("Not logged in");
    }
    return bank.findAccount(authenticatedAccountNumber)
        .orElseThrow(() -> new AtmException("Authenticated account no longer exists"));
  }
}
