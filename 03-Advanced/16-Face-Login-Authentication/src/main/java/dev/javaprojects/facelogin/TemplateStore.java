package dev.javaprojects.facelogin;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/** SQLite encrypted biometric template store using Argon2id + AES-256-GCM, consent & audit logs. */
public final class TemplateStore {
  private static final int LATEST_VERSION = 1;
  private static final int MAX_FAILED_ATTEMPTS = 5;
  private static final Duration LOCKOUT_DURATION = Duration.ofMinutes(15);

  /** Persisted account and consent state (without decrypting template). */
  public record UserStatus(
      String username,
      boolean hasEncryptedTemplate,
      boolean consentGranted,
      String consentUtc,
      int failedAttempts,
      String lockedUntilUtc) {}

  private final String jdbcUrl;
  private final Clock clock;
  private final int argonMemKiB;
  private final int argonIter;
  private final SecureRandom random = new SecureRandom();

  /** Creates a template repository using production or test Argon2id costs. */
  public TemplateStore(Path dbPath, Clock clock, int argonMemKiB, int argonIter) {
    Objects.requireNonNull(dbPath, "dbPath");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.argonMemKiB = argonMemKiB;
    this.argonIter = argonIter;
    try {
      Path abs = dbPath.toAbsolutePath();
      if (abs.getParent() != null) {
        Files.createDirectories(abs.getParent());
      }
      this.jdbcUrl = "jdbc:sqlite:" + abs;
      migrate();
    } catch (Exception ex) {
      throw new FaceAuthException(
          FaceAuthException.ErrorCode.STORAGE, "Failed initializing face-login SQLite DB", ex);
    }
  }

  /** Production Argon2id settings (64 MiB, 3 iterations). */
  public static TemplateStore production(Path dbPath, Clock clock) {
    return new TemplateStore(dbPath, clock, 65_536, 3);
  }

  /** Fast Argon2id settings strictly for deterministic automated tests. */
  static TemplateStore forTests(Path dbPath, Clock clock) {
    return new TemplateStore(dbPath, clock, 1024, 1);
  }

  /** Opens configured SQLite connection with FK, WAL, and 5s busy timeout. */
  public Connection openConnection() throws SQLException {
    Connection conn = DriverManager.getConnection(jdbcUrl);
    try (Statement st = conn.createStatement()) {
      st.execute("PRAGMA foreign_keys = ON");
      st.execute("PRAGMA journal_mode = WAL");
      st.execute("PRAGMA busy_timeout = 5000");
    }
    return conn;
  }

  /** Registers user passphrase + encrypted face template protected by Argon2id + AES-256-GCM. */
  public void enrollUser(
      String username,
      char[] fallbackPassword,
      char[] vaultPassphrase,
      float[] embedding,
      boolean consentGranted) {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(fallbackPassword, "fallbackPassword");
    Objects.requireNonNull(vaultPassphrase, "vaultPassphrase");
    Objects.requireNonNull(embedding, "embedding");

    if (!consentGranted) {
      Arrays.fill(fallbackPassword, '\0');
      Arrays.fill(vaultPassphrase, '\0');
      throw new FaceAuthException(
          FaceAuthException.ErrorCode.NO_CONSENT,
          "Explicit biometric consent is required before enrolling a face template.");
    }

    String passHash = hashArgon2id(fallbackPassword);
    byte[] salt = new byte[16];
    byte[] nonce = new byte[12];
    random.nextBytes(salt);
    random.nextBytes(nonce);

    byte[] encKey = deriveArgon2Key(vaultPassphrase, salt, argonMemKiB, argonIter);
    byte[] plainVec = floatsToBytes(embedding);
    String now = Instant.now(clock).toString();
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.ENCRYPT_MODE, new SecretKeySpec(encKey, "AES"), new GCMParameterSpec(128, nonce));
      cipher.updateAAD(username.trim().getBytes(StandardCharsets.UTF_8));
      byte[] cipherText = cipher.doFinal(plainVec);

