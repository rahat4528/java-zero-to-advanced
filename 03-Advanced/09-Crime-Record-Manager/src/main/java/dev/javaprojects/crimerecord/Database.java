package dev.javaprojects.crimerecord;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/** SQLite storage manager configuring WAL mode, foreign keys, busy timeout, and migrations. */
public final class Database {
  private static final int LATEST_VERSION = 1;
  private final String jdbcUrl;

  /** Opens or initializes a SQLite crime record database at {@code dbPath}. */
  public Database(Path dbPath) {
    Objects.requireNonNull(dbPath, "dbPath");
    try {
      if (dbPath.getParent() != null) {
        Files.createDirectories(dbPath.getParent());
      }
      this.jdbcUrl = "jdbc:sqlite:" + dbPath.toAbsolutePath();
      migrate();
    } catch (Exception ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed initializing SQLite database", ex);
    }
  }

  /** Opens a configured connection enforcing foreign keys, WAL journal, and 5s busy timeout. */
  public Connection openConnection() throws SQLException {
    Connection conn = DriverManager.getConnection(jdbcUrl);
    try (Statement st = conn.createStatement()) {
      st.execute("PRAGMA foreign_keys = ON");
      st.execute("PRAGMA journal_mode = WAL");
      st.execute("PRAGMA busy_timeout = 5000");
    }
    return conn;
  }

  private void migrate() throws SQLException {
    try (Connection conn = openConnection()) {
      conn.setAutoCommit(false);
      try (Statement st = conn.createStatement()) {
        int currentVersion = 0;
        try (ResultSet rs = st.executeQuery("PRAGMA user_version")) {
          if (rs.next()) {
            currentVersion = rs.getInt(1);
          }
        }
        if (currentVersion < 1) {
          applyV1Schema(st);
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

  private static void applyV1Schema(Statement st) throws SQLException {
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS users (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          username TEXT NOT NULL UNIQUE,
          password_hash TEXT NOT NULL,
          role TEXT NOT NULL CHECK(role IN ('ADMIN', 'OFFICER', 'VIEWER')),
          full_name TEXT NOT NULL,
          failed_attempts INTEGER NOT NULL DEFAULT 0,
          locked_until_utc TEXT,
          active INTEGER NOT NULL DEFAULT 1
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS cases (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          case_number TEXT NOT NULL UNIQUE,
          title TEXT NOT NULL,
          category TEXT NOT NULL,
          severity TEXT NOT NULL CHECK(severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
          status TEXT NOT NULL CHECK(status IN ('OPEN', 'UNDER_INVESTIGATION', 'CLOSED')),
          summary TEXT NOT NULL,
          lead_officer TEXT NOT NULL,
          opened_at_utc TEXT NOT NULL,
          updated_at_utc TEXT NOT NULL,
          closed_at_utc TEXT
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS persons (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          case_id INTEGER NOT NULL REFERENCES cases(id) ON DELETE CASCADE,
          full_name TEXT NOT NULL,
          role_in_case TEXT NOT NULL,
          dob TEXT NOT NULL,
          contact_info TEXT NOT NULL,
          address TEXT NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS evidence_items (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          case_id INTEGER NOT NULL REFERENCES cases(id) ON DELETE CASCADE,
          tag_number TEXT NOT NULL UNIQUE,
          description TEXT NOT NULL,
          collected_by TEXT NOT NULL,
          collected_at_utc TEXT NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS custody_transfers (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          evidence_id INTEGER NOT NULL REFERENCES evidence_items(id) ON DELETE CASCADE,
          from_custodian TEXT NOT NULL,
          to_custodian TEXT NOT NULL,
          reason TEXT NOT NULL,
          transferred_at_utc TEXT NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS case_notes (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          case_id INTEGER NOT NULL REFERENCES cases(id) ON DELETE CASCADE,
          author TEXT NOT NULL,
          content TEXT NOT NULL,
          created_at_utc TEXT NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS audit_log (
          seq_id INTEGER PRIMARY KEY,
          timestamp_utc TEXT NOT NULL,
          actor TEXT NOT NULL,
          role TEXT NOT NULL,
          action TEXT NOT NULL,
          target_type TEXT NOT NULL,
          target_id TEXT NOT NULL,
          details TEXT NOT NULL,
          prev_hash TEXT NOT NULL,
          row_hash TEXT NOT NULL
        )
        """);
  }
}
