package dev.javaprojects.digitalsignature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.NamedParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.EncryptedPrivateKeyInfo;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PBEParameterSpec;

/** Encrypted PKCS#8 PEM private-key store and X.509 PEM public-key utilities. */
public final class PemKeyStore {
  private static final String PBE_ALGO = "PBEWithHmacSHA256AndAES_256";
  private static final int DEFAULT_PBE_ITERATIONS = 100_000;
  private static final String BEGIN_ENC_PRIV = "-----BEGIN ENCRYPTED PRIVATE KEY-----";
  private static final String END_ENC_PRIV = "-----END ENCRYPTED PRIVATE KEY-----";
  private static final String BEGIN_PUB = "-----BEGIN PUBLIC KEY-----";
  private static final String END_PUB = "-----END PUBLIC KEY-----";

  private final SecureRandom random = new SecureRandom();
  private final int pbeIterations;

  /** Initializes key store with strong default PBKDF2 iteration count. */
  public PemKeyStore() {
    this(DEFAULT_PBE_ITERATIONS);
  }

  /** Package-private constructor permitting lower iterations strictly in automated tests. */
  PemKeyStore(int pbeIterations) {
    if (pbeIterations < 10_000) {
      throw new SigToolException(2, "PBE iterations must be at least 10,000");
    }
    this.pbeIterations = pbeIterations;
  }

  /** Generates a fresh asymmetric keypair for the specified algorithm. */
  public KeyPair generateKeyPair(SignatureAlgorithm algo) {
    Objects.requireNonNull(algo, "algo");
    try {
      KeyPairGenerator gen = KeyPairGenerator.getInstance(algo.keyAlgorithm());
      if (algo == SignatureAlgorithm.ECDSA_P256) {
        gen.initialize(new ECGenParameterSpec("secp256r1"), random);
      } else if (algo == SignatureAlgorithm.RSA_3072) {
        gen.initialize(algo.keySizeBits(), random);
      } else {
        gen.initialize(NamedParameterSpec.ED25519, random);
      }
      return gen.generateKeyPair();
    } catch (GeneralSecurityException ex) {
      throw new SigToolException(1, "Keypair generation failed for " + algo.id(), ex);
    }
  }

  /** Encrypts and persists private key as PKCS#8 EncryptedPrivateKeyInfo PEM, and public key PEM. */
  public void saveKeyPair(
      KeyPair pair, Path privatePemOut, Path publicPemOut, char[] passphrase) {
    Objects.requireNonNull(pair, "pair");
    Objects.requireNonNull(privatePemOut, "privatePemOut");
    Objects.requireNonNull(publicPemOut, "publicPemOut");
    Objects.requireNonNull(passphrase, "passphrase");
    if (passphrase.length == 0) {
      throw new SigToolException(1, "Private key passphrase must not be empty.");
    }

    byte[] salt = new byte[16];
    random.nextBytes(salt);
    try {
      SecretKeyFactory skf = SecretKeyFactory.getInstance(PBE_ALGO);
      PBEKeySpec keySpec = new PBEKeySpec(passphrase);
      Key pbeKey = skf.generateSecret(keySpec);
      keySpec.clearPassword();

      byte[] iv = new byte[16];
      random.nextBytes(iv);
      PBEParameterSpec paramSpec =
          new PBEParameterSpec(salt, pbeIterations, new javax.crypto.spec.IvParameterSpec(iv));
      Cipher cipher = Cipher.getInstance(PBE_ALGO);
      cipher.init(Cipher.ENCRYPT_MODE, pbeKey, paramSpec);
      byte[] encrypted = cipher.doFinal(pair.getPrivate().getEncoded());
      AlgorithmParameters pbes2Params = AlgorithmParameters.getInstance("PBES2");
      pbes2Params.init(cipher.getParameters().getEncoded());
      EncryptedPrivateKeyInfo encInfo = new EncryptedPrivateKeyInfo(pbes2Params, encrypted);

      writePem(privatePemOut, BEGIN_ENC_PRIV, END_ENC_PRIV, encInfo.getEncoded());
      writePem(publicPemOut, BEGIN_PUB, END_PUB, pair.getPublic().getEncoded());
    } catch (GeneralSecurityException | IOException ex) {
      throw new SigToolException(1, "Failed writing encrypted PEM keypair", ex);
    }
  }

