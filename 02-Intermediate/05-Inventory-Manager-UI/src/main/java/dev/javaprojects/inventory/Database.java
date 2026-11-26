package dev.javaprojects.inventory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * SQLite connection factory, transaction coordinator, and schema migrator ({@code PRAGMA
 * user_version}) for {@code 05-Inventory-Manager-UI}.
 */
public final class Database implements AutoCloseable {
  private static final List<String> DEFAULT_CATEGORIES =
      List.of("General", "Electronics", "Hardware", "Peripherals", "Office Supplies");

  private final String jdbcUrl;
  private final boolean inMemory;
  private final Connection anchorConnection;

  /** Functional transaction callback returning a typed result. */
  @FunctionalInterface
  public interface SqlTransaction<T> {
    /** Executes JDBC work using an uncommitted transactional connection. */
    T execute(Connection conn) throws SQLException;
  }

  private Database(String jdbcUrl, boolean inMemory) throws SQLException {
    this.jdbcUrl = Objects.requireNonNull(jdbcUrl, "jdbcUrl must not be null");
    this.inMemory = inMemory;
    this.anchorConnection = inMemory ? openRawConnection() : null;
  }

  /** Opens a file-backed SQLite database and runs pending migrations. */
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
      throw new InventoryException("Failed to open inventory database: " + dbPath, ex);
    }
  }

  /** Opens a shared-cache in-memory SQLite database anchored until {@link #close()}. */
  public static Database openInMemory() {
    String url =
        "jdbc:sqlite:file:inv_"
            + UUID.randomUUID().toString().replace("-", "")
            + "?mode=memory&cache=shared";
    try {
      Database db = new Database(url, true);
      db.migrate();
      return db;
    } catch (SQLException ex) {
      throw new InventoryException("Failed to open in-memory inventory database", ex);
    }
  }

  /** Opens a configured connection with foreign keys and busy timeout enabled. */
  public Connection openConnection() throws SQLException {
    return openRawConnection();
  }

  /** Executes {@code work} inside an explicit commit/rollback transaction. */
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
        if (ex instanceof InventoryException invEx) {
          throw invEx;
        }
        throw new InventoryException("Database transaction failed: " + ex.getMessage(), ex);
      } finally {
        try {
          conn.setAutoCommit(true);
        } catch (SQLException ignored) {
          // Connection is closing via try-with-resources
        }
      }
    } catch (SQLException ex) {
      throw new InventoryException("Failed opening transactional connection", ex);
    }
  }

  @Override
  public void close() {
    if (anchorConnection != null) {
      try {
        anchorConnection.close();
      } catch (SQLException ex) {
        throw new InventoryException("Failed to close in-memory anchor connection", ex);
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

  private void migrate() throws SQLException {
    inTransaction(
        conn -> {
          int version = queryUserVersion(conn);
          if (version < 1) {
            applyV1(conn);
            try (Statement stmt = conn.createStatement()) {
              stmt.execute("PRAGMA user_version = 1");
            }
          }
          return null;
        });
  }

  private int queryUserVersion(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("PRAGMA user_version")) {
      return rs.next() ? rs.getInt(1) : 0;
    }
  }

  private void applyV1(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement()) {
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS categories (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL UNIQUE COLLATE NOCASE
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS items (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            sku TEXT NOT NULL UNIQUE COLLATE NOCASE,
            name TEXT NOT NULL,
            category_id INTEGER NOT NULL REFERENCES categories(id) ON DELETE RESTRICT,
            unit_price_cents INTEGER NOT NULL CHECK(unit_price_cents >= 0),
            quantity INTEGER NOT NULL CHECK(quantity >= 0),
            reorder_level INTEGER NOT NULL CHECK(reorder_level >= 0)
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS stock_movements (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            item_id INTEGER NOT NULL REFERENCES items(id) ON DELETE CASCADE,
            delta INTEGER NOT NULL CHECK(delta != 0),
            reason TEXT NOT NULL,
            ts_utc TEXT NOT NULL,
            note TEXT NOT NULL DEFAULT ''
          )
          """);
      stmt.execute(
          "CREATE INDEX IF NOT EXISTS idx_movements_item_ts ON stock_movements(item_id, ts_utc)");
    }
    try (PreparedStatement insertCat =
        conn.prepareStatement("INSERT OR IGNORE INTO categories (name) VALUES (?)")) {
      for (String cat : DEFAULT_CATEGORIES) {
        insertCat.setString(1, cat);
        insertCat.executeUpdate();
      }
    }
  }
}
