package dev.javaprojects.banking;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Concurrency-safe double-entry ledger supporting idempotent transfers, daily limits, teller cash
 * ops, reversals, monthly savings interest, and reconciliation invariants.
 */
public final class LedgerService {

  /** Account category distinguishing customer vs internal double-entry contra accounts. */
  public enum AccountType {
    CHECKING,
    SAVINGS,
    SYSTEM
  }

  /** Committed journal receipt returned idempotently on retries. */
  public record JournalReceipt(
      long journalId, String entryType, String postedAtUtc, boolean replayedIdempotent) {}

  /** Ledger consistency audit report. */
  public record ReconcileReport(
      boolean balanced,
      long globalNetCents,
      int unbalancedJournals,
      int driftedAccounts,
      String details) {}

  public static final String SYS_CASH_VAULT = "SYS-CASH-VAULT";
  public static final String SYS_INTEREST_EXPENSE = "SYS-INTEREST-EXP";

  private final Database database;
  private final Clock clock;

  /** Initializes ledger service and ensures system contra-accounts exist. */
  public LedgerService(Database database, Clock clock) {
    this.database = Objects.requireNonNull(database, "database");
    this.clock = Objects.requireNonNull(clock, "clock");
    ensureSystemAccounts();
  }

  private void ensureSystemAccounts() {
    executeImmediateWithRetry(
        conn -> {
          ensureSystemAccount(conn, SYS_CASH_VAULT);
          ensureSystemAccount(conn, SYS_INTEREST_EXPENSE);
          return null;
        });
  }