  /** Loads and decrypts an encrypted PKCS#8 private key PEM cleanly. */
  public PrivateKey loadPrivateKey(
      Path privatePem, char[] passphrase, SignatureAlgorithm algo) {
    Objects.requireNonNull(privatePem, "privatePem");
    Objects.requireNonNull(passphrase, "passphrase");
    Objects.requireNonNull(algo, "algo");

    try {
      byte[] der = readPem(privatePem, BEGIN_ENC_PRIV, END_ENC_PRIV);
      EncryptedPrivateKeyInfo info = new EncryptedPrivateKeyInfo(der);
      Cipher cipher = Cipher.getInstance(info.getAlgName());
      SecretKeyFactory skf = SecretKeyFactory.getInstance(info.getAlgName());
      PBEKeySpec keySpec = new PBEKeySpec(passphrase);
      Key pbeKey = skf.generateSecret(keySpec);
      keySpec.clearPassword();
      cipher.init(Cipher.DECRYPT_MODE, pbeKey, info.getAlgParameters());
      PKCS8EncodedKeySpec pkcs8 = info.getKeySpec(cipher);
      return KeyFactory.getInstance(algo.keyAlgorithm()).generatePrivate(pkcs8);
    } catch (GeneralSecurityException | IOException ex) {
      throw new SigToolException(
          1, "Failed decrypting private key (wrong passphrase or mismatched key type).", ex);
    }
  }

  /** Loads an X.509 PEM public key cleanly for verification. */
  public PublicKey loadPublicKey(Path publicPem, SignatureAlgorithm algo) {
    Objects.requireNonNull(publicPem, "publicPem");
    Objects.requireNonNull(algo, "algo");
    try {
      byte[] der = readPem(publicPem, BEGIN_PUB, END_PUB);
      X509EncodedKeySpec spec = new X509EncodedKeySpec(der);
      return KeyFactory.getInstance(algo.keyAlgorithm()).generatePublic(spec);
    } catch (GeneralSecurityException | IOException ex) {
      throw new SigToolException(1, "Invalid public key PEM for " + algo.id(), ex);
    }
  }

  /** Computes uppercase/lowercase SHA-256 hex digest over X.509 DER public key bytes. */
  public static String sha256FingerprintHex(PublicKey publicKey) {
    Objects.requireNonNull(publicKey, "publicKey");
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(publicKey.getEncoded());
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException ex) {
      throw new SigToolException(1, "SHA-256 unavailable", ex);
    }
  }

  private static void writePem(Path path, String header, String footer, byte[] der)
      throws IOException {
    if (path.getParent() != null) {
      Files.createDirectories(path.getParent());
    }
    String b64 = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der);
    String pem = header + "\n" + b64 + "\n" + footer + "\n";
    Files.writeString(path, pem, StandardCharsets.UTF_8);
  }

  private static byte[] readPem(Path path, String header, String footer) throws IOException {
    String raw = Files.readString(path, StandardCharsets.UTF_8).replace("\r", "");
    int start = raw.indexOf(header);
    int end = raw.indexOf(footer);
    if (start < 0 || end <= start) {
      throw new SigToolException(1, "Malformed PEM missing " + header + " in " + path);
    }
    String body = raw.substring(start + header.length(), end).replaceAll("\\s+", "");
    try {
      return Base64.getDecoder().decode(body);
    } catch (IllegalArgumentException ex) {
      throw new SigToolException(1, "Corrupt Base64 payload in PEM: " + path, ex);
    }
  }
}
