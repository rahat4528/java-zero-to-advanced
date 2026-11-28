package dev.javaprojects.budgettracker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BudgetTrackerTest {
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC);

  @Test
  void hierarchicalBudgetRollupTransfersAndInvariantWorkCleanly(@TempDir Path tempDir) {
    Database db = new Database(tempDir.resolve("ledger.db"));
    TransactionService tx = new TransactionService(db, FIXED_CLOCK);
    BudgetService budgets = new BudgetService(db);
    ReportService reports = new ReportService(db, tx);

    var bank = tx.createAccount("Checking", TransactionService.AccountKind.BANK, 200_000L);
    var cash = tx.createAccount("Cash", TransactionService.AccountKind.CASH, 50_000L);
    long initialNet = tx.totalBalanceCents();
    assertEquals(250_000L, initialNet);

    // Transfers preserve total balance across accounts
    tx.transfer(bank.id(), cash.id(), 30_000L, LocalDate.of(2026, 11, 2), "ATM");
    assertEquals(initialNet, tx.totalBalanceCents());

    // Parent Food -> Child Groceries & Dining rolls up spending into Food budget
    var food = tx.createCategory("Food", null, TransactionService.CategoryKind.EXPENSE);
    var groceries =
        tx.createCategory("Groceries", food.id(), TransactionService.CategoryKind.EXPENSE);
    var dining =
        tx.createCategory("Dining", food.id(), TransactionService.CategoryKind.EXPENSE);

    budgets.setMonthlyBudget(food.id(), YearMonth.of(2026, 11), 10_000L);
    tx.recordTransaction(
        cash.id(), groceries.id(), -5_000L, LocalDate.of(2026, 11, 4), "Market", "", "food");
    tx.recordTransaction(
        bank.id(), dining.id(), -3_000L, LocalDate.of(2026, 11, 5), "Cafe", "", "food");

    List<BudgetService.BudgetStatus> at80 = budgets.evaluateMonth(YearMonth.of(2026, 11));
    assertEquals(1, at80.size());
    assertEquals(8_000L, at80.get(0).spentCents());
    assertEquals(BudgetService.AlertLevel.WARNING_80, at80.get(0).alertLevel());

    tx.recordTransaction(
        bank.id(), dining.id(), -2_500L, LocalDate.of(2026, 11, 6), "Dinner", "", "");
    BudgetService.BudgetStatus exceeded = budgets.evaluateMonth(YearMonth.of(2026, 11)).get(0);
    assertEquals(10_500L, exceeded.spentCents());
    assertEquals(BudgetService.AlertLevel.EXCEEDED_100, exceeded.alertLevel());

    assertTrue(reports.verifyBalanceInvariant());
    assertFalse(reports.categoryExpensePie(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))
        .isEmpty());
    assertFalse(reports.netBalanceTimeline().isEmpty());
  }

  @Test
  void recurringRunsIdempotentlyAndClampsMonthEndAcrossLeapYears(@TempDir Path tempDir) {
    Database db = new Database(tempDir.resolve("recurring.db"));
    TransactionService tx = new TransactionService(db, FIXED_CLOCK);
    RecurringService recurring = new RecurringService(db, FIXED_CLOCK);

    var bank = tx.createAccount("Main", TransactionService.AccountKind.BANK, 100_000L);
    var rent = tx.createCategory("Subscription", null, TransactionService.CategoryKind.EXPENSE);

    // Month-end rule day=31 clamped to Feb 28 (non-leap 2025) and Feb 29 (leap 2024)
    RecurringService.RecurringRule leapRule =
        new RecurringService.RecurringRule(
            99L,
            bank.id(),
            rent.id(),
            -1_500L,
            RecurringService.Frequency.MONTHLY,
            LocalDate.of(2024, 1, 31),
            31,
            "Host",
            "",
            true);
    List<LocalDate> leapDates =
        RecurringService.computeDueDates(leapRule, LocalDate.of(2024, 3, 31));
    assertEquals(
        List.of(LocalDate.of(2024, 1, 31), LocalDate.of(2024, 2, 29), LocalDate.of(2024, 3, 31)),
        leapDates);

    recurring.createRule(
        bank.id(),
        rent.id(),
        -1_500L,
        RecurringService.Frequency.MONTHLY,
        LocalDate.of(2025, 1, 31),
        31,
        "Cloud",
        "Auto");
    int firstRun = recurring.generateDueUpTo(LocalDate.of(2025, 3, 15));
    int secondRun = recurring.generateDueUpTo(LocalDate.of(2025, 3, 15));
    assertEquals(2, firstRun); // Jan 31 + Feb 28
    assertEquals(0, secondRun); // Running twice produces ZERO duplicates
    assertEquals(
        LocalDate.of(2025, 2, 28),
        tx.findTransactions(null, null, bank.id(), "Cloud").get(0).txDate());
  }

  @Test
  void csvColumnMappingHandlesBadRowsAndSchemaMigrationV1ToV3PreservesData(@TempDir Path tempDir)
      throws Exception {
    Path legacyDb = tempDir.resolve("legacy.db");
    Database.initializeV1Only(legacyDb);
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + legacyDb);
        Statement stmt = conn.createStatement()) {
      stmt.execute(
          "INSERT INTO accounts (name, kind, opening_cents, created_at) "
              + "VALUES ('LegacyBank', 'BANK', 50000, '2024-01-01T00:00:00Z')");
      stmt.execute("INSERT INTO categories (name, parent_id, kind) VALUES ('Salary', NULL, 'INCOME')");
      stmt.execute(
          "INSERT INTO transactions (account_id, category_id, amount_cents, tx_date, payee, note, created_at) "
              + "VALUES (1, 1, 12000, '2024-02-01', 'Boss', 'Paycheck', '2024-02-01T00:00:00Z')");
    }

    Database migrated = new Database(legacyDb);
    assertEquals(Database.LATEST_VERSION, migrated.schemaVersion());
    TransactionService tx = new TransactionService(migrated, FIXED_CLOCK);
    ReportService reports = new ReportService(migrated, tx);
    assertEquals(62_000L, tx.totalBalanceCents());

    // Swapped CSV columns: note,category,amount,date,payee
    String csv =
        """
        note,category,amount,date,payee
        Coffee run,Dining,-4.75,2026-11-10,Roaster
        Bad date row,Dining,-9.00,not-a-date,Oops
        Bad amount row,Dining,abc,2026-11-11,Oops
        Short row
        Bonus,Salary,250.00,2026-11-12,Employer
        """;
    ReportService.CsvColumnMap mapping =
        new ReportService.CsvColumnMap(3, 2, 4, 1, 0, true);
    ReportService.CsvImportResult importRes = reports.importMappedCsv(csv, 1L, mapping);
    assertEquals(2, importRes.importedCount());
    assertEquals(3, importRes.rowErrors().size());
    assertTrue(importRes.rowErrors().get(0).contains("Line 3"));
    assertTrue(importRes.rowErrors().get(1).contains("Line 4"));
    assertTrue(importRes.rowErrors().get(2).contains("Line 5"));

    assertTrue(reports.verifyBalanceInvariant());
    Path backup = tempDir.resolve("backup.db");
    migrated.backupTo(backup);
    assertTrue(Files.size(backup) > 0L);
  }

  @Test
  void budgetSwingFrameMountsAndDisposesOnEdt(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display");
    Database db = new Database(tempDir.resolve("ui.db"));
    TransactionService tx = new TransactionService(db, FIXED_CLOCK);
    tx.createAccount("Wallet", TransactionService.AccountKind.CASH, 5000L);
    BudgetService budgets = new BudgetService(db);
    RecurringService rec = new RecurringService(db, FIXED_CLOCK);
    ReportService reports = new ReportService(db, tx);

    AtomicReference<BudgetFrame> ref = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          BudgetFrame frame = new BudgetFrame(db, tx, budgets, rec, reports, FIXED_CLOCK);
          ref.set(frame);
          assertEquals(0, frame.transactionRowCount());
          frame.dispose();
        });
    assertFalse(ref.get().isDisplayable());
  }
}
