package dev.javaprojects.crimerecord;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Manages user authentication, 5-failure 15-minute lockouts, and sliding idle session expiry. */
public final class AuthService {
  private static final int MAX_FAILED_ATTEMPTS = 5;
  private static final Duration LOCKOUT_DURATION = Duration.ofMinutes(15);

  /** Authenticated user session handle tracked by the host. */
  public record Session(String sessionId, long userId, String username, Role role, String fullName) {}

  private final Database database;
  private final PasswordHasher hasher;
  private final AuditLogService auditLog;
  private final Clock clock;
  private final Duration sessionTimeout;
  private final Map<String, Instant> sessionActivity = new ConcurrentHashMap<>();

  /** Initializes auth service with injected clock and idle timeout (default 15 minutes). */
  public AuthService(
      Database database,
      PasswordHasher hasher,
      AuditLogService auditLog,
      Clock clock,
      Duration sessionTimeout) {
    this.database = Objects.requireNonNull(database, "database");
    this.hasher = Objects.requireNonNull(hasher, "hasher");
    this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.sessionTimeout = Objects.requireNonNull(sessionTimeout, "sessionTimeout");
  }

  /** Provisions an initial account cleanly when bootstrapping/admin-managing users. */
  public void createUser(
      Session adminSession, String username, char[] password, Role role, String fullName) {
    if (adminSession != null) {
      requireActiveSession(adminSession);
      if (!adminSession.role().isAdmin()) {
        throw new CrimeRecordException(
            CrimeRecordException.ErrorCode.UNAUTHORIZED, "Only ADMIN can create user accounts.");
      }
    }
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(fullName, "fullName");
    if (username.isBlank() || fullName.isBlank()) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.VALIDATION, "Username and full name are required.");
    }

    String encodedHash = hasher.hash(password);
    Arrays.fill(password, '\0');

    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ins =
            conn.prepareStatement(
                "INSERT INTO users(username, password_hash, role, full_name) VALUES (?, ?, ?, ?)")) {
          ins.setString(1, username.trim());
          ins.setString(2, encodedHash);
          ins.setString(3, role.name());
          ins.setString(4, fullName.trim());
          ins.executeUpdate();
        }
        String actor = adminSession == null ? "SYSTEM_BOOTSTRAP" : adminSession.username();
        String actorRole = adminSession == null ? "SYSTEM" : adminSession.role().name();
        auditLog.append(
            conn, actor, actorRole, "USER_CREATE", "USER", username.trim(), "role=" + role.name());
        conn.commit();
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed creating user: " + username, ex);
    }
  }

  /** Authenticates user credentials with lockout protection and zeros caller passphrase buffer. */
  public Session login(String username, char[] password) {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(password, "password");
    Instant now = Instant.now(clock);

    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        long userId;
        String storedHash;
        Role role;
        String fullName;
        int failedAttempts;
        String lockedUntilRaw;
        boolean active;

        try (PreparedStatement sel =
            conn.prepareStatement(
                "SELECT id, password_hash, role, full_name, failed_attempts, "
                    + "locked_until_utc, active FROM users WHERE username = ?")) {
          sel.setString(1, username.trim());
          try (ResultSet rs = sel.executeQuery()) {
            if (!rs.next()) {
              auditLog.append(
                  conn, username.trim(), "ANONYMOUS", "LOGIN_FAIL", "USER", username.trim(),
                  "Unknown username");
              conn.commit();
              throw new CrimeRecordException(
                  CrimeRecordException.ErrorCode.UNAUTHORIZED, "Invalid username or password.");
            }
            userId = rs.getLong(1);
            storedHash = rs.getString(2);
            role = Role.valueOf(rs.getString(3));
            fullName = rs.getString(4);
            failedAttempts = rs.getInt(5);
            lockedUntilRaw = rs.getString(6);
            active = rs.getInt(7) == 1;
          }
        }

        if (!active) {
          throw new CrimeRecordException(
              CrimeRecordException.ErrorCode.UNAUTHORIZED, "User account is disabled.");
        }

        if (lockedUntilRaw != null && Instant.parse(lockedUntilRaw).isAfter(now)) {
          auditLog.append(
              conn, username.trim(), role.name(), "LOGIN_BLOCKED", "USER", username.trim(),
              "Locked until " + lockedUntilRaw);
          conn.commit();
          throw new CrimeRecordException(
              CrimeRecordException.ErrorCode.LOCKED_OUT,
              "Account locked until " + lockedUntilRaw + " due to repeated failed attempts.");
        }

        boolean ok = hasher.verify(password, storedHash);
        if (!ok) {
          int nextFailures = failedAttempts + 1;
          String nextLock =
              nextFailures >= MAX_FAILED_ATTEMPTS ? now.plus(LOCKOUT_DURATION).toString() : null;
          try (PreparedStatement upd =
              conn.prepareStatement(
                  "UPDATE users SET failed_attempts = ?, locked_until_utc = ? WHERE id = ?")) {
            upd.setInt(1, nextFailures);
            upd.setString(2, nextLock);
            upd.setLong(3, userId);
            upd.executeUpdate();
          }
          auditLog.append(
              conn, username.trim(), role.name(), "LOGIN_FAIL", "USER", username.trim(),
              "attempt=" + nextFailures + (nextLock == null ? "" : " LOCKED"));
          conn.commit();
          if (nextLock != null) {
            throw new CrimeRecordException(
                CrimeRecordException.ErrorCode.LOCKED_OUT,
                "Too many failed logins; account locked for 15 minutes.");
          }
          throw new CrimeRecordException(
              CrimeRecordException.ErrorCode.UNAUTHORIZED, "Invalid username or password.");
        }

        try (PreparedStatement rst =
            conn.prepareStatement(
                "UPDATE users SET failed_attempts = 0, locked_until_utc = NULL WHERE id = ?")) {
          rst.setLong(1, userId);
          rst.executeUpdate();
        }
        auditLog.append(conn, username.trim(), role.name(), "LOGIN_SUCCESS", "USER", username.trim(), "ok");
        conn.commit();

        Session session =
            new Session(UUID.randomUUID().toString(), userId, username.trim(), role, fullName);
        sessionActivity.put(session.sessionId(), now);
        return session;
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new CrimeRecordException(CrimeRecordException.ErrorCode.STORAGE, "Login query failed", ex);
    } finally {
      Arrays.fill(password, '\0');
    }
  }

  /** Validates that session has not exceeded idle timeout and refreshes activity timestamp. */
  public void requireActiveSession(Session session) {
    Objects.requireNonNull(session, "session");
    Instant last = sessionActivity.get(session.sessionId());
    if (last == null) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.SESSION_EXPIRED, "Session is invalid or logged out.");
    }
    Instant now = Instant.now(clock);
    if (now.isAfter(last.plus(sessionTimeout))) {
      sessionActivity.remove(session.sessionId());
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.SESSION_EXPIRED, "Session expired due to inactivity.");
    }
    sessionActivity.put(session.sessionId(), now);
  }

  /** Terminates an active session cleanly. */
  public void logout(Session session) {
    if (session != null) {
      sessionActivity.remove(session.sessionId());
    }
  }
}
