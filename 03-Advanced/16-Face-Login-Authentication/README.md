# 16-Face-Login-Authentication

> [!CAUTION]
> **Security Limitation — NO Liveness or Anti-Spoofing Detection**: This application verifies 2D face embeddings without depth sensing, active blink/motion challenges, or presentation-attack detection. Printed photographs or screens held to a camera are **not** rejected. Do not deploy without physical supervision or a dedicated anti-spoofing/liveness module, and always require fallback passwords.

A Java 21 biometric authentication engine built around OpenCV (`FaceDetectorYN` + `FaceRecognizerSF`), frame focus/brightness quality gating (`QualityChecker`), Argon2id + AES-256-GCM encrypted SQLite face templates (`TemplateStore`), explicit consent & `delete-my-data` revocation, N-frame majority verification, 5-attempt lockout with password fallback, audit logging, and `--threshold-eval` FAR/FRR calibration.

---

## 1. Overview & Architecture
**16-Face-Login-Authentication** isolates biometric embedding extraction (`FaceEngine`: `OpenCvFaceEngine` + `FakeFaceEngine`), focus/luminance checks (`QualityChecker`), encrypted template storage (`TemplateStore`), and threshold/lockout policy (`AuthController`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for template encryption layout and threat model.

---

## 2. Problem Statement
Prototype face-login scripts commonly store plaintext embeddings on disk, enroll blurry or underexposed frames, skip explicit user biometric consent or data deletion controls, authenticate on a single lucky outlier frame, or allow unlimited brute-force attempts without fallback credentials.

---

## 3. Objectives
- Reject blurry (`Laplacian variance < threshold`) or under/overexposed frames cleanly via `QualityChecker`.
- Enforce explicit biometric consent during enrollment and allow immediate self-service wiping via `delete-my-data`.
- Encrypt 128-D face templates at rest using **AES-256-GCM** keyed via **Argon2id** (`bcprov-jdk18on:1.87`) with unique per-user salts, 12-byte nonces, and username AAD binding.
- Authenticate over `N` probe frames using strict majority vote, lock out after 5 consecutive failures for 15 minutes (`Clock`), support fallback password authentication, and compute FAR/FRR curves (`--threshold-eval`).

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — JCA `AES/GCM/NoPadding`, `ByteBuffer`, records, injected `Clock`.
- **Vision, DB & Crypto**: `org.openpnp:opencv:4.9.0-0` (`FaceDetectorYN`, `FaceRecognizerSF`), `org.xerial:sqlite-jdbc:3.54.1.0`, Bouncy Castle `org.bouncycastle:bcprov-jdk18on:1.87`.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Hardware / Model Status (`UNVERIFIED`)**: No physical webcam or downloaded ONNX model files exist in the test environment. Live camera capture and real YuNet/SFace ONNX inference are **`UNVERIFIED`** (`scripts/fetch_models.*` downloads SHA-256-verified models cleanly when ready).

---

## 5. Folder Structure
```text
16-Face-Login-Authentication/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── scripts/
│   ├── fetch_models.ps1
│   └── fetch_models.sh
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/facelogin/
    │   ├── AuthController.java
    │   ├── FaceAuthException.java
    │   ├── FaceEngine.java
    │   ├── Main.java
    │   ├── QualityChecker.java
    │   └── TemplateStore.java
    └── test/java/dev/javaprojects/facelogin/
        └── FaceLoginTest.java
```

---

## 6. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Download YuNet + SFace ONNX weights via `scripts/fetch_models.ps1` / `.sh` before running `OpenCvFaceEngine` (SHA-256 verified automatically against official OpenCV Zoo checksums)

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
.\scripts\fetch_models.ps1
java -jar target\face-login-authentication-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
./scripts/fetch_models.sh
java -jar target/face-login-authentication-1.0.0.jar --demo
```

---

## 8. How to Use
- Run encrypted template enrollment, N-frame majority vote, impostor rejection, and `delete-my-data` verification demo:
  - `java -jar target/face-login-authentication-1.0.0.jar --demo`
- Print FAR / FRR calibration sweep across similarity thresholds:
  - `java -jar target/face-login-authentication-1.0.0.jar --threshold-eval`

---

## 9. Sample Output
```text
WARNING: 16-Face-Login-Authentication contains NO liveness/anti-spoofing detection.
MajorityAccepted=true ImpostorRejected=true DeleteMyDataPurged=true
```
```text
threshold=0.40 FAR=0.667 FRR=0.000
threshold=0.55 FAR=0.333 FRR=0.000
threshold=0.70 FAR=0.333 FRR=0.333
threshold=0.85 FAR=0.000 FRR=0.667
```

---

## 10. Testing Instructions
```bash
./mvnw.cmd -B -ntp clean verify -Pquality
```
`FaceLoginTest` executes `2/3` passed and `1` skipped (`farFrrThresholdEvaluationAndOptionalRealOnnxCheck` skipped cleanly via `Assumptions` because ONNX weights are absent by default), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across core logic/crypto/store classes (`AuthController`, `QualityChecker`, `TemplateStore`, `FakeFaceEngine`, `FaceAuthException`) is `396/436` (`90.8%`), and `401/484` (`82.9%`) across all non-`Main` classes including unexecuted `OpenCvFaceEngine`.

---

## 11. Known Limitations & Engineering Decisions
- **No Liveness / Presentation Attack Detection**: 2D recognition cannot distinguish live faces from photos/videos.
- **Unverified Camera & Model Accuracy**: Live webcam streaming and real YuNet/SFace ONNX model accuracy remain **`UNVERIFIED`** until tested with hardware and downloaded `.onnx` weights.
