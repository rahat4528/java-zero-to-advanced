package dev.javaprojects.quiztimer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * SQLite persistence repository storing completed quiz attempts with UTC timestamps, schema
 * versioning ({@code PRAGMA user_version}), and parameterized queries only.
 */
public final class HistoryStore {
  /** Recorded summary row of a completed quiz run. */
  public record QuizAttempt(
      long id,
      Instant playedAt,
      String category,
      String difficulty,
      int totalQuestions,
      int correctCount,
      int totalScore,
      int maxStreak,
      boolean endedByOverallLimit) {}

  private static final int SCHEMA_VERSION = 1;

  private final Path dbPath;
  private final Clock clock;

  /** Opens or initializes the SQLite quiz history database at {@code dbPath}. */
  public HistoryStore(Path dbPath, Clock clock) {
    this.dbPath = Objects.requireNonNull(dbPath, "dbPath").toAbsolutePath().normalize();
    this.clock = Objects.requireNonNull(clock, "clock");
    initSchema();
  }

  private void initSchema() {
    Path parent = dbPath.getParent();
    if (parent != null) {
      try {
        Files.createDirectories(parent);
      } catch (IOException ex) {
        throw new QuizException("Failed creating database directory: " + parent, ex);
      }
    }
    try (Connection conn = openConnection()) {
      conn.setAutoCommit(false);
      try {
        int currentVersion = readUserVersion(conn);
        if (currentVersion < SCHEMA_VERSION) {
          try (Statement stmt = conn.createStatement()) {
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS quiz_attempts (
                  id INTEGER PRIMARY KEY AUTOINCREMENT,
                  played_at TEXT NOT NULL,
                  category TEXT NOT NULL,
                  difficulty TEXT NOT NULL,
                  total_questions INTEGER NOT NULL CHECK(total_questions > 0),
                  correct_count INTEGER NOT NULL CHECK(correct_count >= 0),
                  total_score INTEGER NOT NULL CHECK(total_score >= 0),
                  max_streak INTEGER NOT NULL CHECK(max_streak >= 0),
                  ended_by_overall_limit INTEGER NOT NULL CHECK(ended_by_overall_limit IN (0, 1))
                )
                """);
            stmt.execute("PRAGMA user_version = 1");
          }
        }
        conn.commit();
      } catch (SQLException ex) {
        rollbackQuietly(conn, ex);
        throw new QuizException("Failed initializing SQLite quiz history schema", ex);
      }
    } catch (SQLException ex) {
      throw new QuizException("Failed opening SQLite quiz history database: " + dbPath, ex);
    }
  }

  /** Persists the result of a finished {@link QuizSession} and returns the stored row. */
  public QuizAttempt recordSession(QuizSession session) {
    Objects.requireNonNull(session, "session");
    Instant now = clock.instant();
    final String sql =
        """
        INSERT INTO quiz_attempts (
          played_at, category, difficulty, total_questions,
          correct_count, total_score, max_streak, ended_by_overall_limit
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """;
    try (Connection conn = openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
        stmt.setString(1, now.toString());
        stmt.setString(2, session.category());
        stmt.setString(3, session.difficulty());
        stmt.setInt(4, session.questionCount());
        stmt.setInt(5, session.correctCount());
        stmt.setInt(6, session.totalScore());
        stmt.setInt(7, session.maxStreak());
        stmt.setInt(8, session.isEndedByOverallLimit() ? 1 : 0);
        stmt.executeUpdate();
        long id;
        try (ResultSet keys = stmt.getGeneratedKeys()) {
          if (!keys.next()) {
            throw new QuizException("SQLite failed to return generated id for attempt");
          }
          id = keys.getLong(1);
        }
        conn.commit();
        return new QuizAttempt(
            id,
            now,
            session.category(),
            session.difficulty(),
            session.questionCount(),
            session.correctCount(),
            session.totalScore(),
            session.maxStreak(),
            session.isEndedByOverallLimit());
      } catch (SQLException ex) {
        rollbackQuietly(conn, ex);
        throw new QuizException("Failed saving quiz attempt", ex);
      }
    } catch (SQLException ex) {
      throw new QuizException("Database connection failed while saving quiz attempt", ex);
    }
  }

  /** Lists the most recent quiz attempts up to {@code limit}, newest first. */
  public List<QuizAttempt> listRecent(int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 500));
    final String sql =
        """
        SELECT id, played_at, category, difficulty, total_questions,
               correct_count, total_score, max_streak, ended_by_overall_limit
        FROM quiz_attempts
        ORDER BY id DESC
        LIMIT ?
        """;
    try (Connection conn = openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setInt(1, safeLimit);
      final List<QuizAttempt> out = new ArrayList<>();
      try (ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          out.add(
              new QuizAttempt(
                  rs.getLong("id"),
                  Instant.parse(rs.getString("played_at")),
                  rs.getString("category"),
                  rs.getString("difficulty"),
                  rs.getInt("total_questions"),
                  rs.getInt("correct_count"),
                  rs.getInt("total_score"),
                  rs.getInt("max_streak"),
                  rs.getInt("ended_by_overall_limit") == 1));
        }
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new QuizException("Failed reading quiz history", ex);
    }
  }

  /** Returns the current {@code PRAGMA user_version} schema version stored in the database. */
  public int schemaVersion() {
    try (Connection conn = openConnection()) {
      return readUserVersion(conn);
    } catch (SQLException ex) {
      throw new QuizException("Failed reading schema version", ex);
    }
  }

  private Connection openConnection() throws SQLException {
    Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
    try (Statement pragma = conn.createStatement()) {
      pragma.execute("PRAGMA foreign_keys = ON");
      pragma.execute("PRAGMA journal_mode = WAL");
      pragma.execute("PRAGMA busy_timeout = 5000");
    }
    return conn;
  }

  private static int readUserVersion(Connection conn) throws SQLException {
    try (Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("PRAGMA user_version")) {
      return rs.next() ? rs.getInt(1) : 0;
    }
  }

  private static void rollbackQuietly(Connection conn, SQLException cause) {
    try {
      conn.rollback();
    } catch (SQLException suppressed) {
      cause.addSuppressed(suppressed);
    }
  }
}
