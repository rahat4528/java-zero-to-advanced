# 08-Digital-Signature-Maker

A Java 21 dual-mode cryptographic file signing toolkit (`sigtool` CLI + Swing Sign/Verify tab) and visual handwritten/typed signature pad producing encrypted PKCS#8 PEM private keys, X.509 PEM public keys, streaming `.sig.json` containers, trimmed alpha-channel PNGs, SVG quadratic vector paths, and stamped image overlays.

---

## 1. Overview & Architecture
**08-Digital-Signature-Maker** pairs JCA asymmetric cryptography (`ecdsa-p256`, `rsa3072`, `ed25519`) in `PemKeyStore` and `FileSigner` with a pure Java2D `SignaturePadModel` (quadratic curve midpoint smoothing, velocity stroke modulation, transparent cropper, PNG/SVG export, and stamp compositing) inside `SignaturePadFrame`. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for data flow, PBE encryption details, and Ed25519 buffer bounds.

---

## 2. Problem Statement
Ad-hoc file signing utilities frequently load entire multi-hundred-megabyte files into heap, leave unencrypted private keys on disk, store passphrases in immutable `String` objects, return `0` even when verification fails, or render jagged fixed-width handwritten signatures with opaque backgrounds.

---

## 3. Objectives
- Support `ecdsa-p256` (`SHA256withECDSA`), `rsa3072` (`SHA256withRSA`), and `ed25519` (`Ed25519`) across CLI and Swing UI.
- Protect private keys in encrypted PKCS#8 `EncryptedPrivateKeyInfo` (`PBES2` / `PBEWithHmacSHA256AndAES_256`) PEM files using `Console.readPassword`, passphrase file, or piped UTF-8 stdin and zeroing `char[]` buffers immediately after use.
- Stream arbitrary file sizes in 64 KiB chunks for constant heap memory on `ecdsa-p256` and `rsa3072`, while enforcing an explicit `64 MiB` guard on RFC 8032 `ed25519`.
- Produce structured JSON `.sig.json` envelopes (`algo`, `digest`, `timestamp`, `keyFingerprint`, `signature`) and exit with code `0` on valid verification or `1` on mismatch/tamper.
- Capture/type signatures onto transparent `TYPE_INT_ARGB` canvases with quadratic smoothing, speed-sensitive stroke width, tight alpha auto-trimming, alpha-preserving PNG/SVG export, and document image stamping.

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — JCA `Signature`, `EncryptedPrivateKeyInfo`, `Java2D`, records, switch expressions.
- **Serialization**: Jackson (`jackson-databind` `2.23.0`) for `.sig.json` envelopes.
- **UI**: Swing (`SignaturePadFrame` with `Visual Signature Pad` and `File Sign & Verify` tabs).
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 5. Folder Structure
```text
08-Digital-Signature-Maker/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/digitalsignature/
    │   ├── FileSigner.java
    │   ├── Main.java
    │   ├── PassphraseReader.java
    │   ├── PemKeyStore.java
    │   ├── SigToolException.java
    │   ├── SignatureAlgorithm.java
    │   ├── SignatureEnvelope.java
    │   ├── SignaturePadFrame.java
    │   └── SignaturePadModel.java
    └── test/java/dev/javaprojects/digitalsignature/
        └── DigitalSignatureTest.java
```

---

## 6. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display for Swing `SignaturePadFrame` (all CLI commands, `--demo`, and core tests execute headlessly)

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\digital-signature-maker-1.0.0.jar
java -jar target\digital-signature-maker-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/digital-signature-maker-1.0.0.jar
java -jar target/digital-signature-maker-1.0.0.jar --demo
```

---

## 8. How to Use
- Generate encrypted PKCS#8 private key and X.509 public key:
  - `java -jar target/digital-signature-maker-1.0.0.jar keygen --algo ecdsa-p256 --out mykey --passphrase-file pass.txt`
- Sign a payload file to `.sig.json`:
  - `java -jar target/digital-signature-maker-1.0.0.jar sign --algo ecdsa-p256 --key mykey.key.pem --pub mykey.pub.pem --in doc.bin --out doc.sig.json --passphrase-file pass.txt`
- Verify payload (`EXIT=0` valid, `EXIT=1` tamper/invalid/wrong-key):
  - `java -jar target/digital-signature-maker-1.0.0.jar verify --pub mykey.pub.pem --sig doc.sig.json --in doc.bin`
- Run interactive Swing Signature Pad + Sign/Verify GUI:
  - `java -jar target/digital-signature-maker-1.0.0.jar`

---

## 9. Sample Output (`--demo`)
```text
ValidSignature=true TamperedRejected=true TrimmedWidth=152 SvgBytes=261
```

---

## 10. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
`DigitalSignatureTest` runs `4/4` tests (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across core cryptography and visual model classes (`FileSigner`, `PemKeyStore`, `SignatureAlgorithm`, `SignatureEnvelope`, `SignaturePadModel`, `SigToolException`) is `317/425` (`74.6%`), and `417/677` (`61.6%`) across all non-`Main` classes including Swing `SignaturePadFrame`. Tests verify round-trip keygen/sign/verify across all 3 algorithms (`ecdsa-p256`, `rsa3072`, `ed25519`), 0-byte empty files, flipped-payload/flipped-signature CLI exit `1`, wrong public keys, wrong passphrases, 100 MiB constant-memory streaming for `ecdsa-p256` alongside `64 MiB` rejection on `ed25519`, transparent PNG crop/alpha preservation, SVG path generation, image stamping, and Swing EDT frame disposal.

---

## 11. Security & Key Storage Notes
- Never store real passphrases or production keys in repositories. Private PEMs are encrypted with PBKDF2-HMAC-SHA256 + AES-256-CBC inside PKCS#8 `PBES2` (`EncryptedPrivateKeyInfo`).
- Passphrase `char[]` buffers are cleared immediately in `finally` blocks via `PassphraseReader.zero`.

---

## 12. Known Limitations & Engineering Decisions
- **Ed25519 Size Bound**: SunEC `Ed25519` internally buffers messages per RFC 8032 two-pass signing, so `FileSigner` enforces a strict `64 MiB` upper limit on `ed25519` and recommends `ecdsa-p256` or `rsa3072` for arbitrarily large files.
- **Visual Stamp Semantics**: Image stamping embeds a bitmap visual signature only; cryptographic non-repudiation uses `.sig.json` detached signatures.