  private static void ensureSystemAccount(Connection conn, String acctNo) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "INSERT OR IGNORE INTO accounts(account_number, owner_user_id, account_type, "
                + "balance_cents, daily_limit_cents, apy_bps) VALUES (?, NULL, 'SYSTEM', 0, 0, 0)")) {
      ps.setString(1, acctNo);
      ps.executeUpdate();
    }
  }

  /** Creates a customer checking or savings account cleanly. */
  public long createAccount(
      long ownerUserId,
      String accountNumber,
      AccountType type,
      long dailyLimitCents,
      int apyBasisPoints) {
    Objects.requireNonNull(accountNumber, "accountNumber");
    Objects.requireNonNull(type, "type");
    if (type == AccountType.SYSTEM || dailyLimitCents < 0 || apyBasisPoints < 0) {
      throw new BankingException(
          BankingException.ErrorCode.VALIDATION, "Invalid account parameters.");
    }
    return executeImmediateWithRetry(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO accounts(account_number, owner_user_id, account_type, "
                      + "balance_cents, daily_limit_cents, apy_bps) VALUES (?, ?, ?, 0, ?, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, accountNumber.trim());
            ps.setLong(2, ownerUserId);
            ps.setString(3, type.name());
            ps.setLong(4, dailyLimitCents);
            ps.setInt(5, apyBasisPoints);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              keys.next();
              return keys.getLong(1);
            }
          }
        });
  }

  /** Teller cash deposit crediting customer account (+amount) and debiting SYS_CASH_VAULT (-amount). */
  public JournalReceipt tellerDeposit(
      AuthService.Session staff,
      long targetAccountId,
      long amountCents,
      String idempotencyKey,
      String note) {
    requireStaff(staff);
    requirePositiveAmount(amountCents);
    return postPair(
        staff.userId(),
        idempotencyKey,
        "DEPOSIT",
        note == null ? "Teller cash deposit" : note,
        null,
        accountIdByNumberSql(SYS_CASH_VAULT),
        targetAccountId,
        amountCents,
        false,
        false);
  }

  /** Teller cash withdrawal debiting customer account (-amount) and crediting SYS_CASH_VAULT. */
  public JournalReceipt tellerWithdraw(
      AuthService.Session staff,
      long sourceAccountId,
      long amountCents,
      String idempotencyKey,
      String note) {
    requireStaff(staff);
    requirePositiveAmount(amountCents);
    return postPair(
        staff.userId(),
        idempotencyKey,
        "WITHDRAW",
        note == null ? "Teller cash withdrawal" : note,
        null,
        sourceAccountId,
        accountIdByNumberSql(SYS_CASH_VAULT),
        amountCents,
        true,
        false);
  }

  /** Transfers funds between accounts atomically with idempotency, ownership, balance, and limit checks. */
  public JournalReceipt transfer(
      AuthService.Session actor,
      long fromAccountId,
      long toAccountId,
      long amountCents,
      String idempotencyKey,
      String description) {
    Objects.requireNonNull(actor, "actor");
    requirePositiveAmount(amountCents);
    if (fromAccountId == toAccountId) {
      throw new BankingException(
          BankingException.ErrorCode.VALIDATION, "Source and destination accounts must differ.");
    }
    return executeImmediateWithRetry(
        conn -> {
          JournalReceipt replay = findIdempotentReceipt(conn, actor.userId(), idempotencyKey);
          if (replay != null) {
            return replay;
          }
          AccountRow src = loadAccount(conn, fromAccountId);
          loadAccount(conn, toAccountId);
          if (!actor.role().isStaff() && (src.ownerUserId() == null || src.ownerUserId() != actor.userId())) {
            throw new BankingException(
                BankingException.ErrorCode.UNAUTHORIZED, "Cannot debit account owned by another customer.");
          }
          if (src.balanceCents() < amountCents) {
            throw new BankingException(
                BankingException.ErrorCode.INSUFFICIENT_FUNDS,
                "Insufficient funds: balance=" + src.balanceCents() + ", requested=" + amountCents);
          }
          if (src.dailyLimitCents() > 0) {
            String todayUtc =
                Instant.now(clock).atZone(ZoneOffset.UTC).toLocalDate().toString();
            long spentToday = computeDailyDebitSum(conn, fromAccountId, todayUtc);
            if (spentToday + amountCents > src.dailyLimitCents()) {
              throw new BankingException(
                  BankingException.ErrorCode.DAILY_LIMIT_EXCEEDED,
                  "Daily limit exceeded (" + (spentToday + amountCents) + " > " + src.dailyLimitCents() + ")");
            }
          }
          return insertDoubleEntry(
              conn,
              actor.userId(),
              idempotencyKey,
              "TRANSFER",
              description == null ? "Account transfer" : description,
              null,
              fromAccountId,
              toAccountId,
              amountCents);
        });
  }

  /** Appends an immutable contra-entry reversing every posting of {@code originalJournalId} (staff only). */
  public JournalReceipt reverseTransaction(
      AuthService.Session staff,
      long originalJournalId,
      String idempotencyKey,
      String reason) {
    requireStaff(staff);
    return executeImmediateWithRetry(
        conn -> {
          JournalReceipt replay = findIdempotentReceipt(conn, staff.userId(), idempotencyKey);
          if (replay != null) {
            return replay;
          }
          try (PreparedStatement chk =
              conn.prepareStatement("SELECT 1 FROM journal_entries WHERE id = ?")) {
            chk.setLong(1, originalJournalId);
            try (ResultSet rs = chk.executeQuery()) {
              if (!rs.next()) {
                throw new BankingException(
                    BankingException.ErrorCode.NOT_FOUND,
                    "Original journal not found: " + originalJournalId);
              }
            }
          }
          try (PreparedStatement dupRev =
              conn.prepareStatement(
                  "SELECT id FROM journal_entries WHERE reversed_journal_id = ?")) {
            dupRev.setLong(1, originalJournalId);
            try (ResultSet rs = dupRev.executeQuery()) {
              if (rs.next()) {
                throw new BankingException(
                    BankingException.ErrorCode.VALIDATION,
                    "Journal #" + originalJournalId + " was already reversed.");
              }
            }
          }

          List<long[]> origPostings = new ArrayList<>();
          try (PreparedStatement sel =
              conn.prepareStatement(
                  "SELECT account_id, amount_cents FROM postings WHERE journal_id = ?")) {
            sel.setLong(1, originalJournalId);
            try (ResultSet rs = sel.executeQuery()) {
              while (rs.next()) {
                origPostings.add(new long[] {rs.getLong(1), rs.getLong(2)});
              }
            }
          }
          if (origPostings.isEmpty()) {
            throw new BankingException(
                BankingException.ErrorCode.NOT_FOUND, "No postings found on journal.");
          }

          String now = Instant.now(clock).toString();
          long revJournalId =
              insertJournalHeader(
                  conn,
                  staff.userId(),
                  idempotencyKey,
                  "REVERSAL",
                  "Reversal of #" + originalJournalId + ": " + (reason == null ? "" : reason),
                  now,
                  originalJournalId);
          for (long[] row : origPostings) {
            long acctId = row[0];
            long negated = -row[1];
            insertPostingAndBalance(conn, revJournalId, acctId, negated);
          }
          return new JournalReceipt(revJournalId, "REVERSAL", now, false);
        });
  }

  /** Idempotently computes and posts monthly interest across all eligible {@code SAVINGS} accounts. */
  public int postMonthlyInterest(AuthService.Session staff, YearMonth month) {
    requireStaff(staff);
    Objects.requireNonNull(month, "month");
    String ymKey = month.toString();

    return executeImmediateWithRetry(
        conn -> {
          long expenseAcctId = lookupSystemAccountId(conn, SYS_INTEREST_EXPENSE);
          List<AccountRow> savings = new ArrayList<>();
          try (PreparedStatement sel =
              conn.prepareStatement(
                  "SELECT id, account_number, owner_user_id, balance_cents, daily_limit_cents, apy_bps "
                      + "FROM accounts WHERE account_type = 'SAVINGS' AND apy_bps > 0 AND balance_cents > 0")) {
            try (ResultSet rs = sel.executeQuery()) {
              while (rs.next()) {
                Number ownerNum = (Number) rs.getObject(3);
                savings.add(
                    new AccountRow(
                        rs.getLong(1),
                        rs.getString(2),
                        ownerNum == null ? null : ownerNum.longValue(),
                        rs.getLong(4),
                        rs.getLong(5),
                        rs.getInt(6)));
              }
            }
          }

          int postedCount = 0;
          for (AccountRow acct : savings) {
            try (PreparedStatement exists =
                conn.prepareStatement(
                    "SELECT 1 FROM interest_runs WHERE account_id = ? AND year_month = ?")) {
              exists.setLong(1, acct.id());
              exists.setString(2, ymKey);
              try (ResultSet rs = exists.executeQuery()) {
                if (rs.next()) {
                  continue;
                }
              }
            }
            long interestCents =
                Money.computeMonthlyInterestCents(acct.balanceCents(), acct.apyBps());
            if (interestCents <= 0) {
              continue;
            }
            JournalReceipt receipt =
                insertDoubleEntry(
                    conn,
                    staff.userId(),
                    "INTEREST:" + acct.id() + ":" + ymKey,
                    "INTEREST",
                    "Monthly savings interest " + ymKey,
                    null,
                    expenseAcctId,
                    acct.id(),
                    interestCents);
            try (PreparedStatement runIns =
                conn.prepareStatement(
                    "INSERT INTO interest_runs(account_id, year_month, journal_id) VALUES (?, ?, ?)")) {
              runIns.setLong(1, acct.id());
              runIns.setString(2, ymKey);
              runIns.setLong(3, receipt.journalId());
              runIns.executeUpdate();
            }
            postedCount++;
          }
          return postedCount;
        });
  }

  /** Queries current materialized balance in minor units for {@code accountId}. */
  public long getBalanceCents(long accountId) {
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement("SELECT balance_cents FROM accounts WHERE id = ?")) {
      ps.setLong(1, accountId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BankingException(
              BankingException.ErrorCode.NOT_FOUND, "Account not found: " + accountId);
        }
        return rs.getLong(1);
      }
    } catch (SQLException ex) {
      throw new BankingException(BankingException.ErrorCode.STORAGE, "Balance query error", ex);
    }
  }

  /** Verifies zero-sum accounting equation across every journal and materialized balance cache. */
  public ReconcileReport reconcile() {
    try (Connection conn = database.openConnection()) {
      long globalSum = 0L;
      try (PreparedStatement g =
              conn.prepareStatement("SELECT COALESCE(SUM(balance_cents), 0) FROM accounts");
          ResultSet rs = g.executeQuery()) {
        if (rs.next()) {
          globalSum = rs.getLong(1);
        }
      }

      int badJournals = 0;
      try (PreparedStatement j =
              conn.prepareStatement(
                  "SELECT journal_id FROM postings GROUP BY journal_id HAVING SUM(amount_cents) != 0");
          ResultSet rs = j.executeQuery()) {
        while (rs.next()) {
          badJournals++;
        }
      }

      int drifted = 0;
      try (PreparedStatement a =
              conn.prepareStatement(
                  "SELECT a.id FROM accounts a LEFT JOIN postings p ON p.account_id = a.id "
                      + "GROUP BY a.id, a.balance_cents "
                      + "HAVING a.balance_cents != COALESCE(SUM(p.amount_cents), 0)");
          ResultSet rs = a.executeQuery()) {
        while (rs.next()) {
          drifted++;
        }
      }

      boolean ok = globalSum == 0L && badJournals == 0 && drifted == 0;
      return new ReconcileReport(
          ok,
          globalSum,
          badJournals,
          drifted,
          ok ? "Ledger reconciled cleanly" : "Ledger discrepancy detected");
    } catch (SQLException ex) {
      throw new BankingException(BankingException.ErrorCode.STORAGE, "Reconcile failed", ex);
    }
  }

  private JournalReceipt postPair(
      long actorId,
      String idempotencyKey,
      String entryType,
      String description,
      Long reversedJournalId,
      SqlLongSupplier fromAccountSupplier,
      long toAccountId,
      long amountCents,
      boolean checkSourceBalance,
      boolean checkLimit) {
    return executeImmediateWithRetry(
        conn -> {
          JournalReceipt replay = findIdempotentReceipt(conn, actorId, idempotencyKey);
          if (replay != null) {
            return replay;
          }
          long fromId = fromAccountSupplier.get(conn);
          long toId =
              toAccountId > 0
                  ? toAccountId
                  : lookupSystemAccountId(conn, SYS_CASH_VAULT);
          AccountRow src = loadAccount(conn, fromId);
          loadAccount(conn, toId);
          if (checkSourceBalance && src.balanceCents() < amountCents) {
            throw new BankingException(
                BankingException.ErrorCode.INSUFFICIENT_FUNDS, "Insufficient balance.");
          }
          return insertDoubleEntry(
              conn,
              actorId,
              idempotencyKey,
              entryType,
              description,
              reversedJournalId,
              fromId,
              toId,
              amountCents);
        });
  }

  private SqlLongSupplier accountIdByNumberSql(String accountNumber) {
    return conn -> lookupSystemAccountId(conn, accountNumber);
  }

  private JournalReceipt postPair(
      long actorId,
      String idempotencyKey,
      String entryType,
      String description,
      Long reversedJournalId,
      long fromAccountId,
      SqlLongSupplier toAccountSupplier,
      long amountCents,
      boolean checkSourceBalance,
      boolean checkLimit) {
    return executeImmediateWithRetry(
        conn -> {
          JournalReceipt replay = findIdempotentReceipt(conn, actorId, idempotencyKey);
          if (replay != null) {
            return replay;
          }
          long toId = toAccountSupplier.get(conn);
          AccountRow src = loadAccount(conn, fromAccountId);
          loadAccount(conn, toId);
          if (checkSourceBalance && src.balanceCents() < amountCents) {
            throw new BankingException(
                BankingException.ErrorCode.INSUFFICIENT_FUNDS, "Insufficient balance.");
          }
          return insertDoubleEntry(
              conn,
              actorId,
              idempotencyKey,
              entryType,
              description,
              reversedJournalId,
              fromAccountId,
              toId,
              amountCents);
        });
  }

  private JournalReceipt insertDoubleEntry(
      Connection conn,
      long actorId,
      String idempotencyKey,
      String entryType,
      String description,
      Long reversedJournalId,
      long fromAccountId,
      long toAccountId,
      long amountCents)
      throws SQLException {
    String now = Instant.now(clock).toString();
    long jId =
        insertJournalHeader(
            conn, actorId, idempotencyKey, entryType, description, now, reversedJournalId);
    insertPostingAndBalance(conn, jId, fromAccountId, -amountCents);
    insertPostingAndBalance(conn, jId, toAccountId, amountCents);
    return new JournalReceipt(jId, entryType, now, false);
  }

  private static long insertJournalHeader(
      Connection conn,
      long actorId,
      String idempotencyKey,
      String entryType,
      String description,
      String now,
      Long reversedJournalId)
      throws SQLException {
    try (PreparedStatement jIns =
        conn.prepareStatement(
            "INSERT INTO journal_entries(actor_user_id, idempotency_key, entry_type, "
                + "description, posted_at_utc, reversed_journal_id) VALUES (?, ?, ?, ?, ?, ?)",
            Statement.RETURN_GENERATED_KEYS)) {
      jIns.setLong(1, actorId);
      jIns.setString(2, idempotencyKey);
      jIns.setString(3, entryType);
      jIns.setString(4, description);
      jIns.setString(5, now);
      if (reversedJournalId == null) {
        jIns.setNull(6, java.sql.Types.INTEGER);
      } else {
        jIns.setLong(6, reversedJournalId);
      }
      jIns.executeUpdate();
      try (ResultSet keys = jIns.getGeneratedKeys()) {
        keys.next();
        return keys.getLong(1);
      }
    }
  }

  private static void insertPostingAndBalance(
      Connection conn, long journalId, long accountId, long deltaCents) throws SQLException {
    try (PreparedStatement pIns =
        conn.prepareStatement(
            "INSERT INTO postings(journal_id, account_id, amount_cents) VALUES (?, ?, ?)")) {
      pIns.setLong(1, journalId);
      pIns.setLong(2, accountId);
      pIns.setLong(3, deltaCents);
      pIns.executeUpdate();
    }
    try (PreparedStatement upd =
        conn.prepareStatement("UPDATE accounts SET balance_cents = balance_cents + ? WHERE id = ?")) {
      upd.setLong(1, deltaCents);
      upd.setLong(2, accountId);
      upd.executeUpdate();
    }
  }

  private static JournalReceipt findIdempotentReceipt(
      Connection conn, long actorId, String idempotencyKey) throws SQLException {
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      return null;
    }
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT id, entry_type, posted_at_utc FROM journal_entries "
                + "WHERE actor_user_id = ? AND idempotency_key = ?")) {
      ps.setLong(1, actorId);
      ps.setString(2, idempotencyKey);
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          return new JournalReceipt(rs.getLong(1), rs.getString(2), rs.getString(3), true);
        }
      }
    }
    return null;
  }

  private static long lookupSystemAccountId(Connection conn, String accountNumber)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement("SELECT id FROM accounts WHERE account_number = ?")) {
      ps.setString(1, accountNumber);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BankingException(
              BankingException.ErrorCode.NOT_FOUND, "System account missing: " + accountNumber);
        }
        return rs.getLong(1);
      }
    }
  }

  private static AccountRow loadAccount(Connection conn, long accountId) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT id, account_number, owner_user_id, balance_cents, daily_limit_cents, apy_bps "
                + "FROM accounts WHERE id = ?")) {
      ps.setLong(1, accountId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BankingException(
              BankingException.ErrorCode.NOT_FOUND, "Account not found: " + accountId);
        }
        Number ownerNum = (Number) rs.getObject(3);
        return new AccountRow(
            rs.getLong(1),
            rs.getString(2),
            ownerNum == null ? null : ownerNum.longValue(),
            rs.getLong(4),
            rs.getLong(5),
            rs.getInt(6));
      }
    }
  }

  private static long computeDailyDebitSum(Connection conn, long accountId, String yyyyMmDd)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT COALESCE(SUM(-p.amount_cents), 0) "
                + "FROM postings p JOIN journal_entries j ON j.id = p.journal_id "
                + "WHERE p.account_id = ? AND p.amount_cents < 0 "
                + "AND j.entry_type = 'TRANSFER' AND substr(j.posted_at_utc, 1, 10) = ?")) {
      ps.setLong(1, accountId);
      ps.setString(2, yyyyMmDd);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong(1) : 0L;
      }
    }
  }

  private <T> T executeImmediateWithRetry(SqlWork<T> work) {
    for (int attempt = 0; attempt < 40; attempt++) {
      try (Connection conn = database.openConnection();
          Statement st = conn.createStatement()) {
        st.execute("BEGIN IMMEDIATE");
        try {
          T result = work.run(conn);
          st.execute("COMMIT");
          return result;
        } catch (Throwable ex) {
          try {
            st.execute("ROLLBACK");
          } catch (SQLException ignored) {
            // Rollback cleanup.
          }
          if (ex instanceof BankingException be) {
            throw be;
          }
          if (ex instanceof SQLException sqlEx && isSqliteBusy(sqlEx) && attempt < 39) {
            sleepBriefly(attempt);
            continue;
          }
          if (ex instanceof SQLException sqlEx) {
            throw new BankingException(
                BankingException.ErrorCode.STORAGE, "SQL transaction failed", sqlEx);
          }
          throw new BankingException(
              BankingException.ErrorCode.STORAGE, "Unexpected transaction error", ex);
        }
      } catch (SQLException ex) {
        if (isSqliteBusy(ex) && attempt < 39) {
          sleepBriefly(attempt);
          continue;
        }
        throw new BankingException(
            BankingException.ErrorCode.STORAGE, "Failed opening immediate transaction", ex);
      }
    }
    throw new BankingException(
        BankingException.ErrorCode.STORAGE, "SQLite remained busy after 40 retries.");
  }

  private static boolean isSqliteBusy(SQLException ex) {
    String msg = ex.getMessage();
    return msg != null && (msg.contains("SQLITE_BUSY") || msg.contains("database is locked"));
  }

  private static void sleepBriefly(int attempt) {
    try {
      Thread.sleep(Math.min(25L, 2L + attempt));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BankingException(BankingException.ErrorCode.STORAGE, "Interrupted awaiting lock");
    }
  }

  private static void requireStaff(AuthService.Session staff) {
    Objects.requireNonNull(staff, "staff");
    if (!staff.role().isStaff()) {
      throw new BankingException(
          BankingException.ErrorCode.UNAUTHORIZED,
          "Teller or Admin role required for operation.");
    }
  }

  private static void requirePositiveAmount(long cents) {
    if (cents <= 0) {
      throw new BankingException(
          BankingException.ErrorCode.VALIDATION, "Transaction amount must be positive.");
    }
  }

  @FunctionalInterface
  private interface SqlWork<T> {
    T run(Connection conn) throws SQLException;
  }

  @FunctionalInterface
  private interface SqlLongSupplier {
    long get(Connection conn) throws SQLException;
  }

  private record AccountRow(
      long id,
      String accountNumber,
      Long ownerUserId,
      long balanceCents,
      long dailyLimitCents,
      int apyBps) {}
}
