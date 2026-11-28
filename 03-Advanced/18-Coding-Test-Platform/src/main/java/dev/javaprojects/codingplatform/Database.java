package dev.javaprojects.codingplatform;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/** SQLite store for contest start times and judged submissions ({@code PRAGMA user_version = 1}). */
public final class Database {
  private static final int LATEST_VERSION = 1;
  private final String jdbcUrl;

  /** Opens or initializes coding platform SQLite DB at {@code dbPath}. */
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
      throw new PlatformException(1, "Failed initializing coding platform SQLite DB", ex);
    }
  }

  /** Opens connection enabling foreign keys, WAL mode, and 5s busy timeout. */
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
        int ver = 0;
        try (ResultSet rs = st.executeQuery("PRAGMA user_version")) {
          if (rs.next()) {
            ver = rs.getInt(1);
          }
        }
        if (ver < 1) {
          st.execute(
              """
              CREATE TABLE IF NOT EXISTS contest_meta (
                id INTEGER PRIMARY KEY CHECK(id = 1),
                start_utc TEXT NOT NULL
              )
              """);
          st.execute(
              """
              CREATE TABLE IF NOT EXISTS submissions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                username TEXT NOT NULL,
                problem_id TEXT NOT NULL,
                verdict TEXT NOT NULL CHECK(verdict IN ('AC','WA','TLE','MLE','RE','CE','OLE','IE')),
                passed_tests INTEGER NOT NULL,
                total_tests INTEGER NOT NULL,
                elapsed_ms INTEGER NOT NULL,
                details TEXT NOT NULL,
                submitted_at_utc TEXT NOT NULL
              )
              """);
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
}
