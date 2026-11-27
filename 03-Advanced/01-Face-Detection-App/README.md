# 01-Face-Detection-App

A Java 21 OpenCV face detection, NMS post-processing, Gaussian-blur anonymization, and JSON/CSV reporting application supporting still images, image folders, video files, and camera streams (`image`, `folder`, `video`, `webcam [index]`) behind pluggable `FaceDetector` (`HaarFaceDetector`, `DnnFaceDetector` YuNet ONNX, `FakeFaceDetector`) and `VideoSource` abstractions.

---

## 1. Overview & Architecture
**01-Face-Detection-App** separates native library loading (`OpenCvLoader`), pluggable detectors (`FaceDetector`), pure Java Non-Maximum Suppression (`NonMaxSuppression`), capture sources (`VideoSource`), and rendering/reporting (`FrameAnnotator`, `ReportWriter`, `DetectionPipeline`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for component, threading, error-handling, and resource-management diagrams.

---

## 2. Problem Statement
Raw computer vision pipelines couple camera/model binaries tightly to post-processing and output logic, fail silently on corrupt inputs or duplicate overlapping detections, leak unmanaged native `Mat` allocations across batches, and cannot be verified cleanly in headless environments.

---

## 3. Objectives
- Support selectable backends: Haar cascade (`CascadeClassifier` XML) and YuNet DNN (`FaceDetectorYN` ONNX, verified directly in `org.openpnp:opencv:4.9.0-0`), plus deterministic `FakeFaceDetector`.
- Provide script-fetched models with SHA-256 checksums (`scripts/fetch_models.sh` and `.ps1`) without committing model weights to Git.
- Implement pure Java IoU & confidence-ordered NMS, configurable thresholds/scale/min-face-size, optional `--blur` anonymization, annotated image/video writing, FPS overlay, and JSON/CSV reports.
- Fail clearly on missing models, empty/corrupt images, unreadable video files, and absent camera indices.

---

## 4. Features
- **Pluggable `FaceDetector`**: Haar (`CascadeClassifier.detectMultiScale3`), YuNet ONNX (`FaceDetectorYN` with dynamic frame size), and offline `FakeFaceDetector`.
- **Pure Java NMS (`NonMaxSuppression`)**: Deterministic IoU calculation and confidence sorting suppressing duplicate boxes across any detector backend.
- **Anonymization & Overlays (`FrameAnnotator`)**: Clamped ROI `GaussianBlur`, labeled confidence rectangles, face counts, and video FPS HUD.
- **Structured Reports (`ReportWriter`)**: Emits `face_report.json` (Jackson) and `face_report.csv` cleanly.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`FaceBox`, `DetectorConfig`, `FramePacket`, `FrameReport`, `DetectionReport`), switch expressions, text blocks.
- **Computer Vision**: `org.openpnp:opencv:4.9.0-0` (native OpenCV binaries loaded once via `nu.pattern.OpenCV.loadLocally()`).
- **JSON Reporting**: `com.fasterxml.jackson.core:jackson-databind:2.23.0`.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: Runtime offline; one-time model fetch (`scripts/fetch_models.*`) requires internet access.

---

## 6. Folder Structure
```text
01-Face-Detection-App/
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
    ├── main/java/dev/javaprojects/facedetect/
    │   ├── DetectionPipeline.java
    │   ├── DetectorConfig.java
    │   ├── FaceBox.java
    │   ├── FaceDetectException.java
    │   ├── FaceDetector.java
    │   ├── FrameAnnotator.java
    │   ├── Main.java
    │   ├── NonMaxSuppression.java
    │   ├── OpenCvLoader.java
    │   ├── ReportWriter.java
    │   └── VideoSource.java
    └── test/java/dev/javaprojects/facedetect/
        └── FaceDetectionTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Download models once before using `--backend haar` or `--backend yunet`:
  - Windows: `.\scripts\fetch_models.ps1`
  - Linux/macOS: `./scripts/fetch_models.sh`

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\face-detection-app-1.0.0.jar --demo
java -jar target\face-detection-app-1.0.0.jar --mode image --backend yunet --blur photo.png --out out
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/face-detection-app-1.0.0.jar --demo
java -jar target/face-detection-app-1.0.0.jar --mode image --backend yunet --blur photo.png --out out
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core logic (`NonMaxSuppression` `97.0%`, `FrameAnnotator` `100.0%`, `ReportWriter` `80.8%`, `DetectionPipeline` `77.1%`) is `185/212` (`87.3%`) and `258/439` (`58.8%`) across all non-`Main` classes (with real-model Haar/YuNet loading skipped cleanly via `Assumptions` unless models are downloaded locally). Tests verify exact IoU/NMS suppression order, synthetic OpenCV PNG blur/dimension annotation, JSON/CSV emission, multi-frame fake video stream FPS tracking, and fail-fast handling for missing models, 0-byte PNGs, corrupt video streams, and unavailable camera index `99`.

---

## 10. Demo Evidence
Captured from real invocations of `target\face-detection-app-1.0.0.jar`:

```text
> java -jar target\face-detection-app-1.0.0.jar --demo
Demo OpenCVLoaded=true RawBoxes=3 PostNmsFaces=2 AnnotatedDims=320x240 JsonBytes=426 CsvBytes=151

> java -jar target\face-detection-app-1.0.0.jar --mode image --backend haar nonexistent.png
Error: Haar cascade model not found: models\haarcascade_frontalface_default.xml. Run scripts/fetch_models.(sh|ps1) first.
(Exit code: 2)
```

---

## 11. Known Limitations & Honest Status Notes
- **Live Webcam & Model Detection Quality**: Physical camera capture (`WebcamSource`) and downloaded OpenCV Haar / YuNet detection accuracy against photographs are **UNVERIFIED** without attached webcam hardware and downloaded model binaries (`realHaarAndYunetModelsRunOnlyIfModelFilesPresent` skipped cleanly).
- Native `org.openpnp:opencv:4.9.0-0` library loading, OpenCV `Mat` encode/decode, `GaussianBlur`, drawing primitives, `FaceDetectorYN` symbol availability, and camera error reporting (`Camera index out of range`) were directly executed and verified.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` using live OpenCV JNI natives + fake detector + NMS + blur + JSON/CSV; missing-model run exiting `2`).
- **Tested**: 4 / 5 JUnit 5 tests passed (0 failed, 1 skipped cleanly via `Assumptions` because model binaries are not pre-downloaded).
- **Unverified**: Live webcam capture hardware and downloaded Haar/YuNet model inference accuracy.
