package dev.javaprojects.phonebook;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/**
 * SQLite connection factory and {@code PRAGMA user_version} schema migrator ({@code v1 -> v2})
 * with foreign keys, WAL journal mode, and busy timeout enabled cleanly.
 */
public final class Database {
  /** Current latest schema version managed by {@link #migrateIfNeeded()}. */
  public static final int CURRENT_VERSION = 2;

  private final Path dbPath;

  /** Creates a SQLite database manager and executes pending schema migrations to v2. */
  public Database(Path dbPath) {
    this.dbPath = Objects.requireNonNull(dbPath, "dbPath").toAbsolutePath().normalize();
    ensureParentDir();
    migrateIfNeeded();
  }

  /** Opens a configured SQLite connection with foreign keys, WAL mode, and busy timeout. */
  public Connection openConnection() {
    try {
      Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
      try (Statement pragma = conn.createStatement()) {
        pragma.execute("PRAGMA foreign_keys = ON");
        pragma.execute("PRAGMA journal_mode = WAL");
        pragma.execute("PRAGMA synchronous = NORMAL");
        pragma.execute("PRAGMA busy_timeout = 5000");
      }
      return conn;
    } catch (SQLException ex) {
      throw new PhonebookException("Failed opening SQLite phonebook database: " + dbPath, ex);
    }
  }

  /** Reads the active {@code PRAGMA user_version} from the database. */
  public int schemaVersion() {
    try (Connection conn = openConnection()) {
      return readUserVersion(conn);
    } catch (SQLException ex) {
      throw new PhonebookException("Failed querying SQLite user_version", ex);
    }
  }

  /** Creates an initial v1-only schema database (used to verify v1->v2 upgrade path in tests). */
  public static void initializeV1SchemaOnly(Path dbPath) {
    Path normalized = Objects.requireNonNull(dbPath, "dbPath").toAbsolutePath().normalize();
    Path parent = normalized.getParent();
    if (parent != null) {
      try {
        Files.createDirectories(parent);
      } catch (IOException ex) {
        throw new PhonebookException("Failed creating DB folder: " + parent, ex);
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
        throw new PhonebookException("Failed applying v1 schema", ex);
      }
    } catch (SQLException ex) {
      throw new PhonebookException("Failed creating v1 SQLite database", ex);
    }
  }

  private void ensureParentDir() {
    Path parent = dbPath.getParent();
    if (parent != null) {
      try {
        Files.createDirectories(parent);
      } catch (IOException ex) {
        throw new PhonebookException("Failed creating phonebook directory: " + parent, ex);
      }
    }
  }

  private void migrateIfNeeded() {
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
          }
        }
        conn.commit();
      } catch (SQLException ex) {
        rollbackQuietly(conn, ex);
        throw new PhonebookException("Phonebook schema migration failed", ex);
      }
    } catch (SQLException ex) {
      throw new PhonebookException("Failed connecting to SQLite for migration", ex);
    }
  }

  private static void applyV1(Statement stmt) throws SQLException {
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS contacts (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          full_name TEXT NOT NULL,
          company TEXT NOT NULL DEFAULT '',
          note TEXT NOT NULL DEFAULT '',
          favorite INTEGER NOT NULL DEFAULT 0 CHECK(favorite IN (0, 1)),
          deleted INTEGER NOT NULL DEFAULT 0 CHECK(deleted IN (0, 1)),
          created_at TEXT NOT NULL
        )
        """);
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS phones (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          contact_id INTEGER NOT NULL REFERENCES contacts(id) ON DELETE CASCADE,
          label TEXT NOT NULL,
          number TEXT NOT NULL,
          normalized TEXT NOT NULL
        )
        """);
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS emails (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          contact_id INTEGER NOT NULL REFERENCES contacts(id) ON DELETE CASCADE,
          label TEXT NOT NULL,
          email TEXT NOT NULL
        )
        """);
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS groups (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          name TEXT NOT NULL UNIQUE
        )
        """);
    stmt.execute(
        """
        CREATE TABLE IF NOT EXISTS contact_groups (
          contact_id INTEGER NOT NULL REFERENCES contacts(id) ON DELETE CASCADE,
          group_id INTEGER NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
          PRIMARY KEY (contact_id, group_id)
        )
        """);
    stmt.execute("PRAGMA user_version = 1");
  }

  private static void applyV2(Statement stmt) throws SQLException {
    stmt.execute("ALTER TABLE contacts ADD COLUMN nickname TEXT NOT NULL DEFAULT ''");
    stmt.execute("ALTER TABLE contacts ADD COLUMN updated_at TEXT NOT NULL DEFAULT ''");
    stmt.execute("UPDATE contacts SET updated_at = created_at WHERE updated_at = ''");
    stmt.execute("CREATE INDEX IF NOT EXISTS idx_phones_normalized ON phones(normalized)");
    stmt.execute("CREATE INDEX IF NOT EXISTS idx_contacts_name ON contacts(full_name)");
    stmt.execute("PRAGMA user_version = 2");
  }

  private static int readUserVersion(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("PRAGMA user_version")) {
      return rs.next() ? rs.getInt(1) : 0;
    }
  }

  /** Safely rolls back a failed transaction, attaching rollback errors as suppressed. */
  public static void rollbackQuietly(Connection conn, SQLException cause) {
    try {
      conn.rollback();
    } catch (SQLException suppressed) {
      cause.addSuppressed(suppressed);
    }
  }
}
