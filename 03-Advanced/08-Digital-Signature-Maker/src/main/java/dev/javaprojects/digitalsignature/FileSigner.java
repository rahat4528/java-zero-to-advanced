package dev.javaprojects.digitalsignature;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

/** Streaming file signer and verifier supporting ECDSA P-256, RSA-3072, and bounded Ed25519. */
public final class FileSigner {
  private static final int BUFFER_BYTES = 65_536;

  private final PemKeyStore keyStore;
  private final Clock clock;

  /** Outcome of verifying a file against its JSON envelope and public key. */
  public record VerifyResult(boolean valid, String message, SignatureEnvelope envelope) {}

  /** Creates a file signer backed by the supplied key store and UTC clock. */
  public FileSigner(PemKeyStore keyStore, Clock clock) {
    this.keyStore = Objects.requireNonNull(keyStore, "keyStore");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /** Signs an arbitrary payload file in fixed-size chunks and produces a {@link SignatureEnvelope}. */
  public SignatureEnvelope sign(
      Path payloadFile,
      Path privatePem,
      Path publicPem,
      char[] passphrase,
      SignatureAlgorithm algo) {
    Objects.requireNonNull(payloadFile, "payloadFile");
    Objects.requireNonNull(privatePem, "privatePem");
    Objects.requireNonNull(publicPem, "publicPem");
    Objects.requireNonNull(passphrase, "passphrase");
    Objects.requireNonNull(algo, "algo");

    ensureReadableSize(payloadFile, algo);
    PrivateKey priv = keyStore.loadPrivateKey(privatePem, passphrase, algo);
    PublicKey pub = keyStore.loadPublicKey(publicPem, algo);
    String fingerprint = PemKeyStore.sha256FingerprintHex(pub);

    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      Signature signer = Signature.getInstance(algo.jcaSignature());
      signer.initSign(priv);

      byte[] buf = new byte[BUFFER_BYTES];
      try (InputStream in = new BufferedInputStream(Files.newInputStream(payloadFile))) {
        int read;
        while ((read = in.read(buf)) != -1) {
          md.update(buf, 0, read);
          signer.update(buf, 0, read);
        }
      }

      String shaHex = HexFormat.of().formatHex(md.digest());
      String sigB64 = Base64.getEncoder().encodeToString(signer.sign());
      String timestamp = Instant.now(clock).toString();
      return new SignatureEnvelope(algo.id(), shaHex, timestamp, fingerprint, sigB64);
    } catch (GeneralSecurityException | IOException ex) {
      throw new SigToolException(1, "Failed signing file: " + payloadFile, ex);
    }
  }

  /** Verifies payload integrity, key fingerprint, and cryptographic signature cleanly. */
  public VerifyResult verify(Path payloadFile, Path envelopeFile, Path publicPem) {
    Objects.requireNonNull(payloadFile, "payloadFile");
    Objects.requireNonNull(envelopeFile, "envelopeFile");
    Objects.requireNonNull(publicPem, "publicPem");

    SignatureEnvelope envelope = SignatureEnvelope.readFromFile(envelopeFile);
    SignatureAlgorithm algo = SignatureAlgorithm.fromId(envelope.algo());
    ensureReadableSize(payloadFile, algo);

    PublicKey pub = keyStore.loadPublicKey(publicPem, algo);
    String actualFp = PemKeyStore.sha256FingerprintHex(pub);
    if (!actualFp.equalsIgnoreCase(envelope.keyFingerprint())) {
      return new VerifyResult(
          false,
          "Public key SHA-256 DER fingerprint mismatch (wrong public key).",
          envelope);
    }

    byte[] sigBytes;
    try {
      sigBytes = Base64.getDecoder().decode(envelope.signature());
    } catch (IllegalArgumentException ex) {
      return new VerifyResult(false, "Malformed Base64 signature field.", envelope);
    }

    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      Signature verifier = Signature.getInstance(algo.jcaSignature());
      verifier.initVerify(pub);

      byte[] buf = new byte[BUFFER_BYTES];
      try (InputStream in = new BufferedInputStream(Files.newInputStream(payloadFile))) {
        int read;
        while ((read = in.read(buf)) != -1) {
          md.update(buf, 0, read);
          verifier.update(buf, 0, read);
        }
      }

      String actualDigest = HexFormat.of().formatHex(md.digest());
      if (!actualDigest.equalsIgnoreCase(envelope.digest())) {
        return new VerifyResult(false, "Payload SHA-256 digest mismatch (file modified).", envelope);
      }

      boolean ok = verifier.verify(sigBytes);
      return ok
          ? new VerifyResult(true, "VALID signature (" + algo.id() + ")", envelope)
          : new VerifyResult(false, "INVALID cryptographic signature.", envelope);
    } catch (GeneralSecurityException | IOException ex) {
      return new VerifyResult(false, "Verification error: " + ex.getMessage(), envelope);
    }
  }

  private static void ensureReadableSize(Path file, SignatureAlgorithm algo) {
    if (!Files.isRegularFile(file)) {
      throw new SigToolException(1, "Payload file not found: " + file);
    }
    try {
      long size = Files.size(file);
      if (algo.maxPayloadBytes() > 0 && size > algo.maxPayloadBytes()) {
        throw new SigToolException(
            1,
            algo.id()
                + " requires full-message buffering (64 MiB limit exceeded: "
                + size
                + " bytes). Use ecdsa-p256 or rsa3072 for large files.");
      }
    } catch (IOException ex) {
      throw new SigToolException(1, "Cannot stat file: " + file, ex);
    }
  }
}
