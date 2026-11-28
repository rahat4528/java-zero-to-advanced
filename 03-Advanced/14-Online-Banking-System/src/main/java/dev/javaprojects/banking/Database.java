package dev.javaprojects.banking;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/** SQLite banking database configuring WAL, foreign keys, 10s busy timeout, and immutable triggers. */
public final class Database {
  private static final int LATEST_VERSION = 1;
  private final String jdbcUrl;

  /** Initializes SQLite ledger database and executes schema migrations. */
  public Database(Path dbPath) {
    Objects.requireNonNull(dbPath, "dbPath");
    try {
      Path abs = dbPath.toAbsolutePath();
      if (abs.getParent() != null) {
        Files.createDirectories(abs.getParent());
      }
      this.jdbcUrl = "jdbc:sqlite:" + abs;
      migrate();
    } catch (Exception ex) {
      throw new BankingException(
          BankingException.ErrorCode.STORAGE, "Failed initializing banking database", ex);
    }
  }

  /** Opens a SQLite connection configured with FK, WAL mode, and 10-second busy timeout. */
  public Connection openConnection() throws SQLException {
    Connection conn = DriverManager.getConnection(jdbcUrl);
    try (Statement st = conn.createStatement()) {
      st.execute("PRAGMA foreign_keys = ON");
      st.execute("PRAGMA journal_mode = WAL");
      st.execute("PRAGMA busy_timeout = 10000");
    }
    return conn;
  }

  private void migrate() throws SQLException {
    try (Connection conn = openConnection()) {
      conn.setAutoCommit(false);
      try (Statement st = conn.createStatement()) {
        int current = 0;
        try (ResultSet rs = st.executeQuery("PRAGMA user_version")) {
          if (rs.next()) {
            current = rs.getInt(1);
          }
        }
        if (current < 1) {
          applyV1(st);
          st.execute("PRAGMA user_version = " + LATEST_VERSION);
        }
        conn.commit();
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    }
  }

  private static void applyV1(Statement st) throws SQLException {
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS users (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          username TEXT NOT NULL UNIQUE,
          password_hash TEXT NOT NULL,
          role TEXT NOT NULL CHECK(role IN ('CUSTOMER', 'TELLER', 'ADMIN')),
          full_name TEXT NOT NULL,
          totp_secret_b32 TEXT,
          active INTEGER NOT NULL DEFAULT 1
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS accounts (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          account_number TEXT NOT NULL UNIQUE,
          owner_user_id INTEGER REFERENCES users(id),
          account_type TEXT NOT NULL CHECK(account_type IN ('CHECKING', 'SAVINGS', 'SYSTEM')),
          balance_cents INTEGER NOT NULL DEFAULT 0,
          daily_limit_cents INTEGER NOT NULL DEFAULT 0,
          apy_bps INTEGER NOT NULL DEFAULT 0
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS journal_entries (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          actor_user_id INTEGER REFERENCES users(id),
          idempotency_key TEXT,
          entry_type TEXT NOT NULL CHECK(entry_type IN ('DEPOSIT', 'WITHDRAW', 'TRANSFER', 'INTEREST', 'REVERSAL')),
          description TEXT NOT NULL,
          posted_at_utc TEXT NOT NULL,
          reversed_journal_id INTEGER REFERENCES journal_entries(id),
          UNIQUE(actor_user_id, idempotency_key)
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS postings (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          journal_id INTEGER NOT NULL REFERENCES journal_entries(id),
          account_id INTEGER NOT NULL REFERENCES accounts(id),
          amount_cents INTEGER NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS interest_runs (
          account_id INTEGER NOT NULL REFERENCES accounts(id),
          year_month TEXT NOT NULL,
          journal_id INTEGER NOT NULL REFERENCES journal_entries(id),
          PRIMARY KEY (account_id, year_month)
        )
        """);

    // Immutability triggers blocking any modification or deletion of ledger history
    st.execute(
        """
        CREATE TRIGGER IF NOT EXISTS trg_journal_no_update
        BEFORE UPDATE ON journal_entries
        BEGIN
          SELECT RAISE(ABORT, 'journal_entries is append-only/immutable');
        END
        """);
    st.execute(
        """
        CREATE TRIGGER IF NOT EXISTS trg_journal_no_delete
        BEFORE DELETE ON journal_entries
        BEGIN
          SELECT RAISE(ABORT, 'journal_entries is append-only/immutable');
        END
        """);
    st.execute(
        """
        CREATE TRIGGER IF NOT EXISTS trg_postings_no_update
        BEFORE UPDATE ON postings
        BEGIN
          SELECT RAISE(ABORT, 'postings is append-only/immutable');
        END
        """);
    st.execute(
        """
        CREATE TRIGGER IF NOT EXISTS trg_postings_no_delete
        BEFORE DELETE ON postings
        BEGIN
          SELECT RAISE(ABORT, 'postings is append-only/immutable');
        END
        """);
  }
}
