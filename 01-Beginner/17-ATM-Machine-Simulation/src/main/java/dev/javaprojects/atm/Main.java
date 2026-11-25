package dev.javaprojects.atm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Scanner;

/** Console entry point for the fictional ATM machine simulation. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Runs the ATM terminal using {@code accounts.csv} and {@code transactions.csv}. */
  public static void main(String[] args) {
    Path dataDir = Path.of(args.length > 0 ? args[0] : ".");
    Bank bank;
    try {
      bank = new Bank(dataDir, Clock.systemDefaultZone());
    } catch (IOException | AtmException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed to initialize ATM storage", ex);
      System.err.println("Startup error: " + ex.getMessage());
      System.exit(1);
      return;
    }

    System.out.println("=== ATM Machine Simulation (FICTIONAL DATA ONLY) ===");
    System.out.println(
        "Notice: Sample accounts/PINs (e.g. 1001 / PIN 4321) are fictional and stored in"
            + " plaintext ONLY for educational simulation.");

    AtmSession session = new AtmSession(bank);
    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      while (true) {
        if (!session.isAuthenticated()) {
          System.out.print("\nAccount number (or 'exit'): ");
          if (!scanner.hasNextLine()) {
            break;
          }
          String accNo = scanner.nextLine().trim();
          if ("exit".equalsIgnoreCase(accNo) || "quit".equalsIgnoreCase(accNo)) {
            break;
          }
          System.out.print("4-digit PIN: ");
          if (!scanner.hasNextLine()) {
            break;
          }
          String pin = scanner.nextLine().trim();
          try {
            Account loggedIn = session.login(accNo, pin);
            System.out.println("Welcome, " + loggedIn.holderName() + "!");
          } catch (AtmException | IOException ex) {
            System.out.println("Login failed: " + ex.getMessage());
          }
          continue;
        }

        printMenu();
        if (!scanner.hasNextLine()) {
          break;
        }
        String choice = scanner.nextLine().trim();
        switch (choice) {
          case "1" -> System.out.println("Current Balance: " + session.balance());
          case "2" -> handleDeposit(scanner, session);
          case "3" -> handleWithdraw(scanner, session);
          case "4" -> handleChangePin(scanner, session);
          case "5" -> printStatement(session.miniStatement());
          case "6" -> {
            session.logout();
            System.out.println("Logged out.");
          }
          default -> System.out.println("Unknown option. Choose 1-6.");
        }
      }
      System.out.println("ATM session closed.");
    }
  }

  private static void handleDeposit(Scanner scanner, AtmSession session) {
    System.out.print("Deposit amount: ");
    if (!scanner.hasNextLine()) {
      return;
    }
    try {
      long amount = Long.parseLong(scanner.nextLine().trim());
      Account updated = session.deposit(amount);
      System.out.println("Deposited " + amount + ". New balance: " + updated.balance());
    } catch (NumberFormatException ex) {
      System.out.println("Amount must be a whole number.");
    } catch (AtmException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void handleWithdraw(Scanner scanner, AtmSession session) {
    System.out.print("Withdrawal amount (multiple of 100): ");
    if (!scanner.hasNextLine()) {
      return;
    }
    try {
      long amount = Long.parseLong(scanner.nextLine().trim());
      Account updated = session.withdraw(amount);
      System.out.println("Dispensed " + amount + ". New balance: " + updated.balance());
    } catch (NumberFormatException ex) {
      System.out.println("Amount must be a whole number.");
    } catch (AtmException | IOException ex) {
      System.out.println("Declined: " + ex.getMessage());
    }
  }

  private static void handleChangePin(Scanner scanner, AtmSession session) {
    System.out.print("Current PIN: ");
    String current = scanner.hasNextLine() ? scanner.nextLine().trim() : "";
    System.out.print("New 4-digit PIN: ");
    String next = scanner.hasNextLine() ? scanner.nextLine().trim() : "";
    try {
      session.changePin(current, next);
      System.out.println("PIN successfully changed.");
    } catch (AtmException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void printStatement(List<Transaction> list) {
    System.out.println("--- Mini-Statement (Last 5) ---");
    if (list.isEmpty()) {
      System.out.println("No transactions yet.");
      return;
    }
    for (Transaction tx : list) {
      System.out.printf(
          "#%d | %-10s | Amount: %-7d | Bal: %-8d | %s%n",
          tx.id(), tx.type(), tx.amount(), tx.balanceAfter(), tx.timestamp());
    }
  }

  private static void printMenu() {
    System.out.println(
        "\n1. Balance   2. Deposit   3. Withdraw   4. Change PIN"
            + "   5. Mini-Statement   6. Logout");
    System.out.print("Choose option: ");
  }
}
