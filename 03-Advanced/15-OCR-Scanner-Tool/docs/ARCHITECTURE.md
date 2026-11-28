# Architecture — 15-OCR-Scanner-Tool

## 1. Overview & Goals
**15-OCR-Scanner-Tool** provides a complete document-scanning OCR pipeline combining pure-Java image preprocessing (`ImagePreprocessor`), pluggable OCR recognition (`OcrEngine` -> `Tess4jOcrEngine` + `FakeOcrEngine`), multi-format export (`OcrExporter` producing UTF-8 `.txt`, `.tsv`, `.hocr`, and invisible-text **searchable PDF** via Apache PDFBox 3), and `--debug-dir` intermediate PNG artifact inspection.

---

## 2. Preprocessing & Recognition Pipeline
```text
Input Image (PNG / JPG / PDF page)
  ├─▶ 1. Luminance Grayscale (0.299R + 0.587G + 0.114B)   -> 01_gray.png
  ├─▶ 2. Optional 2x Upscale (bicubic interpolation)        -> 02_upscaled.png
  ├─▶ 3. Dark Edge Border Trim + 3x3 Median Denoise        -> 03_denoised.png
  ├─▶ 4. Projection-Profile Deskew (-10°..+10° sweep)       -> 04_deskewed.png
  └─▶ 5. Otsu Global / Local Adaptive Thresholding         -> 05_binary.png
           │
           ▼
     OcrEngine (Tess4jOcrEngine | FakeOcrEngine) -> OcrResult(words + bboxes + confidence)
           │
           ▼
     OcrExporter -> .txt | .tsv | .hocr | Searchable PDF (RenderingMode.NEITHER)
```

---

## 3. Core Components

| Class | Responsibility |
| --- | --- |
| `OcrException` | Domain runtime exception for image loading, missing `tessdata`, native errors, and export failures. |
| `ImagePreprocessor` | Pure-Java grayscale, 2x bicubic scaling, border cleaning, `3x3` median filter, Otsu + adaptive mean thresholding, projection-profile deskew, and `--debug-dir` PNG writer. |
| `OcrWord` / `OcrResult` | Immutable records holding recognized word strings, pixel bounding boxes, and confidence percentages. |
| `OcrEngine` | Recognition abstraction implemented by `Tess4jOcrEngine` (Tess4J `net.sourceforge.tess4j:tess4j`) and `FakeOcrEngine` (deterministic offline testing/`--demo`). |
| `OcrExporter` | Writes plain text, TSV word tables, XHTML hOCR, and PDFBox searchable PDFs overlaying invisible positioned text cleanly atop source scans. |

---

## 4. Environment & Native Dependencies
- Runtime real OCR via `Tess4jOcrEngine` requires native Tesseract shared libraries (`liblept` / `libtesseract`) and trained language files (`eng.traineddata`, downloadable via `scripts/fetch_tessdata.*`).
- Without installed native Tesseract / `tessdata`, real-engine tests skip cleanly via JUnit `Assumptions`, while all preprocessing, projection-profile deskew, thresholding, exporter formats (incl. searchable PDF parsing round-trip via PDFBox), and CLI `--demo` run 100% natively in pure Java.

---

## 5. Known Limitations
- Native Tess4J execution is marked **`UNVERIFIED`** in environments lacking preinstalled native Tesseract binaries and `eng.traineddata`.
- Projection-profile deskew sweeps `-10°` to `+10°` assuming mostly horizontal printed text lines.
