package dev.javaprojects.banking;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Hand-written RFC 6238 / RFC 4226 HMAC-SHA1 TOTP generator and constant-time verifier. */
public final class TotpAuthenticator {
  private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  private static final int DEFAULT_STEP_SECONDS = 30;
  private static final SecureRandom RANDOM = new SecureRandom();

  private TotpAuthenticator() {}

  /** Generates a random 160-bit Base32 shared secret for MFA enrollment. */
  public static String generateBase32Secret() {
    byte[] raw = new byte[20];
    RANDOM.nextBytes(raw);
    return encodeBase32(raw);
  }

  /** Computes an RFC 6238 TOTP code of length {@code digits} (6 or 8) at {@code unixSeconds}. */
  public static String generateCode(
      byte[] secret, long unixSeconds, int stepSeconds, int digits) {
    Objects.requireNonNull(secret, "secret");
    if (digits < 6 || digits > 8 || stepSeconds <= 0) {
      throw new BankingException(
          BankingException.ErrorCode.VALIDATION, "TOTP requires 6-8 digits and positive step.");
    }
    long counter = Math.floorDiv(unixSeconds, stepSeconds);
    byte[] msg = ByteBuffer.allocate(8).putLong(counter).array();
    try {
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(secret, "HmacSHA1"));
      byte[] hmac = mac.doFinal(msg);
      int offset = hmac[hmac.length - 1] & 0x0F;
      int binary =
          ((hmac[offset] & 0x7F) << 24)
              | ((hmac[offset + 1] & 0xFF) << 16)
              | ((hmac[offset + 2] & 0xFF) << 8)
              | (hmac[offset + 3] & 0xFF);
      int mod = 1;
      for (int i = 0; i < digits; i++) {
        mod *= 10;
      }
      int otp = binary % mod;
      String raw = Integer.toString(otp);
      return "0".repeat(digits - raw.length()) + raw;
    } catch (GeneralSecurityException ex) {
      throw new BankingException(BankingException.ErrorCode.STORAGE, "HmacSHA1 TOTP failed", ex);
    }
  }

  /** Constant-time verifies a 6-digit user TOTP code within {@code +/- 1} 30s time windows. */
  public static boolean verifyBase32Code(String base32Secret, String code, Instant now) {
    if (base32Secret == null || code == null) {
      return false;
    }
    String cleanCode = code.trim();
    if (cleanCode.length() != 6) {
      return false;
    }
    byte[] secret = decodeBase32(base32Secret);
    long nowSec = now.getEpochSecond();
    boolean matched = false;
    byte[] candidateBytes = cleanCode.getBytes(StandardCharsets.US_ASCII);
    for (int offset = -1; offset <= 1; offset++) {
      String expected =
          generateCode(
              secret, nowSec + (long) offset * DEFAULT_STEP_SECONDS, DEFAULT_STEP_SECONDS, 6);
      if (MessageDigest.isEqual(candidateBytes, expected.getBytes(StandardCharsets.US_ASCII))) {
        matched = true;
      }
    }
    return matched;
  }

  /** Encodes raw bytes to unpadded RFC 4648 Base32 uppercase string. */
  public static String encodeBase32(byte[] data) {
    StringBuilder sb = new StringBuilder((data.length * 8 + 4) / 5);
    int buffer = 0;
    int bitsLeft = 0;
    for (byte b : data) {
      buffer = (buffer << 8) | (b & 0xFF);
      bitsLeft += 8;
      while (bitsLeft >= 5) {
        sb.append(BASE32_ALPHABET.charAt((buffer >> (bitsLeft - 5)) & 0x1F));
        bitsLeft -= 5;
      }
    }
    if (bitsLeft > 0) {
      sb.append(BASE32_ALPHABET.charAt((buffer << (5 - bitsLeft)) & 0x1F));
    }
    return sb.toString();
  }

  /** Decodes an RFC 4648 Base32 string cleanly into raw key bytes. */
  public static byte[] decodeBase32(String base32) {
    String clean = base32.trim().replace("=", "").toUpperCase();
    byte[] out = new byte[(clean.length() * 5) / 8];
    int buffer = 0;
    int bitsLeft = 0;
    int idx = 0;
    for (int i = 0; i < clean.length(); i++) {
      int val = BASE32_ALPHABET.indexOf(clean.charAt(i));
      if (val < 0) {
        throw new BankingException(
            BankingException.ErrorCode.VALIDATION, "Invalid Base32 character in TOTP secret.");
      }
      buffer = (buffer << 5) | val;
      bitsLeft += 5;
      if (bitsLeft >= 8) {
        out[idx++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
        bitsLeft -= 8;
      }
    }
    return out;
  }
}
