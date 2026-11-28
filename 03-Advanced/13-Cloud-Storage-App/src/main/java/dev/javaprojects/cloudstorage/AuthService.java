package dev.javaprojects.cloudstorage;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/** Handles Argon2id credentials, 256-bit CSPRNG bearer tokens, and SHA-256 token lookup. */
public final class AuthService {
  /** Authenticated tenant identity linked to an active token. */
  public record AuthenticatedUser(long userId, String username, long quotaBytes, long usedBytes) {}

  private static final Duration SESSION_TTL = Duration.ofHours(12);

  private final Database database;
  private final Clock clock;
  private final int argonMemKiB;
  private final int argonIter;
  private final SecureRandom random = new SecureRandom();

  /** Creates auth service with production or test Argon2id parameters. */
  public AuthService(Database database, Clock clock, int argonMemKiB, int argonIter) {
    this.database = Objects.requireNonNull(database, "database");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.argonMemKiB = argonMemKiB;
    this.argonIter = argonIter;
  }

  /** Standard production Argon2id settings (64 MiB, 3 iterations). */
  public static AuthService production(Database db, Clock clock) {
    return new AuthService(db, clock, 65_536, 3);
  }

  /** Fast test Argon2id settings strictly for tests/demo speed. */
  static AuthService forTests(Database db, Clock clock) {
    return new AuthService(db, clock, 1024, 1);
  }

  /** Registers a new tenant with a configured storage quota and returns user ID. */
  public long register(String username, char[] password, long quotaBytes) {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(password, "password");
    if (username.isBlank() || password.length < 4 || quotaBytes <= 0) {
      Arrays.fill(password, '\0');
      throw new CloudException(400, "Valid username, >=4 char password, and positive quota required.");
    }
    String hash = hashPassword(password);
    Arrays.fill(password, '\0');
    String now = Instant.now(clock).toString();
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO users(username, password_hash, quota_bytes, used_bytes, created_at_utc) "
                    + "VALUES (?, ?, ?, 0, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
      ps.setString(1, username.trim());
      ps.setString(2, hash);
      ps.setLong(3, quotaBytes);
      ps.setString(4, now);
      ps.executeUpdate();
      try (ResultSet rs = ps.getGeneratedKeys()) {
        rs.next();
        return rs.getLong(1);
      }
    } catch (SQLException ex) {
      throw new CloudException(409, "Username already registered: " + username, ex);
    }
  }

  /** Authenticates credentials and returns a plaintext 256-bit bearer token (stored SHA-256 only). */
  public String login(String username, char[] password) {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(password, "password");
    try (Connection conn = database.openConnection()) {
      long userId;
      String storedHash;
      try (PreparedStatement sel =
          conn.prepareStatement("SELECT id, password_hash FROM users WHERE username = ?")) {
        sel.setString(1, username.trim());
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new CloudException(401, "Invalid credentials.");
          }
          userId = rs.getLong(1);
          storedHash = rs.getString(2);
        }
      }
      if (!verifyPassword(password, storedHash)) {
        throw new CloudException(401, "Invalid credentials.");
      }
      byte[] tokenBytes = new byte[32];
      random.nextBytes(tokenBytes);
      String plaintextToken = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
      String tokenHash = sha256Hex(plaintextToken);
      String expires = Instant.now(clock).plus(SESSION_TTL).toString();
      try (PreparedStatement ins =
          conn.prepareStatement(
              "INSERT INTO sessions(token_hash, user_id, expires_at_utc) VALUES (?, ?, ?)")) {
        ins.setString(1, tokenHash);
        ins.setLong(2, userId);
        ins.setString(3, expires);
        ins.executeUpdate();
      }
      return plaintextToken;
    } catch (SQLException ex) {
      throw new CloudException(500, "Login database error", ex);
    } finally {
      Arrays.fill(password, '\0');
    }
  }

  /** Authenticates an incoming HTTP bearer token via SHA-256 hash lookup and expiration check. */
  public AuthenticatedUser authenticateBearer(String bearerToken) {
    if (bearerToken == null || bearerToken.isBlank()) {
      throw new CloudException(401, "Missing Authorization bearer token.");
    }
    String tokenHash = sha256Hex(bearerToken.trim());
    Instant now = Instant.now(clock);
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT s.expires_at_utc, u.id, u.username, u.quota_bytes, u.used_bytes "
                    + "FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ?")) {
      ps.setString(1, tokenHash);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new CloudException(401, "Invalid bearer token.");
        }
        Instant expires = Instant.parse(rs.getString(1));
        if (now.isAfter(expires)) {
          throw new CloudException(401, "Bearer token expired.");
        }
        return new AuthenticatedUser(rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getLong(5));
      }
    } catch (SQLException ex) {
      throw new CloudException(500, "Session lookup failure", ex);
    }
  }

  /** Hashes a password or share passphrase via Argon2id into a PHC string. */
  public String hashPassword(char[] secret) {
    byte[] salt = new byte[16];
    random.nextBytes(salt);
    byte[] bytes = toUtf8(secret);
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

  /** Constant-time verifies {@code secret} against an encoded Argon2id PHC hash. */
  public boolean verifyPassword(char[] secret, String phcHash) {
    String[] parts = phcHash.split("\\$");
    if (parts.length != 6 || !"argon2id".equals(parts[1])) {
      return false;
    }
    String[] costs = parts[3].split(",");
    int mem = Integer.parseInt(costs[0].substring(2));
    int iter = Integer.parseInt(costs[1].substring(2));
    byte[] salt = Base64.getDecoder().decode(parts[4]);
    byte[] expected = Base64.getDecoder().decode(parts[5]);
    byte[] bytes = toUtf8(secret);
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

  /** Computes lowercase SHA-256 hex digest of a UTF-8 string. */
  public static String sha256Hex(String value) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(d);
    } catch (NoSuchAlgorithmException ex) {
      throw new CloudException(500, "SHA-256 unavailable", ex);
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
