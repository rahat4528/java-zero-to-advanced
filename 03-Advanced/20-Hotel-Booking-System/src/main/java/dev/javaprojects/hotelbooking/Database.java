package dev.javaprojects.hotelbooking;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/** SQLite storage manager enabling FK, WAL mode, 10s busy timeout, and v1 hotel schema. */
public final class Database {
  private static final int LATEST_VERSION = 1;
  private final String jdbcUrl;

  /** Opens or initializes the hotel booking SQLite DB at {@code dbPath}. */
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
      throw new HotelException(
          HotelException.ErrorCode.STORAGE, "Failed initializing hotel SQLite DB", ex);
    }
  }

  /** Opens configured SQLite connection enforcing FKs, WAL mode, and 10-second busy timeout. */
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
        int ver = 0;
        try (ResultSet rs = st.executeQuery("PRAGMA user_version")) {
          if (rs.next()) {
            ver = rs.getInt(1);
          }
        }
        if (ver < 1) {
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
        CREATE TABLE IF NOT EXISTS rooms (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          room_number TEXT NOT NULL UNIQUE,
          room_type TEXT NOT NULL,
          base_rate_cents INTEGER NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS reservations (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          room_id INTEGER NOT NULL REFERENCES rooms(id),
          guest_name TEXT NOT NULL,
          check_in_date TEXT NOT NULL,
          check_out_date TEXT NOT NULL,
          status TEXT NOT NULL CHECK(status IN ('CONFIRMED','CHECKED_IN','CHECKED_OUT','CANCELLED')),
          invoice_total_cents INTEGER NOT NULL,
          discount_pct INTEGER NOT NULL DEFAULT 0,
          tax_cents INTEGER NOT NULL,
          created_by_role TEXT NOT NULL,
          created_at_utc TEXT NOT NULL,
          cancelled_at_utc TEXT,
          refund_cents INTEGER NOT NULL DEFAULT 0
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS maintenance_blocks (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          room_id INTEGER NOT NULL REFERENCES rooms(id),
          start_date TEXT NOT NULL,
          end_date TEXT NOT NULL,
          reason TEXT NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS payments (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          reservation_id INTEGER NOT NULL REFERENCES reservations(id),
          amount_cents INTEGER NOT NULL,
          kind TEXT NOT NULL CHECK(kind IN ('PAYMENT','REFUND')),
          recorded_at_utc TEXT NOT NULL
        )
        """);
  }
}
