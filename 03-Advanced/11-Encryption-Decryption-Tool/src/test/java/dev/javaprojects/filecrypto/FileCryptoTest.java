package dev.javaprojects.filecrypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic tests for JAVAENC1 format, KDF KAT vectors, chunk security, and 100MB streaming. */
final class FileCryptoTest {

  @Test
  void kdfKnownAnswerTestVectorsMatchRfcVectors() {
    byte[] dk1 =
        KeyDerivation.derivePbkdf2(
            "password".toCharArray(), "salt".getBytes(StandardCharsets.US_ASCII), 1, 256);
    assertEquals(
        "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
        HexFormat.of().formatHex(dk1));

    byte[] dk4096 =
        KeyDerivation.derivePbkdf2(
            "password".toCharArray(), "salt".getBytes(StandardCharsets.US_ASCII), 4096, 256);
    assertEquals(
        "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
        HexFormat.of().formatHex(dk4096));

    // Production policy enforces >= 600,000 PBKDF2 iterations
    assertEquals(
        600_000, KeyDerivation.production().paramsForHeader(KdfAlgorithm.PBKDF2_SHA256)[0]);

    // RFC 9106 Section 5.3 Argon2id official KAT vector (m=32 KiB, t=3, p=4)
    byte[] p = new byte[32];
    Arrays.fill(p, (byte) 0x01);
    byte[] s = new byte[16];
    Arrays.fill(s, (byte) 0x02);
    byte[] k = new byte[8];
    Arrays.fill(k, (byte) 0x03);
    byte[] ad = new byte[12];
    Arrays.fill(ad, (byte) 0x04);
    byte[] tag = KeyDerivation.deriveArgon2id(p, s, k, ad, 32, 3, 4, 32);
    assertTrue(HexFormat.of().formatHex(tag).startsWith("0d640df58d78766c"));
  }

  @Test
  void encryptDecryptRoundTripsEmptyBoundaryAndZeroesSecrets(@TempDir Path tempDir)
      throws IOException {
    ChunkedAesGcmCipher engine = new ChunkedAesGcmCipher(KeyDerivation.forTests());

    int[] sizes = {0, 17, ChunkedAesGcmCipher.CHUNK_SIZE, ChunkedAesGcmCipher.CHUNK_SIZE * 2 + 123};
    for (int sz : sizes) {
      byte[] raw = new byte[sz];
      for (int i = 0; i < sz; i++) {
        raw[i] = (byte) ((i * 31) & 0xFF);
      }
      Path src = tempDir.resolve("in-" + sz + ".bin");
      Files.write(src, raw);

      for (KdfAlgorithm kdf : KdfAlgorithm.values()) {
        Path enc = tempDir.resolve("out-" + sz + "-" + kdf.cliName() + ".enc");
        Path dec = tempDir.resolve("dec-" + sz + "-" + kdf.cliName() + ".bin");
        char[] encPass = "secret-pass-2026".toCharArray();
        engine.encryptFile(src, enc, encPass, kdf);
        assertArrayEquals(new char["secret-pass-2026".length()], encPass);

        char[] decPass = "secret-pass-2026".toCharArray();
        engine.decryptFile(enc, dec, decPass);
        assertArrayEquals(new char["secret-pass-2026".length()], decPass);
        assertArrayEquals(raw, Files.readAllBytes(dec));
      }
    }
  }

