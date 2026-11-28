package dev.javaprojects.banking;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/** Argon2id authentication and optional RFC 6238 TOTP verification for banking roles. */
public final class AuthService {

  /** Role controlling access to deposits, withdrawals, reversals, and customer transfers. */
  public enum UserRole {
    CUSTOMER,
    TELLER,
    ADMIN;

    /** True if user has bank staff privileges for teller operations and reversals. */
    public boolean isStaff() {
      return this == TELLER || this == ADMIN;
    }
  }

  /** Authenticated bank user context passed into ledger operations. */
  public record Session(long userId, String username, UserRole role, String fullName) {}

  private final Database database;
  private final Clock clock;
  private final int argonMemKiB;
  private final int argonIter;
  private final SecureRandom random = new SecureRandom();

  /** Creates an authentication service with explicit Argon2id cost settings. */
  public AuthService(Database database, Clock clock, int argonMemKiB, int argonIter) {
    this.database = Objects.requireNonNull(database, "database");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.argonMemKiB = argonMemKiB;
    this.argonIter = argonIter;
  }

  /** Production Argon2id settings (64 MiB memory, 3 iterations). */
  public static AuthService production(Database db, Clock clock) {
    return new AuthService(db, clock, 65_536, 3);
  }

  /** Fast Argon2id parameters strictly for unit/stress tests. */
  static AuthService forTests(Database db, Clock clock) {
    return new AuthService(db, clock, 1024, 1);
  }

  /** Creates a user account optionally enrolled with a Base32 TOTP secret. */
  public long registerUser(
      String username, char[] password, UserRole role, String fullName, String totpBase32) {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(password, "password");
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(fullName, "fullName");
    String encodedHash = hashArgon2id(password);
    Arrays.fill(password, '\0');

    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO users(username, password_hash, role, full_name, totp_secret_b32) "
                    + "VALUES (?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
      ps.setString(1, username.trim());
      ps.setString(2, encodedHash);
      ps.setString(3, role.name());
      ps.setString(4, fullName.trim());
      ps.setString(5, totpBase32);
      ps.executeUpdate();
      try (ResultSet rs = ps.getGeneratedKeys()) {
        rs.next();
        return rs.getLong(1);
      }
    } catch (SQLException ex) {
      throw new BankingException(
          BankingException.ErrorCode.STORAGE, "Failed creating bank user " + username, ex);
    }
  }

  /** Authenticates username/password and checks TOTP if MFA is enrolled on the user. */
  public Session login(String username, char[] password, String optionalTotpCode) {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(password, "password");
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, password_hash, role, full_name, totp_secret_b32, active "
                    + "FROM users WHERE username = ?")) {
      ps.setString(1, username.trim());
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next() || rs.getInt(6) != 1) {
          throw new BankingException(
              BankingException.ErrorCode.UNAUTHORIZED, "Invalid username or password.");
        }
        long id = rs.getLong(1);
        String storedHash = rs.getString(2);
        UserRole role = UserRole.valueOf(rs.getString(3));
        String fullName = rs.getString(4);
        String totpSecret = rs.getString(5);
        if (!verifyArgon2id(password, storedHash)) {
          throw new BankingException(
              BankingException.ErrorCode.UNAUTHORIZED, "Invalid username or password.");
        }
        if (totpSecret != null && !totpSecret.isBlank()) {
          Instant now = Instant.now(clock);
          if (!TotpAuthenticator.verifyBase32Code(totpSecret, optionalTotpCode, now)) {
            throw new BankingException(
                BankingException.ErrorCode.MFA_REQUIRED, "Invalid or missing TOTP MFA code.");
          }
        }
        return new Session(id, username.trim(), role, fullName);
      }
    } catch (SQLException ex) {
      throw new BankingException(BankingException.ErrorCode.STORAGE, "Login query error", ex);
    } finally {
      Arrays.fill(password, '\0');
    }
  }

  private String hashArgon2id(char[] password) {
    byte[] salt = new byte[16];
    random.nextBytes(salt);
    byte[] bytes = toUtf8(password);
    byte[] digest = new byte[32];
    try {
      Argon2Parameters params =
          new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
              .withVersion(Argon2Parameters.ARGON2_VERSION_13)
              .withMemoryAsKB(argonMemKiB)
              .withIterations(argonIter)
              .withParallelism(1)
              .withSalt(salt)
              .build();
      Argon2BytesGenerator gen = new Argon2BytesGenerator();
      gen.init(params);
      gen.generateBytes(bytes, digest);
      return String.format(
          "$argon2id$v=19$m=%d,t=%d,p=1$%s$%s",
          argonMemKiB,
          argonIter,
          Base64.getEncoder().withoutPadding().encodeToString(salt),
          Base64.getEncoder().withoutPadding().encodeToString(digest));
    } finally {
      Arrays.fill(bytes, (byte) 0);
      Arrays.fill(digest, (byte) 0);
    }
  }

  private boolean verifyArgon2id(char[] password, String encoded) {
    String[] parts = encoded.split("\\$");
    if (parts.length != 6 || !"argon2id".equals(parts[1])) {
      return false;
    }
    String[] costs = parts[3].split(",");
    int mem = Integer.parseInt(costs[0].substring(2));
    int iter = Integer.parseInt(costs[1].substring(2));
    byte[] salt = Base64.getDecoder().decode(parts[4]);
    byte[] expected = Base64.getDecoder().decode(parts[5]);
    byte[] bytes = toUtf8(password);
    byte[] actual = new byte[expected.length];
    try {
      Argon2Parameters params =
          new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
              .withVersion(Argon2Parameters.ARGON2_VERSION_13)
              .withMemoryAsKB(mem)
              .withIterations(iter)
              .withParallelism(1)
              .withSalt(salt)
              .build();
      Argon2BytesGenerator gen = new Argon2BytesGenerator();
      gen.init(params);
      gen.generateBytes(bytes, actual);
      return MessageDigest.isEqual(expected, actual);
    } finally {
      Arrays.fill(bytes, (byte) 0);
      Arrays.fill(actual, (byte) 0);
    }
  }

  private static byte[] toUtf8(char[] chars) {
    CharBuffer cb = CharBuffer.wrap(chars);
    ByteBuffer bb = StandardCharsets.UTF_8.encode(cb);
    byte[] out = new byte[bb.remaining()];
    bb.get(out);
    if (bb.hasArray()) {
      Arrays.fill(bb.array(), (byte) 0);
    }
    return out;
  }
}
