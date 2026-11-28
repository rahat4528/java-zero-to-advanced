# Architecture — 16-Face-Login-Authentication

> [!CAUTION]
> **Security Limitation — NO Liveness / Anti-Spoofing Detection**: This application computes biometric similarity using YuNet face detection and SFace 128-D embeddings, **without** 3D depth, active blink/head-turn challenges, or presentation-attack detection. Printed photographs or high-resolution phone/monitor replays can spoof camera login. Enable strong fallback credentials and never deploy solely on untrusted unmanned kiosks without physical supervision or certified PAD/liveness sensors.

---

## 1. Overview & Goals
**16-Face-Login-Authentication** separates camera/model detection (`FaceEngine`: OpenCV `FaceDetectorYN` + `FaceRecognizerSF` and `FakeFaceEngine`), image focus/exposure validation (`QualityChecker`: Laplacian variance & brightness bounds), encrypted biometric template persistence (`TemplateStore`: SQLite + Argon2id-derived AES-256-GCM template ciphertexts + explicit consent & `delete-my-data` revocation), authentication state machine (`AuthController`: N-frame majority consensus, failed lockout, fallback passphrase), and offline biometric calibration (`--threshold-eval` FAR/FRR curve).

---

## 2. Core Components

| Class | Responsibility |
| --- | --- |
| `FaceAuthException` | Domain runtime exception (`QUALITY_FAILED`, `NO_CONSENT`, `LOCKED_OUT`, `AUTH_FAILED`, `MODEL_MISSING`, `STORAGE`, `VALIDATION`). |
| `QualityChecker` | Evaluates 3x3 Laplacian variance sharpness (`blurThreshold`) and mean grayscale luminance (`minBrightness..maxBrightness`). |
| `FaceEngine` | Interface wrapping OpenCV `FaceDetectorYN` + `FaceRecognizerSF` (`OpenCvFaceEngine`) and `FakeFaceEngine` (deterministic embeddings for offline tests/`--demo`). |
| `TemplateStore` | SQLite WAL + FK store encrypting `float[128]` embeddings with Argon2id + AES-256-GCM at rest, recording user consent timestamps, append-only audit rows, and `deleteMyData(username)` purging. |
| `AuthController` | N-frame majority decision matching, cosine similarity comparison, 5-fail lockout (`Clock`), password fallback login, and `--threshold-eval` FAR/FRR table evaluator. |

---

## 3. Authentication & Privacy Flow
```text
Enrollment(username, passphrase, frames[], consentGranted)
  ├─▶ Reject cleanly unless consentGranted == true
  ├─▶ QualityChecker (reject blurry Laplacian < minVar or under/overexposed frames)
  ├─▶ FaceEngine -> 128-D float embedding (normalized unit vector)
  └─▶ Derive AES-256 key via Argon2id(passphrase / masterKey, salt) -> AES/GCM/NoPadding
      Store encrypted template blob + nonce + salt + consent timestamp in SQLite + AuditLog

Login(username, N frames[])
  ├─▶ Reject if lockedUntil > Clock.instant()
  ├─▶ Evaluate N frames -> require >= ceil(N/2) frames passing QualityChecker & cosine >= threshold
  ├─▶ Failure -> increment consecutiveFailures (>= 5 -> lock 15m); offer password fallback
  └─▶ Success -> reset failures, record audit event
```

---

## 4. Security Notes & Known Limitations
- **No Liveness / Anti-Spoofing**: Static photos or screen replays are not rejected by this pipeline.
- Live camera capture (`VideoCapture`) and real ONNX inference are marked **`UNVERIFIED`** when no webcam or downloaded ONNX models are present (`scripts/fetch_models.*` retrieves SHA-256-pinned YuNet + SFace weights on demand).
- Templates are encrypted at rest via AES-256-GCM + Argon2id, and callers can revoke consent anytime via `delete-my-data`, immediately wiping stored ciphertext blobs.
