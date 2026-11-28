package dev.javaprojects.filecrypto;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.spec.KeySpec;
import java.util.Arrays;
import java.util.Objects;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/** Password-based key derivation supporting Argon2id and PBKDF2-HMAC-SHA256 (>=600,000 default). */
public final class KeyDerivation {
  public static final int KEY_BYTES = 32;
  public static final int DEFAULT_ARGON2_MEM_KIB = 65_536;
  public static final int DEFAULT_ARGON2_ITER = 3;
  public static final int DEFAULT_ARGON2_PAR = 1;
  public static final int MIN_PRODUCTION_PBKDF2_ITER = 600_000;

  private final int argonMemKiB;
  private final int argonIter;
  private final int argonPar;
  private final int pbkdf2Iter;

  /** Configures key derivation with explicit cost parameters. */
  public KeyDerivation(int argonMemKiB, int argonIter, int argonPar, int pbkdf2Iter) {
    if (argonMemKiB < 16 || argonIter < 1 || argonPar < 1 || pbkdf2Iter < 1) {
      throw new CryptoException(2, "KDF cost parameters must be positive.");
    }
    this.argonMemKiB = argonMemKiB;
    this.argonIter = argonIter;
    this.argonPar = argonPar;
    this.pbkdf2Iter = pbkdf2Iter;
  }

  /** Production defaults: Argon2id 64 MiB/3 iter/1 lane and PBKDF2 600,000 iterations. */
  public static KeyDerivation production() {
    return new KeyDerivation(
        DEFAULT_ARGON2_MEM_KIB, DEFAULT_ARGON2_ITER, DEFAULT_ARGON2_PAR, MIN_PRODUCTION_PBKDF2_ITER);
  }

  /** Fast cost parameters strictly for automated tests (direct KAT tests still run explicit vectors). */
  static KeyDerivation forTests() {
    return new KeyDerivation(1024, 1, 1, 10_000);
  }

  /** Returns default cost parameters encoded into a new {@link FileHeader} for {@code kdf}. */
  public int[] paramsForHeader(KdfAlgorithm kdf) {
    if (kdf == KdfAlgorithm.ARGON2ID) {
      return new int[] {argonMemKiB, argonIter, argonPar};
    }
    return new int[] {pbkdf2Iter, 0, 0};
  }

  /** Derives 256-bit key bytes according to the header KDF metadata. Caller must zero returned array. */
  public byte[] deriveFromHeader(char[] passphrase, FileHeader header) {
    Objects.requireNonNull(passphrase, "passphrase");
    Objects.requireNonNull(header, "header");
    if (header.kdfAlgorithm() == KdfAlgorithm.ARGON2ID) {
      byte[] pwdBytes = charsToUtf8(passphrase);
      try {
        return deriveArgon2id(
            pwdBytes,
            header.salt(),
            null,
            null,
            header.param1(),
            header.param2(),
            header.param3(),
            KEY_BYTES);
      } finally {
        Arrays.fill(pwdBytes, (byte) 0);
      }
    }
    return derivePbkdf2(passphrase, header.salt(), header.param1(), KEY_BYTES * 8);
  }

  /** Raw RFC 9106 Argon2id v1.3 key derivation supporting optional secret/additional data (for KAT). */
  public static byte[] deriveArgon2id(
      byte[] password,
      byte[] salt,
      byte[] secret,
      byte[] additional,
      int memKiB,
      int iterations,
      int parallelism,
      int outputLen) {
    Objects.requireNonNull(password, "password");
    Objects.requireNonNull(salt, "salt");
    Argon2Parameters.Builder builder =
        new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(memKiB)
            .withIterations(iterations)
            .withParallelism(parallelism)
            .withSalt(salt);
    if (secret != null) {
      builder.withSecret(secret);
    }
    if (additional != null) {
      builder.withAdditional(additional);
    }
    byte[] out = new byte[outputLen];
    Argon2BytesGenerator gen = new Argon2BytesGenerator();
    gen.init(builder.build());
    gen.generateBytes(password, out);
    return out;
  }

  /** Raw PBKDF2-HMAC-SHA256 derivation (supports arbitrary key bit lengths cleanly for KAT). */
  public static byte[] derivePbkdf2(
      char[] password, byte[] salt, int iterations, int keyLengthBits) {
    Objects.requireNonNull(password, "password");
    Objects.requireNonNull(salt, "salt");
    PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, keyLengthBits);
    try {
      SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
      KeySpec ks = spec;
      return skf.generateSecret(ks).getEncoded();
    } catch (GeneralSecurityException ex) {
      throw new CryptoException(1, "PBKDF2WithHmacSHA256 failed", ex);
    } finally {
      spec.clearPassword();
    }
  }

  /** Zeroes sensitive byte arrays cleanly. */
  public static void zero(byte[] bytes) {
    if (bytes != null) {
      Arrays.fill(bytes, (byte) 0);
    }
  }

  /** Zeroes sensitive char arrays cleanly. */
  public static void zero(char[] chars) {
    if (chars != null) {
      Arrays.fill(chars, '\0');
    }
  }

  private static byte[] charsToUtf8(char[] chars) {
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
