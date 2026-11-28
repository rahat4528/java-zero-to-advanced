package dev.javaprojects.cloudstorage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/** SQLite repository connection manager enabling FK, WAL, busy timeout, and v1 migrations. */
public final class Database {
  private static final int LATEST_VERSION = 1;
  private final String jdbcUrl;

  /** Opens or initializes a cloud storage metadata database at {@code dbPath}. */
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
      throw new CloudException(500, "Failed initializing cloud storage SQLite database", ex);
    }
  }

  /** Opens a configured connection with foreign keys, WAL mode, and 5s busy timeout. */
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
          quota_bytes INTEGER NOT NULL,
          used_bytes INTEGER NOT NULL DEFAULT 0,
          created_at_utc TEXT NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS sessions (
          token_hash TEXT PRIMARY KEY,
          user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
          expires_at_utc TEXT NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS files (
          id TEXT PRIMARY KEY,
          owner_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
          virtual_path TEXT NOT NULL,
          size_bytes INTEGER NOT NULL,
          sha256_hex TEXT NOT NULL,
          blob_key TEXT NOT NULL,
          created_at_utc TEXT NOT NULL,
          UNIQUE(owner_id, virtual_path)
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS upload_sessions (
          upload_id TEXT PRIMARY KEY,
          owner_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
          virtual_path TEXT NOT NULL,
          total_bytes INTEGER NOT NULL,
          chunk_size INTEGER NOT NULL,
          total_chunks INTEGER NOT NULL,
          status TEXT NOT NULL CHECK(status IN ('OPEN', 'COMMITTED', 'ABORTED')),
          created_at_utc TEXT NOT NULL
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS upload_chunks (
          upload_id TEXT NOT NULL REFERENCES upload_sessions(upload_id) ON DELETE CASCADE,
          chunk_index INTEGER NOT NULL,
          chunk_sha256 TEXT NOT NULL,
          chunk_size INTEGER NOT NULL,
          PRIMARY KEY (upload_id, chunk_index)
        )
        """);
    st.execute(
        """
        CREATE TABLE IF NOT EXISTS share_links (
          share_token TEXT PRIMARY KEY,
          file_id TEXT NOT NULL REFERENCES files(id) ON DELETE CASCADE,
          owner_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
          passphrase_hash TEXT,
          expires_at_utc TEXT NOT NULL,
          created_at_utc TEXT NOT NULL
        )
        """);
  }
}
