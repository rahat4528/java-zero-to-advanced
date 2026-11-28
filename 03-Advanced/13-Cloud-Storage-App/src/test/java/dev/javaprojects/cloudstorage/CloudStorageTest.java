package dev.javaprojects.cloudstorage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end tests covering chunked parallel upload, resume, quota, Range, share links, IDOR, ../ . */
final class CloudStorageTest {

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void advance(Duration d) {
      this.now = this.now.plus(d);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  void parallelChunkUploadRangeDownloadShareExpiryAndIdorIsolation(@TempDir Path tempDir)
      throws Exception {
    MutableClock clock = new MutableClock(Instant.parse("2026-05-01T12:00:00Z"));
    Database db = new Database(tempDir.resolve("cloud.db"));
    AuthService auth = AuthService.forTests(db, clock);
    StorageService storage = new StorageService(db, auth, tempDir.resolve("store"), clock);

    try (CloudServer server = new CloudServer("127.0.0.1", 0, auth, storage)) {
      server.start();
      CloudClient client = new CloudClient("http://127.0.0.1:" + server.port());
      client.register("tenantA", "pass-alpha", 64_000L);
      client.register("tenantB", "pass-bravo", 64_000L);

      String tokenA = client.login("tenantA", "pass-alpha");
      String tokenB = client.login("tenantB", "pass-bravo");

      // Upload 20 KB across 5 x 4 KB chunks in parallel
      byte[] raw = new byte[20_000];
      for (int i = 0; i < raw.length; i++) {
        raw[i] = (byte) ((i * 11) & 0xFF);
      }
      Path local = tempDir.resolve("payload.bin");
      Files.write(local, raw);

      StorageService.StoredFile file =
          client.uploadFileParallel(tokenA, local, "reports/q2.bin", 4096, 4);
      assertEquals(20_000L, file.sizeBytes());

      // Full & 206 Range download verification
      assertArrayEquals(raw, client.download(tokenA, file.id(), null).body());
      var rangeResp = client.download(tokenA, file.id(), "bytes=5000-5999");
      assertEquals(206, rangeResp.statusCode());
      assertArrayEquals(Arrays.copyOfRange(raw, 5000, 6000), rangeResp.body());

      // Cross-tenant IDOR must return 403
      CloudException idor =
          assertThrows(CloudException.class, () -> client.download(tokenB, file.id(), null));
      assertEquals(403, idor.httpStatus());

      // Quota exceeded (413)
      Path huge = tempDir.resolve("oversize.bin");
      Files.write(huge, new byte[50_000]);
      CloudException quotaEx =
          assertThrows(
              CloudException.class,
              () -> client.uploadFileParallel(tokenA, huge, "reports/huge.bin", 4096, 2));
      assertEquals(413, quotaEx.httpStatus());

      // Share link: wrong passphrase -> 401, valid passphrase -> 200, expired -> 410
      StorageService.ShareLink share =
          client.createShare(tokenA, file.id(), 600L, "link-secret");
      assertEquals(401, client.fetchShared(share.shareToken(), "wrong").statusCode());
      var okShare = client.fetchShared(share.shareToken(), "link-secret");
      assertEquals(200, okShare.statusCode());
      assertArrayEquals(raw, okShare.body());

      clock.advance(Duration.ofSeconds(601));
      assertEquals(410, client.fetchShared(share.shareToken(), "link-secret").statusCode());
    }
  }

  @Test
  void resumableUploadChunkShaMismatchAndPathTraversalBlocked(@TempDir Path tempDir) {
    MutableClock clock = new MutableClock(Instant.parse("2026-05-02T09:00:00Z"));
    Database db = new Database(tempDir.resolve("resume.db"));
    AuthService auth = AuthService.forTests(db, clock);
    StorageService storage = new StorageService(db, auth, tempDir.resolve("rstore"), clock);

    auth.register("bob", "bob-pass".toCharArray(), 100_000L);
    String tok = auth.login("bob", "bob-pass".toCharArray());
    AuthService.AuthenticatedUser user = auth.authenticateBearer(tok);

    // Path traversal blocked cleanly
    for (String badPath : List.of("../secret.txt", "a/../../b", "C:\\windows\\win.ini", "/")) {
      CloudException ex =
          assertThrows(
              CloudException.class,
              () -> storage.initUpload(user, badPath, 2048, 1024));
      assertEquals(400, ex.httpStatus());
    }

    // Resume upload + SHA mismatch rejected
    StorageService.UploadSession sess = storage.initUpload(user, "sub/file.dat", 4096, 2048);
    byte[] c0 = new byte[2048];
    byte[] c1 = new byte[2048];
    Arrays.fill(c0, (byte) 0x33);
    Arrays.fill(c1, (byte) 0x44);

    assertThrows(
        CloudException.class,
        () -> storage.uploadChunk(user, sess.uploadId(), 0, c0, "bad-digest-hex"));
    storage.uploadChunk(user, sess.uploadId(), 0, c0, null);
    assertEquals(List.of(0), storage.listUploadedChunks(user, sess.uploadId()));

    // Commit before chunk 1 fails cleanly with 409; after chunk 1 succeeds cleanly
    assertEquals(
        409,
        assertThrows(
            CloudException.class, () -> storage.commitUpload(user, sess.uploadId())).httpStatus());
    storage.uploadChunk(user, sess.uploadId(), 1, c1, null);
    StorageService.StoredFile committed = storage.commitUpload(user, sess.uploadId());
    assertTrue(committed.sizeBytes() == 4096L);
    assertEquals(1, storage.listFiles(user).size());
  }
}
