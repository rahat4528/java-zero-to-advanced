# 15-OCR-Scanner-Tool

A Java 21 document scanning and OCR preprocessing pipeline combining pure-Java image enhancement (grayscale, 2x bicubic upscaling, dark border removal, 3x3 median denoising, projection-profile deskew, Otsu & integral adaptive thresholding, `--debug-dir` intermediate PNGs) with a pluggable `OcrEngine` (`Tess4jOcrEngine` + `FakeOcrEngine`) and multi-format exporters (`.txt`, `.tsv`, `.hocr`, and invisible-text **searchable PDF** via Apache PDFBox 3).

---

## 1. Overview & Architecture
**15-OCR-Scanner-Tool** keeps computer-vision preprocessing (`ImagePreprocessor`) and output synthesis (`OcrExporter`) 100% pure Java, while wrapping native Tesseract execution cleanly behind `OcrEngine`. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for pipeline diagrams and native deployment notes.

---

## 2. Problem Statement
Raw camera/scanner photos contain skewed text lines, salt-and-pepper noise, dark edge borders, and uneven lighting shadows that degrade OCR accuracy and leave output trapped inside unsearchable raster images.

---

## 3. Objectives
- Preprocess document scans in pure Java: luminance grayscale, optional 2x bicubic upscaling, border cleaning, `3x3` median denoise, `-10°..+10°` projection-profile deskew, and Otsu / local adaptive mean thresholding.
- Dump optional intermediate stage PNGs (`01_gray.png` through `05_binary.png`) via `--debug-dir`.
- Wrap native Tesseract (`net.sourceforge.tess4j:tess4j:5.21.0`) behind `OcrEngine`, accompanied by `FakeOcrEngine` and SHA-256-verified `tessdata_fast` download scripts (`scripts/fetch_tessdata.sh` and `.ps1`).
- Export OCR results to UTF-8 `.txt`, Tesseract `.tsv`, XHTML `.hocr`, and searchable PDFs embedding invisible positioned text (`RenderingMode.NEITHER`) via Apache PDFBox 3.0.8.

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `BufferedImage`, integral arrays, `AffineTransform`, records.
- **OCR & PDF Libraries**: `net.sourceforge.tess4j:tess4j:5.21.0` + `org.apache.pdfbox:pdfbox:3.0.8`.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Native / Model Status (`UNVERIFIED`)**: Native Tesseract binaries and `eng.traineddata` are **not preinstalled** in this environment; real Tess4J OCR recognition is therefore **`UNVERIFIED`** and tested via `Assumptions`-guarded skips alongside `FakeOcrEngine`.

---

## 5. Folder Structure
```text
15-OCR-Scanner-Tool/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── scripts/
│   ├── fetch_tessdata.ps1
│   └── fetch_tessdata.sh
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/ocrscanner/
    │   ├── ImagePreprocessor.java
    │   ├── Main.java
    │   ├── OcrEngine.java
    │   ├── OcrException.java
    │   └── OcrExporter.java
    └── test/java/dev/javaprojects/ocrscanner/
        └── OcrScannerTest.java
```

---

## 6. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Native Tesseract shared libraries + `eng.traineddata` (via `scripts/fetch_tessdata.ps1` / `.sh`, SHA-256 `7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2`) for live `scan` execution

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
.\scripts\fetch_tessdata.ps1
java -jar target\ocr-scanner-tool-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
./scripts/fetch_tessdata.sh
java -jar target/ocr-scanner-tool-1.0.0.jar --demo
```

---

## 8. How to Use
- Preprocess & OCR a scan writing `.txt`, `.tsv`, `.hocr`, and searchable `.pdf`:
  - `java -jar target/ocr-scanner-tool-1.0.0.jar scan --in page.png --out result --tessdata tessdata --debug-dir debug`
- Optional preprocessing switches: `--upscale` (2x bicubic), `--adaptive` (local adaptive mean threshold instead of global Otsu).
- Run automated tilted-scan deskew + debug PNG + hOCR + searchable PDF verification demo:
  - `java -jar target/ocr-scanner-tool-1.0.0.jar --demo`

---

## 9. Sample Output (`--demo`)
```text
EstimatedSkewDeg=4.0 DebugStages=4 SearchablePdfBytes=2824 HocrBytes=488
```

---

## 10. Testing Instructions
```bash
./mvnw.cmd -B -ntp clean verify -Pquality
```
`OcrScannerTest` reports `2/3` passed and `1` skipped (`realTess4jEngineSkippedWhenTessdataAbsent` cleanly skipped via `Assumptions` because `eng.traineddata` / native Tesseract are absent), Checkstyle reports `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across pure-Java pipeline classes (`ImagePreprocessor`, `OcrExporter`, `FakeOcrEngine`, `OcrException`) is `275/297` (`92.6%`), and `283/325` (`87.1%`) across all non-`Main` classes. Verified scenarios verify `4.5°` tilted scan deskew recovery, salt-and-pepper median denoising, `--debug-dir` intermediate PNG emission, adaptive lighting thresholding, `.txt`/`.tsv`/`.hocr` export, and PDFBox `PDFTextStripper` text extraction from generated searchable PDFs.

---

## 11. Known Limitations & Engineering Decisions
- **Native Tesseract Dependency**: Real `Tess4jOcrEngine` recognition remains **`UNVERIFIED`** until native Tesseract libraries and `eng.traineddata` are present on the target machine.
- **Font Encoding in Invisible PDF Layer**: Non-ASCII characters outside WinAnsi are normalized to spaces in the invisible PDF Helvetica text overlay to preserve strict PDF 1.4 compatibility.
