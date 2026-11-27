# Architecture — 01-Face-Detection-App

## 1. Overview & Goals
**01-Face-Detection-App** is a modular computer vision CLI application powered by OpenCV Java (`org.openpnp:opencv:4.9.0-0`) that detects faces across still images, directories of images, video files, and live cameras (`image`, `folder`, `video`, `webcam [index]`). External model binaries (`haarcascade_frontalface_default.xml`, `face_detection_yunet_2023mar.onnx`) and physical camera hardware are isolated behind clean Java interfaces so the full annotation, Non-Maximum Suppression (NMS), anonymization blur, and JSON/CSV reporting pipeline executes deterministically offline in tests.

---

## 2. Components

| Component | Package / Class | Responsibility |
| --- | --- | --- |
| **Native Bootstrapper** | `OpenCvLoader` | Loads platform natives once via `nu.pattern.OpenCV.loadLocally()`, translating `UnsatisfiedLinkError` / missing runtime failures into `FaceDetectException`. |
| **Detector Abstraction** | `FaceDetector`, `FaceBox`, `DetectorConfig` | Uniform contract returning raw `List<FaceBox>` `(x, y, w, h, confidence)` for an input frame; carries `HaarFaceDetector`, `DnnFaceDetector` (`FaceDetectorYN` YuNet ONNX), and deterministic `FakeFaceDetector`. |
| **Post-Processing** | `NonMaxSuppression` | Pure Java IoU calculation and confidence-ordered box suppression eliminating overlapping duplicate detections regardless of backend. |
| **Frame Sources** | `VideoSource` | Abstracts single-frame images, folder iteration, `VideoCapture` video streams, `VideoCapture(index)` live camera devices, and fake test frame sequences behind `AutoCloseable`. |
| **Pipeline & Annotator** | `DetectionPipeline`, `FrameAnnotator` | Coordinates source → detect → NMS → optional Gaussian face-region blur (`Imgproc.GaussianBlur`) + labeled bounding boxes/face count/FPS overlay → sink (`Imgcodecs.imwrite` / `VideoWriter`). |
| **Report Emitter** | `ReportWriter` | Writes reproducible JSON (Jackson) and RFC 4180 CSV reports containing frame/file name, detection count, and normalized bounding boxes with confidence scores. |
| **CLI Entry** | `Main` | Parses mode, backend (`haar` \| `yunet` \| `fake`), `--blur`, NMS/confidence/min-face parameters, output dirs, and report formats with crisp non-zero exit codes. |

---

## 3. Data Flow
```text
  [Input: image / folder / video / webcam]
                    │
                    ▼
          ┌──────────────────┐
          │   VideoSource    │  (validates file/device open; yields Frame)
          └─────────┬────────┘
                    │ BGR Mat / FrameData
                    ▼
          ┌──────────────────┐
          │   FaceDetector   │  Haar (CascadeClassifier) | YuNet (FaceDetectorYN) | Fake
          └─────────┬────────┘
                    │ Raw List<FaceBox>
                    ▼
          ┌──────────────────┐
          │NonMaxSuppression │  Filter >= scoreThreshold -> sort desc -> IoU <= nmsThreshold
          └─────────┬────────┘
                    │ Filtered List<FaceBox>
                    ▼
          ┌──────────────────┐
          │ FrameAnnotator   │  Optional blur ROI + draw green boxes, score, count, FPS overlay
          └─────────┬────────┘
                    │ Annotated image / video frame + FrameResult
                    ▼
          ┌──────────────────┐
          │   ReportWriter   │  Emit annotated artifacts + JSON/CSV report
          └──────────────────┘
```

---

## 4. Threading Model
- Single-frame image and batch folder processing run synchronously on the calling thread while explicitly releasing every native `Mat` / `MatOfRect` allocation via `try / finally` (`mat.release()`) to avoid native heap leaks across hundreds of images.
- Video and webcam loops process sequentially frame-by-frame in bounded capture loops using wall/monotonic `System.nanoTime()` delta tracking to compute smoothed FPS overlays cleanly. No unbounded background frame queues accumulate memory if encoding runs slower than capture.

---

## 5. Error Handling Strategy
- Domain failures throw `FaceDetectException` (missing model path, empty `CascadeClassifier`, invalid/corrupt video/image resulting in empty `Mat` or closed `VideoCapture`, unavailable camera index, negative/out-of-range NMS thresholds).
- `Main` translates `FaceDetectException` to `System.err` with non-zero exit code `2` and never prints raw stack traces or swallows native load errors.

---

## 6. Security & Resource Notes
- Models are NEVER committed to Git; `scripts/fetch_models.sh` and `scripts/fetch_models.ps1` download official OpenCV/OpenCV Zoo artifacts and enforce SHA-256 verification before moving files into `models/`.
- `--blur` anonymization blurs detected bounding boxes clamped within frame bounds (`0 <= x,y <= width,height`) before writing annotated outputs.
- All user-supplied output paths are validated before creation.

---

## 7. Known Limitations
- **Physical Camera & Live Capture**: Automated tests cannot exercise a real webcam (`webcam [index]`), so physical `VideoCapture(index)` capture remains `UNVERIFIED` without attached camera hardware.
- **YuNet Input Shape**: `FaceDetectorYN` resizes its dynamic input shape per frame (`setInputSize`); unusually small or severely rotated faces below `minFaceSize` may go undetected depending on model weights.
- **Real-Model Execution**: OpenCV Haar / YuNet integration tests execute conditionally only when the model files have been downloaded via `scripts/fetch_models.*`; otherwise those specific tests report `SKIPPED` cleanly.
