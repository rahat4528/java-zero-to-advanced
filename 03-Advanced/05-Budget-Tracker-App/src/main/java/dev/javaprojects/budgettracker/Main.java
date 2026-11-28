package dev.javaprojects.budgettracker;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import javax.swing.SwingUtilities;

/** Swing GUI and headless SQLite analytics demo entry point for Budget Tracker App. */
public final class Main {
  private Main() {}

  /** Parses CLI flags and starts Swing UI or runs deterministic {@code --demo}. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (BudgetException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    Path dbPath = Path.of(System.getProperty("user.home"), ".budget-tracker-app", "budget.db");
    boolean demo = false;
    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--demo" -> demo = true;
        case "--db" -> {
          if (index + 1 >= args.length) {
            throw new BudgetException("Missing path after --db");
          }
          dbPath = Path.of(args[++index]);
        }
        default -> throw new BudgetException("Unknown option: " + arg);
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    Clock clock = Clock.systemDefaultZone();
    Database db = new Database(dbPath);
    TransactionService tx = new TransactionService(db, clock);
    BudgetService budgets = new BudgetService(db);
    RecurringService recurring = new RecurringService(db, clock);
    ReportService reports = new ReportService(db, tx);

    SwingUtilities.invokeLater(
        () -> new BudgetFrame(db, tx, budgets, recurring, reports, clock).setVisible(true));
  }

  private static void runDemo() {
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("budget-demo-");
      Clock clock = Clock.systemUTC();
      Database db = new Database(tempDir.resolve("demo.db"));
      TransactionService tx = new TransactionService(db, clock);
      BudgetService budgets = new BudgetService(db);
      RecurringService recurring = new RecurringService(db, clock);
      ReportService reports = new ReportService(db, tx);

      var bank = tx.createAccount("Checking", TransactionService.AccountKind.BANK, 100_000L);
      var cash = tx.createAccount("Wallet", TransactionService.AccountKind.CASH, 10_000L);
      var food = tx.createCategory("Food", null, TransactionService.CategoryKind.EXPENSE);
      var dining = tx.createCategory("Dining", food.id(), TransactionService.CategoryKind.EXPENSE);

      tx.transfer(bank.id(), cash.id(), 20_000L, LocalDate.of(2026, 11, 2), "ATM withdrawal");
      tx.recordTransaction(
          cash.id(), dining.id(), -8_500L, LocalDate.of(2026, 11, 5), "Bistro", "", "lunch");
      budgets.setMonthlyBudget(food.id(), YearMonth.of(2026, 11), 10_000L);

      recurring.createRule(
          bank.id(),
          food.id(),
          -1_000L,
          RecurringService.Frequency.MONTHLY,
          LocalDate.of(2026, 1, 31),
          31,
          "Club",
          "Monthly");
      int run1 = recurring.generateDueUpTo(LocalDate.of(2026, 3, 1));
      int run2 = recurring.generateDueUpTo(LocalDate.of(2026, 3, 1));

      List<BudgetService.BudgetStatus> status = budgets.evaluateMonth(YearMonth.of(2026, 11));
      System.out.printf(
          Locale.ROOT,
          "Schema=%d NetBalance=%s BudgetAlert=%s RecurringRun1=%d Run2=%d Invariant=%s%n",
          db.schemaVersion(),
          new Money(tx.totalBalanceCents()).format(),
          status.get(0).alertLevel(),
          run1,
          run2,
          reports.verifyBalanceInvariant());
    } catch (Exception ex) {
      throw new BudgetException("Budget demo failed: " + ex.getMessage(), ex);
    } finally {
      deleteQuietly(tempDir);
    }
  }

  private static void deleteQuietly(Path dir) {
    if (dir == null) {
      return;
    }
    try (var walk = Files.walk(dir)) {
      List<Path> paths = walk.sorted((left, right) -> right.compareTo(left)).toList();
      for (Path p : paths) {
        Files.deleteIfExists(p);
      }
    } catch (Exception ignored) {
      // Best-effort temp cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar budget-tracker-app.jar [options]
          --db <path>  SQLite file path (default ~/.budget-tracker-app/budget.db)
          --demo       Execute accounts, hierarchy budgets, recurring, and invariant demo
          -h, --help   Show help
        """);
  }
}
