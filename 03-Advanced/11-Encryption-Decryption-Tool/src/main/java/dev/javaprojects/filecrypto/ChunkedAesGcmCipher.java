package dev.javaprojects.filecrypto;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.ByteBuffer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Constant-memory 64 KiB chunked AES-256-GCM cipher with per-chunk nonces, AAD, and atomic swap. */
public final class ChunkedAesGcmCipher {
  public static final int CHUNK_SIZE = 65_536;
  private static final int GCM_TAG_BITS = 128;
  private static final int GCM_TAG_BYTES = 16;

  private final KeyDerivation kdf;
  private final SecureRandom random = new SecureRandom();

  /** Creates a chunked cipher engine backed by the given key derivation policy. */
  public ChunkedAesGcmCipher(KeyDerivation kdf) {
    this.kdf = Objects.requireNonNull(kdf, "kdf");
  }

  /**
   * Streaming encrypts {@code inputFile} to {@code outputFile} via temporary staging + {@code
   * ATOMIC_MOVE}, clearing all derived key and passphrase arrays in {@code finally}.
   */
  public void encryptFile(
      Path inputFile, Path outputFile, char[] passphrase, KdfAlgorithm algo) {
    Objects.requireNonNull(inputFile, "inputFile");
    Objects.requireNonNull(outputFile, "outputFile");
    Objects.requireNonNull(passphrase, "passphrase");
    Objects.requireNonNull(algo, "algo");
    if (!Files.isRegularFile(inputFile)) {
      throw new CryptoException(1, "Input file does not exist: " + inputFile);
    }

    byte[] salt = new byte[FileHeader.SALT_BYTES];
    byte[] baseNonce = new byte[FileHeader.NONCE_BYTES];
    random.nextBytes(salt);
    random.nextBytes(baseNonce);
    int[] params = kdf.paramsForHeader(algo);
    FileHeader header =
        FileHeader.create(algo, params[0], params[1], params[2], salt, baseNonce);

    byte[] rawKey = kdf.deriveFromHeader(passphrase, header);
    Path parentDir = outputFile.toAbsolutePath().getParent();
    if (parentDir == null) {
      throw new CryptoException(1, "Invalid output file path: " + outputFile);
    }
    Path tempOut = null;
    try {
      Files.createDirectories(parentDir);
      tempOut = Files.createTempFile(parentDir, ".javaenc-", ".tmp");
      SecretKeySpec aesKey = new SecretKeySpec(rawKey, "AES");
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      byte[] headerHash = header.headerSha256();
      byte[] curBuf = new byte[CHUNK_SIZE];
      byte[] nextBuf = new byte[CHUNK_SIZE];
      byte[] outBuf = new byte[CHUNK_SIZE + GCM_TAG_BYTES];
      byte[] aad = new byte[32 + 8 + 1];
      byte[] chunkNonce = new byte[FileHeader.NONCE_BYTES];

      try (InputStream in = new BufferedInputStream(Files.newInputStream(inputFile));
          DataOutputStream out =
              new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tempOut)))) {
        out.write(header.encoded());

        int curLen = readUpTo(in, curBuf);
        if (curLen == 0) {
          // Empty 0-byte payload still gets 1 authenticated empty final chunk against truncation.
          writeChunk(
              cipher, aesKey, headerHash, baseNonce, 0L, true, curBuf, 0, outBuf, aad, chunkNonce,
              out);
        } else {
          long chunkIndex = 0L;
          while (curLen > 0) {
            int nextLen = readUpTo(in, nextBuf);
            boolean isFinal = (nextLen == 0);
            writeChunk(
                cipher, aesKey, headerHash, baseNonce, chunkIndex, isFinal, curBuf, curLen, outBuf,
                aad, chunkNonce, out);
            chunkIndex++;
            byte[] swap = curBuf;
            curBuf = nextBuf;
            nextBuf = swap;
            curLen = nextLen;
          }
        }
        out.flush();
      }
      moveAtomically(tempOut, outputFile);
      tempOut = null;
    } catch (GeneralSecurityException | IOException ex) {
      throw new CryptoException(1, "Encryption failed: " + ex.getMessage(), ex);
    } finally {
      KeyDerivation.zero(rawKey);
      KeyDerivation.zero(passphrase);
      if (tempOut != null) {
        try {
          Files.deleteIfExists(tempOut);
        } catch (IOException ignored) {
          // Best-effort cleanup of incomplete staged ciphertext.
        }
      }
    }
  }

  /**
   * Streaming decrypts {@code inputFile} verifying every chunk nonce, header commitment, and final
   * chunk flag before committing plaintext via {@code ATOMIC_MOVE}.
   */
  public void decryptFile(Path inputFile, Path outputFile, char[] passphrase) {
    Objects.requireNonNull(inputFile, "inputFile");
    Objects.requireNonNull(outputFile, "outputFile");
    Objects.requireNonNull(passphrase, "passphrase");
    if (!Files.isRegularFile(inputFile)) {
      throw new CryptoException(1, "Encrypted file does not exist: " + inputFile);
    }

    Path parentDir = outputFile.toAbsolutePath().getParent();
    if (parentDir == null) {
      throw new CryptoException(1, "Invalid output file path: " + outputFile);
    }
    Path tempOut = null;
    byte[] rawKey = null;

    try {
      Files.createDirectories(parentDir);
      tempOut = Files.createTempFile(parentDir, ".javadec-", ".tmp");

      try (PushbackInputStream pbIn =
              new PushbackInputStream(
                  new BufferedInputStream(Files.newInputStream(inputFile)), 1);
          DataInputStream in = new DataInputStream(pbIn);
          BufferedOutputStream out = new BufferedOutputStream(Files.newOutputStream(tempOut))) {

        byte[] rawHeader = new byte[FileHeader.HEADER_BYTES];
        try {
          in.readFully(rawHeader);
        } catch (EOFException ex) {
          throw new CryptoException(1, "Truncated encrypted file header.", ex);
        }
        FileHeader header = FileHeader.decode(rawHeader);
        rawKey = kdf.deriveFromHeader(passphrase, header);
        SecretKeySpec aesKey = new SecretKeySpec(rawKey, "AES");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

        byte[] baseNonce = header.baseNonce();
        byte[] headerHash = header.headerSha256();
        byte[] cipherBuf = new byte[CHUNK_SIZE + GCM_TAG_BYTES];
        byte[] plainBuf = new byte[CHUNK_SIZE + 16];
        byte[] aad = new byte[32 + 8 + 1];
        byte[] chunkNonce = new byte[FileHeader.NONCE_BYTES];

        long chunkIndex = 0L;
        boolean sawFinal = false;

        while (true) {
          int nextByte = pbIn.read();
          if (nextByte == -1) {
            break;
          }
          pbIn.unread(nextByte);

          int cipherLen = in.readInt();
          if (cipherLen < GCM_TAG_BYTES || cipherLen > CHUNK_SIZE + GCM_TAG_BYTES) {
            throw new CryptoException(1, "Corrupt chunk length frame: " + cipherLen);
          }
          in.readFully(cipherBuf, 0, cipherLen);

          int after = pbIn.read();
          boolean isFinal = (after == -1);
          if (!isFinal) {
            pbIn.unread(after);
          }

          deriveNonce(baseNonce, chunkIndex, chunkNonce);
          fillAad(headerHash, chunkIndex, isFinal, aad);

          cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_BITS, chunkNonce));
          cipher.updateAAD(aad);
          int plainLen = cipher.doFinal(cipherBuf, 0, cipherLen, plainBuf, 0);
          out.write(plainBuf, 0, plainLen);

          sawFinal = isFinal;
          chunkIndex++;
        }

        if (!sawFinal) {
          throw new CryptoException(1, "Encrypted stream ended without authenticated final chunk.");
        }
        out.flush();
      }

      moveAtomically(tempOut, outputFile);
      tempOut = null;
    } catch (CryptoException ex) {
      throw ex;
    } catch (GeneralSecurityException | IOException ex) {
      throw new CryptoException(
          1, "Decryption/authentication failed (wrong passphrase or tampered ciphertext).", ex);
    } finally {
      KeyDerivation.zero(rawKey);
      KeyDerivation.zero(passphrase);
      if (tempOut != null) {
        try {
          Files.deleteIfExists(tempOut);
        } catch (IOException ignored) {
          // Ensure corrupted plaintext temp output never survives authentication failure.
        }
      }
    }
  }

  private static void writeChunk(
      Cipher cipher,
      SecretKeySpec key,
      byte[] headerHash,
      byte[] baseNonce,
      long chunkIndex,
      boolean isFinal,
      byte[] plainBuf,
      int plainLen,
      byte[] outBuf,
      byte[] aad,
      byte[] chunkNonce,
      DataOutputStream out)
      throws GeneralSecurityException, IOException {
    deriveNonce(baseNonce, chunkIndex, chunkNonce);
    fillAad(headerHash, chunkIndex, isFinal, aad);
    cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, chunkNonce));
    cipher.updateAAD(aad);
    int cipherLen = cipher.doFinal(plainBuf, 0, plainLen, outBuf, 0);
    out.writeInt(cipherLen);
    out.write(outBuf, 0, cipherLen);
  }

  static void deriveNonce(byte[] baseNonce, long chunkIndex, byte[] target) {
    System.arraycopy(baseNonce, 0, target, 0, FileHeader.NONCE_BYTES);
    for (int i = 0; i < 8; i++) {
      int shift = (7 - i) * 8;
      target[4 + i] ^= (byte) (chunkIndex >>> shift);
    }
  }

  static void fillAad(byte[] headerHash, long chunkIndex, boolean isFinal, byte[] aad) {
    ByteBuffer buf = ByteBuffer.wrap(aad);
    buf.put(headerHash);
    buf.putLong(chunkIndex);
    buf.put((byte) (isFinal ? 1 : 0));
  }

  private static int readUpTo(InputStream in, byte[] dst) throws IOException {
    int total = 0;
    while (total < dst.length) {
      int read = in.read(dst, total, dst.length - total);
      if (read == -1) {
        break;
      }
      total += read;
    }
    return total;
  }

  private static void moveAtomically(Path src, Path dst) throws IOException {
    try {
      Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (AtomicMoveNotSupportedException ex) {
      Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  /** Helper clearing sensitive caller byte buffer cleanly when testing zeroization. */
  static void clearArray(byte[] data) {
    Arrays.fill(data, (byte) 0);
  }
}
