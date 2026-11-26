package dev.javaprojects.typingtutor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * SQLite persistence store tracking per-user per-lesson best WPM, accuracy, stars, and attempts.
 */
public final class ProgressStore implements AutoCloseable {
  private final String jdbcUrl;
  private final boolean inMemory;
  private final Connection anchorConnection;

  /** Saved progress record for a user + lesson pair. */
  public record ProgressRecord(
      String username,
      String lessonId,
      double bestWpm,
      double bestAccuracy,
      int bestStars,
      int attempts,
      Instant updatedAt) {}

  private ProgressStore(String jdbcUrl, boolean inMemory) throws SQLException {
    this.jdbcUrl = Objects.requireNonNull(jdbcUrl, "jdbcUrl must not be null");
    this.inMemory = inMemory;
    this.anchorConnection = inMemory ? openConnection() : null;
  }

  /** Opens a file-backed SQLite progress database at {@code dbPath}. */
  public static ProgressStore openFile(Path dbPath) {
    Objects.requireNonNull(dbPath, "dbPath must not be null");
    try {
      Path parent = dbPath.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      ProgressStore store =
          new ProgressStore("jdbc:sqlite:" + dbPath.toAbsolutePath().normalize(), false);
      store.migrate();
      return store;
    } catch (IOException | SQLException ex) {
      throw new TypingTutorException("Failed to open progress database", ex);
    }
  }

  /** Opens a shared-cache in-memory SQLite store for unit tests. */
  public static ProgressStore openInMemory() {
    String url =
        "jdbc:sqlite:file:tutor_"
            + UUID.randomUUID().toString().replace("-", "")
            + "?mode=memory&cache=shared";
    try {
      ProgressStore store = new ProgressStore(url, true);
      store.migrate();
      return store;
    } catch (SQLException ex) {
      throw new TypingTutorException("Failed to open in-memory progress database", ex);
    }
  }

  /** Records a completed lesson attempt, updating best scores in a single transaction. */
  public ProgressRecord recordCompletion(
      String username, String lessonId, double wpm, double accuracy, int stars, Instant now) {
    if (username == null || username.isBlank()) {
      throw new TypingTutorException("Username must not be blank");
    }
    if (lessonId == null || lessonId.isBlank()) {
      throw new TypingTutorException("Lesson id must not be blank");
    }
    Objects.requireNonNull(now, "now must not be null");
    String cleanUser = username.trim();
    String cleanLesson = lessonId.trim();

    try (Connection conn = openConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ps =
            conn.prepareStatement(
                """
                INSERT INTO lesson_progress
                  (username, lesson_id, best_wpm, best_accuracy, best_stars, attempts,
                   updated_at_utc)
                VALUES (?, ?, ?, ?, ?, 1, ?)
                ON CONFLICT(username, lesson_id) DO UPDATE SET
                  best_wpm = MAX(lesson_progress.best_wpm, excluded.best_wpm),
                  best_accuracy = MAX(lesson_progress.best_accuracy, excluded.best_accuracy),
                  best_stars = MAX(lesson_progress.best_stars, excluded.best_stars),
                  attempts = lesson_progress.attempts + 1,
                  updated_at_utc = excluded.updated_at_utc
                """)) {
          ps.setString(1, cleanUser);
          ps.setString(2, cleanLesson);
          ps.setDouble(3, wpm);
          ps.setDouble(4, accuracy);
          ps.setInt(5, stars);
          ps.setString(6, now.toString());
          ps.executeUpdate();
        }
        ProgressRecord updated =
            queryOne(conn, cleanUser, cleanLesson)
                .orElseThrow(
                    () -> new TypingTutorException("Failed to reload saved progress record"));
        conn.commit();
        return updated;
      } catch (SQLException | RuntimeException ex) {
        try {
          conn.rollback();
        } catch (SQLException rollbackEx) {
          ex.addSuppressed(rollbackEx);
        }
        throw ex instanceof TypingTutorException tte
            ? tte
            : new TypingTutorException("Failed to save progress", ex);
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new TypingTutorException("Database error saving progress", ex);
    }
  }

  /** Fetches persisted progress for {@code username} and {@code lessonId}. */
  public Optional<ProgressRecord> find(String username, String lessonId) {
    try (Connection conn = openConnection()) {
      return queryOne(conn, username.trim(), lessonId.trim());
    } catch (SQLException ex) {
      throw new TypingTutorException("Failed to query progress", ex);
    }
  }

  @Override
  public void close() {
    if (anchorConnection != null) {
      try {
        anchorConnection.close();
      } catch (SQLException ex) {
        throw new TypingTutorException("Failed to close progress database", ex);
      }
    }
  }

  private Optional<ProgressRecord> queryOne(Connection conn, String user, String lessonId)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT username, lesson_id, best_wpm, best_accuracy, best_stars, attempts,"
                + " updated_at_utc FROM lesson_progress WHERE username = ? AND lesson_id = ?")) {
      ps.setString(1, user);
      ps.setString(2, lessonId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(
            new ProgressRecord(
                rs.getString(1),
                rs.getString(2),
                rs.getDouble(3),
                rs.getDouble(4),
                rs.getInt(5),
                rs.getInt(6),
                Instant.parse(rs.getString(7))));
      }
    }
  }

  private void migrate() throws SQLException {
    try (Connection conn = openConnection();
        Statement stmt = conn.createStatement()) {
      stmt.execute(
          """
          CREATE TABLE IF NOT EXISTS lesson_progress (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            username TEXT NOT NULL,
            lesson_id TEXT NOT NULL,
            best_wpm REAL NOT NULL,
            best_accuracy REAL NOT NULL,
            best_stars INTEGER NOT NULL,
            attempts INTEGER NOT NULL,
            updated_at_utc TEXT NOT NULL,
            UNIQUE(username, lesson_id)
          )
          """);
      stmt.execute("PRAGMA user_version = 1");
    }
  }

  private Connection openConnection() throws SQLException {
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
}
