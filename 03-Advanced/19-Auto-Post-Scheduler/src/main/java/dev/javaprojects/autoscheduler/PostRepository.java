package dev.javaprojects.autoscheduler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** SQLite repository supporting atomic multi-connection claims and crashed-lease recovery. */
public final class PostRepository {

  /** Lifecycle status of a scheduled post row. */
  public enum PostStatus {
    PENDING,
    PROCESSING,
    PUBLISHED,
    FAILED
  }

  /** Claimed or persisted scheduled post record. */
  public record ScheduledPost(
      long id,
      String title,
      String body,
      String channelName,
      String cronExpr,
      MissedPolicy missedPolicy,
      long graceSeconds,
      PostStatus status,
      String nextRunUtc,
      int attempts,
      int maxAttempts) {}

  private static final int LATEST_VERSION = 1;
  private final String jdbcUrl;

  /** Opens or migrates the scheduler SQLite database at {@code dbPath}. */
  public PostRepository(Path dbPath) {
    Objects.requireNonNull(dbPath, "dbPath");
    try {
      Path abs = dbPath.toAbsolutePath();
      if (abs.getParent() != null) {
        Files.createDirectories(abs.getParent());
      }
      this.jdbcUrl = "jdbc:sqlite:" + abs;
      migrate();
    } catch (Exception ex) {
      throw new SchedulerException(1, "Failed initializing scheduler database", ex);
    }
  }

  /** Opens connection configuring FK, WAL, and 10s busy timeout. */
  public Connection openConnection() throws SQLException {
    Connection conn = DriverManager.getConnection(jdbcUrl);
    try (Statement st = conn.createStatement()) {
      st.execute("PRAGMA foreign_keys = ON");
      st.execute("PRAGMA journal_mode = WAL");
      st.execute("PRAGMA busy_timeout = 10000");
    }
    return conn;
  }

