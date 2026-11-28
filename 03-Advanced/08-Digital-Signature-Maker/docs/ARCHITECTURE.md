# Architecture — 08-Digital-Signature-Maker

## 1. Overview & Goals
**08-Digital-Signature-Maker** unifies two complementary workflows in one Java 21 application:
1. **Cryptographic File Signer (`sigtool` CLI + Sign/Verify Tab)**: Generates encrypted PKCS#8 PEM private keys (`PBEWithHmacSHA256AndAES_256`) and X.509 PEM public keys for `ecdsa-p256`, `rsa3072`, and `ed25519`; streams large payloads with constant memory (`ecdsa-p256`/`rsa3072`) while enforcing the 64 MiB RFC 8032 buffer limit on `ed25519`; outputs/verifies structured `.sig.json` containers with exit codes `0` (valid) and `1` (verification failure).
2. **Visual Signature Pad (Swing Tab)**: Captures stylus/mouse input into an ARGB canvas with quadratic Bézier curve smoothing and velocity-modulated stroke width, supports typed cursive rendering, trims excess transparent borders, exports alpha-channel PNG and SVG vector paths, and stamps signatures onto target images.

---

## 2. Core Components

| Class | Responsibility |
| --- | --- |
| `SignatureAlgorithm` | Enum mapping `ecdsa-p256`, `rsa3072`, and `ed25519` to JCA keygen/signature names and streaming limits (`64 MiB` cap for `Ed25519`). |
| `PemKeyStore` | Generates keypairs (`SecureRandom`), encrypts private keys into PKCS#8 `EncryptedPrivateKeyInfo` (`PBEWithHmacSHA256AndAES_256`) PEM, exports X.509 PEM, computes SHA-256 DER fingerprints, and zeroes passphrase `char[]` buffers. |
| `PassphraseReader` | Reads passphrases without echo from `System.console().readPassword(...)`, passphrase file, or piped UTF-8 input. |
| `SignatureEnvelope` | Immutable Jackson-serialized JSON record (`algo`, `digest`, `timestamp`, `keyFingerprint`, `signature`). |
| `FileSigner` | Streams files in 64 KiB chunks updating SHA-256 + `Signature` (`ecdsa-p256`, `rsa3072`), rejects oversized `ed25519` inputs cleanly, and returns strict boolean + diagnostic verification results. |
| `SignatureStroke` / `SignatureCanvasModel` | Velocity-weighted quadratic smoothing point buffer, auto-trim bounding box computation, typed rendering, PNG-alpha + SVG export, and image stamp compositing. |
| `SignaturePadFrame` | Swing window pairing the visual signature pad / stamp previewer with the cryptographic sign & verify tab (`SwingWorker` off-EDT). |

---

## 3. Data Flow
```text
CLI / UI File Signing:
  Private PEM + char[] pass ──▶ Decrypt PKCS#8 Key ──▶ Arrays.fill(pass, '\0')
  Payload File ──▶ 64 KiB Buffer Loop ──▶ MessageDigest(SHA-256) + Signature.update()
                                              │
                                              ▼
                                      SignatureEnvelope (.sig.json)
                                      [algo, digest, UTC timestamp, keyFingerprint, base64 sig]

Signature Pad Drawing:
  Pointer Events (x, y, t) ──▶ Quadratic Midpoint Smoothing + Speed Stroke Width
                                  ├──▶ Transparent ARGB BufferedImage ──▶ Auto-Trim ──▶ PNG / Stamp
                                  └──▶ SVG Quadratic Path Builder ─────────────────────▶ .svg
```

---

## 4. Threading & Memory Model
- File hashing/signing for 100 MB+ payloads executes in fixed 64 KiB stack/heap buffers off the Swing EDT via `SwingWorker`, ensuring constant heap footprint for `ecdsa-p256` and `rsa3072`.
- Pure `Ed25519` (`EdDSA`) requires two-pass signing over full message bytes inside JDK JCA, so `FileSigner` checks `Files.size(file) <= 64 MiB` upfront to prevent unbounded memory exhaustion.

---

## 5. Error Strategy & Security Notes
- CLI cryptographic verification returns exit code `0` exclusively when digest, signature bytes, and (if constrained) public-key DER SHA-256 fingerprint all verify cleanly; tampered payloads, mismatched keys, corrupted envelopes, or wrong passphrases return exit code `1` (syntax/CLI flag misuse returns `2`).
- Private keys are stored encrypted inside PKCS#8 `EncryptedPrivateKeyInfo` with PBKDF2-HMAC-SHA256 + AES-256-CBC and random salt; plaintext passphrases are stored only in mutable `char[]` and cleared via `Arrays.fill(pass, '\0')` inside `finally`.
- Never place real production keys or credentials inside sample scripts or repositories.

---

## 6. Known Limitations
- Because pure Ed25519 buffers messages in JCA per RFC 8032, files larger than `64 MiB` must use `ecdsa-p256` or `rsa3072` streaming signing (pre-hashed `Ed25519ph` is intentionally not substituted under the `ed25519` name).
- Visual handwritten stamps on images provide convenience visual attestation only; legal/cryptographic authenticity comes exclusively from `.sig.json` verification against trusted public keys.
