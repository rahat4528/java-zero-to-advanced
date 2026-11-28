package dev.javaprojects.filecrypto;

import java.util.Locale;
import java.util.Objects;

/** Supported key-derivation algorithms stored in the {@code JAVAENC1} file header. */
public enum KdfAlgorithm {
  ARGON2ID(1, "argon2id"),
  PBKDF2_SHA256(2, "pbkdf2");

  private final int code;
  private final String cliName;

  KdfAlgorithm(int code, String cliName) {
    this.code = code;
    this.cliName = cliName;
  }

  /** Numeric KDF identifier stored in header byte 9. */
  public int code() {
    return code;
  }

  /** CLI flag identifier ({@code argon2id} or {@code pbkdf2}). */
  public String cliName() {
    return cliName;
  }

  /** Parses header byte ID strictly. */
  public static KdfAlgorithm fromCode(int code) {
    for (KdfAlgorithm alg : values()) {
      if (alg.code == code) {
        return alg;
      }
    }
    throw new CryptoException(1, "Unsupported KDF code in file header: " + code);
  }

  /** Parses CLI algorithm option strictly. */
  public static KdfAlgorithm fromCliName(String raw) {
    Objects.requireNonNull(raw, "kdf");
    String norm = raw.trim().toLowerCase(Locale.ROOT);
    for (KdfAlgorithm alg : values()) {
      if (alg.cliName.equals(norm)) {
        return alg;
      }
    }
    throw new CryptoException(2, "Unknown KDF algorithm '" + raw + "'. Use argon2id or pbkdf2.");
  }
}
