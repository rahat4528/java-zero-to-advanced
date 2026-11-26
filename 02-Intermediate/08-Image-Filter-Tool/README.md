# 08-Image-Filter-Tool

A Java 21 JDK-only command-line image filter pipeline (`ImageIO` PNG/JPG/BMP + `int[]` ARGB raster transforms + separable Gaussian convolution + Sobel edge detection) with optional parallel row execution and side-by-side Swing preview.

---

## 1. Overview
**08-Image-Filter-Tool** implements pixel-level image processing directly over ARGB `int[]` buffers (`Raster`) using zero third-party image libraries. Filters compose cleanly via `--apply "grayscale,blur:2,sharpen"`, run sequentially or via row-parallel `IntStream` processing, convert ARGB to RGB cleanly when writing JPG/BMP outputs, and report pipeline execution duration.

---

## 2. Problem Statement
Basic image utilities either pull in heavy native bindings for simple pixel kernels, fail when saving ARGB buffers directly to JPEG, omit edge clamping on border pixels, or mix Swing UI windows with convolution logic.

---

## 3. Objectives
- Implement pixel and spatial filters manually on `int[]` ARGB buffers with edge clamping (`Math.clamp`) and alpha preservation.
- Support PNG, JPG, and BMP loading/saving via `ImageIO` with safe 24-bit RGB conversion before JPG/BMP encoding and clean error messages for empty, corrupt, or unsupported files.
- Parse and execute multi-stage pipelines (`--apply "stage1,stage2:param"`) deterministically across sequential and parallel row execution.
- Provide an optional Swing before/after comparison window (`--preview`).

---

## 4. Features
- **11 Hand-Written Filters**: `grayscale` (Rec.601 `0.299/0.587/0.114`), `invert`, `brightness:<delta>`, `contrast:<factor>`, `sepia`, `boxblur[:r]`, `blur[:r]` / `gaussian[:r]` (separable 1D), `sharpen`, `sobel` (gradient magnitude), `threshold[:cutoff]`, `flip:h|v`, `rotate:90|180|270`.
- **Pipeline Syntax & Timing (`PipelineParser`)**: Validates stage names and numeric bounds (`FilterException`), runs sequentially or in `--parallel` row mode, and logs elapsed milliseconds.
- **Safe Image I/O (`ImageIoCodec`)**: Rejects missing files, 0-byte inputs, unsupported extensions, and corrupt byte streams cleanly.
- **Optional Swing Comparison (`PreviewFrame`)**: Displays scaled original vs filtered previews side by side when `--preview` is passed.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Math.clamp`, switch expressions, `PipelineResult` / `Stage` records, text blocks.
- **Core Libraries**: Pure JDK (`javax.imageio.ImageIO`, `java.awt.image.BufferedImage`, `java.util.stream.IntStream`, `javax.swing.*`). Zero third-party runtime dependencies.
- **Packaging & Quality**: Standard executable `maven-jar-plugin` (`3.5.1`) manifest, JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
08-Image-Filter-Tool/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/imagefilter/
    │   ├── Convolution.java
    │   ├── Filter.java
    │   ├── FilterException.java
    │   ├── Filters.java
    │   ├── ImageIoCodec.java
    │   ├── Main.java
    │   ├── PipelineParser.java
    │   ├── PreviewFrame.java
    │   └── Raster.java
    └── test/java/dev/javaprojects/imagefilter/
        └── ImageFilterTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display only if passing `--preview` (CLI batch/demo runs headlessly)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\image-filter-tool-1.0.0.jar --demo
java -jar target\image-filter-tool-1.0.0.jar input.png -o out.jpg --apply "grayscale,blur:2,sharpen" --parallel
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/image-filter-tool-1.0.0.jar --demo
java -jar target/image-filter-tool-1.0.0.jar input.png -o out.jpg --apply "grayscale,blur:2,sharpen" --parallel
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes is `388/429` lines (`90.4%`). Tests verify pure R/G/B grayscale math, double-invert identity, 3x3 identity & sharpen kernels, 5x5 blur invariance, 90-degree rotation geometry, clamping at `0`/`255`, exact equality between parallel and sequential pipelines, unsupported/zero-byte/corrupt file failures, unknown filter rejection, PNG/JPG/BMP round trips, and `PreviewFrame` Swing EDT lifecycle.

---

## 10. Demo Evidence
Captured from real invocations of `target\image-filter-tool-1.0.0.jar`:

```text
> java -jar target\image-filter-tool-1.0.0.jar --demo
Demo [grayscale,blur:2,sharpen] (sequential): 64x64 -> 64x64 completed in 21 ms (sample pixel[0,0]=0xFF000000)

> java -jar target\image-filter-tool-1.0.0.jar --demo --parallel
Demo [grayscale,blur:2,sharpen] (parallel): 64x64 -> 64x64 completed in 17 ms (sample pixel[0,0]=0xFF000000)

> java -jar target\image-filter-tool-1.0.0.jar missing.png -o out.png --apply "grayscale"
Filter error: Input image file does not exist: missing.png
(Exit code: 1)
```

---

## 11. Known Limitations
- Alpha transparency is discarded (`BufferedImage.TYPE_INT_RGB`) when saving JPEG or BMP files because those encoders do not support 8-bit ARGB transparency reliably via standard `ImageIO`.
- Gaussian blur is optimized for integer radii `1..32` using clamped borders.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` sequential & `--parallel` pipelines, missing-file error exit check, and EDT `PreviewFrame` smoke test).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Manual visual inspection of `--preview` rendered window on real user photographs beyond automated `PreviewFrame` creation/disposal and synthetic raster tests.
