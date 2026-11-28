# 11-Encryption-Decryption-Tool

A constant-memory Java 21 CLI file encryption utility (`JAVAENC1` format) using `64 KiB` chunked **AES-256-GCM** with unique per-chunk nonces, domain-bound `AAD` (`SHA-256(Header) || chunkIndex || isFinal`), **Argon2id** (Bouncy Castle) or **PBKDF2-HMAC-SHA256** (`>= 600,000` iterations), atomic staging via `ATOMIC_MOVE`, and explicit secret array zeroing.

---

## 1. Overview & Architecture
**11-Encryption-Decryption-Tool** isolates container header framing (`FileHeader`), key derivation (`KeyDerivation`), streaming AEAD chunk ciphering (`ChunkedAesGcmCipher`), and secret input/CLI orchestration (`Main`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for the exact 50-byte binary specification and threat model.

---

## 2. Problem Statement
Naive file encryption either reads huge files completely into heap memory, reuses a single IV across independent chunks, leaves chunk ordering/truncation unprotected, falls back to weak KDF iteration counts, or leaks partially decrypted garbage on wrong passphrases.

---

## 3. Objectives
- Frame every encrypted file with magic `JAVAENC1`, KDF parameters, 16-byte random salt, and 12-byte base GCM nonce.
- Derive 256-bit keys cleanly via Argon2id (`64 MiB`, `3` iterations, `1` lane) or PBKDF2-HMAC-SHA256 (`600,000` production iterations).
- Authenticate every 64 KiB chunk independently against reordering, truncation, extension, or header tampering (`AAD = headerSha256 | chunkIndex | isFinal`).
- Stream 100 MiB+ payloads in constant heap memory while staging to a temp file moved atomically (`ATOMIC_MOVE`) only after final chunk verification.
- Wipe passphrases (`char[]`), UTF-8 intermediate buffers, and derived key byte arrays inside `finally` blocks.

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — JCA `AES/GCM/NoPadding`, `PBKDF2WithHmacSHA256`, `PushbackInputStream` EOF detection, `ATOMIC_MOVE`.
- **KDF Library**: Bouncy Castle `org.bouncycastle:bcprov-jdk18on:1.87` for Argon2id (`Argon2BytesGenerator`).
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 5. Folder Structure
```text
11-Encryption-Decryption-Tool/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/filecrypto/
    │   ├── ChunkedAesGcmCipher.java
    │   ├── CryptoException.java
    │   ├── FileHeader.java
    │   ├── KdfAlgorithm.java
    │   ├── KeyDerivation.java
    │   └── Main.java
    └── test/java/dev/javaprojects/filecrypto/
        └── FileCryptoTest.java
```

---

## 6. Prerequisites
- **JDK 21+** (`java` and `javac`)

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\encryption-decryption-tool-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/encryption-decryption-tool-1.0.0.jar --demo
```

---

## 8. How to Use
- Encrypt a file with production Argon2id (`--kdf argon2id|pbkdf2`):
  - `java -jar target/encryption-decryption-tool-1.0.0.jar encrypt --in plain.bin --out plain.enc --kdf argon2id --passphrase-file pass.txt`
- Decrypt a `.enc` container:
  - `java -jar target/encryption-decryption-tool-1.0.0.jar decrypt --in plain.enc --out plain.dec --passphrase-file pass.txt`
- Omit `--passphrase-file` on an interactive terminal to be prompted cleanly via masked `Console.readPassword`.
- Run automated production Argon2id + chunked round-trip demo:
  - `java -jar target/encryption-decryption-tool-1.0.0.jar --demo`

---

## 9. Sample Output (`--demo`)
```text
Magic=JAVAENC1 EncBytes=192622 RoundTripMatch=true
```

---

## 10. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
`FileCryptoTest` executes `4/4` tests (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across all non-`Main` classes (`KeyDerivation`, `ChunkedAesGcmCipher`, `FileHeader`, `KdfAlgorithm`, `CryptoException`) is `275/316` (`87.0%`). Verified scenarios cover RFC PBKDF2-HMAC-SHA256 KAT vectors (`c=1` and `c=4096`) + RFC 9106 Section 5.3 Argon2id KAT vector (`m=32 KiB, t=3, p=4`), production `600,000` PBKDF2 floor check, empty 0-byte and exact `64 KiB` boundary round trips, zeroization of passphrase `char[]` buffers, rejection + clean temp-file cleanup on wrong passphrase, trailing-chunk truncation, swapped chunk ordering, header bit flips, and a `100 MiB` constant-memory encrypt/decrypt SHA-256 round trip.

---

## 11. Security Guarantees
- Wrong passphrases or tampered containers delete any staged `.tmp` output inside `finally` and never overwrite destination files.
- Secret key material (`rawKey`) and passphrases (`char[]`, temporary UTF-8 bytes) are overwritten with zero bytes (`Arrays.fill`) immediately after `SecretKeySpec` setup.

---

## 12. Known Limitations & Engineering Decisions
- Atomic file commit relies on same-filesystem `StandardCopyOption.ATOMIC_MOVE` with safe `REPLACE_EXISTING` fallback if a target directory mount forbids rename-atomicity.
