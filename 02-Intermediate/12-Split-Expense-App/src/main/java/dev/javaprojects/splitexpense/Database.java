package dev.javaprojects.splitexpense;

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

/** SQLite connection factory, transaction coordinator, and schema migrator. */
public final class Database implements AutoCloseable {
  private final String jdbcUrl;
  private final boolean inMemory;
  private final Connection anchorConnection;

  /** Transactional SQL work unit returning a result. */
  @FunctionalInterface
  public interface SqlTransaction<T> {
    /** Executes statements inside a commit/rollback SQLite transaction. */
    T run(Connection conn) throws SQLException;
  }

  private Database(String jdbcUrl, boolean inMemory) throws SQLException {
    this.jdbcUrl = Objects.requireNonNull(jdbcUrl, "jdbcUrl must not be null");
    this.inMemory = inMemory;
    this.anchorConnection = inMemory ? openRawConnection() : null;
  }

  /** Opens or initializes a file-backed SQLite database at {@code dbPath}. */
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
      throw new SplitExpenseException("Failed opening split expense DB: " + dbPath, ex);
    }
  }

  /** Opens an isolated shared-cache in-memory SQLite store for unit tests. */
  public static Database openInMemory() {
    String url =
        "jdbc:sqlite:file:split_"
            + UUID.randomUUID().toString().replace("-", "")
            + "?mode=memory&cache=shared";
    try {
      Database db = new Database(url, true);
      db.migrate();
      return db;
    } catch (SQLException ex) {
      throw new SplitExpenseException("Failed opening in-memory split expense DB", ex);
    }
  }

  /** Opens a configured connection with foreign keys and busy timeout enabled. */
  public Connection openConnection() throws SQLException {
    return openRawConnection();
  }

  /** Executes {@code work} inside an explicit commit/rollback SQLite transaction. */
  public <T> T inTransaction(SqlTransaction<T> work) {
    Objects.requireNonNull(work, "work must not be null");
    try (Connection conn = openRawConnection()) {
      conn.setAutoCommit(false);
      try {
        T result = work.run(conn);
        conn.commit();
        return result;
      } catch (SQLException | RuntimeException ex) {
        try {
          conn.rollback();
        } catch (SQLException rbEx) {
          ex.addSuppressed(rbEx);
        }
        if (ex instanceof SplitExpenseException seEx) {
          throw seEx;
        }
        throw new SplitExpenseException("Transaction failed: " + ex.getMessage(), ex);
      } finally {
        try {
          conn.setAutoCommit(true);
        } catch (SQLException ignored) {
          // Closing connection
        }
      }
    } catch (SQLException ex) {
      throw new SplitExpenseException("Failed starting database transaction", ex);
    }
  }

  @Override
  public void close() {
    if (anchorConnection != null) {
      try {
        anchorConnection.close();
      } catch (SQLException ex) {
        throw new SplitExpenseException("Failed closing in-memory database anchor", ex);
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
          int ver = 0;
          try (Statement st = conn.createStatement();
              ResultSet rs = st.executeQuery("PRAGMA user_version")) {
            if (rs.next()) {
              ver = rs.getInt(1);
            }
          }
          if (ver < 1) {
            applyV1(conn);
            try (Statement st = conn.createStatement()) {
              st.execute("PRAGMA user_version = 1");
            }
          }
          return null;
        });
  }

  private static void applyV1(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement()) {
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS groups (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL UNIQUE COLLATE NOCASE
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS members (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            group_id INTEGER NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
            name TEXT NOT NULL,
            UNIQUE(group_id, name COLLATE NOCASE)
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS expenses (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            group_id INTEGER NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
            payer_member_id INTEGER NOT NULL REFERENCES members(id) ON DELETE RESTRICT,
            description TEXT NOT NULL,
            expense_date TEXT NOT NULL,
            total_cents INTEGER NOT NULL CHECK(total_cents > 0)
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS expense_shares (
            expense_id INTEGER NOT NULL REFERENCES expenses(id) ON DELETE CASCADE,
            member_id INTEGER NOT NULL REFERENCES members(id) ON DELETE CASCADE,
            share_cents INTEGER NOT NULL CHECK(share_cents >= 0),
            PRIMARY KEY(expense_id, member_id)
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS settlements (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            group_id INTEGER NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
            from_member_id INTEGER NOT NULL REFERENCES members(id) ON DELETE RESTRICT,
            to_member_id INTEGER NOT NULL REFERENCES members(id) ON DELETE RESTRICT,
            amount_cents INTEGER NOT NULL CHECK(amount_cents > 0),
            settled_date TEXT NOT NULL
          )
          """);
    }
  }
}
