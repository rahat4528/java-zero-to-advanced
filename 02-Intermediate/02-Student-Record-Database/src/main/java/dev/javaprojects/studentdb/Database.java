package dev.javaprojects.studentdb;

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

/**
 * SQLite connection factory and schema migrator enforcing foreign keys, WAL mode, busy timeout, and
 * {@code PRAGMA user_version} migrations.
 */
public final class Database implements AutoCloseable {
  /** Current schema version applied automatically on {@link #migrateToLatest()}. */
  public static final int LATEST_VERSION = 2;

  private final String jdbcUrl;
  private final boolean inMemory;
  private final Connection anchorConnection;

  private Database(String jdbcUrl, boolean inMemory) throws SQLException {
    this.jdbcUrl = Objects.requireNonNull(jdbcUrl, "jdbcUrl must not be null");
    this.inMemory = inMemory;
    this.anchorConnection = inMemory ? openConfiguredConnection() : null;
  }

  /** Functional action executed inside an explicit SQLite transaction. */
  @FunctionalInterface
  public interface SqlTransaction<T> {
    /** Runs work using {@code conn} and returns a result. */
    T execute(Connection conn) throws SQLException;
  }

  /** Opens a file-backed SQLite database at {@code dbPath} and runs schema migrations to v2. */
  public static Database openFile(Path dbPath) {
    Objects.requireNonNull(dbPath, "dbPath must not be null");
    try {
      Path parent = dbPath.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Database db =
          new Database("jdbc:sqlite:" + dbPath.toAbsolutePath().normalize(), false);
      db.migrateTo(LATEST_VERSION);
      return db;
    } catch (IOException | SQLException ex) {
      throw new StudentDbException("Failed to open database at " + dbPath, ex);
    }
  }

  /**
   * Opens a named shared-cache in-memory SQLite database migrated to the latest schema version.
   */
  public static Database openInMemory() {
    return openInMemory(LATEST_VERSION);
  }

  /** Opens a shared-cache in-memory SQLite database migrated up to {@code targetVersion}. */
  public static Database openInMemory(int targetVersion) {
    String name = "studentdb_" + UUID.randomUUID().toString().replace("-", "");
    String url = "jdbc:sqlite:file:" + name + "?mode=memory&cache=shared";
    try {
      Database db = new Database(url, true);
      db.migrateTo(targetVersion);
      return db;
    } catch (SQLException ex) {
      throw new StudentDbException("Failed to initialize in-memory SQLite database", ex);
    }
  }

  /** Opens a new JDBC connection with {@code foreign_keys=ON} and busy timeout applied. */
  public Connection getConnection() throws SQLException {
    return openConfiguredConnection();
  }

  /** Executes {@code work} within an explicit SQL transaction, rolling back on any error. */
  public <T> T inTransaction(SqlTransaction<T> work) {
    Objects.requireNonNull(work, "work must not be null");
    try (Connection conn = getConnection()) {
      conn.setAutoCommit(false);
      try {
        T result = work.execute(conn);
        conn.commit();
        return result;
      } catch (SQLException | RuntimeException ex) {
        try {
          conn.rollback();
        } catch (SQLException rollbackEx) {
          ex.addSuppressed(rollbackEx);
        }
        if (ex instanceof StudentDbException sde) {
          throw sde;
        }
        throw translateSqlException(ex);
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw translateSqlException(ex);
    }
  }

  /** Returns the current {@code PRAGMA user_version} schema version. */
  public int schemaVersion() {
    try (Connection conn = getConnection();
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("PRAGMA user_version")) {
      return rs.next() ? rs.getInt(1) : 0;
    } catch (SQLException ex) {
      throw new StudentDbException("Failed to query PRAGMA user_version", ex);
    }
  }

  /** Migrates the database incrementally up to {@link #LATEST_VERSION}. */
  public void migrateToLatest() {
    migrateTo(LATEST_VERSION);
  }

  /** Migrates the database incrementally up to {@code targetVersion}. */
  public void migrateTo(int targetVersion) {
    if (targetVersion < 0 || targetVersion > LATEST_VERSION) {
      throw new StudentDbException("Unsupported schema target version: " + targetVersion);
    }
    inTransaction(
        conn -> {
          int current = queryUserVersion(conn);
          if (current < 1 && targetVersion >= 1) {
            applyV1(conn);
            current = 1;
          }
          if (current < 2 && targetVersion >= 2) {
            applyV2(conn);
          }
          return null;
        });
  }

  @Override
  public void close() {
    if (anchorConnection != null) {
      try {
        anchorConnection.close();
      } catch (SQLException ex) {
        throw new StudentDbException("Failed to close anchor in-memory connection", ex);
      }
    }
  }

  /** Translates common SQLite constraint exceptions into domain exceptions. */
  public static StudentDbException translateSqlException(Exception ex) {
    String msg = ex.getMessage() == null ? "Database error" : ex.getMessage();
    if (msg.contains("SQLITE_CONSTRAINT_UNIQUE") || msg.contains("UNIQUE constraint failed")) {
      return new StudentDbException("Duplicate unique record: " + msg, ex);
    }
    if (msg.contains("SQLITE_CONSTRAINT_FOREIGNKEY")
        || msg.contains("FOREIGN KEY constraint failed")) {
      return new StudentDbException("Foreign key constraint violation: " + msg, ex);
    }
    return new StudentDbException("Database operation failed: " + msg, ex);
  }

  private Connection openConfiguredConnection() throws SQLException {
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

  private static int queryUserVersion(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("PRAGMA user_version")) {
      return rs.next() ? rs.getInt(1) : 0;
    }
  }

  private static void applyV1(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement()) {
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS students (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            roll TEXT NOT NULL UNIQUE,
            name TEXT NOT NULL,
            email TEXT NOT NULL,
            dept TEXT NOT NULL,
            enrolled_year INTEGER NOT NULL
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS courses (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            code TEXT NOT NULL UNIQUE,
            title TEXT NOT NULL,
            credits REAL NOT NULL CHECK(credits > 0)
          )
          """);
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS enrollments (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            student_id INTEGER NOT NULL REFERENCES students(id) ON DELETE CASCADE,
            course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE RESTRICT,
            semester TEXT NOT NULL,
            marks REAL NOT NULL CHECK(marks >= 0 AND marks <= 100),
            UNIQUE(student_id, course_id, semester)
          )
          """);
      stmt.execute("PRAGMA user_version = 1");
    }
  }

  private static void applyV2(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement()) {
      stmt.execute("CREATE INDEX IF NOT EXISTS idx_students_dept ON students(dept)");
      stmt.execute(
          "CREATE INDEX IF NOT EXISTS idx_enrollments_student ON enrollments(student_id)");
      stmt.execute("PRAGMA user_version = 2");
    }
  }
}
