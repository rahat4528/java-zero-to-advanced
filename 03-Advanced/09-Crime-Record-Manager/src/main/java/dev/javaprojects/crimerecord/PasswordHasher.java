package dev.javaprojects.crimerecord;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/** Argon2id password hashing and constant-time verification via Bouncy Castle. */
public final class PasswordHasher {
  private static final int SALT_BYTES = 16;
  private static final int HASH_BYTES = 32;

  private final int memoryKiB;
  private final int iterations;
  private final int parallelism;
  private final SecureRandom random = new SecureRandom();

  /** Creates a configurable Argon2id hasher with explicit cost parameters. */
  public PasswordHasher(int memoryKiB, int iterations, int parallelism) {
    if (memoryKiB < 64 || iterations < 1 || parallelism < 1) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.VALIDATION, "Invalid Argon2id cost parameters");
    }
    this.memoryKiB = memoryKiB;
    this.iterations = iterations;
    this.parallelism = parallelism;
  }

  /** Standard production Argon2id configuration (64 MiB RAM, 3 iterations, 1 thread). */
  public static PasswordHasher production() {
    return new PasswordHasher(65_536, 3, 1);
  }

  /** Fast deterministic-friendly cost parameters strictly for unit/integration tests. */
  public static PasswordHasher forTests() {
    return new PasswordHasher(1024, 1, 1);
  }

  /** Hashes a mutable {@code char[]} password without retaining caller secret bytes. */
  public String hash(char[] password) {
    Objects.requireNonNull(password, "password");
    if (password.length < 4) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.VALIDATION, "Password must be at least 4 characters.");
    }
    byte[] salt = new byte[SALT_BYTES];
    random.nextBytes(salt);
    byte[] pwdBytes = toUtf8Bytes(password);
    byte[] digest = new byte[HASH_BYTES];
    try {
      Argon2Parameters params =
          new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
              .withVersion(Argon2Parameters.ARGON2_VERSION_13)
              .withMemoryAsKB(memoryKiB)
              .withIterations(iterations)
              .withParallelism(parallelism)
              .withSalt(salt)
              .build();
      Argon2BytesGenerator generator = new Argon2BytesGenerator();
      generator.init(params);
      generator.generateBytes(pwdBytes, digest);
      return String.format(
          "$argon2id$v=19$m=%d,t=%d,p=%d$%s$%s",
          memoryKiB,
          iterations,
          parallelism,
          Base64.getEncoder().withoutPadding().encodeToString(salt),
          Base64.getEncoder().withoutPadding().encodeToString(digest));
    } finally {
      Arrays.fill(pwdBytes, (byte) 0);
      Arrays.fill(digest, (byte) 0);
    }
  }

  /** Constant-time verifies {@code password} against a stored PHC-formatted Argon2id hash. */
  public boolean verify(char[] password, String encodedHash) {
    Objects.requireNonNull(password, "password");
    Objects.requireNonNull(encodedHash, "encodedHash");
    String[] parts = encodedHash.split("\\$");
    if (parts.length != 6 || !"argon2id".equals(parts[1])) {
      return false;
    }
    String[] costParts = parts[3].split(",");
    if (costParts.length != 3) {
      return false;
    }
    int mem = Integer.parseInt(costParts[0].substring(2));
    int iter = Integer.parseInt(costParts[1].substring(2));
    int par = Integer.parseInt(costParts[2].substring(2));
    byte[] salt = Base64.getDecoder().decode(parts[4]);
    byte[] expected = Base64.getDecoder().decode(parts[5]);

    byte[] pwdBytes = toUtf8Bytes(password);
    byte[] actual = new byte[expected.length];
    try {
      Argon2Parameters params =
          new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
              .withVersion(Argon2Parameters.ARGON2_VERSION_13)
              .withMemoryAsKB(mem)
              .withIterations(iter)
              .withParallelism(par)
              .withSalt(salt)
              .build();
      Argon2BytesGenerator generator = new Argon2BytesGenerator();
      generator.init(params);
      generator.generateBytes(pwdBytes, actual);
      return MessageDigest.isEqual(expected, actual);
    } finally {
      Arrays.fill(pwdBytes, (byte) 0);
      Arrays.fill(actual, (byte) 0);
    }
  }

  private static byte[] toUtf8Bytes(char[] chars) {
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
