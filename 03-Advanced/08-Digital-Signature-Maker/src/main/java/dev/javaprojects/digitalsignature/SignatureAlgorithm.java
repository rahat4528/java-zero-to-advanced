package dev.javaprojects.digitalsignature;

import java.util.Locale;
import java.util.Objects;

/** Supported asymmetric signature suites and streaming safety limits. */
public enum SignatureAlgorithm {
  ECDSA_P256("ecdsa-p256", "EC", "SHA256withECDSA", 256, -1L),
  RSA_3072("rsa3072", "RSA", "SHA256withRSA", 3072, -1L),
  ED25519("ed25519", "Ed25519", "Ed25519", 255, 64L * 1024L * 1024L);

  private final String id;
  private final String keyAlgorithm;
  private final String jcaSignature;
  private final int keySizeBits;
  private final long maxPayloadBytes;

  SignatureAlgorithm(
      String id, String keyAlgorithm, String jcaSignature, int keySizeBits, long maxPayloadBytes) {
    this.id = id;
    this.keyAlgorithm = keyAlgorithm;
    this.jcaSignature = jcaSignature;
    this.keySizeBits = keySizeBits;
    this.maxPayloadBytes = maxPayloadBytes;
  }

  /** Canonical algorithm identifier persisted into {@code .sig.json}. */
  public String id() {
    return id;
  }

  /** JCA {@code KeyPairGenerator} / {@code KeyFactory} algorithm name. */
  public String keyAlgorithm() {
    return keyAlgorithm;
  }

  /** JCA {@code Signature} algorithm name. */
  public String jcaSignature() {
    return jcaSignature;
  }

  /** Key strength parameter in bits (or curve bit security). */
  public int keySizeBits() {
    return keySizeBits;
  }

  /** Maximum allowed payload size in bytes, or {@code -1} for unbounded streaming. */
  public long maxPayloadBytes() {
    return maxPayloadBytes;
  }

  /** Parses user-facing algorithm name strictly. */
  public static SignatureAlgorithm fromId(String value) {
    Objects.requireNonNull(value, "algorithm");
    String normalized = value.trim().toLowerCase(Locale.ROOT);
    for (SignatureAlgorithm algo : values()) {
      if (algo.id.equals(normalized)) {
        return algo;
      }
    }
    throw new SigToolException(
        2, "Unsupported algorithm '" + value + "'. Use ecdsa-p256, rsa3072, or ed25519.");
  }
}