  @Test
  void wrongPassphraseTruncationSwapAndTamperAllFailCleanly(@TempDir Path tempDir)
      throws IOException {
    ChunkedAesGcmCipher engine = new ChunkedAesGcmCipher(KeyDerivation.forTests());
    Path src = tempDir.resolve("multi.bin");
    byte[] data = new byte[ChunkedAesGcmCipher.CHUNK_SIZE * 2 + 500];
    Arrays.fill(data, (byte) 'A');
    Files.write(src, data);

    Path enc = tempDir.resolve("multi.enc");
    engine.encryptFile(src, enc, "right-pass".toCharArray(), KdfAlgorithm.ARGON2ID);

    // Wrong passphrase writes nothing to destination
    Path rejectedOut = tempDir.resolve("should-not-exist.bin");
    assertThrows(
        CryptoException.class,
        () -> engine.decryptFile(enc, rejectedOut, "wrong-pass".toCharArray()));
    assertFalse(Files.exists(rejectedOut));

    // Truncated trailing chunk (drop chunk 2 cleanly so stream ends after valid chunk 1)
    byte[] fullCipher = Files.readAllBytes(enc);
    int chunk0LenOffset = FileHeader.HEADER_BYTES;
    int chunk0CipherLen = ChunkedAesGcmCipher.CHUNK_SIZE + 16;
    int chunk1Start = chunk0LenOffset + 4 + chunk0CipherLen;
    Path truncated = tempDir.resolve("truncated.enc");
    Files.write(truncated, Arrays.copyOf(fullCipher, chunk1Start));
    assertThrows(
        CryptoException.class,
        () -> engine.decryptFile(truncated, rejectedOut, "right-pass".toCharArray()));

    // Swapped chunk 0 and chunk 1 fails chunkIndex AAD + nonce
    byte[] swapped = fullCipher.clone();
    int chunk1PayloadStart = chunk1Start + 4;
    int chunk0PayloadStart = chunk0LenOffset + 4;
    for (int i = 0; i < chunk0CipherLen; i++) {
      byte tmp = swapped[chunk0PayloadStart + i];
      swapped[chunk0PayloadStart + i] = swapped[chunk1PayloadStart + i];
      swapped[chunk1PayloadStart + i] = tmp;
    }
    Path swappedFile = tempDir.resolve("swapped.enc");
    Files.write(swappedFile, swapped);
    assertThrows(
        CryptoException.class,
        () -> engine.decryptFile(swappedFile, rejectedOut, "right-pass".toCharArray()));

    // Header tamper fails headerSha256 AAD binding
    Path headerTampered = tempDir.resolve("badhdr.enc");
    Files.copy(enc, headerTampered);
    try (RandomAccessFile raf = new RandomAccessFile(headerTampered.toFile(), "rw")) {
      raf.seek(25);
      byte b = raf.readByte();
      raf.seek(25);
      raf.writeByte(b ^ 0xFF);
    }
    assertThrows(
        CryptoException.class,
        () -> engine.decryptFile(headerTampered, rejectedOut, "right-pass".toCharArray()));
  }

  @Test
  void streaming100MbFileUsesBoundedMemoryAndMatchesDigest(@TempDir Path tempDir)
      throws Exception {
    ChunkedAesGcmCipher engine = new ChunkedAesGcmCipher(KeyDerivation.forTests());
    Path bigPlain = tempDir.resolve("big100.bin");
    byte[] mbBlock = new byte[1024 * 1024];
    for (int i = 0; i < mbBlock.length; i++) {
      mbBlock[i] = (byte) ((i * 7) & 0xFF);
    }
    MessageDigest mdIn = MessageDigest.getInstance("SHA-256");
    try (OutputStream out = Files.newOutputStream(bigPlain)) {
      for (int m = 0; m < 100; m++) {
        out.write(mbBlock);
        mdIn.update(mbBlock);
      }
    }
    byte[] expectedHash = mdIn.digest();

    Runtime rt = Runtime.getRuntime();
    System.gc();
    long heapBefore = rt.totalMemory() - rt.freeMemory();

    Path enc = tempDir.resolve("big100.enc");
    Path dec = tempDir.resolve("big100.dec");
    engine.encryptFile(bigPlain, enc, "big-pass".toCharArray(), KdfAlgorithm.ARGON2ID);
    engine.decryptFile(enc, dec, "big-pass".toCharArray());

    long heapAfter = rt.totalMemory() - rt.freeMemory();
    assertTrue(
        heapAfter - heapBefore < 48L * 1024L * 1024L,
        "100MB chunked crypto should maintain bounded heap footprint");

    MessageDigest mdOut = MessageDigest.getInstance("SHA-256");
    byte[] buf = new byte[65_536];
    try (InputStream in = Files.newInputStream(dec)) {
      int n;
      while ((n = in.read(buf)) != -1) {
        mdOut.update(buf, 0, n);
      }
    }
    assertArrayEquals(expectedHash, mdOut.digest());
  }
}