  /** Enqueues a one-shot or cron-recurring post cleanly. */
  public long schedulePost(
      String title,
      String body,
      String channelName,
      String optionalCron,
      MissedPolicy missedPolicy,
      long graceSeconds,
      Instant firstRunAt,
      int maxAttempts) {
    Objects.requireNonNull(title, "title");
    Objects.requireNonNull(body, "body");
    Objects.requireNonNull(channelName, "channelName");
    Objects.requireNonNull(missedPolicy, "missedPolicy");
    Objects.requireNonNull(firstRunAt, "firstRunAt");
    if (optionalCron != null && !optionalCron.isBlank()) {
      CronSchedule.parse(optionalCron);
    }
    return runImmediate(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO scheduled_posts(title, body, channel_name, cron_expr, "
                      + "missed_policy, grace_seconds, status, next_run_utc, attempts, max_attempts) "
                      + "VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?, 0, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, title.trim());
            ps.setString(2, body);
            ps.setString(3, channelName.trim());
            ps.setString(4, optionalCron == null || optionalCron.isBlank() ? null : optionalCron.trim());
            ps.setString(5, missedPolicy.name());
            ps.setLong(6, graceSeconds);
            ps.setString(7, firstRunAt.toString());
            ps.setInt(8, Math.max(1, maxAttempts));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              keys.next();
              return keys.getLong(1);
            }
          }
        });
  }

  /**
   * Atomically claims the oldest due {@code PENDING} post inside SQLite {@code BEGIN IMMEDIATE}.
   * Competing independent connections serialize cleanly and never claim the same row twice.
   */
  public ScheduledPost claimNextDue(String workerId, Instant now) {
    Objects.requireNonNull(workerId, "workerId");
    Objects.requireNonNull(now, "now");
    String nowIso = now.toString();

    return runImmediate(
        conn -> {
          ScheduledPost candidate = null;
          try (PreparedStatement sel =
              conn.prepareStatement(
                  "SELECT id, title, body, channel_name, cron_expr, missed_policy, "
                      + "grace_seconds, status, next_run_utc, attempts, max_attempts "
                      + "FROM scheduled_posts "
                      + "WHERE status = 'PENDING' AND next_run_utc <= ? "
                      + "ORDER BY next_run_utc ASC, id ASC LIMIT 1")) {
            sel.setString(1, nowIso);
            try (ResultSet rs = sel.executeQuery()) {
              if (rs.next()) {
                candidate = readPost(rs);
              }
            }
          }
          if (candidate == null) {
            return null;
          }
          try (PreparedStatement upd =
              conn.prepareStatement(
                  "UPDATE scheduled_posts SET status = 'PROCESSING', claimed_by = ?, "
                      + "claimed_at_utc = ? WHERE id = ? AND status = 'PENDING'")) {
            upd.setString(1, workerId);
            upd.setString(2, nowIso);
            upd.setLong(3, candidate.id());
            int changed = upd.executeUpdate();
            return changed == 1 ? candidate : null;
          }
        });
  }

  /** Resets orphaned {@code PROCESSING} rows whose lease expired past {@code staleAfter}. */
  public int recoverStaleProcessing(Instant now, Duration staleAfter) {
    String cutoff = now.minus(staleAfter).toString();
    return runImmediate(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "UPDATE scheduled_posts SET status = 'PENDING', claimed_by = NULL, "
                      + "claimed_at_utc = NULL, last_error = 'Recovered stale lease' "
                      + "WHERE status = 'PROCESSING' AND claimed_at_utc <= ?")) {
            ps.setString(1, cutoff);
            return ps.executeUpdate();
          }
        });
  }

  /** Marks a claimed post delivered (or reschedules if recurring cron) and appends publish log. */
  public void markDelivered(
      long postId, String channelName, String receiptRef, Instant now, String nextCronRunUtc) {
    runImmediate(
        conn -> {
          try (PreparedStatement hist =
              conn.prepareStatement(
                  "INSERT INTO publish_history(post_id, channel_name, receipt_ref, published_at_utc) "
                      + "VALUES (?, ?, ?, ?)")) {
            hist.setLong(1, postId);
            hist.setString(2, channelName);
            hist.setString(3, receiptRef);
            hist.setString(4, now.toString());
            hist.executeUpdate();
          }

          if (nextCronRunUtc != null) {
            try (PreparedStatement upd =
                conn.prepareStatement(
                    "UPDATE scheduled_posts SET status = 'PENDING', attempts = 0, "
                        + "next_run_utc = ?, claimed_by = NULL, claimed_at_utc = NULL, "
                        + "last_error = NULL WHERE id = ?")) {
              upd.setString(1, nextCronRunUtc);
              upd.setLong(2, postId);
              upd.executeUpdate();
            }
          } else {
            try (PreparedStatement upd =
                conn.prepareStatement(
                    "UPDATE scheduled_posts SET status = 'PUBLISHED', claimed_by = NULL, "
                        + "claimed_at_utc = NULL, last_error = NULL WHERE id = ?")) {
              upd.setLong(1, postId);
              upd.executeUpdate();
            }
          }
          return null;
        });
  }

  /** Reschedules a recurring job cleanly past skipped missed slots without incrementing failures. */
  public void advanceSkippedCron(long postId, String nextRunUtc) {
    runImmediate(
        conn -> {
          try (PreparedStatement upd =
              conn.prepareStatement(
                  "UPDATE scheduled_posts SET status = 'PENDING', next_run_utc = ?, "
                      + "claimed_by = NULL, claimed_at_utc = NULL WHERE id = ?")) {
            upd.setString(1, nextRunUtc);
            upd.setLong(2, postId);
            upd.executeUpdate();
          }
          return null;
        });
  }

  /** Records failed attempt, scheduling retry backoff or marking permanently {@code FAILED}. */
  public void markAttemptFailed(
      long postId, int nextAttempts, int maxAttempts, Instant retryAt, String error) {
    PostStatus nextStatus = nextAttempts >= maxAttempts ? PostStatus.FAILED : PostStatus.PENDING;
    runImmediate(
        conn -> {
          try (PreparedStatement upd =
              conn.prepareStatement(
                  "UPDATE scheduled_posts SET status = ?, attempts = ?, next_run_utc = ?, "
                      + "claimed_by = NULL, claimed_at_utc = NULL, last_error = ? WHERE id = ?")) {
            upd.setString(1, nextStatus.name());
            upd.setInt(2, nextAttempts);
            upd.setString(3, retryAt.toString());
            upd.setString(4, error == null ? "" : error);
            upd.setLong(5, postId);
            upd.executeUpdate();
          }
          return null;
        });
  }

  /** Forces row back to stale {@code PROCESSING} strictly for simulating worker crash recovery. */
  void simulateStuckProcessing(long postId, Instant claimedAt) {
    runImmediate(
        conn -> {
          try (PreparedStatement upd =
              conn.prepareStatement(
                  "UPDATE scheduled_posts SET status = 'PROCESSING', claimed_by = 'crashed-worker', "
                      + "claimed_at_utc = ? WHERE id = ?")) {
            upd.setString(1, claimedAt.toString());
            upd.setLong(2, postId);
            upd.executeUpdate();
          }
          return null;
        });
  }

  /** Returns current status of {@code postId} cleanly. */
  public PostStatus getStatus(long postId) {
    return runImmediate(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement("SELECT status FROM scheduled_posts WHERE id = ?")) {
            ps.setLong(1, postId);
            try (ResultSet rs = ps.executeQuery()) {
              if (!rs.next()) {
                throw new SchedulerException(1, "Post not found: " + postId);
              }
              return PostStatus.valueOf(rs.getString(1));
            }
          }
        });
  }

  /** Counts total published history rows cleanly. */
  public int countPublishHistory() {
    return runImmediate(
        conn -> {
          try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM publish_history");
              ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
          }
        });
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
              CREATE TABLE IF NOT EXISTS scheduled_posts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                channel_name TEXT NOT NULL,
                cron_expr TEXT,
                missed_policy TEXT NOT NULL CHECK(missed_policy IN ('RUN_ONCE_IMMEDIATELY','SKIP_TO_NEXT')),
                grace_seconds INTEGER NOT NULL DEFAULT 300,
                status TEXT NOT NULL CHECK(status IN ('PENDING','PROCESSING','PUBLISHED','FAILED')),
                next_run_utc TEXT NOT NULL,
                claimed_by TEXT,
                claimed_at_utc TEXT,
                attempts INTEGER NOT NULL DEFAULT 0,
                max_attempts INTEGER NOT NULL DEFAULT 3,
                last_error TEXT
              )
              """);
          st.execute(
              """
              CREATE TABLE IF NOT EXISTS publish_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                post_id INTEGER NOT NULL REFERENCES scheduled_posts(id),
                channel_name TEXT NOT NULL,
                receipt_ref TEXT NOT NULL,
                published_at_utc TEXT NOT NULL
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

  private static ScheduledPost readPost(ResultSet rs) throws SQLException {
    return new ScheduledPost(
        rs.getLong(1),
        rs.getString(2),
        rs.getString(3),
        rs.getString(4),
        rs.getString(5),
        MissedPolicy.valueOf(rs.getString(6)),
        rs.getLong(7),
        PostStatus.valueOf(rs.getString(8)),
        rs.getString(9),
        rs.getInt(10),
        rs.getInt(11));
  }

  private <T> T runImmediate(SqlWork<T> work) {
    for (int attempt = 0; attempt < 40; attempt++) {
      try (Connection conn = openConnection();
          Statement st = conn.createStatement()) {
        st.execute("BEGIN IMMEDIATE");
        try {
          T res = work.run(conn);
          st.execute("COMMIT");
          return res;
        } catch (Throwable ex) {
          try {
            st.execute("ROLLBACK");
          } catch (SQLException ignored) {
            // Rollback cleanup.
          }
          if (ex instanceof SchedulerException se) {
            throw se;
          }
          if (ex instanceof SQLException sqlEx && isBusy(sqlEx) && attempt < 39) {
            pauseBriefly(attempt);
            continue;
          }
          if (ex instanceof SQLException sqlEx) {
            throw new SchedulerException(1, "SQLite scheduler error", sqlEx);
          }
          throw new SchedulerException(1, "Unexpected scheduler failure", ex);
        }
      } catch (SQLException ex) {
        if (isBusy(ex) && attempt < 39) {
          pauseBriefly(attempt);
          continue;
        }
        throw new SchedulerException(1, "SQLite connection/lock error", ex);
      }
    }
    throw new SchedulerException(1, "SQLite database busy after retries");
  }

  private static boolean isBusy(SQLException ex) {
    String m = ex.getMessage();
    return m != null && (m.contains("SQLITE_BUSY") || m.contains("database is locked"));
  }

  private static void pauseBriefly(int attempt) {
    try {
      Thread.sleep(Math.min(25L, 2L + attempt));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new SchedulerException(1, "Interrupted awaiting lock");
    }
  }

  @FunctionalInterface
  private interface SqlWork<T> {
    T run(Connection conn) throws SQLException;
  }
}
