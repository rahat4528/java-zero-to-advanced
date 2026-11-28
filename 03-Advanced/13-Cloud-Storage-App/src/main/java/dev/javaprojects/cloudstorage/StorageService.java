package dev.javaprojects.cloudstorage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/** Multi-tenant chunked upload, quota enforcement, IDOR-safe download, and share-link engine. */
public final class StorageService {

  /** Initialized upload session descriptor. */
  public record UploadSession(
      String uploadId, String virtualPath, long totalBytes, int chunkSize, int totalChunks) {}

  /** Committed stored file metadata. */
  public record StoredFile(
      String id, String virtualPath, long sizeBytes, String sha256Hex, String createdAtUtc) {}

  /** Created share link descriptor. */
  public record ShareLink(String shareToken, String fileId, String expiresAtUtc, boolean passwordProtected) {}

  /** Resolved blob payload slice ready for streaming. */
  public record BlobResource(Path physicalPath, String filename, long totalBytes, String sha256Hex) {}

  private final Database database;
  private final AuthService authService;
  private final Path storageRoot;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  /** Creates a storage engine persisting blobs under {@code storageRoot}. */
  public StorageService(
      Database database, AuthService authService, Path storageRoot, Clock clock) {
    this.database = Objects.requireNonNull(database, "database");
    this.authService = Objects.requireNonNull(authService, "authService");
    this.storageRoot = Objects.requireNonNull(storageRoot, "storageRoot").toAbsolutePath().normalize();
    this.clock = Objects.requireNonNull(clock, "clock");
    try {
      Files.createDirectories(this.storageRoot.resolve("blobs"));
      Files.createDirectories(this.storageRoot.resolve("uploads"));
    } catch (IOException ex) {
      throw new CloudException(500, "Failed initializing cloud storage directories", ex);
    }
  }

  /** Reserves user quota atomically and opens a resumable chunked upload session. */
  public UploadSession initUpload(
      AuthService.AuthenticatedUser user, String rawPath, long totalBytes, int chunkSize) {
    Objects.requireNonNull(user, "user");
    String cleanPath = QuotaAndPathGuard.normalizeVirtualPath(rawPath);
    if (totalBytes < 0 || chunkSize < 1024 || chunkSize > 16 * 1024 * 1024) {
      throw new CloudException(400, "Invalid upload size or chunkSize (1 KiB - 16 MiB).");
    }
    int totalChunks =
        totalBytes == 0 ? 1 : (int) ((totalBytes + chunkSize - 1L) / chunkSize);
    String uploadId = UUID.randomUUID().toString();
    String now = Instant.now(clock).toString();

    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        // SQLite IMMEDIATE lock ensures quota checks cannot race across concurrent threads.
        conn.createStatement().execute("COMMIT");
        conn.createStatement().execute("BEGIN IMMEDIATE");
        long quota;
        long used;
        try (PreparedStatement uq =
            conn.prepareStatement("SELECT quota_bytes, used_bytes FROM users WHERE id = ?")) {
          uq.setLong(1, user.userId());
          try (ResultSet rs = uq.executeQuery()) {
            if (!rs.next()) {
              throw new CloudException(404, "User account not found.");
            }
            quota = rs.getLong(1);
            used = rs.getLong(2);
          }
        }
        long reservedOpen = 0L;
        try (PreparedStatement rq =
            conn.prepareStatement(
                "SELECT COALESCE(SUM(total_bytes), 0) FROM upload_sessions "
                    + "WHERE owner_id = ? AND status = 'OPEN'")) {
          rq.setLong(1, user.userId());
          try (ResultSet rs = rq.executeQuery()) {
            if (rs.next()) {
              reservedOpen = rs.getLong(1);
            }
          }
        }
        long existingOverwriteSize = 0L;
        try (PreparedStatement ex =
            conn.prepareStatement(
                "SELECT size_bytes FROM files WHERE owner_id = ? AND virtual_path = ?")) {
          ex.setLong(1, user.userId());
          ex.setString(2, cleanPath);
          try (ResultSet rs = ex.executeQuery()) {
            if (rs.next()) {
              existingOverwriteSize = rs.getLong(1);
            }
          }
        }

        if (used - existingOverwriteSize + reservedOpen + totalBytes > quota) {
          throw new CloudException(
              413, "Storage quota exceeded (" + (used + reservedOpen + totalBytes) + " > " + quota + ")");
        }

        try (PreparedStatement ins =
            conn.prepareStatement(
                "INSERT INTO upload_sessions(upload_id, owner_id, virtual_path, total_bytes, "
                    + "chunk_size, total_chunks, status, created_at_utc) "
                    + "VALUES (?, ?, ?, ?, ?, ?, 'OPEN', ?)")) {
          ins.setString(1, uploadId);
          ins.setLong(2, user.userId());
          ins.setString(3, cleanPath);
          ins.setLong(4, totalBytes);
          ins.setInt(5, chunkSize);
          ins.setInt(6, totalChunks);
          ins.setString(7, now);
          ins.executeUpdate();
        }
        conn.commit();
        return new UploadSession(uploadId, cleanPath, totalBytes, chunkSize, totalChunks);
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (CloudException ex) {
      throw ex;
    } catch (SQLException ex) {
      throw new CloudException(500, "Failed initializing upload session", ex);
    }
  }

