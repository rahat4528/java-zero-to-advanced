package dev.javaprojects.budgettracker;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/**
 * SQLite connection factory and schema migrator ({@code v1 -> v2 -> v3}) using
 * {@code PRAGMA user_version}, WAL mode, busy timeout, foreign keys, and safe DB backup.
 */
public final class Database {
  /** Latest migrated schema version applied to new or upgraded databases. */
  public static final int LATEST_VERSION = 3;

  private final Path dbPath;

  /** Opens/initializes SQLite storage at {@code dbPath} and upgrades through v3. */
  public Database(Path dbPath) {
    this.dbPath = Objects.requireNonNull(dbPath, "dbPath").toAbsolutePath().normalize();
    ensureParentDir();
    migrateToLatest();
  }

  /** Opens a configured SQLite connection with foreign keys, WAL mode, and busy timeout. */
  public Connection openConnection() {
    try {
      Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
      try (Statement pragma = conn.createStatement()) {
        pragma.execute("PRAGMA foreign_keys = ON");
        pragma.execute("PRAGMA journal_mode = WAL");
        pragma.execute("PRAGMA busy_timeout = 5000");
      }
      return conn;
    } catch (SQLException ex) {
      throw new BudgetException("Failed opening SQLite budget database: " + dbPath, ex);
    }
  }

  /** Reads current {@code PRAGMA user_version}. */
  public int schemaVersion() {
    try (Connection conn = openConnection()) {
      return readUserVersion(conn);
    } catch (SQLException ex) {
      throw new BudgetException("Failed reading schema version", ex);
    }
  }

  /** Exports a consistent point-in-time SQLite snapshot using {@code VACUUM INTO}. */
  public void backupTo(Path backupFile) {
    Path normalized = Objects.requireNonNull(backupFile, "backupFile").toAbsolutePath().normalize();
    try {
      Path parent = normalized.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.deleteIfExists(normalized);
      try (Connection conn = openConnection();
          PreparedStatement stmt = conn.prepareStatement("VACUUM INTO ?")) {
        stmt.setString(1, normalized.toString());
        stmt.execute();
      }
    } catch (IOException | SQLException ex) {
      throw new BudgetException("Failed backing up SQLite database to " + normalized, ex);
    }
  }

  /** Initializes a legacy v1-only database (used in tests proving v1->v3 migration path). */
  public static void initializeV1Only(Path legacyPath) {
    Path normalized = Objects.requireNonNull(legacyPath, "legacyPath").toAbsolutePath().normalize();
    Path parent = normalized.getParent();
    if (parent != null) {
      try {
        Files.createDirectories(parent);
      } catch (IOException ex) {
        throw new BudgetException("Failed creating directory: " + parent, ex);
      }
    }
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + normalized)) {
      conn.setAutoCommit(false);
      try (Statement stmt = conn.createStatement()) {
        stmt.execute("PRAGMA foreign_keys = ON");
        applyV1(stmt);
        conn.commit();
      } catch (SQLException ex) {
        rollbackQuietly(conn, ex);
        throw new BudgetException("Failed creating legacy v1 schema", ex);
      }
    } catch (SQLException ex) {
      throw new BudgetException("Failed opening legacy v1 database", ex);
    }
  }

  private void ensureParentDir() {
    Path parent = dbPath.getParent();
    if (parent != null) {
      try {
        Files.createDirectories(parent);
      } catch (IOException ex) {
        throw new BudgetException("Failed creating DB folder: " + parent, ex);
      }
    }
  }

  private void migrateToLatest() {
    try (Connection conn = openConnection()) {
      conn.setAutoCommit(false);
      try {
        int version = readUserVersion(conn);
        try (Statement stmt = conn.createStatement()) {
          if (version < 1) {
            applyV1(stmt);
            version = 1;
          }
          if (version < 2) {
            applyV2(stmt);
            version = 2;
          }
          if (version < 3) {
            applyV3(stmt);
          }
        }
        conn.commit();
      } catch (SQLException ex) {
        rollbackQuietly(conn, ex);
        throw new BudgetException("Budget database migration failed", ex);
      }
    } catch (SQLException ex) {
      throw new BudgetException("Failed connecting to SQLite for migration", ex);
    }
  }

  private static void applyV1(Statement stmt) throws SQLException {
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS accounts (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          name TEXT NOT NULL UNIQUE,
          kind TEXT NOT NULL CHECK(kind IN ('CASH', 'BANK', 'CARD')),
          opening_cents INTEGER NOT NULL DEFAULT 0,
          created_at TEXT NOT NULL
        )
        """);
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS categories (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          name TEXT NOT NULL,
          parent_id INTEGER REFERENCES categories(id) ON DELETE RESTRICT,
          kind TEXT NOT NULL CHECK(kind IN ('INCOME', 'EXPENSE')),
          UNIQUE(name, parent_id, kind)
        )
        """);
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS transactions (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
          category_id INTEGER REFERENCES categories(id) ON DELETE RESTRICT,
          amount_cents INTEGER NOT NULL,
          tx_date TEXT NOT NULL,
          payee TEXT NOT NULL DEFAULT '',
          note TEXT NOT NULL DEFAULT '',
          created_at TEXT NOT NULL
        )
        """);
    stmt.execute("PRAGMA user_version = 1");
  }

  private static void applyV2(Statement stmt) throws SQLException {
    stmt.execute("ALTER TABLE transactions ADD COLUMN tags TEXT NOT NULL DEFAULT ''");
    stmt.execute("ALTER TABLE transactions ADD COLUMN transfer_group_id TEXT");
    stmt.execute("ALTER TABLE transactions ADD COLUMN recurring_rule_id INTEGER");
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS recurring_rules (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
          category_id INTEGER NOT NULL REFERENCES categories(id) ON DELETE RESTRICT,
          amount_cents INTEGER NOT NULL,
          frequency TEXT NOT NULL CHECK(frequency IN ('WEEKLY', 'MONTHLY')),
          start_date TEXT NOT NULL,
          day_param INTEGER NOT NULL,
          payee TEXT NOT NULL DEFAULT '',
          note TEXT NOT NULL DEFAULT '',
          active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0, 1))
        )
        """);
    stmt.execute(
        """
        CREATE UNIQUE INDEX IF NOT EXISTS idx_tx_recurring_unique
        ON transactions(recurring_rule_id, tx_date)
        WHERE recurring_rule_id IS NOT NULL
        """);
    stmt.execute("PRAGMA user_version = 2");
  }

  private static void applyV3(Statement stmt) throws SQLException {
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS budgets (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          category_id INTEGER NOT NULL REFERENCES categories(id) ON DELETE CASCADE,
          year_month TEXT NOT NULL,
          limit_cents INTEGER NOT NULL CHECK(limit_cents >= 0),
          UNIQUE(category_id, year_month)
        )
        """);
    stmt.execute("CREATE INDEX IF NOT EXISTS idx_tx_date ON transactions(tx_date)");
    stmt.execute("CREATE INDEX IF NOT EXISTS idx_tx_account ON transactions(account_id)");
    stmt.execute("PRAGMA user_version = 3");
  }

  private static int readUserVersion(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("PRAGMA user_version")) {
      return rs.next() ? rs.getInt(1) : 0;
    }
  }

  /** Safely rolls back a failed transaction while preserving primary exception context. */
  public static void rollbackQuietly(Connection conn, SQLException cause) {
    try {
      conn.rollback();
    } catch (SQLException suppressed) {
      cause.addSuppressed(suppressed);
    }
  }
}
