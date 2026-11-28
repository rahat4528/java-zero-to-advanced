package dev.javaprojects.filecrypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Objects;

/** Fixed 50-byte {@code JAVAENC1} container header and SHA-256 commitment digest. */
public final class FileHeader {
  public static final byte[] MAGIC = "JAVAENC1".getBytes(StandardCharsets.US_ASCII);
  public static final byte VERSION = 1;
  public static final int SALT_BYTES = 16;
  public static final int NONCE_BYTES = 12;
  public static final int HEADER_BYTES = 8 + 1 + 1 + 4 + 4 + 4 + SALT_BYTES + NONCE_BYTES;

  private final KdfAlgorithm kdfAlgorithm;
  private final int param1;
  private final int param2;
  private final int param3;
  private final byte[] salt;
  private final byte[] baseNonce;
  private final byte[] encodedBytes;
  private final byte[] headerSha256;

  private FileHeader(
      KdfAlgorithm kdfAlgorithm,
      int param1,
      int param2,
      int param3,
      byte[] salt,
      byte[] baseNonce,
      byte[] encodedBytes) {
    this.kdfAlgorithm = kdfAlgorithm;
    this.param1 = param1;
    this.param2 = param2;
    this.param3 = param3;
    this.salt = salt;
    this.baseNonce = baseNonce;
    this.encodedBytes = encodedBytes;
    this.headerSha256 = sha256(encodedBytes);
  }

  /** Creates and serializes a new header with freshly generated salt and base nonce. */
  public static FileHeader create(
      KdfAlgorithm kdfAlgorithm,
      int param1,
      int param2,
      int param3,
      byte[] salt,
      byte[] baseNonce) {
    Objects.requireNonNull(kdfAlgorithm, "kdfAlgorithm");
    Objects.requireNonNull(salt, "salt");
    Objects.requireNonNull(baseNonce, "baseNonce");
    if (salt.length != SALT_BYTES || baseNonce.length != NONCE_BYTES) {
      throw new CryptoException(1, "Invalid salt or nonce size for header.");
    }
    ByteBuffer buf = ByteBuffer.allocate(HEADER_BYTES);
    buf.put(MAGIC);
    buf.put(VERSION);
    buf.put((byte) kdfAlgorithm.code());
    buf.putInt(param1);
    buf.putInt(param2);
    buf.putInt(param3);
    buf.put(salt);
    buf.put(baseNonce);
    return new FileHeader(
        kdfAlgorithm,
        param1,
        param2,
        param3,
        salt.clone(),
        baseNonce.clone(),
        buf.array());
  }

  /** Parses and validates exact 50-byte {@code JAVAENC1} header bytes. */
  public static FileHeader decode(byte[] rawHeader) {
    Objects.requireNonNull(rawHeader, "rawHeader");
    if (rawHeader.length != HEADER_BYTES) {
      throw new CryptoException(1, "Truncated JAVAENC1 header.");
    }
    ByteBuffer buf = ByteBuffer.wrap(rawHeader);
    byte[] magic = new byte[MAGIC.length];
    buf.get(magic);
    if (!Arrays.equals(MAGIC, magic)) {
      throw new CryptoException(1, "Invalid file magic (expected JAVAENC1).");
    }
    byte ver = buf.get();
    if (ver != VERSION) {
      throw new CryptoException(1, "Unsupported container version: " + ver);
    }
    KdfAlgorithm kdf = KdfAlgorithm.fromCode(Byte.toUnsignedInt(buf.get()));
    int p1 = buf.getInt();
    int p2 = buf.getInt();
    int p3 = buf.getInt();
    if (p1 <= 0) {
      throw new CryptoException(1, "Invalid KDF cost parameter in header.");
    }
    byte[] salt = new byte[SALT_BYTES];
    byte[] nonce = new byte[NONCE_BYTES];
    buf.get(salt);
    buf.get(nonce);
    return new FileHeader(kdf, p1, p2, p3, salt, nonce, rawHeader.clone());
  }

  /** KDF algorithm specified by header. */
  public KdfAlgorithm kdfAlgorithm() {
    return kdfAlgorithm;
  }

  /** Primary KDF parameter (Argon2 memory KiB or PBKDF2 iterations). */
  public int param1() {
    return param1;
  }

  /** Secondary KDF parameter (Argon2 iterations). */
  public int param2() {
    return param2;
  }

  /** Tertiary KDF parameter (Argon2 parallelism). */
  public int param3() {
    return param3;
  }

  /** Defensive copy of 16-byte random salt. */
  public byte[] salt() {
    return salt.clone();
  }

  /** Defensive copy of 12-byte base GCM nonce. */
  public byte[] baseNonce() {
    return baseNonce.clone();
  }

  /** Defensive copy of exact serialized 50-byte header. */
  public byte[] encoded() {
    return encodedBytes.clone();
  }

  /** Defensive copy of SHA-256 digest committing entire header into every chunk AAD. */
  public byte[] headerSha256() {
    return headerSha256.clone();
  }

  private static byte[] sha256(byte[] input) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(input);
    } catch (NoSuchAlgorithmException ex) {
      throw new CryptoException(1, "SHA-256 unavailable", ex);
    }
  }
}