  /** Stores and SHA-256 verifies a single upload chunk idempotently for the owning user. */
  public void uploadChunk(
      AuthService.AuthenticatedUser user,
      String uploadId,
      int chunkIndex,
      byte[] payload,
      String expectedChunkSha256) {
    Objects.requireNonNull(user, "user");
    Objects.requireNonNull(uploadId, "uploadId");
    Objects.requireNonNull(payload, "payload");

    String actualSha = sha256Hex(payload);
    if (expectedChunkSha256 != null && !expectedChunkSha256.isBlank()) {
      if (!actualSha.equalsIgnoreCase(expectedChunkSha256.trim())) {
        throw new CloudException(
            400, "Chunk SHA-256 mismatch at index " + chunkIndex + ": " + actualSha);
      }
    }

    try (Connection conn = database.openConnection()) {
      int totalChunks;
      int chunkSize;
      long totalBytes;
      long ownerId;
      String status;
      try (PreparedStatement sel =
          conn.prepareStatement(
              "SELECT owner_id, total_bytes, chunk_size, total_chunks, status "
                  + "FROM upload_sessions WHERE upload_id = ?")) {
        sel.setString(1, uploadId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new CloudException(404, "Upload session not found.");
          }
          ownerId = rs.getLong(1);
          totalBytes = rs.getLong(2);
          chunkSize = rs.getInt(3);
          totalChunks = rs.getInt(4);
          status = rs.getString(5);
        }
      }
      if (ownerId != user.userId()) {
        throw new CloudException(403, "Access denied to upload session (IDOR guard).");
      }
      if (!"OPEN".equals(status)) {
        throw new CloudException(409, "Upload session is not OPEN.");
      }
      if (chunkIndex < 0 || chunkIndex >= totalChunks) {
        throw new CloudException(400, "Chunk index out of bounds: " + chunkIndex);
      }
      long expectedLen =
          chunkIndex < totalChunks - 1
              ? chunkSize
              : totalBytes - (long) chunkIndex * chunkSize;
      if (payload.length != expectedLen) {
        throw new CloudException(
            400, "Invalid chunk size at index " + chunkIndex + ": expected " + expectedLen);
      }

      Path chunkPath =
          QuotaAndPathGuard.resolveUnderRoot(
              storageRoot, "uploads/" + uploadId + "/chunk_" + chunkIndex + ".bin");
      Path chunkParent = chunkPath.getParent();
      if (chunkParent == null) {
        throw new CloudException(500, "Invalid chunk storage parent");
      }
      Files.createDirectories(chunkParent);
      Files.write(chunkPath, payload);

      try (PreparedStatement up =
          conn.prepareStatement(
              "INSERT OR REPLACE INTO upload_chunks(upload_id, chunk_index, chunk_sha256, "
                  + "chunk_size) VALUES (?, ?, ?, ?)")) {
        up.setString(1, uploadId);
        up.setInt(2, chunkIndex);
        up.setString(3, actualSha);
        up.setInt(4, payload.length);
        up.executeUpdate();
      }
    } catch (CloudException ex) {
      throw ex;
    } catch (SQLException | IOException ex) {
      throw new CloudException(500, "Failed storing upload chunk", ex);
    }
  }

  /** Lists chunk indices already persisted for resuming interrupted uploads. */
  public List<Integer> listUploadedChunks(AuthService.AuthenticatedUser user, String uploadId) {
    try (Connection conn = database.openConnection()) {
      try (PreparedStatement own =
          conn.prepareStatement("SELECT owner_id FROM upload_sessions WHERE upload_id = ?")) {
        own.setString(1, uploadId);
        try (ResultSet rs = own.executeQuery()) {
          if (!rs.next()) {
            throw new CloudException(404, "Upload session not found.");
          }
          if (rs.getLong(1) != user.userId()) {
            throw new CloudException(403, "Access denied to upload session.");
          }
        }
      }
      List<Integer> list = new ArrayList<>();
      try (PreparedStatement ch =
          conn.prepareStatement(
              "SELECT chunk_index FROM upload_chunks WHERE upload_id = ? ORDER BY chunk_index ASC")) {
        ch.setString(1, uploadId);
        try (ResultSet rs = ch.executeQuery()) {
          while (rs.next()) {
            list.add(rs.getInt(1));
          }
        }
      }
      return List.copyOf(list);
    } catch (SQLException ex) {
      throw new CloudException(500, "Failed querying uploaded chunks", ex);
    }
  }

  /** Assembles verified chunks atomically into persistent blob storage and updates quota usage. */
  public StoredFile commitUpload(AuthService.AuthenticatedUser user, String uploadId) {
    Objects.requireNonNull(user, "user");
    Objects.requireNonNull(uploadId, "uploadId");

    try (Connection conn = database.openConnection()) {
      String virtualPath;
      long totalBytes;
      int totalChunks;
      long ownerId;
      String status;

      try (PreparedStatement sel =
          conn.prepareStatement(
              "SELECT owner_id, virtual_path, total_bytes, total_chunks, status "
                  + "FROM upload_sessions WHERE upload_id = ?")) {
        sel.setString(1, uploadId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new CloudException(404, "Upload session not found.");
          }
          ownerId = rs.getLong(1);
          virtualPath = rs.getString(2);
          totalBytes = rs.getLong(3);
          totalChunks = rs.getInt(4);
          status = rs.getString(5);
        }
      }
      if (ownerId != user.userId()) {
        throw new CloudException(403, "Access denied to commit upload session.");
      }
      if (!"OPEN".equals(status)) {
        throw new CloudException(409, "Upload session already finalized.");
      }

      List<Integer> uploaded = listUploadedChunks(user, uploadId);
      if (uploaded.size() != totalChunks) {
        throw new CloudException(
            409, "Incomplete upload: received " + uploaded.size() + " of " + totalChunks + " chunks.");
      }

      String fileId = UUID.randomUUID().toString();
      String blobKey = "blobs/" + fileId + ".bin";
      Path blobPath = QuotaAndPathGuard.resolveUnderRoot(storageRoot, blobKey);
      Path tempBlob = Files.createTempFile(storageRoot.resolve("blobs"), ".commit-", ".tmp");
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      long assembledBytes = 0L;
      byte[] buf = new byte[16_384];

      try (OutputStream out = Files.newOutputStream(tempBlob)) {
        for (int i = 0; i < totalChunks; i++) {
          Path chunkFile =
              QuotaAndPathGuard.resolveUnderRoot(
                  storageRoot, "uploads/" + uploadId + "/chunk_" + i + ".bin");
          try (InputStream in = Files.newInputStream(chunkFile)) {
            int n;
            while ((n = in.read(buf)) != -1) {
              md.update(buf, 0, n);
              out.write(buf, 0, n);
              assembledBytes += n;
            }
          }
        }
      }

      if (assembledBytes != totalBytes) {
        Files.deleteIfExists(tempBlob);
        throw new CloudException(400, "Assembled byte length mismatch.");
      }
      Files.move(tempBlob, blobPath, StandardCopyOption.REPLACE_EXISTING);
      String fullSha = HexFormat.of().formatHex(md.digest());
      String now = Instant.now(clock).toString();

      conn.setAutoCommit(false);
      try {
        long oldSize = 0L;
        String oldBlobKey = null;
        String oldFileId = null;
        try (PreparedStatement oldPs =
            conn.prepareStatement(
                "SELECT id, size_bytes, blob_key FROM files WHERE owner_id = ? AND virtual_path = ?")) {
          oldPs.setLong(1, user.userId());
          oldPs.setString(2, virtualPath);
          try (ResultSet rs = oldPs.executeQuery()) {
            if (rs.next()) {
              oldFileId = rs.getString(1);
              oldSize = rs.getLong(2);
              oldBlobKey = rs.getString(3);
            }
          }
        }

        if (oldFileId != null) {
          try (PreparedStatement del = conn.prepareStatement("DELETE FROM files WHERE id = ?")) {
            del.setString(1, oldFileId);
            del.executeUpdate();
          }
        }
        try (PreparedStatement ins =
            conn.prepareStatement(
                "INSERT INTO files(id, owner_id, virtual_path, size_bytes, sha256_hex, "
                    + "blob_key, created_at_utc) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
          ins.setString(1, fileId);
          ins.setLong(2, user.userId());
          ins.setString(3, virtualPath);
          ins.setLong(4, assembledBytes);
          ins.setString(5, fullSha);
          ins.setString(6, blobKey);
          ins.setString(7, now);
          ins.executeUpdate();
        }
        try (PreparedStatement updUser =
            conn.prepareStatement("UPDATE users SET used_bytes = used_bytes - ? + ? WHERE id = ?")) {
          updUser.setLong(1, oldSize);
          updUser.setLong(2, assembledBytes);
          updUser.setLong(3, user.userId());
          updUser.executeUpdate();
        }
        try (PreparedStatement updSess =
            conn.prepareStatement(
                "UPDATE upload_sessions SET status = 'COMMITTED' WHERE upload_id = ?")) {
          updSess.setString(1, uploadId);
          updSess.executeUpdate();
        }
        conn.commit();

        if (oldBlobKey != null) {
          Files.deleteIfExists(QuotaAndPathGuard.resolveUnderRoot(storageRoot, oldBlobKey));
        }
      } catch (SQLException ex) {
        conn.rollback();
        Files.deleteIfExists(blobPath);
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }

      deleteTree(QuotaAndPathGuard.resolveUnderRoot(storageRoot, "uploads/" + uploadId));
      return new StoredFile(fileId, virtualPath, assembledBytes, fullSha, now);
    } catch (CloudException ex) {
      throw ex;
    } catch (NoSuchAlgorithmException | SQLException | IOException ex) {
      throw new CloudException(500, "Failed committing upload session", ex);
    }
  }

  /** Lists all files belonging strictly to the authenticated tenant. */
  public List<StoredFile> listFiles(AuthService.AuthenticatedUser user) {
    List<StoredFile> list = new ArrayList<>();
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, virtual_path, size_bytes, sha256_hex, created_at_utc "
                    + "FROM files WHERE owner_id = ? ORDER BY virtual_path ASC")) {
      ps.setLong(1, user.userId());
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(
              new StoredFile(
                  rs.getString(1),
                  rs.getString(2),
                  rs.getLong(3),
                  rs.getString(4),
                  rs.getString(5)));
        }
      }
      return List.copyOf(list);
    } catch (SQLException ex) {
      throw new CloudException(500, "Failed listing user files", ex);
    }
  }

  /** Resolves a tenant-owned file blob strictly enforcing IDOR owner isolation. */
  public BlobResource openOwnedFile(AuthService.AuthenticatedUser user, String fileId) {
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT owner_id, virtual_path, size_bytes, sha256_hex, blob_key "
                    + "FROM files WHERE id = ?")) {
      ps.setString(1, fileId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new CloudException(404, "File not found.");
        }
        if (rs.getLong(1) != user.userId()) {
          throw new CloudException(403, "Forbidden: file belongs to another tenant.");
        }
        Path p = QuotaAndPathGuard.resolveUnderRoot(storageRoot, rs.getString(5));
        String vPath = rs.getString(2);
        int slash = vPath.lastIndexOf('/');
        String name = slash >= 0 ? vPath.substring(slash + 1) : vPath;
        return new BlobResource(p, name, rs.getLong(3), rs.getString(4));
      }
    } catch (SQLException ex) {
      throw new CloudException(500, "Failed opening file metadata", ex);
    }
  }

  /** Creates an expiring, optionally Argon2id passphrase-protected share token for an owned file. */
  public ShareLink createShareLink(
      AuthService.AuthenticatedUser user,
      String fileId,
      long expiresInSeconds,
      char[] optionalPassphrase) {
    openOwnedFile(user, fileId);
    if (expiresInSeconds <= 0) {
      throw new CloudException(400, "Share expiration seconds must be positive.");
    }
    byte[] raw = new byte[24];
    random.nextBytes(raw);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    String passHash =
        optionalPassphrase != null && optionalPassphrase.length > 0
            ? authService.hashPassword(optionalPassphrase)
            : null;
    if (optionalPassphrase != null) {
      java.util.Arrays.fill(optionalPassphrase, '\0');
    }

    Instant now = Instant.now(clock);
    String expiresAt = now.plusSeconds(expiresInSeconds).toString();
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO share_links(share_token, file_id, owner_id, passphrase_hash, "
                    + "expires_at_utc, created_at_utc) VALUES (?, ?, ?, ?, ?, ?)")) {
      ps.setString(1, token);
      ps.setString(2, fileId);
      ps.setLong(3, user.userId());
      ps.setString(4, passHash);
      ps.setString(5, expiresAt);
      ps.setString(6, now.toString());
      ps.executeUpdate();
      return new ShareLink(token, fileId, expiresAt, passHash != null);
    } catch (SQLException ex) {
      throw new CloudException(500, "Failed creating share link", ex);
    }
  }

  /** Resolves a public share link validating expiry time and optional Argon2id passphrase. */
  public BlobResource openSharedFile(String shareToken, char[] passphrase) {
    Instant now = Instant.now(clock);
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT s.passphrase_hash, s.expires_at_utc, f.virtual_path, f.size_bytes, "
                    + "f.sha256_hex, f.blob_key FROM share_links s JOIN files f ON f.id = s.file_id "
                    + "WHERE s.share_token = ?")) {
      ps.setString(1, shareToken);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new CloudException(404, "Share link not found.");
        }
        String passHash = rs.getString(1);
        Instant expires = Instant.parse(rs.getString(2));
        if (now.isAfter(expires)) {
          throw new CloudException(410, "Share link has expired.");
        }
        if (passHash != null) {
          if (passphrase == null || passphrase.length == 0
              || !authService.verifyPassword(passphrase, passHash)) {
            throw new CloudException(401, "Share link requires valid passphrase.");
          }
        }
        Path p = QuotaAndPathGuard.resolveUnderRoot(storageRoot, rs.getString(6));
        String vPath = rs.getString(3);
        int slash = vPath.lastIndexOf('/');
        String name = slash >= 0 ? vPath.substring(slash + 1) : vPath;
        return new BlobResource(p, name, rs.getLong(4), rs.getString(5));
      }
    } catch (SQLException ex) {
      throw new CloudException(500, "Failed resolving share link", ex);
    } finally {
      if (passphrase != null) {
        java.util.Arrays.fill(passphrase, '\0');
      }
    }
  }

  private static String sha256Hex(byte[] data) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    } catch (NoSuchAlgorithmException ex) {
      throw new CloudException(500, "SHA-256 unavailable", ex);
    }
  }

  private static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                  // Best-effort staging cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }
}