      try (Connection conn = openConnection()) {
        conn.setAutoCommit(false);
        try {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO users(username, password_hash, consent_granted, consent_utc, "
                      + "enc_salt_b64, enc_nonce_b64, enc_template_b64) "
                      + "VALUES (?, ?, 1, ?, ?, ?, ?)")) {
            ps.setString(1, username.trim());
            ps.setString(2, passHash);
            ps.setString(3, now);
            ps.setString(4, Base64.getEncoder().encodeToString(salt));
            ps.setString(5, Base64.getEncoder().encodeToString(nonce));
            ps.setString(6, Base64.getEncoder().encodeToString(cipherText));
            ps.executeUpdate();
          }
          appendAudit(conn, username.trim(), "ENROLL_CONSENT_GRANTED", "AES-256-GCM+Argon2id");
          conn.commit();
        } catch (SQLException ex) {
          conn.rollback();
          throw ex;
        } finally {
          conn.setAutoCommit(true);
        }
      }
    } catch (GeneralSecurityException | SQLException ex) {
      throw new FaceAuthException(
          FaceAuthException.ErrorCode.STORAGE, "Failed encrypting/storing biometric template", ex);
    } finally {
      Arrays.fill(encKey, (byte) 0);
      Arrays.fill(plainVec, (byte) 0);
      Arrays.fill(fallbackPassword, '\0');
      Arrays.fill(vaultPassphrase, '\0');
    }
  }

  /** Decrypts a user's stored embedding for in-memory matching after checking lockout status. */
  public float[] loadDecryptedTemplate(String username, char[] vaultPassphrase) {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(vaultPassphrase, "vaultPassphrase");
    Instant now = Instant.now(clock);
    try (Connection conn = openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT consent_granted, failed_attempts, locked_until_utc, "
                    + "enc_salt_b64, enc_nonce_b64, enc_template_b64 "
                    + "FROM users WHERE username = ?")) {
      ps.setString(1, username.trim());
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new FaceAuthException(
              FaceAuthException.ErrorCode.AUTH_FAILED, "Unknown user: " + username);
        }
        if (rs.getInt(1) != 1 || rs.getString(6) == null) {
          throw new FaceAuthException(
              FaceAuthException.ErrorCode.NO_CONSENT,
              "No active biometric template on file for " + username + " (use password fallback).");
        }
        String lockedRaw = rs.getString(3);
        if (lockedRaw != null && Instant.parse(lockedRaw).isAfter(now)) {
          throw new FaceAuthException(
              FaceAuthException.ErrorCode.LOCKED_OUT,
              "Account locked until " + lockedRaw);
        }
        byte[] salt = Base64.getDecoder().decode(rs.getString(4));
        byte[] nonce = Base64.getDecoder().decode(rs.getString(5));
        byte[] cipherBytes = Base64.getDecoder().decode(rs.getString(6));
        byte[] key = deriveArgon2Key(vaultPassphrase, salt, argonMemKiB, argonIter);
        try {
          Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
          cipher.init(
              Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
          cipher.updateAAD(username.trim().getBytes(StandardCharsets.UTF_8));
          byte[] plain = cipher.doFinal(cipherBytes);
          float[] vec = bytesToFloats(plain);
          Arrays.fill(plain, (byte) 0);
          return vec;
        } finally {
          Arrays.fill(key, (byte) 0);
        }
      }
    } catch (GeneralSecurityException | SQLException ex) {
      throw new FaceAuthException(
          FaceAuthException.ErrorCode.AUTH_FAILED, "Template decryption failed (wrong vault key)", ex);
    } finally {
      Arrays.fill(vaultPassphrase, '\0');
    }
  }

  /** Records login success (resetting failure count) or failure (locking out after 5 tries). */
  public void recordAttemptOutcome(String username, boolean success, String event, String details) {
    Instant now = Instant.now(clock);
    try (Connection conn = openConnection()) {
      conn.setAutoCommit(false);
      try {
        if (success) {
          try (PreparedStatement upd =
              conn.prepareStatement(
                  "UPDATE users SET failed_attempts = 0, locked_until_utc = NULL WHERE username = ?")) {
            upd.setString(1, username.trim());
            upd.executeUpdate();
          }
        } else {
          int fails = 0;
          try (PreparedStatement sel =
              conn.prepareStatement("SELECT failed_attempts FROM users WHERE username = ?")) {
            sel.setString(1, username.trim());
            try (ResultSet rs = sel.executeQuery()) {
              if (rs.next()) {
                fails = rs.getInt(1);
              }
            }
          }
          int nextFails = fails + 1;
          String nextLock =
              nextFails >= MAX_FAILED_ATTEMPTS ? now.plus(LOCKOUT_DURATION).toString() : null;
          try (PreparedStatement upd =
              conn.prepareStatement(
                  "UPDATE users SET failed_attempts = ?, locked_until_utc = ? WHERE username = ?")) {
            upd.setInt(1, nextFails);
            upd.setString(2, nextLock);
            upd.setString(3, username.trim());
            upd.executeUpdate();
          }
        }
        appendAudit(conn, username.trim(), event, details);
        conn.commit();
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new FaceAuthException(FaceAuthException.ErrorCode.STORAGE, "Audit write failed", ex);
    }
  }

  /** Verifies user fallback password even when camera/template unavailable (respecting lockout). */
  public boolean verifyFallbackPassword(String username, char[] password) {
    Instant now = Instant.now(clock);
    try (Connection conn = openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT password_hash, locked_until_utc FROM users WHERE username = ?")) {
      ps.setString(1, username.trim());
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return false;
        }
        String locked = rs.getString(2);
        if (locked != null && Instant.parse(locked).isAfter(now)) {
          throw new FaceAuthException(
              FaceAuthException.ErrorCode.LOCKED_OUT, "Account locked until " + locked);
        }
        boolean ok = verifyArgon2id(password, rs.getString(1));
        recordAttemptOutcome(username, ok, ok ? "PASSWORD_LOGIN" : "PASSWORD_FAIL", "fallback");
        return ok;
      }
    } catch (SQLException ex) {
      throw new FaceAuthException(FaceAuthException.ErrorCode.STORAGE, "Password lookup failed", ex);
    } finally {
      Arrays.fill(password, '\0');
    }
  }

  /** Permanently erases stored encrypted biometric data and revokes consent (`delete-my-data`). */
  public void deleteMyData(String username) {
    try (Connection conn = openConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement upd =
            conn.prepareStatement(
                "UPDATE users SET consent_granted = 0, consent_utc = NULL, "
                    + "enc_salt_b64 = NULL, enc_nonce_b64 = NULL, enc_template_b64 = NULL "
                    + "WHERE username = ?")) {
          upd.setString(1, username.trim());
          int rows = upd.executeUpdate();
          if (rows == 0) {
            throw new FaceAuthException(
                FaceAuthException.ErrorCode.AUTH_FAILED, "User not found: " + username);
          }
        }
        appendAudit(conn, username.trim(), "DELETE_MY_DATA", "Biometric template purged");
        conn.commit();
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new FaceAuthException(FaceAuthException.ErrorCode.STORAGE, "Failed purging template", ex);
    }
  }

  /** Returns stored template/consent metadata without revealing plaintext template data. */
  public UserStatus getUserStatus(String username) {
    try (Connection conn = openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT username, enc_template_b64, consent_granted, consent_utc, "
                    + "failed_attempts, locked_until_utc FROM users WHERE username = ?")) {
      ps.setString(1, username.trim());
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new FaceAuthException(
              FaceAuthException.ErrorCode.AUTH_FAILED, "User not found: " + username);
        }
        return new UserStatus(
            rs.getString(1),
            rs.getString(2) != null,
            rs.getInt(3) == 1,
            rs.getString(4),
            rs.getInt(5),
            rs.getString(6));
      }
    } catch (SQLException ex) {
      throw new FaceAuthException(FaceAuthException.ErrorCode.STORAGE, "Failed querying status", ex);
    }
  }

  /** Lists recorded biometric/auth audit entries chronologically. */
  public List<String> listAuditEvents() {
    List<String> out = new ArrayList<>();
    try (Connection conn = openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT timestamp_utc, username, event, details FROM audit_log ORDER BY id ASC");
        ResultSet rs = ps.executeQuery()) {
      while (rs.next()) {
        out.add(
            rs.getString(1) + " | " + rs.getString(2) + " | " + rs.getString(3) + " | " + rs.getString(4));
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new FaceAuthException(FaceAuthException.ErrorCode.STORAGE, "Failed reading audit log", ex);
    }
  }

  private void appendAudit(Connection conn, String username, String event, String details)
      throws SQLException {
    try (PreparedStatement ins =
        conn.prepareStatement(
            "INSERT INTO audit_log(timestamp_utc, username, event, details) VALUES (?, ?, ?, ?)")) {
      ins.setString(1, Instant.now(clock).toString());
      ins.setString(2, username);
      ins.setString(3, event);
      ins.setString(4, details);
      ins.executeUpdate();
    }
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
              CREATE TABLE IF NOT EXISTS users (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                username TEXT NOT NULL UNIQUE,
                password_hash TEXT NOT NULL,
                consent_granted INTEGER NOT NULL DEFAULT 0,
                consent_utc TEXT,
                failed_attempts INTEGER NOT NULL DEFAULT 0,
                locked_until_utc TEXT,
                enc_salt_b64 TEXT,
                enc_nonce_b64 TEXT,
                enc_template_b64 TEXT
              )
              """);
          st.execute(
              """
              CREATE TABLE IF NOT EXISTS audit_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_utc TEXT NOT NULL,
                username TEXT NOT NULL,
                event TEXT NOT NULL,
                details TEXT NOT NULL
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

  private String hashArgon2id(char[] secret) {
    byte[] salt = new byte[16];
    random.nextBytes(salt);
    byte[] digest = deriveArgon2Key(secret, salt, argonMemKiB, argonIter);
    String s =
        String.format(
            "$argon2id$v=19$m=%d,t=%d,p=1$%s$%s",
            argonMemKiB,
            argonIter,
            Base64.getEncoder().withoutPadding().encodeToString(salt),
            Base64.getEncoder().withoutPadding().encodeToString(digest));
    Arrays.fill(digest, (byte) 0);
    return s;
  }

  private static boolean verifyArgon2id(char[] secret, String phc) {
    String[] parts = phc.split("\\$");
    if (parts.length != 6 || !"argon2id".equals(parts[1])) {
      return false;
    }
    String[] costs = parts[3].split(",");
    int mem = Integer.parseInt(costs[0].substring(2));
    int iter = Integer.parseInt(costs[1].substring(2));
    byte[] salt = Base64.getDecoder().decode(parts[4]);
    byte[] expected = Base64.getDecoder().decode(parts[5]);
    byte[] actual = deriveArgon2Key(secret, salt, mem, iter);
    boolean ok = MessageDigest.isEqual(expected, actual);
    Arrays.fill(actual, (byte) 0);
    return ok;
  }

  private static byte[] deriveArgon2Key(char[] chars, byte[] salt, int memKiB, int iter) {
    byte[] pw = toUtf8(chars);
    byte[] out = new byte[32];
    try {
      Argon2Parameters params =
          new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
              .withVersion(Argon2Parameters.ARGON2_VERSION_13)
              .withMemoryAsKB(memKiB)
              .withIterations(iter)
              .withParallelism(1)
              .withSalt(salt)
              .build();
      Argon2BytesGenerator gen = new Argon2BytesGenerator();
      gen.init(params);
      gen.generateBytes(pw, out);
      return out;
    } finally {
      Arrays.fill(pw, (byte) 0);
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

  private static byte[] floatsToBytes(float[] vec) {
    ByteBuffer bb = ByteBuffer.allocate(vec.length * Float.BYTES);
    for (float f : vec) {
      bb.putFloat(f);
    }
    return bb.array();
  }

  private static float[] bytesToFloats(byte[] bytes) {
    ByteBuffer bb = ByteBuffer.wrap(bytes);
    float[] vec = new float[bytes.length / Float.BYTES];
    for (int i = 0; i < vec.length; i++) {
      vec[i] = bb.getFloat();
    }
    return vec;
  }
}
