# Architecture — 11-Encryption-Decryption-Tool

## 1. Overview & Goals
**11-Encryption-Decryption-Tool** performs authenticated, constant-memory streaming file encryption and decryption using `AES/GCM/NoPadding` (`256-bit` key, `64 KiB` chunks) authenticated with `JAVAENC1` headers, per-chunk nonces, and domain-bound Additional Authenticated Data (`AAD`), backed by Argon2id (Bouncy Castle) or PBKDF2-HMAC-SHA256 (`>= 600,000` iterations).

---

## 2. Binary Container Format (`JAVAENC1`)
```text
[ Header (50 bytes) ]
  0..7    : Magic "JAVAENC1" (8 bytes US-ASCII)
  8       : Format version (0x01)
  9       : KDF ID (0x01 = Argon2id, 0x02 = PBKDF2-HMAC-SHA256)
  10..13  : KDF Param 1 (Argon2id KiB memory / PBKDF2 iterations >= 600,000)
  14..17  : KDF Param 2 (Argon2id iterations / unused 0)
  18..21  : KDF Param 3 (Argon2id parallelism / unused 0)
  22..37  : Random 128-bit Salt (16 bytes, SecureRandom)
  38..49  : Random 96-bit Base Nonce (12 bytes, SecureRandom)

[ Streamed Encrypted Chunks (1..N) ]
  4-byte big-endian ciphertext+tag length (uint32, <= 65,536 + 16)
  AES-256-GCM(key, nonce ^ bigEndian64(chunkIndex), AAD, plaintextChunk)
  where AAD = SHA-256(Header 50B) || bigEndian64(chunkIndex) || isFinal(0x00|0x01)
```

---

## 3. Core Components

| Class | Responsibility |
| --- | --- |
| `CryptoException` | Domain runtime exception covering KDF, AEAD authentication, truncation, and CLI usage errors. |
| `KeyDerivation` | Argon2id (`org.bouncycastle.crypto.generators.Argon2BytesGenerator`) and `PBKDF2WithHmacSHA256` (>=600,000 default) with zeroized intermediate buffers. |
| `FileHeader` | Fixed 50-byte `JAVAENC1` binary encoder/decoder and header SHA-256 binder. |
| `ChunkedAesGcmCipher` | Fixed `64 KiB` buffer encrypt/decrypt engine enforcing per-chunk nonce uniqueness, `isFinal` end-of-stream check, and `ATOMIC_MOVE` staging cleanup. |
| `Main` | CLI entrypoint (`encrypt`, `decrypt`, `--demo`, `--help`) reading masked console/passphrase-file/`stdin` secrets into zeroed `char[]`. |

---

## 4. Security & Integrity Guarantees
- **Chunk Reordering & Truncation Resistance**: Binding `chunkIndex` and `isFinal` inside GCM `AAD` alongside `SHA-256(Header)` makes swapping, dropping, duplicating, or truncating trailing chunks fail AEAD verification immediately before committing output via `ATOMIC_MOVE`.
- **Constant Heap Footprint**: Only single `64 KiB` plaintext/ciphertext byte arrays are allocated regardless of file size (`100 MiB+` files stream smoothly).
- **Zeroization**: Caller passphrase `char[]`, UTF-8 encoded password bytes, and raw 256-bit `AES` key byte arrays are overwritten (`Arrays.fill(..., 0)`) inside `finally`.

---

## 5. Known Limitations
- Password-based key derivation intentionally incurs high CPU/memory cost (`64 MiB` Argon2id / `600,000` PBKDF2); weaker test cost parameters are separated strictly inside package-private constructors.
- Cross-volume moves cannot guarantee single-syscall atomic replacement; temporary ciphertext/plaintext files are always created in the destination file's parent directory first.
