package dev.javaprojects.carrental;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.UUID;

/** SQLite connection factory, transaction runner, and {@code PRAGMA user_version} migrator. */
public final class Database implements AutoCloseable {
  private final String jdbcUrl;
  private final boolean inMemory;
  private final Connection anchorConnection;

  /** Functional transaction callback returning a typed result. */
  @FunctionalInterface
  public interface SqlTransaction<T> {
    /** Executes JDBC statements inside an uncommitted transaction. */
    T execute(Connection conn) throws SQLException;
  }

  private Database(String jdbcUrl, boolean inMemory) throws SQLException {
    this.jdbcUrl = Objects.requireNonNull(jdbcUrl, "jdbcUrl must not be null");
    this.inMemory = inMemory;
    this.anchorConnection = inMemory ? openRawConnection() : null;
  }

  /** Opens a file-backed SQLite database and applies pending schema migrations. */
  public static Database openFile(Path dbPath) {
    Objects.requireNonNull(dbPath, "dbPath must not be null");
    try {
      Path abs = dbPath.toAbsolutePath().normalize();
      Path parent = abs.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Database db = new Database("jdbc:sqlite:" + abs, false);
      db.migrate();
      return db;
    } catch (IOException | SQLException ex) {
      throw new RentalException("Failed to open car rental database: " + dbPath, ex);
    }
  }

  /** Opens an isolated shared-cache in-memory SQLite database anchored until {@link #close()}. */
  public static Database openInMemory() {
    String url =
        "jdbc:sqlite:file:rental_"
            + UUID.randomUUID().toString().replace("-", "")
            + "?mode=memory&cache=shared";
    try {
      Database db = new Database(url, true);
      db.migrate();
      return db;
    } catch (SQLException ex) {
      throw new RentalException("Failed to open in-memory database", ex);
    }
  }

  /** Opens a connection configured with foreign keys and busy timeout. */
  public Connection openConnection() throws SQLException {
    return openRawConnection();
  }

  /** Executes {@code work} inside a commit/rollback SQLite transaction. */
  public <T> T inTransaction(SqlTransaction<T> work) {
    Objects.requireNonNull(work, "work must not be null");
    try (Connection conn = openRawConnection()) {
      conn.setAutoCommit(false);
      try {
        T result = work.execute(conn);
        conn.commit();
        return result;
      } catch (SQLException | RuntimeException ex) {
        try {
          conn.rollback();
        } catch (SQLException rbEx) {
          ex.addSuppressed(rbEx);
        }
        if (ex instanceof RentalException rentalEx) {
          throw rentalEx;
        }
        throw new RentalException("Database transaction failed: " + ex.getMessage(), ex);
      } finally {
        try {
          conn.setAutoCommit(true);
        } catch (SQLException ignored) {
          // Connection closing via try-with-resources
        }
      }
    } catch (SQLException ex) {
      throw new RentalException("Failed opening database transaction", ex);
    }
  }

  @Override
  public void close() {
    if (anchorConnection != null) {
      try {
        anchorConnection.close();
      } catch (SQLException ex) {
        throw new RentalException("Failed closing in-memory database anchor", ex);
      }
    }
  }

  private Connection openRawConnection() throws SQLException {
    Connection conn = DriverManager.getConnection(jdbcUrl);
    try (Statement stmt = conn.createStatement()) {
      stmt.execute("PRAGMA foreign_keys = ON");
      stmt.execute("PRAGMA busy_timeout = 5000");
      if (!inMemory) {
        stmt.execute("PRAGMA journal_mode = WAL");
      }
    }
    return conn;
  }

  private void migrate() {
    inTransaction(
        conn -> {
          int version = queryVersion(conn);
          if (version < 1) {
            applyV1(conn);
            try (Statement stmt = conn.createStatement()) {
              stmt.execute("PRAGMA user_version = 1");
            }
          }
          return null;
        });
  }

  private int queryVersion(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("PRAGMA user_version")) {
      return rs.next() ? rs.getInt(1) : 0;
    }
  }

  private void applyV1(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement()) {
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS vehicles (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            plate TEXT NOT NULL UNIQUE COLLATE NOCASE,
            type TEXT NOT NULL,
            model TEXT NOT NULL,
            mileage_km INTEGER NOT NULL CHECK(mileage_km >= 0)
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS customers (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            license_no TEXT NOT NULL UNIQUE COLLATE NOCASE,
            name TEXT NOT NULL,
            phone TEXT NOT NULL
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS bookings (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
            customer_id INTEGER NOT NULL REFERENCES customers(id) ON DELETE RESTRICT,
            start_date TEXT NOT NULL,
            end_date TEXT NOT NULL,
            status TEXT NOT NULL,
            base_quote_cents INTEGER NOT NULL CHECK(base_quote_cents >= 0),
            deposit_cents INTEGER NOT NULL CHECK(deposit_cents >= 0),
            late_fee_cents INTEGER NOT NULL DEFAULT 0,
            damage_fee_cents INTEGER NOT NULL DEFAULT 0,
            cancellation_fee_cents INTEGER NOT NULL DEFAULT 0,
            total_charged_cents INTEGER NOT NULL DEFAULT 0,
            created_at_utc TEXT NOT NULL,
            start_mileage_km INTEGER,
            end_mileage_km INTEGER,
            notes TEXT NOT NULL DEFAULT ''
          )
          """);
      stmt.execute(
          "CREATE INDEX IF NOT EXISTS idx_bookings_vehicle_status ON bookings(vehicle_id, status)");
    }
  }
}
